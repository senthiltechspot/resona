/*
 * Live playback across your devices (like a "connect" feature). While this browser plays it saves
 * the song, position and queue to the server; the server pushes every save at once to your other
 * signed-in devices over one Server-Sent Events stream (`/api/playback/events`), read here with
 * fetch so the session stays in the Authorization header.
 *
 * - Another device playing shows "Playing on <device>" with the song, moving progress and remote
 *   controls (play/pause, previous/next, seek) plus "Play here" to move playback to this browser.
 * - The last device to start playing wins: when another device takes over, this one pauses.
 * - The stream reconnects with backoff; when it can't be opened (an older server, a proxy that
 *   blocks it) the state is read every now and then instead. None of this shows the page loader.
 */
const PlaybackSync = (() => {
  const R = RESONA;
  const SAVE_EVERY_MS = 10000;     // routine save while playing; others extrapolate in between
  const FALLBACK_POLL_MS = 15000;  // reading the state when the live stream isn't available
  const FRESH_MS = 45000;          // a "playing" state older than this from an offline device is stale
  const IDLE_DISCONNECT_MS = 120000; // hidden and not playing this long: close the stream
  const MAX_BACKOFF_MS = 30000;

  let lastSavedAt = 0;             // server time of our last save
  let lastSaveLocal = 0;
  let saving = false;
  let claimPending = false;        // playback started here, and the server hasn't accepted that yet
  let started = false;
  let yielded = false;             // another device took over; don't overwrite its state until we play again

  // What the other devices do (server time = Date.now() + clockOffset).
  let remote = null;               // latest state saved by another device
  let online = null;               // Set of device ids with a stream open (null: unknown, e.g. while polling)
  let clockOffset = 0;
  let dismissed = '';              // the remote "situation" the user closed; a new song or play/pause re-shows it

  // Push stream.
  let ctrl = null;                 // AbortController of the open (or opening) stream
  let live = false;
  let pushUnsupported = false;
  let retries = 0;
  let retryTimer = null;
  let connectedAt = 0;
  let lastFrameAt = 0;
  let heartbeatMs = 20000;
  let watchdog = null;
  let pollTimer = null;
  let hiddenTimer = null;

  // The bar.
  let bar = null;
  let barKey = '';
  let tick = null;

  const me = () => R.device();
  const serverNow = () => Date.now() + clockOffset;

  // --- saving where this browser is ---------------------------------------------------------

  function stateBody() {
    const t = Player.current();
    const q = Player.queueState();
    // Keep the payload bounded: up to 200 tracks around the current one.
    const from = Math.max(0, q.index - 50);
    const tracks = q.tracks.slice(from, from + 200);
    return {
      deviceId: me().id, deviceName: me().name,
      trackId: t ? t.id : null, positionMs: Math.round(Player.positionMs()), playing: Player.isPlaying(),
      queue: tracks.map((x) => x.id), queueIndex: q.index - from,
    };
  }
  /**
   * Saves where we are. [takeover] when playback started here (play, new song, Play here);
   * routine saves are refused (409) once another device took over, and we step aside.
   */
  async function save(force, takeover) {
    if (takeover) claimPending = true;
    if (!R.token() || !Player.current() || saving || (yielded && !takeover)) return;
    // Until the claim gets through (a slow or dropped connection), every save repeats it.
    takeover = claimPending;
    if (!force && Date.now() - lastSaveLocal < SAVE_EVERY_MS) return;
    saving = true;
    const res = await R.quiet.put('/api/playback', Object.assign(stateBody(), { since: lastSavedAt, takeover: !!takeover }));
    saving = false;
    lastSaveLocal = Date.now();
    if (res.ok && res.data) {
      lastSavedAt = Math.max(lastSavedAt, res.data.updatedAtMs);
      if (takeover) claimPending = false;
      else if (claimPending) save(true, true); // started here while a routine save was on its way
    }
    else if (res.status === 409) { if (Player.isPlaying()) stepAside(res.data && res.data.deviceName); readOnce(); }
  }
  function saveOnLeave() {
    if (!R.token() || !Player.isPlaying() || yielded) return;
    try {
      fetch('/api/playback', {
        method: 'PUT', keepalive: true,
        headers: { Authorization: 'Bearer ' + R.token(), 'Content-Type': 'application/json' },
        body: JSON.stringify(Object.assign(stateBody(), { playing: false })),
      });
    } catch (e) { /* best effort */ }
  }
  function stepAside(deviceName) {
    yielded = true;
    claimPending = false;
    if (Player.isPlaying()) Player.media().pause();
    R.toast('Now playing on ' + (deviceName || 'another device'));
  }

  // --- the live stream ----------------------------------------------------------------------

  async function connect() {
    if (!started || ctrl || pushUnsupported || !R.token()) return;
    clearTimeout(retryTimer);
    const c = new AbortController();
    ctrl = c;
    const d = me();
    let res;
    try {
      res = await fetch('/api/playback/events?deviceId=' + encodeURIComponent(d.id) + '&deviceName=' + encodeURIComponent(d.name), {
        headers: { Authorization: 'Bearer ' + R.token(), Accept: 'text/event-stream' },
        cache: 'no-store', signal: c.signal,
      });
    } catch (e) { return dropped(c); }
    if (res.status === 401) { ctrl = null; window.dispatchEvent(new CustomEvent('resona:unauthorized')); return; }
    if (res.status === 404 || res.status === 405) { ctrl = null; pushUnsupported = true; startPolling(); return; }
    if (!res.ok || !res.body) return dropped(c);
    live = true; connectedAt = lastFrameAt = Date.now();
    stopPolling();
    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buf = '';
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        lastFrameAt = Date.now();
        buf += decoder.decode(value, { stream: true });
        let i;
        while ((i = buf.indexOf('\n\n')) >= 0) { frame(buf.slice(0, i)); buf = buf.slice(i + 2); }
      }
    } catch (e) { /* closed or aborted */ }
    dropped(c);
  }
  /** The stream ended (or never opened): try again with backoff, and keep sync working meanwhile. */
  function dropped(c) {
    if (ctrl !== c) return;
    ctrl = null; live = false; online = null;
    if (!started) return;
    if (connectedAt && Date.now() - connectedAt > 30000) retries = 0;
    connectedAt = 0;
    const delay = Math.min(MAX_BACKOFF_MS, 1000 * 2 ** retries) * (0.75 + Math.random() * 0.5);
    retries++;
    if (retries >= 2) startPolling();
    clearTimeout(retryTimer);
    retryTimer = setTimeout(connect, delay);
  }
  function disconnect() {
    clearTimeout(retryTimer);
    const c = ctrl; ctrl = null; live = false; online = null;
    if (c) c.abort();
  }
  /** Reconnect now (back online, tab visible again) instead of waiting out the backoff. */
  function reconnectSoon() {
    if (!started || ctrl || pushUnsupported) return;
    retries = 0;
    connect();
  }

  function frame(raw) {
    let event = 'message'; let data = '';
    for (const line of raw.split('\n')) {
      if (line.startsWith('event:')) event = line.slice(6).trim();
      else if (line.startsWith('data:')) data += line.slice(5).trim();
    }
    if (!data) return;
    let json;
    try { json = JSON.parse(data); } catch (e) { return; }
    if (json.serverTimeMs) clockOffset = json.serverTimeMs - Date.now();
    if (event === 'hello') heartbeatMs = json.heartbeatMs || heartbeatMs;
    else if (event === 'state') onState(json);
    else if (event === 'devices') { online = new Set((json.devices || []).map((x) => x.deviceId)); render(); }
    else if (event === 'command') onCommand(json);
  }

  // --- what the other devices do -------------------------------------------------------------

  function onState(data) {
    const st = data && data.state;
    if (data && data.serverTimeMs) clockOffset = data.serverTimeMs - Date.now();
    if (!st || !st.track) { remote = null; render(); return; }
    if (st.deviceId === me().id) {
      lastSavedAt = Math.max(lastSavedAt, st.updatedAtMs);
      remote = null; render(); return;
    }
    remote = st;
    // Another device started after our last save while we play: step aside.
    // Not while our own start is still on its way: that device's routine save would stop us.
    if (Player.isPlaying() && !claimPending && st.playing && st.updatedAtMs > lastSavedAt) stepAside(st.deviceName);
    render();
  }

  /** Whether [st]'s device is the live player: on the stream, or (an older client) saved lately while playing. */
  function reachable(st) {
    return controllable(st) || (st.playing && serverNow() - st.updatedAtMs < FRESH_MS);
  }
  /** Whether [st]'s device can take commands: its stream is open (unknown without the stream: try). */
  function controllable(st) {
    return online ? online.has(st.deviceId) : !live;
  }

  /** Where the remote position is now, counting time since it was saved when it plays. */
  function livePosition(st) {
    const d = st.track && st.track.durationMs ? st.track.durationMs : Infinity;
    const pos = st.playing ? st.positionMs + Math.max(0, serverNow() - st.updatedAtMs) : st.positionMs;
    return Math.min(pos, d);
  }

  async function command(action, extra) {
    if (!remote) return;
    const target = remote;
    const body = Object.assign({ deviceId: me().id, deviceName: me().name, targetDeviceId: target.deviceId, action }, extra || {});
    // Show it at once; the device's own save follows within a moment and corrects anything.
    if (action === 'play' || action === 'pause' || action === 'seek') {
      target.positionMs = livePosition(target);
      target.updatedAtMs = serverNow();
      if (action === 'seek') target.positionMs = extra.positionMs;
      else target.playing = action === 'play';
      render(true);
    }
    const res = await R.quiet.post('/api/playback/command', body);
    if (res.status === 409) R.toast((target.deviceName || 'That device') + ' is offline', true);
    else if (!res.ok) R.toast(R.errorOf(res, 'Couldn’t reach ' + (target.deviceName || 'that device')), true);
  }

  /** A remote-control command for this browser from another device. */
  function onCommand(cmd) {
    if (!cmd || cmd.targetDeviceId !== me().id || !Player.current()) return;
    const m = Player.media();
    switch (cmd.action) {
      case 'play':
        yielded = false;
        m.play().catch(() => R.toast('This browser needs a click before it can play: press play here', true));
        break;
      case 'pause': m.pause(); break;
      case 'next': Player.next(false); break;
      case 'previous': Player.prev(); break;
      case 'seek': if (typeof cmd.positionMs === 'number') Player.seekTo(cmd.positionMs); break;
      default: break;
    }
  }

  /** Play what the other device plays, here, from where it is now. */
  function playHere(st) {
    const list = st.queue && st.queue.length ? st.queue.slice() : [st.track];
    let idx = list.findIndex((x) => x.id === st.track.id);
    if (idx < 0) { list.unshift(st.track); idx = 0; }
    let pos = livePosition(st);
    // At (or right at) the end there's nothing left to continue: start the song over.
    if (st.track.durationMs && pos >= st.track.durationMs - 3000) pos = 0;
    yielded = false;
    dismissed = situation(st);
    Player.resumeAt(list, idx, pos, true);
    hideBar();
    setTimeout(() => save(true, true), 600);
  }

  // --- the bar ---------------------------------------------------------------------------------

  const situation = (st) => st.deviceId + '|' + st.trackId + '|' + st.playing;

  function render(force) {
    const st = remote;
    // Nothing from another device, or this browser plays (it was the last to start).
    if (!st || (Player.isPlaying() && !yielded) || situation(st) === dismissed) { hideBar(); return; }
    const connected = reachable(st);
    // An offline device's old state is only worth a "Continue" when it is newer than ours.
    if (!connected && st.updatedAtMs <= lastSavedAt) { hideBar(); return; }
    const key = situation(st) + '|' + connected + '|' + controllable(st);
    if (bar && key === barKey && !force) { update(); return; }
    hideBar();
    barKey = key;
    bar = connected ? liveBar(st) : continueBar(st);
    document.body.append(bar);
    update();
    tick = setInterval(update, 500);
  }

  function liveBar(st) {
    const name = st.deviceName || 'another device';
    const deviceIcon = R.icon(/android|ios|iphone|ipad|pixel|phone|app|tv/i.test(name) ? (/tv/i.test(name) ? 'monitor' : 'phone') : 'speaker');
    const fill = R.el('div', 'sync-fill');
    const seek = R.el('div', 'sync-seek', fill, {
      role: 'slider', tabindex: '0', 'aria-label': 'Seek on ' + name,
      'aria-valuemin': '0', 'aria-valuemax': String(Math.round((st.track.durationMs || 0) / 1000)),
      onclick: (e) => {
        if (!st.track.durationMs) return;
        const r = seek.getBoundingClientRect();
        command('seek', { positionMs: Math.round(Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * st.track.durationMs) });
      },
      onkeydown: (e) => {
        if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
        e.preventDefault();
        command('seek', { positionMs: Math.max(0, Math.round(livePosition(st) + (e.key === 'ArrowLeft' ? -10000 : 10000))) });
      },
    });
    const time = R.el('span', 'sync-time');
    const toggle = R.iconButton(st.playing ? 'pause' : 'play', (st.playing ? 'Pause' : 'Play') + ' on ' + name, () => command(st.playing ? 'pause' : 'play'), 'sync-ctl sync-toggle');
    const remoteOk = controllable(st);
    const node = R.el('div', 'sync-bar live', [
      deviceIcon,
      R.el('div', 'sync-text', [
        R.el('b', null, (st.playing ? 'Playing on ' : 'Paused on ') + name),
        R.el('span', null, [st.track.title + (st.track.artistName ? ' · ' + st.track.artistName : ''), time]),
      ]),
      remoteOk ? R.el('div', 'sync-ctls', [
        R.iconButton('prev', 'Previous on ' + name, () => command('previous'), 'sync-ctl'),
        toggle,
        R.iconButton('next', 'Next on ' + name, () => command('next'), 'sync-ctl'),
      ]) : null,
      R.el('button', 'btn primary small', 'Play here', { type: 'button', onclick: () => playHere(st) }),
      R.iconButton('close', 'Dismiss', () => { dismissed = situation(st); hideBar(); }, 'sync-close'),
      remoteOk ? seek : R.el('div', 'sync-seek readonly', fill),
    ], { role: 'region', 'aria-label': 'Playing on another device' });
    node._update = () => {
      const pos = livePosition(st);
      const d = st.track.durationMs || 0;
      fill.style.width = d ? (pos / d * 100).toFixed(2) + '%' : '0%';
      seek.setAttribute('aria-valuenow', String(Math.round(pos / 1000)));
      time.textContent = ' · ' + R.fmtTime(pos) + (d ? ' / ' + R.fmtTime(d) : '');
    };
    return node;
  }

  function continueBar(st) {
    const time = R.el('span', 'sync-time');
    const node = R.el('div', 'sync-bar', [
      R.icon(/android|ios|iphone|ipad|pixel|phone|app/i.test(st.deviceName || '') ? 'phone' : 'speaker'),
      R.el('div', 'sync-text', [
        R.el('b', null, 'Continue from ' + (st.deviceName || 'another device')),
        R.el('span', null, [st.track.title + ' · ' + (st.track.artistName || '') + ' · ', time]),
      ]),
      R.el('button', 'btn primary small', 'Continue', { type: 'button', onclick: () => playHere(st) }),
      R.iconButton('close', 'Dismiss', () => { dismissed = situation(st); hideBar(); }, 'sync-close'),
    ], { role: 'status' });
    node._update = () => { time.textContent = R.fmtTime(livePosition(st)); };
    return node;
  }

  function update() { if (bar && bar._update) bar._update(); }
  function hideBar() {
    clearInterval(tick); tick = null;
    if (bar) { bar.remove(); bar = null; barKey = ''; }
  }

  // --- fallback: reading the state when the stream isn't there ---------------------------------

  async function readOnce() {
    if (!R.token()) return;
    const res = await R.quiet.get('/api/playback');
    if (res.ok && res.data) onState(res.data);
  }
  function startPolling() {
    if (pollTimer) return;
    const run = () => {
      pollTimer = setTimeout(run, FALLBACK_POLL_MS);
      if (document.visibilityState !== 'hidden') readOnce();
    };
    run();
  }
  function stopPolling() { clearTimeout(pollTimer); pollTimer = null; }

  // --- lifecycle -------------------------------------------------------------------------------

  function wire() {
    const audio = document.getElementById('audio');
    const video = document.getElementById('video');
    Player.on('track', () => { yielded = false; render(); setTimeout(() => save(true, true), 1500); });
    // Without this the other devices would go on showing "Playing on …" after the last song.
    Player.on('stopped', () => { claimPending = false; save(true); render(); });
    for (const m of [audio, video]) {
      m.addEventListener('play', () => { yielded = false; render(); save(true, true); connect(); });
      m.addEventListener('pause', () => { claimPending = false; if (m === Player.media() && !m.ended) save(true); render(); });
      m.addEventListener('seeked', () => { if (m === Player.media()) save(true); });
      m.addEventListener('timeupdate', () => { if (m === Player.media() && !m.paused) save(false); });
    }
    window.addEventListener('pagehide', saveOnLeave);
    window.addEventListener('online', reconnectSoon);
    document.addEventListener('visibilitychange', () => {
      clearTimeout(hiddenTimer);
      if (document.visibilityState === 'visible') { reconnectSoon(); if (!live) readOnce(); return; }
      // A hidden tab that isn't playing needn't hold a connection open.
      hiddenTimer = setTimeout(() => { if (document.visibilityState === 'hidden' && !Player.isPlaying()) disconnect(); }, IDLE_DISCONNECT_MS);
    });
    // A stream that went quiet (no ping for a few heartbeats) is dead even if the socket isn't.
    watchdog = setInterval(() => {
      if (live && ctrl && Date.now() - lastFrameAt > heartbeatMs * 3) ctrl.abort();
    }, 5000);
  }
  /** Called once signed in: opens the live stream (its first frame is the current state). */
  function start() {
    if (started) { reconnectSoon(); return; }
    started = true;
    retries = 0;
    connect();
  }
  function stop() {
    started = false;
    disconnect();
    stopPolling();
    hideBar();
    remote = null;
  }

  return { wire, start, stop };
})();
