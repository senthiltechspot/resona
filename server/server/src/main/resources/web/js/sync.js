/*
 * Playback sync between your devices. While this browser plays it saves the song, position and
 * queue to the server; another browser or the app can continue from there. The last device to
 * play wins: if another device starts playing while this one is, this one pauses and shows
 * "Playing on <device>" with a button to take it back.
 */
const PlaybackSync = (() => {
  const R = RESONA;
  const SAVE_EVERY_MS = 10000;     // while playing
  const POLL_PLAYING_MS = 8000;    // check for a takeover while playing
  const POLL_IDLE_MS = 20000;      // show what other devices play while idle
  const FRESH_MS = 45000;          // a "playing" state older than this is treated as stopped
  let lastSavedAt = 0;             // server time of our last save
  let lastSaveLocal = 0;
  let saving = false;
  let pollTimer = null;
  let bar = null;
  let dismissedAt = 0;             // server time of the remote state the user dismissed
  let started = false;
  let yielded = false;             // another device took over; don't overwrite its state until we play again

  const me = () => R.device();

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
   * Saves where we are. [takeover] when the user started playback here (play, new song,
   * Continue); routine saves are refused (409) once another device took over, and we step aside.
   */
  async function save(force, takeover) {
    if (!R.token() || !Player.current() || saving || (yielded && !takeover)) return;
    if (!force && Date.now() - lastSaveLocal < SAVE_EVERY_MS) return;
    saving = true;
    const res = await R.put('/api/playback', Object.assign(stateBody(), { since: lastSavedAt, takeover: !!takeover }));
    saving = false;
    lastSaveLocal = Date.now();
    if (res.ok && res.data) lastSavedAt = res.data.updatedAtMs;
    else if (res.status === 409) poll();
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

  /** Where the remote position is now, counting time since it was saved when it is playing. */
  function livePosition(st, serverNow) {
    const d = st.track && st.track.durationMs ? st.track.durationMs : Infinity;
    const pos = st.playing ? st.positionMs + Math.max(0, serverNow - st.updatedAtMs) : st.positionMs;
    // At (or past) the end: the other device has moved on; start this song from the top.
    return pos >= d - 3000 ? 0 : pos;
  }

  async function poll() {
    schedule();
    if (!R.token() || document.visibilityState === 'hidden') return;
    const res = await R.get('/api/playback');
    if (!res.ok || !res.data) return;
    const st = res.data.state;
    const now = res.data.serverTimeMs || Date.now();
    if (!st || !st.track || st.deviceId === me().id) { hideBar(); return; }
    const activeRemote = st.playing && now - st.updatedAtMs < FRESH_MS;
    // Another device took over while we play: step aside.
    if (Player.isPlaying() && activeRemote && st.updatedAtMs > lastSavedAt) {
      yielded = true;
      Player.media().pause();
      R.toast('Now playing on ' + (st.deviceName || 'another device'));
      showBar(st, now, true);
      return;
    }
    if (Player.isPlaying()) { hideBar(); return; }
    if (st.updatedAtMs <= dismissedAt) return;
    // Idle here: offer to continue what the other device played (if it's newer than ours).
    if (activeRemote || st.updatedAtMs > lastSavedAt) showBar(st, now, activeRemote);
  }

  function showBar(st, now, activeRemote) {
    hideBar();
    const pos = livePosition(st, now);
    const take = R.el('button', 'btn primary small', activeRemote ? 'Play here' : 'Continue', {
      type: 'button',
      onclick: () => {
        const list = st.queue && st.queue.length ? st.queue : [st.track];
        let idx = list.findIndex((x) => x.id === st.track.id);
        if (idx < 0) { list.unshift(st.track); idx = 0; }
        Player.resumeAt(list, idx, livePosition(st, now + (Date.now() - shownAt)), true);
        hideBar();
        setTimeout(() => save(true, true), 600);
      },
    });
    const shownAt = Date.now();
    const close = R.iconButton('close', 'Dismiss', () => { dismissedAt = st.updatedAtMs; hideBar(); }, 'sync-close');
    bar = R.el('div', 'sync-bar', [
      R.icon(/android|ios|iphone|ipad|pixel|phone|app/i.test(st.deviceName || '') ? 'phone' : 'speaker'),
      R.el('div', 'sync-text', [
        R.el('b', null, (activeRemote ? 'Playing on ' : 'Continue from ') + (st.deviceName || 'another device')),
        R.el('span', null, st.track.title + ' · ' + (st.track.artistName || '') + ' · ' + R.fmtTime(pos)),
      ]),
      take, close,
    ], { role: 'status' });
    document.body.append(bar);
  }
  function hideBar() { if (bar) { bar.remove(); bar = null; } }

  function schedule() {
    clearTimeout(pollTimer);
    pollTimer = setTimeout(poll, Player.isPlaying() ? POLL_PLAYING_MS : POLL_IDLE_MS);
  }

  function wire() {
    const audio = document.getElementById('audio');
    const video = document.getElementById('video');
    Player.on('track', () => { yielded = false; hideBar(); setTimeout(() => save(true, true), 1500); });
    for (const m of [audio, video]) {
      m.addEventListener('play', () => { yielded = false; hideBar(); save(true, true); schedule(); });
      m.addEventListener('pause', () => { if (m === Player.media() && !m.ended) save(true); });
      m.addEventListener('seeked', () => { if (m === Player.media()) save(true); });
      m.addEventListener('timeupdate', () => { if (m === Player.media() && !m.paused) save(false); });
    }
    window.addEventListener('pagehide', saveOnLeave);
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') poll(); });
  }
  /** Called once signed in: checks right away whether another device has something to continue. */
  function start() {
    if (started) { poll(); return; }
    started = true;
    poll();
  }
  function stop() { clearTimeout(pollTimer); hideBar(); started = false; }

  return { wire, start, stop };
})();
