/*
 * Video player page (#/video/<trackId>): on-video controls that hide while watching, full screen,
 * picture-in-picture, theatre mode, subtitles (.srt/.vtt beside the file), playback speed,
 * keyboard shortcuts, resume where you left off, and an "Up next" list with autoplay.
 * Also renders the Videos page (#/videos).
 */
const VideoView = (() => {
  const R = RESONA;
  const video = document.getElementById('video');
  const RESUME_KEY = 'resona.resume';
  const PREFS_KEY = 'resona.videoPrefs';

  // --- per-viewer conveniences in localStorage (all optional) ------------------------------
  const readJson = (k, d) => { try { return JSON.parse(localStorage.getItem(k) || 'null') || d; } catch (e) { return d; } };
  const writeJson = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* private mode */ } };
  const prefs = () => Object.assign({ autoplay: true, theatre: false, subLang: null, rate: 1, ambient: true }, readJson(PREFS_KEY, {}));
  const setPref = (k, v) => { const p = prefs(); p[k] = v; writeJson(PREFS_KEY, p); };
  function resumeOf(id) { const r = readJson(RESUME_KEY, {})[id]; return r && r.ms ? r : null; }
  function saveResume(track, ms, durMs) {
    const all = readJson(RESUME_KEY, {});
    if (!durMs || ms < 10000 || ms > durMs * 0.95) delete all[track.id];
    else all[track.id] = { ms: Math.round(ms), dur: Math.round(durMs), at: Date.now() };
    const ids = Object.keys(all).sort((a, b) => all[b].at - all[a].at).slice(0, 200);
    writeJson(RESUME_KEY, Object.fromEntries(ids.map((i) => [i, all[i]])));
  }
  const progressOf = (t) => { const r = resumeOf(t.id); return r && r.dur ? Math.min(100, (r.ms / r.dur) * 100) : 0; };

  let cleanup = [];
  let active = false;
  let refs = {};

  function leave() {
    if (!active) return;
    cleanup.forEach((f) => f()); cleanup = [];
    active = false;
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    Array.from(video.querySelectorAll('track')).forEach((t) => t.remove());
    video.classList.add('hidden');
    document.body.append(video);
    document.getElementById('main').classList.remove('theatre');
    Player.setAutoAdvance(null);
    refs = {};
  }

  // --- ambient light ---------------------------------------------------------------------------
  /**
   * Paints the video's own colours behind it (a tiny canvas, blurred by CSS) and tints the page
   * header to match, like a TV's ambient light. Each paint blends into the last, so scene changes
   * glow over instead of flashing. Paused, hidden or switched off, it stops repainting.
   */
  function ambient(canvas, track) {
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return () => {};
    const slow = window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches;
    canvas.classList.toggle('off', !prefs().ambient);
    let timer = 0;
    let first = true;
    let lastTint = 0;
    const paint = () => {
      if (!prefs().ambient || video.readyState < 2 || document.visibilityState === 'hidden') return;
      try {
        ctx.globalAlpha = first ? 1 : 0.35;
        ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
        first = false;
        if (Date.now() - lastTint > 1500) { lastTint = Date.now(); tintFrom(ctx, canvas); }
      } catch (e) { /* a frame we may not read: keep the last glow */ }
    };
    const loop = () => { if (!video.paused || first) paint(); timer = setTimeout(loop, slow ? 3000 : 220); };
    const once = () => { paint(); };
    loop();
    video.addEventListener('loadeddata', once);
    video.addEventListener('seeked', once);
    return () => {
      clearTimeout(timer);
      video.removeEventListener('loadeddata', once);
      video.removeEventListener('seeked', once);
    };
  }
  /** The frame's average colour, darkened behind white text, as the page header tint. */
  function tintFrom(ctx, canvas) {
    const d = ctx.getImageData(0, 0, canvas.width, canvas.height).data;
    let r = 0, g = 0, b = 0, n = 0;
    for (let i = 0; i < d.length; i += 16) { r += d[i]; g += d[i + 1]; b += d[i + 2]; n++; }
    if (!n) return;
    r /= n; g /= n; b /= n;
    const k = Math.min(1, 110 / Math.max(1, Math.max(r, g, b)));
    Library.setTint('rgb(' + Math.round(r * k) + ' ' + Math.round(g * k) + ' ' + Math.round(b * k) + ')');
  }

  // --- the player page -------------------------------------------------------------------------
  async function open(trackId) {
    leave();
    await Library.load();
    const v = R.clear(document.getElementById('view'));
    Library.setTint(null);
    const track = Library.trackById(trackId) || (Player.current() && Player.current().id === trackId ? Player.current() : null);
    if (!track || !R.isVideo(track)) {
      v.append(R.el('div', 'empty', [R.icon('video', 'lg'), R.el('h3', null, 'Video not found'), R.el('a', 'btn', 'All videos', { href: '#/videos' })]));
      return;
    }
    const cur = Player.current();
    if (cur && cur.id !== track.id) {
      // Something else is playing (back/forward to an old video, or another device was continued
      // here): show what is actually playing rather than swapping the queue for this old page's.
      location.replace(R.isVideo(cur) ? '#/video/' + encodeURIComponent(cur.id) : '#/now-playing');
      return;
    }
    active = true;
    if (!cur) {
      // Opened from a link or a reload: start this video.
      const vids = Library.state.tracks.filter(R.isVideo);
      Player.playList(vids, Math.max(0, vids.findIndex((x) => x.id === track.id)));
    }
    const p = prefs();
    const resume = resumeOf(track.id);

    // Controls
    const playBtn = R.el('button', 'vbtn', null, { type: 'button', 'aria-label': 'Play' });
    const muteBtn = R.el('button', 'vbtn', null, { type: 'button', 'aria-label': 'Mute' });
    const vol = R.el('input', 'vvol', null, { type: 'range', min: '0', max: '100', 'aria-label': 'Volume' });
    const time = R.el('span', 'vtime tabular', '0:00 / 0:00');
    const seek = R.el('div', 'vseek', [R.el('div', 'vseek-track', [R.el('div', 'vseek-buf'), R.el('div', 'vseek-fill'), R.el('div', 'vseek-thumb')]), R.el('span', 'vseek-tip hidden')], { role: 'slider', tabindex: '0', 'aria-label': 'Seek', 'aria-valuemin': '0' });
    const ccBtn = R.el('button', 'vbtn', R.icon('cc'), { type: 'button', 'aria-label': 'Subtitles', title: 'Subtitles (C)', disabled: true });
    const gearBtn = R.el('button', 'vbtn', R.icon('gear'), { type: 'button', 'aria-label': 'Settings', title: 'Speed and subtitles' });
    const pipBtn = R.el('button', 'vbtn opt-pip', R.icon('pip'), { type: 'button', 'aria-label': 'Picture in picture', title: 'Picture in picture (I)', hidden: !document.pictureInPictureEnabled });
    const theatreBtn = R.el('button', 'vbtn opt-theatre', R.icon('theatre'), { type: 'button', 'aria-label': 'Theatre mode', title: 'Theatre mode (T)' });
    const fsBtn = R.el('button', 'vbtn', R.icon('fullscreen'), { type: 'button', 'aria-label': 'Full screen', title: 'Full screen (F)' });
    const menu = R.el('div', 'vmenu hidden', null, { role: 'menu' });
    const centre = R.el('div', 'vcentre hidden');
    const top = R.el('div', 'vtop', [
      R.el('button', 'vbtn round', R.icon('back'), { type: 'button', 'aria-label': 'Back', onclick: () => history.back() }),
      R.el('div', 'ellipsis', [R.el('div', 'vtitle ellipsis', track.title), R.el('div', 'vsub ellipsis', track.artistName)]),
    ]);
    const bottom = R.el('div', 'vbottom', [
      seek,
      R.el('div', 'vrow', [
        playBtn,
        R.el('button', 'vbtn opt-skip', R.icon('back10'), { type: 'button', 'aria-label': 'Back 10 seconds', title: 'Back 10 s (J)', onclick: () => skip(-10000) }),
        R.el('button', 'vbtn opt-skip', R.icon('fwd10'), { type: 'button', 'aria-label': 'Forward 10 seconds', title: 'Forward 10 s (L)', onclick: () => skip(10000) }),
        R.el('button', 'vbtn opt-next', R.icon('next'), { type: 'button', 'aria-label': 'Next video', title: 'Next (N)', onclick: () => Player.next(false) }),
        muteBtn, vol, time, R.el('span', 'spacer'), ccBtn, gearBtn, pipBtn, theatreBtn, fsBtn,
      ]),
    ]);
    const shell = R.el('div', 'vshell', [video, centre, R.el('div', 'vcaption hidden'), top, bottom, menu], { tabindex: '-1' });
    video.classList.remove('hidden');
    video.controls = false;

    const info = R.el('div', 'vinfo', [
      R.el('div', 'ellipsis', [R.el('h1', 'vh1', track.title), R.el('div', 'muted', [track.artistName, R.formatOf(track), R.fmtTime(track.durationMs), track.addedAtMs ? 'Added ' + R.fmtDate(track.addedAtMs) : null].filter(Boolean).join(' · '))]),
      R.el('div', 'btn-row np-tabs-row', [
        Library.modeSwitch('video'),
        R.el('a', 'btn ghost small np-edit', [R.icon('edit', 'sm'), R.el('span', 'lbl', 'Edit lyrics')], { href: '#/lyrics/' + encodeURIComponent(track.id), 'aria-label': 'Edit lyrics', title: 'Edit lyrics' }),
      ]),
    ]);
    const keys = R.el('div', 'vkeys', [['K / Space', 'play'], ['J / L', '10 s back / forward'], ['← →', '5 s'], ['↑ ↓', 'volume'], ['F', 'full screen'], ['T', 'theatre'], ['M', 'mute'], ['C', 'subtitles'], ['I', 'picture in picture'], ['N', 'next'], ['0–9', 'jump to 0–90%']]
      .map(([k, d]) => R.el('span', null, [R.el('b', null, k), ' ' + d])));
    const autoplay = R.el('input', null, null, { type: 'checkbox', role: 'switch', 'aria-label': 'Autoplay next video' });
    autoplay.checked = p.autoplay;
    autoplay.addEventListener('change', () => setPref('autoplay', autoplay.checked));
    const upList = R.el('div', 'vup-list');
    const aside = R.el('aside', 'vup', [R.el('div', 'section-head', [R.el('h2', null, 'Up next'), R.el('label', 'vswitch', ['Autoplay', autoplay])]), upList]);
    const glow = R.el('canvas', 'vambient', null, { width: '32', height: '18', 'aria-hidden': 'true' });
    const stage = R.el('div', 'vstage', [glow, shell]);
    v.append(R.el('div', 'vpage', [R.el('div', 'vmain', [stage, info, keys]), aside]));
    Player.showVideo(); // back from the background: the picture takes over from the sound-only player

    // --- state wiring --------------------------------------------------------------------------
    const main = document.getElementById('main');
    const applyTheatre = (on) => { main.classList.toggle('theatre', on); theatreBtn.classList.toggle('on', on); setPref('theatre', on); };
    applyTheatre(p.theatre);
    Player.setAutoAdvance(() => prefs().autoplay);
    cleanup.push(ambient(glow, track));
    video.playbackRate = p.rate || 1;
    // After switching from the song, the position carries over instead of the video's own resume point.
    if (resume && video.currentTime < 1 && !Player.justSwitched()) {
      const seekWhenReady = () => { if (video.currentTime < 1) video.currentTime = resume.ms / 1000; };
      if (video.readyState >= 1) seekWhenReady(); else video.addEventListener('loadedmetadata', seekWhenReady, { once: true });
      R.toast('Resuming at ' + R.fmtTime(resume.ms));
    }

    const dur = () => (isFinite(video.duration) && video.duration > 0 ? video.duration * 1000 : track.durationMs || 0);
    function render() {
      R.clear(playBtn); playBtn.append(R.icon(video.paused ? 'play' : 'pause'));
      playBtn.setAttribute('aria-label', video.paused ? 'Play' : 'Pause');
      R.clear(muteBtn); muteBtn.append(R.icon(video.muted || video.volume === 0 ? 'mute' : 'volume'));
      vol.value = String(video.muted ? 0 : Math.round(video.volume * 100));
      vol.style.setProperty('--fill', vol.value + '%');
      shell.classList.toggle('paused', video.paused);
    }
    function renderTime() {
      const d = dur(); const ms = video.currentTime * 1000;
      time.textContent = R.fmtTime(ms) + ' / ' + R.fmtTime(d);
      const pct = d ? (ms / d) * 100 : 0;
      seek.querySelector('.vseek-fill').style.width = pct + '%';
      seek.querySelector('.vseek-thumb').style.left = pct + '%';
      seek.setAttribute('aria-valuemax', String(Math.round(d / 1000)));
      seek.setAttribute('aria-valuenow', String(Math.round(ms / 1000)));
      seek.setAttribute('aria-valuetext', R.fmtTime(ms) + ' of ' + R.fmtTime(d));
      if (video.buffered.length && d) seek.querySelector('.vseek-buf').style.width = (video.buffered.end(video.buffered.length - 1) * 1000 / d) * 100 + '%';
    }
    let lastSaved = 0;
    const onTime = () => {
      renderTime();
      const now = Date.now();
      if (now - lastSaved > 5000) { lastSaved = now; saveResume(track, video.currentTime * 1000, dur()); }
    };
    const onPause = () => { render(); saveResume(track, video.currentTime * 1000, dur()); showControls(); };
    const onEnded = () => { saveResume(track, dur(), dur()); };
    for (const [ev, fn] of [['play', render], ['pause', onPause], ['volumechange', render], ['timeupdate', onTime], ['progress', renderTime], ['loadedmetadata', renderTime], ['ended', onEnded]]) {
      video.addEventListener(ev, fn);
      cleanup.push(() => video.removeEventListener(ev, fn));
    }
    render(); renderTime();

    function skip(ms) { video.currentTime = Math.max(0, Math.min(dur() / 1000, video.currentTime + ms / 1000)); flash(ms < 0 ? 'back10' : 'fwd10', (ms > 0 ? '+' : '') + ms / 1000 + ' s'); }
    function toggle() { if (video.paused) video.play().catch(() => {}); else video.pause(); flash(video.paused ? 'pause' : 'play'); }
    let flashTimer = null;
    function flash(iconName, text) {
      R.clear(centre);
      centre.append(R.icon(iconName), text ? R.el('span', null, text) : null);
      centre.classList.remove('hidden');
      clearTimeout(flashTimer);
      flashTimer = setTimeout(() => centre.classList.add('hidden'), 600);
    }

    // Seek bar with hover time
    const tip = seek.querySelector('.vseek-tip');
    const posFrom = (ev) => { const r = seek.getBoundingClientRect(); return Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width)); };
    let dragging = false;
    seek.addEventListener('pointerdown', (ev) => { dragging = true; seek.setPointerCapture(ev.pointerId); video.currentTime = posFrom(ev) * dur() / 1000; renderTime(); });
    seek.addEventListener('pointermove', (ev) => {
      const f = posFrom(ev);
      tip.textContent = R.fmtTime(f * dur());
      tip.style.left = (f * 100) + '%';
      tip.classList.remove('hidden');
      if (dragging) { video.currentTime = f * dur() / 1000; renderTime(); }
    });
    seek.addEventListener('pointerup', () => { dragging = false; });
    seek.addEventListener('pointerleave', () => { if (!dragging) tip.classList.add('hidden'); });
    seek.addEventListener('keydown', (ev) => { if (ev.key === 'ArrowLeft') { ev.preventDefault(); ev.stopPropagation(); skip(-5000); } if (ev.key === 'ArrowRight') { ev.preventDefault(); ev.stopPropagation(); skip(5000); } });

    playBtn.addEventListener('click', toggle);
    video.addEventListener('click', toggle);
    cleanup.push(() => video.removeEventListener('click', toggle));
    const onDbl = () => toggleFullscreen();
    video.addEventListener('dblclick', onDbl);
    cleanup.push(() => video.removeEventListener('dblclick', onDbl));
    muteBtn.addEventListener('click', () => { video.muted = !video.muted; if (!video.muted && video.volume === 0) video.volume = 0.8; });
    vol.addEventListener('input', () => { video.volume = Number(vol.value) / 100; video.muted = video.volume === 0; });

    function toggleFullscreen() {
      if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
      else if (shell.requestFullscreen) shell.requestFullscreen().catch(() => R.toast('Full screen isn’t available here', true));
    }
    const onFs = () => {
      const on = document.fullscreenElement === shell;
      shell.classList.toggle('fs', on);
      R.clear(fsBtn); fsBtn.append(R.icon(on ? 'exitFullscreen' : 'fullscreen'));
      fsBtn.setAttribute('aria-label', on ? 'Exit full screen' : 'Full screen');
    };
    document.addEventListener('fullscreenchange', onFs);
    cleanup.push(() => document.removeEventListener('fullscreenchange', onFs));
    fsBtn.addEventListener('click', toggleFullscreen);
    theatreBtn.addEventListener('click', () => applyTheatre(!main.classList.contains('theatre')));
    async function togglePip() {
      try {
        if (document.pictureInPictureElement) await document.exitPictureInPicture();
        else await video.requestPictureInPicture();
      } catch (e) { R.toast('Picture in picture isn’t available here', true); }
    }
    pipBtn.addEventListener('click', togglePip);

    // Auto-hide controls while playing
    let hideTimer = null;
    function showControls() {
      shell.classList.remove('idle');
      clearTimeout(hideTimer);
      hideTimer = setTimeout(() => { if (!video.paused && menu.classList.contains('hidden') && !dragging) shell.classList.add('idle'); }, 2500);
    }
    shell.addEventListener('pointermove', showControls);
    shell.addEventListener('focusin', showControls);
    showControls();
    cleanup.push(() => clearTimeout(hideTimer));

    // --- subtitles & speed menu ------------------------------------------------------------------
    let subs = [];
    let current = null; // subtitle id or null
    const caption = shell.querySelector('.vcaption');
    function setSubtitle(id) {
      current = id;
      Array.from(video.textTracks).forEach((tt) => { tt.mode = 'hidden'; });
      const tr = Array.from(video.querySelectorAll('track')).find((t) => t.dataset.sub === id);
      if (tr && tr.track) tr.track.mode = 'hidden';
      ccBtn.classList.toggle('on', !!id);
      ccBtn.setAttribute('aria-pressed', String(!!id));
      const chosen = subs.find((x) => x.id === id);
      setPref('subLang', chosen ? (chosen.lang || 'default') : 'off');
      renderCue();
    }
    // Cues are drawn by our own overlay (styled to the app) rather than the browser's default.
    function renderCue() {
      R.clear(caption);
      const tr = current && Array.from(video.querySelectorAll('track')).find((t) => t.dataset.sub === current);
      const cues = tr && tr.track && tr.track.activeCues ? Array.from(tr.track.activeCues) : [];
      caption.classList.toggle('hidden', !cues.length);
      cues.forEach((c) => String(c.text || '').replace(/<[^>]+>/g, '').split('\n').forEach((line) => caption.append(R.el('span', null, line))));
    }
    async function loadSubs() {
      const res = await R.get('/api/tracks/subtitles?id=' + encodeURIComponent(track.id));
      if (!active) return;
      subs = res.ok && Array.isArray(res.data) ? res.data : [];
      ccBtn.disabled = !subs.length;
      ccBtn.title = subs.length ? 'Subtitles (C)' : 'No subtitles for this video';
      for (const s of subs) {
        const el = R.el('track', null, null, { kind: 'subtitles', label: s.label, srclang: s.lang || 'und', 'data-sub': s.id });
        el.src = R.subtitleUrl(track, s.id);
        el.track.mode = 'hidden';
        el.track.addEventListener('cuechange', renderCue);
        video.append(el);
      }
      const want = prefs().subLang;
      const pick = want === 'off' ? null : subs.find((x) => (x.lang || 'default') === want) || (want ? null : null);
      setSubtitle(pick ? pick.id : null);
    }
    loadSubs();
    ccBtn.addEventListener('click', () => {
      if (!subs.length) return;
      if (current) setSubtitle(null);
      else { const p2 = prefs().subLang; const pick = subs.find((x) => (x.lang || 'default') === p2) || subs[0]; setSubtitle(pick.id); }
    });

    function openMenu() {
      R.clear(menu);
      menu.append(R.el('div', 'vmenu-head', 'Subtitles'));
      const opt = (label, on, fn) => R.el('button', 'vmenu-item' + (on ? ' on' : ''), [R.el('span', null, label), on ? R.icon('check', 'sm') : null], { type: 'button', role: 'menuitemradio', 'aria-checked': String(on), onclick: () => { fn(); openMenu(); } });
      menu.append(opt('Off', !current, () => setSubtitle(null)));
      if (!subs.length) menu.append(R.el('div', 'vmenu-note', 'Put a .srt or .vtt file next to the video, named like it, to add subtitles.'));
      subs.forEach((s) => menu.append(opt(s.label, current === s.id, () => setSubtitle(s.id))));
      menu.append(R.el('div', 'vmenu-head', 'Speed'));
      const speeds = R.el('div', 'vmenu-speeds');
      [0.5, 0.75, 1, 1.25, 1.5, 2].forEach((r) => speeds.append(R.el('button', 'chip' + (video.playbackRate === r ? ' active' : ''), r + '×', { type: 'button', onclick: () => { video.playbackRate = r; setPref('rate', r); openMenu(); } })));
      menu.append(speeds);
      menu.append(R.el('div', 'vmenu-head', 'Ambient light'));
      const amb = prefs().ambient;
      menu.append(opt('On', amb, () => { setPref('ambient', true); glow.classList.remove('off'); }));
      menu.append(opt('Off', !amb, () => { setPref('ambient', false); glow.classList.add('off'); }));
      menu.classList.remove('hidden');
    }
    gearBtn.addEventListener('click', (e) => { e.stopPropagation(); if (menu.classList.contains('hidden')) openMenu(); else menu.classList.add('hidden'); });
    const closeMenu = (e) => { if (!menu.contains(e.target) && e.target !== gearBtn) menu.classList.add('hidden'); };
    document.addEventListener('click', closeMenu);
    cleanup.push(() => document.removeEventListener('click', closeMenu));

    // --- up next -------------------------------------------------------------------------------
    function renderUpNext() {
      R.clear(upList);
      const up = Player.upcoming().filter(R.isVideo).slice(0, 12);
      if (!up.length) upList.append(R.el('p', 'muted', 'No more videos in the queue.'));
      up.forEach((t) => {
        const offset = Player.upcoming().indexOf(t) + 1;
        upList.append(R.el('a', 'vup-item', [thumb(t, 'small'), R.el('div', 'ellipsis', [R.el('div', 'vup-title', t.title), R.el('div', 'muted', t.artistName)])], {
          href: '#/video/' + encodeURIComponent(t.id),
          onclick: (e) => { e.preventDefault(); Player.jumpTo(offset); },
        }));
      });
    }
    renderUpNext();
    cleanup.push(Player.on('queue', renderUpNext));
    cleanup.push(Player.on('track', (t) => {
      if (!active) return;
      if (!t || t.id === track.id) return;
      // Keep the address in step with what plays, so back/forward and reloads land on it.
      if (R.isVideo(t)) { history.replaceState(null, '', '#/video/' + encodeURIComponent(t.id)); open(t.id); }
      else location.replace('#/now-playing');
    }));

    // --- keyboard ------------------------------------------------------------------------------
    const onKey = (e) => {
      if (!active || e.ctrlKey || e.metaKey || e.altKey || document.querySelector('dialog[open]')) return;
      const tag = (e.target && e.target.tagName) || '';
      if (['INPUT', 'TEXTAREA', 'SELECT'].includes(tag) && e.target.type !== 'range') return;
      const k = e.key.toLowerCase();
      const handled = () => { e.preventDefault(); e.stopImmediatePropagation(); showControls(); };
      if (k === ' ' || k === 'k') { if (tag === 'BUTTON' && k === ' ') return; handled(); toggle(); }
      else if (k === 'j') { handled(); skip(-10000); }
      else if (k === 'l') { handled(); skip(10000); }
      else if (e.key === 'ArrowLeft') { handled(); skip(-5000); }
      else if (e.key === 'ArrowRight') { handled(); skip(5000); }
      else if (e.key === 'ArrowUp') { handled(); video.muted = false; video.volume = Math.min(1, video.volume + 0.05); flash('volume', Math.round(video.volume * 100) + '%'); }
      else if (e.key === 'ArrowDown') { handled(); video.volume = Math.max(0, video.volume - 0.05); flash('volume', Math.round(video.volume * 100) + '%'); }
      else if (k === 'f') { handled(); toggleFullscreen(); }
      else if (k === 't') { handled(); applyTheatre(!main.classList.contains('theatre')); }
      else if (k === 'm') { handled(); video.muted = !video.muted; flash(video.muted ? 'mute' : 'volume'); }
      else if (k === 'c') { handled(); ccBtn.click(); }
      else if (k === 'i') { handled(); togglePip(); }
      else if (k === 'n') { handled(); Player.next(false); }
      else if (/^[0-9]$/.test(e.key)) { handled(); video.currentTime = (Number(e.key) / 10) * dur() / 1000; }
      else if (e.key === 'Escape' && main.classList.contains('theatre') && !document.fullscreenElement) { handled(); applyTheatre(false); }
    };
    document.addEventListener('keydown', onKey, true);
    cleanup.push(() => document.removeEventListener('keydown', onKey, true));
    refs = { shell };
  }

  // --- thumbnails & Videos page --------------------------------------------------------------
  function thumb(t, size) {
    const box = R.el('div', 'vthumb' + (size ? ' ' + size : ''), [R.trackArt(t)]);
    box.append(R.el('span', 'vdur', R.fmtTime(t.durationMs)));
    if (t.subtitles) box.append(R.el('span', 'vcc', 'CC', { title: 'Has subtitles' }));
    const pct = progressOf(t);
    if (pct) box.append(R.el('div', 'vprog', R.el('span', null, null, { style: { width: pct + '%' } })));
    return box;
  }
  function play(list, t) { const c = Player.current(); if (!c || c.id !== t.id) Player.playList(list, list.indexOf(t)); location.hash = '#/video/' + encodeURIComponent(t.id); }

  let sortBy = 'recent';
  async function page() {
    Library.setTint('var(--hero)');
    const v = R.clear(document.getElementById('view'));
    await Library.ready(v);
    const all = Library.state.tracks.filter(R.isVideo);
    const head = R.el('div', 'page-head-row', [R.el('h1', 'page-title', ['Videos ', R.el('span', 'muted', String(all.length), { style: { fontWeight: '400' } })])]);
    v.append(head);
    if (!all.length) {
      v.append(R.el('div', 'empty', [R.icon('video', 'lg'), R.el('h3', null, 'No videos yet'), R.el('p', null, 'MP4, WebM and MKV files show up here. Put a .srt or .vtt file next to a video to add subtitles.')]));
      return;
    }
    const chips = R.el('div', 'chips', [['recent', 'Recently added'], ['az', 'A–Z'], ['artist', 'By artist']].map(([id, label]) =>
      R.el('button', 'chip' + (sortBy === id ? ' active' : ''), label, { type: 'button', onclick: () => { sortBy = id; page(); } })));
    head.append(chips);
    const sorted = all.slice().sort(sortBy === 'az' ? (a, b) => a.title.localeCompare(b.title)
      : sortBy === 'artist' ? (a, b) => (a.artistName || '').localeCompare(b.artistName || '') || a.title.localeCompare(b.title)
        : (a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0));

    const resumeAll = readJson(RESUME_KEY, {});
    const cont = all.filter((t) => resumeAll[t.id]).sort((a, b) => resumeAll[b.id].at - resumeAll[a.id].at)[0];
    if (cont) {
      const r = resumeAll[cont.id];
      v.append(R.el('section', 'vcontinue', [
        R.el('a', null, thumb(cont), { href: '#/video/' + encodeURIComponent(cont.id), onclick: (e) => { e.preventDefault(); play(sorted, cont); } }),
        R.el('div', 'vcontinue-text', [
          R.el('span', 'vkicker', 'Keep watching · ' + R.fmtTime(Math.max(0, r.dur - r.ms)) + ' left'),
          R.el('div', 'vcontinue-title', cont.title),
          R.el('div', 'muted', cont.artistName + ' · ' + R.fmtTime(cont.durationMs)),
          R.el('div', 'btn-row', [
            R.el('button', 'btn primary resume-btn', [R.icon('play', 'sm'), 'Resume'], { type: 'button', onclick: () => { const c = Player.current(); if (c && c.id === cont.id) Player.toggle(); else play(sorted, cont); } }),
            R.el('button', 'btn', 'Start over', { type: 'button', onclick: () => { saveResume(cont, 0, 0); const c = Player.current(); if (c && c.id === cont.id) Player.seekTo(0); else play(sorted, cont); } }),
          ]),
        ]),
      ], { 'data-track-id': cont.id }));
    }
    const grid = R.el('div', 'vgrid');
    sorted.forEach((t) => grid.append(R.el('a', 'vcard', [
      thumb(t),
      R.el('div', 'vcard-meta', [
        R.el('span', 'avatar-sm', (t.artistName || '?').charAt(0).toUpperCase(), { style: { background: ['#E0A458', '#2FD67B', '#7E8BC4', '#D77A8F'][R.artworkGradientIndex(t.artistName)] } }),
        R.el('div', 'ellipsis', [R.el('div', 'vcard-title', t.title), R.el('div', 'muted', [t.artistName, t.addedAtMs ? 'Added ' + R.fmtDate(t.addedAtMs) : null].filter(Boolean).join(' · '))]),
      ]),
    ], { href: '#/video/' + encodeURIComponent(t.id), 'data-track-id': t.id, onclick: (e) => { e.preventDefault(); play(sorted, t); } })));
    v.append(R.el('section', 'section', [R.el('div', 'section-head', R.el('h2', null, 'All videos')), grid]));
    Library.markPlaying();
  }

  return { open, leave, page, thumb, isActive: () => active };
})();
