/* Listening & watching history: reports plays to the server and shows the History page. */
const PlayHistory = (() => {
  const R = RESONA;
  const audio = document.getElementById('audio');
  const video = document.getElementById('video');

  // --- reporting --------------------------------------------------------------------------------
  // A play is reported once it has run for 5 seconds, then updated every 30 seconds and when it
  // stops. Only time actually played counts: seeking doesn't add to it.
  const MIN_MS = 5000;
  const UPDATE_MS = 30000;
  let cur = null;

  function start(track) {
    finish();
    cur = track ? { track, id: null, playedMs: 0, durationMs: track.durationMs || 0, last: null, completed: false, sentAt: 0, creating: false } : null;
  }
  // Each play keeps its own length: by the time a finished play is reported, the media element
  // may already hold the next track.
  function body(c) {
    return { id: c.id || undefined, trackId: c.track.id, playedMs: Math.round(c.playedMs), durationMs: Math.round(c.durationMs), completed: c.completed, client: 'Web', deviceId: R.device().id, deviceName: R.device().name };
  }
  async function send(c) {
    if (c.creating) return;
    if (!c.id) {
      if (c.playedMs < MIN_MS && !c.completed) return;
      c.creating = true;
      const res = await R.quiet.post('/api/history', body(c));
      c.creating = false;
      if (res.ok && res.data) c.id = res.data.id;
    } else {
      R.quiet.post('/api/history', body(c));
    }
    c.sentAt = Date.now();
  }
  /** Final report for the current play; uses keepalive so it survives closing the tab. */
  function finish(unloading) {
    const c = cur;
    if (!c || (!c.id && c.playedMs < MIN_MS && !c.completed)) return;
    if (unloading && R.token()) {
      try {
        fetch('/api/history', {
          method: 'POST', keepalive: true,
          headers: { Authorization: 'Bearer ' + R.token(), 'Content-Type': 'application/json' },
          body: JSON.stringify(body(c)),
        });
      } catch (e) { /* best effort */ }
    } else send(c);
  }
  function onTime(e) {
    if (!cur || e.target !== Player.media()) return;
    const m = e.target;
    const now = m.currentTime;
    if (isFinite(m.duration) && m.duration > 0) cur.durationMs = m.duration * 1000;
    if (cur.last !== null && !m.paused && !m.seeking) {
      const d = now - cur.last;
      if (d > 0 && d < 2) cur.playedMs += d * 1000;
    }
    cur.last = now;
    if ((!cur.id && cur.playedMs >= MIN_MS) || (cur.id && Date.now() - cur.sentAt > UPDATE_MS)) send(cur);
  }
  function wire() {
    Player.on('track', start);
    for (const m of [audio, video]) {
      m.addEventListener('timeupdate', onTime);
      m.addEventListener('seeking', () => { if (cur) cur.last = null; });
      m.addEventListener('pause', () => { if (cur && cur.id) send(cur); });
      // Capture phase: runs before the player's own 'ended' handler moves on to the next track.
      m.addEventListener('ended', (e) => { if (cur && e.target === Player.media() && cur.track === Player.current()) { cur.completed = true; send(cur); } }, true);
    }
    window.addEventListener('pagehide', () => finish(true));
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') finish(true); });
  }

  // --- History page -----------------------------------------------------------------------------
  const PAGE = 50;
  function dayLabel(ms) {
    const d = new Date(ms); const today = new Date();
    const startOf = (x) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
    const diff = Math.round((startOf(today) - startOf(d)) / 86400000);
    if (diff === 0) return 'Today';
    if (diff === 1) return 'Yesterday';
    if (diff < 7) return d.toLocaleDateString(undefined, { weekday: 'long' });
    return d.toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: d.getFullYear() === today.getFullYear() ? undefined : 'numeric' });
  }
  function playTrack(e) {
    const t = e.track;
    if (!t) { R.toast('“' + e.title + '” is no longer in the library', true); return; }
    Player.playList([t], 0);
    if (R.isVideo(t)) location.hash = '#/video/' + encodeURIComponent(t.id);
  }
  function deviceLabel(e) {
    if (e.deviceId && e.deviceId === R.device().id) return 'This device';
    return e.deviceName || e.client || '';
  }
  function deviceIcon(e) {
    return /android|ios|iphone|ipad|pixel|phone|app/i.test((e.deviceName || '') + ' ' + (e.client || '')) ? 'phone' : 'monitor';
  }
  function row(e, onRemove) {
    const t = e.track;
    const art = t ? R.trackArt(t) : R.artwork(e.title, null);
    const when = new Date(e.startedAtMs).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });
    const listened = e.completed ? (e.isVideo ? 'Watched' : 'Played') + ' to the end'
      : (e.isVideo ? 'Watched ' : 'Listened ') + R.fmtTime(e.playedMs) + (e.durationMs ? ' of ' + R.fmtTime(e.durationMs) : '');
    const pct = e.durationMs ? Math.min(100, Math.round(e.playedMs * 100 / e.durationMs)) : 0;
    const r = R.el('div', 'hist-row' + (t ? '' : ' gone'), [
      R.el('button', 'hist-main', [
        R.el('div', 'hist-art', [art, e.isVideo ? R.el('span', 'hist-kind', R.icon('video', 'sm')) : null]),
        R.el('div', 'hist-text', [
          R.el('div', 'hist-title ellipsis', e.title),
          R.el('div', 'hist-sub ellipsis', [e.artistName, e.albumTitle ? ' · ' + e.albumTitle : '']),
          R.el('div', 'hist-bar', R.el('span', null, null, { style: { width: (e.completed ? 100 : pct) + '%' } })),
        ]),
        R.el('div', 'hist-meta', [R.el('span', 'hist-time', when), R.el('span', 'hist-listened', listened), deviceLabel(e) ? R.el('span', 'hist-device ellipsis', [R.icon(deviceIcon(e), 'sm'), deviceLabel(e)]) : null]),
      ], { type: 'button', title: t ? 'Play again' : 'No longer in the library', onclick: () => playTrack(e) }),
      R.iconButton('close', 'Remove from history', async () => {
        const res = await R.del('/api/history/' + e.id);
        if (res.ok) { r.remove(); onRemove(); } else R.toast(R.errorOf(res, 'Couldn’t remove it'), true);
      }, 'hist-remove'),
    ]);
    return r;
  }

  async function page() {
    Library.setTint(null);
    const v = R.clear(document.getElementById('view'));
    const clearBtn = R.el('button', 'btn ghost small', [R.icon('trash', 'sm'), 'Clear history'], { type: 'button' });
    v.append(R.el('div', 'page-head-row', [R.el('h1', 'page-title', 'History'), clearBtn]));
    v.append(R.el('p', 'muted hist-note', 'What you’ve listened to and watched on this server. Only you and the server’s admins can see it.'));
    const chips = R.el('div', 'chips hist-devices hidden', null, { role: 'group', 'aria-label': 'Filter by device' });
    v.append(chips);
    const list = R.el('div', 'hist-list');
    const more = R.el('button', 'btn ghost hist-more hidden', 'Show more', { type: 'button' });
    v.append(list, more);

    let before = null; let lastDay = null; let count = 0; let deviceFilter = null;
    const reset = () => { before = null; lastDay = null; count = 0; R.clear(list); };
    R.get('/api/history/devices').then((res) => {
      const devices = (res.ok && res.data) || [];
      if (devices.length < 2) return;
      const me = R.device().id;
      const chip = (label, id, icon) => R.el('button', 'chip' + (deviceFilter === id ? ' active' : ''), [icon ? R.icon(icon, 'sm') : null, label], {
        type: 'button', 'aria-pressed': String(deviceFilter === id),
        onclick: () => { deviceFilter = id; draw(); reset(); loadMore(); },
      });
      const draw = () => {
        R.clear(chips);
        chips.append(chip('All devices', null));
        for (const d of devices) {
          const label = d.deviceId === me ? 'This device' : d.deviceId === '' ? 'Earlier plays' : (d.deviceName || d.client || 'Unknown device');
          chips.append(chip(label + ' · ' + d.plays, d.deviceId, /android|ios|iphone|ipad|pixel|phone|app/i.test((d.deviceName || '') + ' ' + (d.client || '')) ? 'phone' : 'monitor'));
        }
      };
      draw();
      chips.classList.remove('hidden');
    });
    const empty = () => {
      R.clear(list);
      list.append(R.el('div', 'empty', [R.icon('history', 'lg'), R.el('h3', null, 'Nothing here yet'), R.el('p', null, 'Songs and videos you play show up here.')]));
      clearBtn.classList.add('hidden'); more.classList.add('hidden');
    };
    const removed = () => { count--; if (count <= 0) empty(); };
    async function loadMore() {
      more.disabled = true;
      const sk = count ? null : R.skeletonRows(6);
      if (sk) list.append(sk);
      const res = await R.get('/api/history?limit=' + PAGE + (before ? '&before=' + before : '') + (deviceFilter !== null ? '&deviceId=' + encodeURIComponent(deviceFilter) : ''));
      more.disabled = false;
      if (sk) sk.remove();
      if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t load your history'), true); return; }
      const items = res.data || [];
      if (!items.length && !count) { empty(); return; }
      for (const e of items) {
        const label = dayLabel(e.startedAtMs);
        if (label !== lastDay) { list.append(R.el('h2', 'hist-day', label)); lastDay = label; }
        list.append(row(e, removed));
        count++;
      }
      if (items.length) before = items[items.length - 1].startedAtMs;
      more.classList.toggle('hidden', items.length < PAGE);
    }
    more.addEventListener('click', loadMore);
    clearBtn.addEventListener('click', async () => {
      const ok = await R.dialog({ title: 'Clear your history?', message: 'This removes everything you’ve played from your history. It can’t be undone.', confirmLabel: 'Clear history', danger: true });
      if (!ok) return;
      const res = await R.del('/api/history');
      if (res.ok) { count = 0; empty(); R.toast('History cleared'); } else R.toast(R.errorOf(res, 'Couldn’t clear history'), true);
    });
    await loadMore();
  }

  return { wire, page };
})();
