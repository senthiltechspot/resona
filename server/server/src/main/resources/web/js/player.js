/* Playback engine (audio + video), queue with shuffle/repeat, synced lyrics and the now-playing view. */
const Player = (() => {
  const R = RESONA;
  const audio = document.getElementById('audio');
  const video = document.getElementById('video');
  const $ = (id) => document.getElementById(id);

  const s = {
    list: [], order: [], pos: -1, current: null,
    shuffle: false, repeat: 'off', // off | all | one
    autoAdvance: null, // optional () => boolean; false stops after the current track ends
    lyrics: { synced: '', plain: '' }, lines: [], lyricsFor: null, lyricsLoading: false,
  };
  const listeners = {};
  function on(event, fn) { (listeners[event] = listeners[event] || []).push(fn); return () => { listeners[event] = listeners[event].filter((f) => f !== fn); }; }
  function emit(event, data) { (listeners[event] || []).forEach((fn) => { try { fn(data); } catch (e) { console.error(e); } }); }

  // A video plays through <video> while it can be seen. Mobile browsers (Chrome on Android, Safari)
  // pause <video> when the tab is hidden or the phone locks, but keep <audio> going — so while the
  // page is hidden, or the video isn't on screen when the next one starts, its sound plays through
  // <audio> instead (`s.viaAudio`), and switches back to the picture when it's visible again.
  s.viaAudio = false;
  const media = () => (s.current && R.isVideo(s.current) && !s.viaAudio ? video : audio);
  /** Whether the shared <video> element is on screen (the video page or the Video tab). */
  const videoOnScreen = () => video.isConnected && !!video.closest('#view') && !video.classList.contains('hidden');
  const current = () => s.current;
  const isPlaying = () => !!s.current && !media().paused;
  const positionMs = () => (s.current ? media().currentTime * 1000 : 0);
  const durationMs = () => {
    const m = media();
    return isFinite(m.duration) && m.duration > 0 ? m.duration * 1000 : (s.current ? s.current.durationMs || 0 : 0);
  };

  // --- queue -----------------------------------------------------------------------------------
  function buildOrder(startIndex) {
    const idx = s.list.map((_, i) => i);
    if (!s.shuffle) return idx;
    const rest = idx.filter((i) => i !== startIndex);
    for (let i = rest.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [rest[i], rest[j]] = [rest[j], rest[i]]; }
    return startIndex >= 0 ? [startIndex].concat(rest) : rest;
  }
  function playList(list, index, opts) {
    if (!list || !list.length) return;
    s.list = list.slice();
    if (opts && opts.shuffle) setShuffle(true, true);
    const start = Math.max(0, Math.min(index || 0, s.list.length - 1));
    const first = opts && opts.shuffle ? Math.floor(Math.random() * s.list.length) : start;
    s.order = buildOrder(first);
    // Shuffled, the picked song leads the order; otherwise it keeps its place in the list, with the
    // songs before it reachable through Previous and the queue.
    s.pos = s.shuffle ? 0 : first;
    load(s.list[s.order[s.pos]], true);
  }
  /** Loads one track without changing the queue context beyond it (used by the lyrics editor). */
  function cue(track, autoplay) {
    if (s.current && s.current.id === track.id) return;
    s.list = [track]; s.order = [0]; s.pos = 0;
    load(track, !!autoplay);
  }
  /**
   * Swaps what's playing for another version of it (the song ↔ its music video), keeping the
   * position and whether it was playing. The queue keeps going from the new version.
   */
  function switchTo(track) {
    if (!s.current || !track || track.id === s.current.id) return;
    const from = media();
    const at = from.currentTime || 0;
    const playing = !from.paused;
    s.switchedAt = Date.now();
    const i = s.order[s.pos];
    if (i !== undefined) s.list[i] = track; else { s.list = [track]; s.order = [0]; s.pos = 0; }
    load(track, false);
    const m = media();
    const resume = () => {
      const d = isFinite(m.duration) && m.duration > 0 ? m.duration : at + 1;
      try { m.currentTime = Math.min(at, Math.max(0, d - 0.5)); } catch (e) { /* not seekable yet */ }
      if (playing) m.play().catch(() => {});
    };
    if (m.readyState >= 1) resume(); else m.addEventListener('loadedmetadata', resume, { once: true });
  }
  function previous() { return s.order.slice(0, s.pos).map((i) => s.list[i]); }
  function upcoming() { return s.order.slice(s.pos + 1).map((i) => s.list[i]); }
  function jumpTo(offset) {
    const p = s.pos + offset;
    if (p < 0 || p >= s.order.length) return;
    s.pos = p;
    load(s.list[s.order[p]], true);
  }
  /** Takes a song out of the queue, before (negative offset) or after the current one. */
  function removeAt(offset) {
    const p = s.pos + offset;
    if (offset === 0 || p < 0 || p >= s.order.length) return;
    s.order.splice(p, 1);
    if (p < s.pos) s.pos--;
    emit('queue');
  }

  // --- slow and broken connections ---------------------------------------------------------------
  // On a slow connection songs stream as a ~96 kbit/s copy and videos as the 720p one. Slow means the
  // browser says so (or data saver is on), or playback stalled here within the last few minutes.
  const STALL_MS = 6000;
  const SLOW_FOR_MS = 5 * 60 * 1000;
  const MAX_RETRIES = 6;
  let slowUntil = 0;
  let stallTimer = null;
  let retryTimer = null;
  let retries = 0;
  const net = navigator.connection || {};
  // '3g' also covers fast links that are only far away (high delay), so it needs a low speed as well.
  const slowConnection = () => Date.now() < slowUntil || !!net.saveData || /^(slow-)?2g$/.test(net.effectiveType || '') ||
    (net.effectiveType === '3g' && net.downlink < 1);
  /** The form of [track] to stream now; `sound` when a video plays through <audio>. */
  function variantFor(track, sound) {
    if (!R.isVideo(track)) return slowConnection() ? 'low' : '';
    if (sound) return slowConnection() ? 'low' : 'audio';
    return R.hasLightVideo(track) && (slowConnection() || window.matchMedia('(max-width: 900px)').matches) ? 'video' : '';
  }
  function srcFor(track, sound) {
    s.variant = variantFor(track, sound);
    return R.streamUrl(track, s.variant);
  }
  function clearTrouble() { clearTimeout(stallTimer); clearTimeout(retryTimer); stallTimer = retryTimer = null; }
  /** Opens the current track again where it was: a fresh media token, and a lighter form if it's slow. */
  function reopen(at, play) {
    const t = s.current;
    if (!t) return;
    const m = media();
    m.src = srcFor(t, s.viaAudio);
    const go = () => {
      if (s.current !== t || m !== media()) return;
      if (at > 0) { try { m.currentTime = at; } catch (e) { /* not seekable yet */ } }
    };
    if (m.readyState >= 1) go(); else m.addEventListener('loadedmetadata', go, { once: true });
    if (play) m.play().catch(() => {});
  }
  function onStalled(m) {
    clearTimeout(stallTimer);
    if (m !== media() || m.paused) return;
    stallTimer = setTimeout(() => {
      if (m !== media() || m.paused || m.readyState >= 3 || !s.current) return;
      const before = s.variant;
      slowUntil = Date.now() + SLOW_FOR_MS;
      if (variantFor(s.current, s.viaAudio) !== before) reopen(m.currentTime || 0, true);
    }, STALL_MS);
  }
  /** The network dropped, or the link's token is no longer valid: try again instead of giving up. */
  function onMediaError(m) {
    if (m !== media() || !s.current || !m.getAttribute('src')) return;
    const t = s.current;
    if (retries >= MAX_RETRIES) { R.toast('Couldn’t play “' + t.title + '”', true); return; }
    const at = m.currentTime || s.lastAt || 0;
    const wait = retries === 0 ? 0 : Math.min(15000, 1000 * 2 ** (retries - 1));
    retries++;
    clearTimeout(retryTimer);
    const again = async () => {
      if (s.current !== t || m !== media()) return;
      if (navigator.onLine === false) { window.addEventListener('online', again, { once: true }); return; }
      await R.refreshMediaToken();
      if (s.current === t && m === media()) reopen(at, s.wantsPlay);
    };
    retryTimer = setTimeout(again, wait);
  }

  function load(track, autoplay) {
    if (!track) return;
    clearTrouble();
    retries = 0; s.lastAt = 0; s.wantsPlay = !!autoplay;
    s.current = track;
    audio.pause(); video.pause();
    if (R.isVideo(track) && document.visibilityState === 'hidden') {
      // Started while the screen is off (the queue moved on): sound only, picture when visible.
      s.viaAudio = true;
      video.src = srcFor(track, false);
      audio.src = srcFor(track, true);
      if (autoplay) audio.play().catch(() => {});
    } else if (R.isVideo(track)) {
      s.viaAudio = false;
      audio.removeAttribute('src'); audio.load();
      video.src = srcFor(track, false);
      if (autoplay) video.play().catch(() => {});
    } else {
      s.viaAudio = false;
      video.removeAttribute('src'); video.load();
      audio.src = srcFor(track, false);
      if (autoplay) audio.play().catch(() => {});
    }
    renderBar();
    loadLyrics(track);
    updateMediaSession(track);
    emit('track', track);
    emit('queue');
  }

  function toggle() {
    if (!s.current) { if (s.list.length) load(s.list[s.order[s.pos] || 0], true); return; }
    const m = media();
    if (m.paused) m.play().catch(() => {}); else m.pause();
  }
  function next(auto) {
    if (!s.order.length) return;
    if (auto && s.repeat === 'one') { media().currentTime = 0; media().play().catch(() => {}); return; }
    if (s.pos + 1 < s.order.length) { s.pos++; load(s.list[s.order[s.pos]], true); return; }
    if (s.repeat === 'all' || !auto) {
      if (s.shuffle) s.order = buildOrder(-1);
      s.pos = 0;
      load(s.list[s.order[0]], s.repeat === 'all' || !auto);
      if (auto && s.repeat !== 'all') media().pause();
      return;
    }
    media().pause();
    emit('stopped'); // the queue ran out; a finished <audio> fires no 'pause' of its own
  }
  function prev() {
    if (!s.order.length) return;
    const m = media();
    if (m.currentTime > 3 || s.pos === 0) { m.currentTime = 0; return; }
    s.pos--;
    load(s.list[s.order[s.pos]], true);
  }
  function seekTo(ms) {
    const m = media();
    if (!s.current) return;
    m.currentTime = Math.max(0, ms / 1000);
    emit('time', positionMs());
  }
  function setShuffle(onOff, silent) {
    s.shuffle = onOff;
    if (s.list.length) {
      const cur = s.order[s.pos];
      s.order = buildOrder(cur);
      s.pos = s.shuffle ? 0 : Math.max(0, s.order.indexOf(cur));
    }
    $('shuffleBtn').classList.toggle('on', s.shuffle);
    $('shuffleBtn').setAttribute('aria-pressed', String(s.shuffle));
    if (!silent) emit('queue');
  }
  function cycleRepeat() {
    s.repeat = s.repeat === 'off' ? 'all' : s.repeat === 'all' ? 'one' : 'off';
    $('repeatBtn').classList.toggle('on', s.repeat !== 'off');
    $('repeatOne').classList.toggle('hidden', s.repeat !== 'one');
    $('repeatBtn').setAttribute('aria-label', 'Repeat: ' + s.repeat);
  }

  // --- lyrics ----------------------------------------------------------------------------------
  /** LRC → [{ ms, text }] sorted; ignores metadata tags; a line may carry several stamps. */
  function parseLrc(text) {
    const out = [];
    for (const raw of String(text || '').split(/\r?\n/)) {
      const stamps = [];
      let rest = raw.trim();
      let m;
      while ((m = /^\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)\]/.exec(rest))) {
        stamps.push((parseInt(m[1], 10) * 60 + parseFloat(m[2].replace(':', '.'))) * 1000);
        rest = rest.slice(m[0].length);
      }
      if (!stamps.length) continue;
      for (const ms of stamps) out.push({ ms: Math.round(ms), text: rest.trim() });
    }
    return out.sort((a, b) => a.ms - b.ms);
  }
  async function loadLyrics(track) {
    s.lyrics = { synced: '', plain: '' }; s.lines = []; s.lyricsFor = track.id; s.lyricsLoading = true;
    emit('lyrics', { loading: true });
    const res = await R.get('/api/lyrics?trackId=' + encodeURIComponent(track.id));
    if (s.lyricsFor !== track.id) return;
    s.lyricsLoading = false;
    if (res.ok && res.data) s.lyrics = { synced: res.data.synced || '', plain: res.data.plain || '' };
    // A music video without lyrics borrows its song's (and the other way round).
    if (!s.lyrics.synced.trim() && !s.lyrics.plain.trim()) {
      const v = Library.versionsOf(track);
      const other = R.isVideo(track) ? v.music : v.video;
      if (other && (other.lyrics || 'none') !== 'none') {
        const alt = await R.get('/api/lyrics?trackId=' + encodeURIComponent(other.id));
        if (s.lyricsFor !== track.id) return;
        if (alt.ok && alt.data) s.lyrics = { synced: alt.data.synced || '', plain: alt.data.plain || '', from: other.id };
      }
    }
    s.lines = parseLrc(s.lyrics.synced);
    emit('lyrics', { loading: false });
  }
  function setLyrics(trackId, synced, plain) {
    if (s.current && s.current.id === trackId) {
      s.lyrics = { synced: synced || '', plain: plain || '' };
      s.lines = parseLrc(s.lyrics.synced);
      emit('lyrics', { loading: false });
    }
    Library.setTrackLyrics(trackId, (synced || '').trim() ? 'synced' : (plain || '').trim() ? 'plain' : 'none');
  }
  function activeLine(lines, ms) {
    let a = -1;
    for (let i = 0; i < lines.length; i++) { if (lines[i].ms <= ms + 150) a = i; else break; }
    return a;
  }

  // --- player bar ------------------------------------------------------------------------------
  function renderBar() {
    const t = s.current;
    const artBtn = $('npArtBtn');
    R.clear(artBtn);
    if (t) artBtn.append(R.trackArt(t));
    $('npTitle').textContent = t ? t.title : 'Nothing playing';
    $('npArtist').textContent = t ? [t.artistName, t.albumTitle].filter(Boolean).join(' · ') : 'Pick something to start';
    $('videoBtn').classList.toggle('hidden', !(t && R.isVideo(t)));
    if (t && R.isVideo(t)) $('videoBtn').setAttribute('href', '#/video/' + encodeURIComponent(t.id));
    document.title = t ? t.title + ' · ' + t.artistName + ' — Resona' : 'Resona';
    updatePlayButton();
  }
  function updatePlayButton() {
    const playing = isPlaying();
    const btn = $('playBtn');
    R.clear(btn);
    btn.append(R.icon(playing ? 'pause' : 'play'));
    btn.setAttribute('aria-label', playing ? 'Pause' : 'Play');
    btn.title = (playing ? 'Pause' : 'Play') + ' (Space)';
    if ('mediaSession' in navigator) navigator.mediaSession.playbackState = playing ? 'playing' : 'paused';
    Library.markPlaying();
    emit('state', playing);
  }
  function fill(range) { range.style.setProperty('--fill', ((range.value - range.min) / (range.max - range.min) * 100) + '%'); }
  function onTime() {
    const total = durationMs();
    const seek = $('seek');
    if (seek.dataset.dragging !== '1') {
      seek.value = total ? String(Math.round(positionMs() / total * 1000)) : '0';
      fill(seek);
    }
    $('curTime').textContent = R.fmtTime(positionMs());
    $('durTime').textContent = R.fmtTime(total);
    emit('time', positionMs());
  }
  function updateMediaSession(track) {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: track.title, artist: track.artistName || '', album: track.albumTitle || '',
        artwork: [{ src: R.artUrl(track, 512), sizes: '512x512', type: 'image/jpeg' }],
      });
    } catch (e) { /* older browsers */ }
  }

  // --- now playing view ------------------------------------------------------------------------
  let npCleanup = [];
  function leaveNowPlaying() {
    npCleanup.forEach((f) => f()); npCleanup = [];
    video.classList.add('hidden');
    document.body.append(video);
  }
  function renderNowPlaying(tab) {
    leaveNowPlaying();
    const v = R.clear(document.getElementById('view'));
    const t = s.current;
    Library.setTint(null);
    if (!t) {
      v.append(R.el('div', 'empty', [R.icon('music', 'lg'), R.el('h3', null, 'Nothing playing'), R.el('p', null, 'Pick a song and it shows up here, with its lyrics.'), R.el('div', 'btns', [R.el('a', 'btn primary', 'Browse your library', { href: '#/home' })])]));
      return;
    }
    const isVid = R.isVideo(t);
    // Videos have their own full player page (unless listening to one as music).
    if (isVid && (tab === 'video' || !tab)) { location.replace('#/video/' + encodeURIComponent(t.id)); return; }
    const active = tab || 'lyrics';
    Library.setTint(active === 'lyrics' || active === 'music' ? 'var(--hero)' : null);
    const queueTab = R.el('a', 'mode-btn' + (active === 'queue' ? ' active' : ''), [R.icon('queue', 'sm'), 'Queue'], { href: '#/now-playing/queue' });
    const modes = Library.modeSwitch(active === 'queue' ? null : active);
    modes.append(queueTab);
    const row = R.el('div', 'np-tabs-row', [modes, R.el('span', 'spacer'), R.el('a', 'btn ghost small np-edit' + (active === 'lyrics' ? '' : ' not-lyrics'), [R.icon('edit', 'sm'), R.el('span', 'lbl', 'Edit lyrics')], { href: '#/lyrics/' + encodeURIComponent(s.lyrics.from || t.id), 'aria-label': 'Edit lyrics', title: 'Edit lyrics' })]);
    const body = R.el('div');
    const mainCol = R.el('div', 'np-main', [row, body]);
    const side = R.el('aside', 'np-side', [
      R.trackArt(t, null, { eager: true }),
      R.el('div', null, [R.el('div', 'np-side-title', t.title), R.el('div', 'muted', [R.el('a', null, t.artistName, { href: '#/artist/' + encodeURIComponent(t.artistId), style: { color: 'inherit' } }), t.albumTitle ? ' · ' : '', t.albumId ? R.el('a', null, t.albumTitle, { href: '#/album/' + encodeURIComponent(t.albumId), style: { color: 'inherit' } }) : ''])]),
      nextUpCard(),
      R.el('div', 'np-card', [R.el('strong', null, 'About this file'), R.el('span', null, [R.formatOf(t), R.fmtTime(t.durationMs), R.fmtBytes(t.sizeBytes)].join(' · ')), t.addedAtMs ? R.el('span', null, 'Added ' + R.fmtDate(t.addedAtMs)) : null]),
    ]);
    v.append(R.el('div', 'np-view', [mainCol, side]));

    if (active === 'queue') renderQueue(body);
    else if (active === 'music') renderMusicPane(body, t);
    else if (active === 'video' && isVid) {
      const box = R.el('div', 'video-box');
      video.classList.remove('hidden');
      video.controls = false;
      box.append(video);
      showVideo();
      video.addEventListener('click', toggle);
      npCleanup.push(() => video.removeEventListener('click', toggle));
      body.append(box);
    } else renderLyricsPane(body);
    npCleanup.push(on('track', () => renderNowPlaying(tab)));
    npCleanup.push(on('queue', () => { const card = side.querySelector('.np-card.next'); if (card) card.replaceWith(nextUpCard()); }));
  }
  /** Listening view: big artwork and the current lyric line. */
  function renderMusicPane(body, t) {
    const line = R.el('p', 'np-music-line');
    // A song without artwork shows its music video's thumbnail.
    const pair = Library.versionsOf(t);
    const artOf = t.hasArtwork === false && pair.video && pair.video.hasArtwork ? pair.video : t;
    const pane = R.el('div', 'np-music', [
      R.trackArt(artOf, 'np-music-art', { eager: true }),
      R.el('div', 'np-music-text', [R.el('h2', null, t.title), R.el('p', 'muted', t.artistName + (t.albumTitle ? ' · ' + t.albumTitle : ''))]),
      line,
      R.isVideo(t) ? R.el('p', 'muted np-music-note', 'Playing the video’s sound. Switch to Video to watch it.') : null,
    ]);
    body.append(pane);
    const tick = () => {
      if (!s.lines.length) { line.textContent = ''; return; }
      const i = activeLine(s.lines, positionMs());
      const text = i >= 0 ? s.lines[i].text || '♪' : '';
      if (line.textContent !== text) { line.textContent = text; line.classList.remove('in'); void line.offsetWidth; line.classList.add('in'); }
    };
    npCleanup.push(on('time', tick), on('lyrics', tick));
    tick();
  }
  function nextUpCard() {
    const up = upcoming().slice(0, 3);
    const card = R.el('div', 'np-card next', [R.el('div', null, [R.el('strong', null, 'Next in queue'), ' ', R.el('a', null, 'Open queue', { href: '#/now-playing/queue', style: { float: 'right', color: 'var(--muted)' } })])]);
    if (!up.length) card.append(R.el('span', null, s.repeat === 'all' ? 'The queue starts over.' : 'Nothing after this.'));
    up.forEach((t, i) => card.append(R.el('div', 'queue-row', [R.trackArt(t), R.el('div', 'ellipsis', [R.el('div', 'q-title ellipsis', t.title), R.el('div', 'q-sub ellipsis', t.artistName)])], { onclick: () => jumpTo(i + 1) })));
    return card;
  }
  function renderQueue(body) {
    const draw = () => {
      R.clear(body);
      const t = s.current;
      const before = previous();
      if (before.length) {
        body.append(R.el('h2', null, 'Previous'));
        body.append(R.el('div', 'queue-list queue-previous', before.map((x, i) => queueRow(x, i - before.length, false))));
      }
      const nowTitle = R.el('h2', 'queue-now', 'Now playing');
      body.append(nowTitle);
      body.append(R.el('div', 'queue-list', [queueRow(t, 0, true)]));
      const up = upcoming();
      body.append(R.el('h2', null, 'Next up', { style: { marginTop: '16px' } }));
      if (!up.length) body.append(R.el('p', 'muted', 'Nothing queued after this song.'));
      body.append(R.el('div', 'queue-list', up.map((x, i) => queueRow(x, i + 1, false))));
      return before.length ? nowTitle : null;
    };
    // Open at the current song; the ones before it are a scroll up.
    const now = draw();
    if (now) requestAnimationFrame(() => now.scrollIntoView({ block: 'start' }));
    npCleanup.push(on('queue', draw));
  }
  function queueRow(t, offset, isCurrent) {
    const row = R.el('div', 'queue-row' + (isCurrent ? ' current' : ''), [
      R.trackArt(t),
      R.el('div', 'ellipsis', [R.el('div', 'q-title ellipsis', t.title), R.el('div', 'q-sub ellipsis', t.artistName)]),
      R.el('span', 'spacer'),
      R.el('span', 'muted tabular', R.fmtTime(t.durationMs)),
      isCurrent ? null : R.iconButton('close', 'Remove from queue', (e) => { e.stopPropagation(); removeAt(offset); }),
    ], { tabindex: '0' });
    if (!isCurrent) {
      row.addEventListener('click', () => jumpTo(offset));
      row.addEventListener('keydown', (e) => { if (e.key === 'Enter' && e.target === row) jumpTo(offset); });
    }
    return row;
  }
  function renderLyricsPane(body) {
    const draw = (info) => {
      R.clear(body);
      if (info && info.loading) { body.append(R.el('p', 'muted', 'Loading lyrics…')); return; }
      if (s.lines.length) {
        const wrap = R.el('div', 'lyrics-view');
        const nodes = s.lines.map((line) => {
          const b = R.el('button', 'lyric', line.text || '♪', { type: 'button', onclick: () => { seekTo(line.ms); if (!isPlaying()) toggle(); } });
          wrap.append(b);
          return b;
        });
        body.append(wrap, R.el('p', 'np-source', 'Click a line to jump there.'));
        let last = -2;
        const tick = (ms) => {
          const a = activeLine(s.lines, ms);
          if (a === last) return;
          last = a;
          nodes.forEach((n, i) => { n.classList.toggle('active', i === a); n.classList.toggle('past', i < a); });
          if (a >= 0) nodes[a].scrollIntoView({ block: 'center', behavior: 'smooth' });
        };
        tick(positionMs());
        npCleanup.push(on('time', tick));
      } else if ((s.lyrics.plain || '').trim()) {
        body.append(R.el('div', 'lyrics-plain', s.lyrics.plain.trim()), R.el('p', 'np-source', 'These lyrics aren’t synced yet. Open the editor to add timings.'));
      } else {
        body.append(R.el('div', 'empty', [
          R.icon('lyrics', 'lg'),
          R.el('h3', null, 'No lyrics for this song yet'),
          R.el('p', null, 'Find them online or write them yourself. They’re saved on your server for every player.'),
          R.el('div', 'btns', [R.el('a', 'btn primary', 'Find lyrics', { href: '#/lyrics/' + encodeURIComponent(s.current.id) + '?find=1' }), R.el('a', 'btn ghost', 'Write lyrics', { href: '#/lyrics/' + encodeURIComponent(s.current.id) })]),
        ]));
      }
    };
    draw({ loading: s.lyricsLoading });
    npCleanup.push(on('lyrics', draw));
  }

  // --- wiring ----------------------------------------------------------------------------------
  function wire() {
    $('playBtn').addEventListener('click', toggle);
    $('nextBtn').addEventListener('click', () => next(false));
    $('prevBtn').addEventListener('click', prev);
    $('shuffleBtn').addEventListener('click', () => setShuffle(!s.shuffle));
    $('repeatBtn').addEventListener('click', cycleRepeat);
    $('npArtBtn').addEventListener('click', () => { location.hash = '#/now-playing'; });
    // On a phone the whole player bar opens the full player, like the app's mini player. Taps on its own
    // controls (play, next, seek, like…) keep doing their job; a swipe up opens it too.
    const bar = document.querySelector('.playerbar');
    const compact = window.matchMedia('(max-width: 900px)');
    const openFull = () => { if (s.current && !location.hash.startsWith('#/now-playing')) location.hash = '#/now-playing'; };
    bar.addEventListener('click', (e) => {
      if (!compact.matches || e.target.closest('button, input, a, [role="slider"]')) return;
      openFull();
    });
    let touchY = null;
    bar.addEventListener('touchstart', (e) => { touchY = e.target.closest('input') ? null : e.touches[0].clientY; }, { passive: true });
    bar.addEventListener('touchend', (e) => {
      if (touchY != null && compact.matches && touchY - e.changedTouches[0].clientY > 40) openFull();
      touchY = null;
    }, { passive: true });
    const seek = $('seek');
    seek.addEventListener('input', () => {
      seek.dataset.dragging = '1';
      fill(seek);
      const total = durationMs();
      $('curTime').textContent = R.fmtTime(Number(seek.value) / 1000 * total);
    });
    seek.addEventListener('change', () => {
      const total = durationMs();
      if (total) seekTo(Number(seek.value) / 1000 * total);
      delete seek.dataset.dragging;
    });
    const vol = $('volume');
    let saved = Number(localStorageGet('resona.volume') || 80);
    const applyVolume = (v) => {
      audio.volume = v / 100; video.volume = v / 100;
      vol.value = String(v); fill(vol);
      const muteBtn = $('muteBtn');
      R.clear(muteBtn); muteBtn.append(R.icon(v === 0 ? 'mute' : 'volume'));
      muteBtn.setAttribute('aria-label', v === 0 ? 'Unmute' : 'Mute');
    };
    applyVolume(saved);
    vol.addEventListener('input', () => { const v = Number(vol.value); if (v > 0) saved = v; applyVolume(v); localStorageSet('resona.volume', String(v)); });
    $('muteBtn').addEventListener('click', () => applyVolume(Number(vol.value) === 0 ? (saved || 80) : 0));
    for (const m of [audio, video]) {
      m.addEventListener('timeupdate', onTime);
      m.addEventListener('loadedmetadata', onTime);
      m.addEventListener('play', updatePlayButton);
      m.addEventListener('pause', updatePlayButton);
      m.addEventListener('ended', () => { if (s.autoAdvance && !s.autoAdvance()) { updatePlayButton(); emit('ended'); emit('stopped'); return; } next(true); });
      m.addEventListener('error', () => onMediaError(m));
      m.addEventListener('waiting', () => onStalled(m));
      m.addEventListener('playing', () => { clearTimeout(stallTimer); });
      m.addEventListener('play', () => { if (m === media()) s.wantsPlay = true; });
      m.addEventListener('pause', () => { if (m === media() && !m.error && !m.ended) s.wantsPlay = false; });
      m.addEventListener('timeupdate', () => { if (m === media() && m.currentTime > 0) { s.lastAt = m.currentTime; if (!m.paused) retries = 0; } });
    }
    wireBackgroundPlayback();
    if ('mediaSession' in navigator) {
      const ms = navigator.mediaSession;
      const set = (a, f) => { try { ms.setActionHandler(a, f); } catch (e) { /* unsupported */ } };
      set('play', toggle); set('pause', toggle);
      set('previoustrack', prev); set('nexttrack', () => next(false));
      set('seekto', (d) => seekTo(d.seekTime * 1000));
    }
    renderBar();
  }
  /** Moves a playing video's sound onto <audio> (page hidden) or back onto <video> (visible). */
  function handOff(toAudio) {
    const t = s.current;
    if (!t || !R.isVideo(t) || s.viaAudio === toAudio) return;
    const from = toAudio ? video : audio;
    const to = toAudio ? audio : video;
    const at = from.currentTime || 0;
    // Chrome may already have paused the video by the time the page is reported hidden, so use
    // whether it was playing just before.
    const playing = toAudio ? s.videoWasPlaying : !audio.paused;
    s.viaAudio = toAudio;
    s.handingOff = true;
    from.pause();
    if (toAudio) audio.src = srcFor(t, true);
    to.playbackRate = from.playbackRate || 1;
    const go = () => {
      try { to.currentTime = at; } catch (e) { /* not seekable yet */ }
      if (playing) to.play().catch(() => {});
      s.handingOff = false;
      updatePlayButton();
    };
    if (to.readyState >= 1) go(); else to.addEventListener('loadedmetadata', go, { once: true });
    if (!toAudio) { audio.removeAttribute('src'); audio.load(); }
  }
  function wireBackgroundPlayback() {
    // Track the video's real state while visible; a pause the browser forces on hide comes after.
    video.addEventListener('play', () => { if (document.visibilityState === 'visible') s.videoWasPlaying = true; });
    video.addEventListener('pause', () => {
      if (document.visibilityState === 'visible' && !s.handingOff) s.videoWasPlaying = false;
      // Paused by the browser because the page went to the background: keep the sound going.
      else if (document.visibilityState === 'hidden' && s.videoWasPlaying && !s.viaAudio) handOff(true);
    });
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'hidden') {
        if (s.current && R.isVideo(s.current) && !s.viaAudio && (s.videoWasPlaying || !video.paused)) {
          s.videoWasPlaying = true;
          handOff(true);
        }
      } else if (s.viaAudio && videoOnScreen()) {
        handOff(false);
      }
    });
  }
  /** Called by the video page when it shows the <video>: brings the picture back if needed. */
  function showVideo() { if (s.viaAudio && document.visibilityState === 'visible') handOff(false); }

  function localStorageGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function localStorageSet(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } }

  /** The queue as play order (track objects) and where we are in it, for playback sync. */
  function queueState() {
    return { tracks: s.order.map((i) => s.list[i]).filter(Boolean), index: Math.max(0, s.pos) };
  }
  /** Loads [list] at [index] and seeks to [positionMs] once it can; plays when [autoplay]. */
  function resumeAt(list, index, positionMs, autoplay) {
    if (!list || !list.length) return;
    s.list = list.slice();
    s.order = s.list.map((_, i) => i);
    s.shuffle = false;
    $('shuffleBtn').classList.remove('on'); $('shuffleBtn').setAttribute('aria-pressed', 'false');
    s.pos = Math.max(0, Math.min(index || 0, s.list.length - 1));
    load(s.list[s.pos], false);
    const m = media();
    const go = () => {
      try { m.currentTime = Math.max(0, (positionMs || 0) / 1000); } catch (e) { /* not seekable yet */ }
      if (autoplay) m.play().catch(() => {});
      emit('time', positionMs || 0);
    };
    if (m.readyState >= 1) go(); else m.addEventListener('loadedmetadata', go, { once: true });
    renderBar();
  }

  return {
    queueState, resumeAt,
    wire, playList, cue, toggle, next, prev, seekTo, current, isPlaying, positionMs, durationMs,
    on, parseLrc, activeLine, setLyrics, lyrics: () => s.lyrics, renderNowPlaying, leaveNowPlaying, media,
    upcoming, previous, jumpTo, switchTo, showVideo, justSwitched: () => Date.now() - (s.switchedAt || 0) < 4000, setAutoAdvance: (fn) => { s.autoAdvance = fn; },
  };
})();
