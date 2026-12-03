/*
 * Lyrics editor: stamp lines at the playhead, nudge, align or shift timings, add/delete lines,
 * paste plain text, find lyrics online (LrcLib), preview live, undo, and save to the server.
 */
const LyricsEditor = (() => {
  const R = RESONA;
  const e = {
    track: null, lines: [], sel: 0, undo: [], dirty: false, active: false,
    cleanup: [], nodes: [], previewNodes: null,
  };

  // --- model -----------------------------------------------------------------------------------
  function snapshot() { return JSON.stringify({ lines: e.lines, sel: e.sel }); }
  function change(mutator, keepRender) {
    e.undo.push(snapshot());
    if (e.undo.length > 200) e.undo.shift();
    mutator();
    e.dirty = true;
    if (!keepRender) renderLines(); else updateLineRow(e.sel);
    renderDirty();
  }
  function undo() {
    const prev = e.undo.pop();
    if (!prev) { R.toast('Nothing to undo'); return; }
    const st = JSON.parse(prev);
    e.lines = st.lines; e.sel = Math.min(st.sel, Math.max(0, e.lines.length - 1));
    e.dirty = true;
    renderLines(); renderDirty();
  }
  function fromText(synced, plain) {
    const parsed = Player.parseLrc(synced);
    if (parsed.length) return parsed.map((l) => ({ t: l.ms, text: l.text }));
    return String(plain || '').split(/\r?\n/).map((x) => x.trim()).filter((x, i, arr) => x || (i > 0 && arr[i - 1])).map((text) => ({ t: null, text }));
  }
  function lrcStamp(ms) {
    const total = Math.max(0, Math.round(ms));
    const mm = String(Math.floor(total / 60000)).padStart(2, '0');
    const ss = String(Math.floor((total % 60000) / 1000)).padStart(2, '0');
    const cs = String(Math.floor((total % 1000) / 10)).padStart(2, '0');
    return mm + ':' + ss + '.' + cs;
  }
  const playhead = () => Math.round(Player.positionMs());
  const stamped = () => e.lines.filter((l) => l.t !== null);

  // --- actions ---------------------------------------------------------------------------------
  function select(i, focusText) {
    if (!e.lines.length) return;
    e.sel = Math.max(0, Math.min(i, e.lines.length - 1));
    e.nodes.forEach((n, idx) => n.row.classList.toggle('selected', idx === e.sel));
    const n = e.nodes[e.sel];
    if (n) {
      n.row.scrollIntoView({ block: 'nearest' });
      if (focusText) n.text.focus();
    }
  }
  function stampAndNext() {
    if (!e.lines.length) return;
    const i = e.sel;
    change(() => { e.lines[i].t = playhead(); });
    select(i + 1, document.activeElement && document.activeElement.classList.contains('line-text'));
  }
  function stampLine(i) { change(() => { e.lines[i].t = playhead(); }); select(i); }
  function nudge(deltaMs) {
    const l = e.lines[e.sel];
    if (!l) return;
    if (l.t === null) { R.toast('Set a time for this line first'); return; }
    change(() => { l.t = Math.max(0, l.t + deltaMs); }, true);
  }
  function alignAll() {
    const anchor = e.lines[e.sel] && e.lines[e.sel].t !== null ? e.lines[e.sel] : stamped()[0];
    if (!anchor) { R.toast('Set a time on at least one line first'); return; }
    const delta = playhead() - anchor.t;
    change(() => { e.lines.forEach((l) => { if (l.t !== null) l.t = Math.max(0, l.t + delta); }); });
    R.toast('Moved every line by ' + (delta >= 0 ? '+' : '') + (delta / 1000).toFixed(2) + 's');
  }
  /** Seconds as typed ("0.3", "-1,25", "250ms", "+2") → milliseconds, or null when it isn't a number. */
  function parseShift(raw) {
    const v = String(raw || '').trim().toLowerCase().replace(',', '.').replace(/\s+/g, '');
    const m = /^([+-]?(?:\d+\.?\d*|\.\d+))(ms|s)?$/.exec(v);
    if (!m) return null;
    const n = parseFloat(m[1]);
    return Math.round(m[2] === 'ms' ? n : n * 1000);
  }
  function shiftAll() {
    if (!stamped().length) { R.toast('No lines have a time yet'); return; }
    const d = R.el('dialog', 'modal');
    const field = R.el('input', 'shift-input', null, { type: 'text', inputmode: 'decimal', autocomplete: 'off', value: '0', 'aria-label': 'Seconds to shift' });
    const err = R.el('p', 'error');
    const preview = R.el('p', 'muted shift-preview');
    const update = () => {
      const ms = parseShift(field.value);
      err.textContent = ms === null ? 'Enter a number of seconds, like 0.3 or -1.25' : '';
      preview.textContent = ms === null || ms === 0 ? 'Every timed line stays where it is.'
        : 'Every timed line moves ' + (ms > 0 ? 'later' : 'earlier') + ' by ' + (Math.abs(ms) / 1000).toFixed(3).replace(/\.?0+$/, '') + ' s.';
    };
    const bump = (sec) => {
      const cur = parseShift(field.value) || 0;
      const next = (cur + sec * 1000) / 1000;
      field.value = String(Math.round(next * 1000) / 1000);
      update();
      field.focus();
    };
    const quick = R.el('div', 'shift-quick', [-1, -0.5, -0.1, 0.1, 0.5, 1].map((sec) =>
      R.el('button', 'btn ghost small', (sec > 0 ? '+' : '−') + Math.abs(sec) + 's', { type: 'button', onclick: () => bump(sec) })));
    const form = R.el('form', 'modal-body', [
      R.el('h2', null, 'Shift all lines'),
      R.el('p', null, 'Move every timed line by any amount, in seconds. Use a minus sign to move earlier (e.g. -0.25), or type milliseconds like 120ms.'),
      R.el('label', 'field', ['Seconds', field]), quick, preview, err,
      R.el('div', 'modal-actions', [
        R.el('button', 'btn ghost', 'Cancel', { type: 'button', onclick: () => d.close() }),
        R.el('button', 'btn primary', 'Shift', { type: 'submit' }),
      ]),
    ]);
    form.addEventListener('submit', (ev) => {
      ev.preventDefault();
      const delta = parseShift(field.value);
      if (delta === null) { update(); field.focus(); return; }
      d.close();
      if (!delta) return;
      change(() => { e.lines.forEach((l) => { if (l.t !== null) l.t = Math.max(0, l.t + delta); }); });
      R.toast('Moved every line ' + (delta > 0 ? 'later' : 'earlier') + ' by ' + (Math.abs(delta) / 1000) + 's');
    });
    field.addEventListener('input', update);
    field.addEventListener('keydown', (ev) => {
      if (ev.key === 'ArrowUp' || ev.key === 'ArrowDown') { ev.preventDefault(); bump((ev.key === 'ArrowUp' ? 1 : -1) * (ev.shiftKey ? 1 : 0.1)); }
    });
    d.addEventListener('close', () => setTimeout(() => d.remove(), 0));
    d.append(form);
    document.body.append(d);
    update();
    d.showModal();
    field.select();
  }
  function addLine() {
    const at = e.lines.length ? e.sel + 1 : 0;
    change(() => { e.lines.splice(at, 0, { t: null, text: '' }); });
    select(at, true);
  }
  function deleteLine(i) {
    change(() => { e.lines.splice(i, 1); });
    select(Math.min(i, e.lines.length - 1));
  }
  async function pastePlain() {
    const current = e.lines.map((l) => l.text).join('\n');
    const text = await R.dialog({ title: 'Paste lyrics', message: 'One line per row. This replaces the lines below; you can stamp timings afterwards.', textarea: { value: current, placeholder: 'Paste lyrics here' }, confirmLabel: 'Use these lines' });
    if (text === null) return;
    change(() => { e.lines = fromText('', text); e.sel = 0; });
  }
  function clearTimes() {
    change(() => { e.lines.forEach((l) => { l.t = null; }); });
  }

  function buildLrc() {
    const anyStamped = stamped().length > 0;
    if (!anyStamped) return e.lines.map((l) => l.text).join('\n').trim();
    let last = 0;
    return e.lines.map((l) => {
      const t = l.t !== null ? l.t : last;
      last = t;
      return '[' + lrcStamp(t) + ']' + l.text;
    }).join('\n');
  }
  async function save() {
    if (!e.track) return;
    const untimed = e.lines.filter((l) => l.t === null && l.text.trim()).length;
    if (stamped().length && untimed) {
      const ok = await R.dialog({ title: 'Some lines have no time', message: untimed + (untimed === 1 ? ' line has' : ' lines have') + ' no time yet. They’ll be saved with the time of the line before them.', confirmLabel: 'Save anyway' });
      if (!ok) return;
    }
    const res = await R.put('/api/lyrics?trackId=' + encodeURIComponent(e.track.id), { lrc: buildLrc() });
    if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t save lyrics'), true); return; }
    e.dirty = false;
    renderDirty();
    Player.setLyrics(e.track.id, res.data && res.data.synced, res.data && res.data.plain);
    R.toast(res.data && res.data.syncedLines ? 'Synced lyrics saved' : 'Lyrics saved');
  }
  async function removeAll() {
    if (!e.track) return;
    const ok = await R.dialog({ title: 'Remove lyrics?', message: 'This deletes the lyrics for “' + e.track.title + '” from the server for everyone.', confirmLabel: 'Remove', danger: true });
    if (!ok) return;
    const res = await R.del('/api/lyrics?trackId=' + encodeURIComponent(e.track.id));
    if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t remove lyrics'), true); return; }
    e.lines = []; e.undo = []; e.dirty = false;
    Player.setLyrics(e.track.id, '', '');
    renderLines(); renderDirty();
    R.toast('Lyrics removed');
  }

  // --- online search ---------------------------------------------------------------------------
  async function findOnline(results, title, artist) {
    R.clear(results);
    results.append(R.el('p', 'muted', 'Searching LrcLib…'));
    const qs = '?trackId=' + encodeURIComponent(e.track.id) + '&title=' + encodeURIComponent(title) + '&artist=' + encodeURIComponent(artist);
    const res = await R.get('/api/lyrics/search' + qs);
    R.clear(results);
    const list = (res.ok && res.data && res.data.candidates) || [];
    if (!res.ok) { results.append(R.el('p', 'error', R.errorOf(res, 'Search failed'))); return; }
    if (!list.length) { results.append(R.el('p', 'muted', 'No matches. Try a shorter title, or paste lyrics yourself.')); return; }
    const want = e.track.durationMs || 0;
    list.forEach((c, i) => {
      const off = want && c.durationMs ? Math.abs(c.durationMs - want) : 0;
      const meta = [c.artistName, c.albumName, c.durationMs ? R.fmtTime(c.durationMs) : null, off > 3000 ? 'length differs' : null].filter(Boolean).join(' · ');
      const badge = c.instrumental ? R.el('span', 'status plain', 'Instrumental') : R.el('span', 'status ' + (c.synced ? 'synced' : 'plain'), c.synced ? (i === 0 && off <= 3000 ? 'Synced · best match' : 'Synced') : 'Plain text');
      const preview = R.el('pre', 'cand-preview hidden');
      const previewBtn = R.el('button', 'btn small', 'Preview', { type: 'button' });
      previewBtn.addEventListener('click', async () => {
        if (!preview.classList.contains('hidden')) { preview.classList.add('hidden'); previewBtn.textContent = 'Preview'; return; }
        preview.textContent = 'Loading…';
        preview.classList.remove('hidden');
        previewBtn.textContent = 'Hide';
        const r = await R.get('/api/lyrics/candidate?candidateId=' + encodeURIComponent(c.id));
        preview.textContent = r.ok && r.data ? ((r.data.synced || r.data.plain || '').trim() || 'Empty') : 'Couldn’t load this one.';
      });
      const use = R.el('button', 'btn small ' + (i === 0 ? 'primary' : ''), 'Use these lyrics', { type: 'button' });
      use.addEventListener('click', async () => {
        if (e.lines.length && e.dirty) {
          const ok = await R.dialog({ title: 'Replace your edits?', message: 'Your unsaved changes will be replaced with these lyrics. You can undo this.', confirmLabel: 'Replace' });
          if (!ok) return;
        }
        const r = await R.get('/api/lyrics/candidate?candidateId=' + encodeURIComponent(c.id));
        if (!r.ok || !r.data) { R.toast('Couldn’t load those lyrics', true); return; }
        change(() => { e.lines = fromText(r.data.synced, r.data.plain); e.sel = 0; });
        R.toast('Loaded. Check the timing, then Save.');
      });
      results.append(R.el('div', 'cand', [
        R.el('div', 'cand-head', [R.el('div', 'ellipsis', [R.el('div', 'cand-title ellipsis', c.trackName || 'Unknown title'), R.el('div', 'cand-meta', meta)]), badge]),
        R.el('div', 'cand-actions', [previewBtn, use]),
        preview,
      ]));
    });
  }

  // --- rendering -------------------------------------------------------------------------------
  let refs = {};
  function renderDirty() {
    if (!refs.dirty) return;
    refs.dirty.classList.toggle('hidden', !e.dirty);
    refs.undo.disabled = !e.undo.length;
  }
  function renderLines() {
    const list = refs.list;
    if (!list) return;
    R.clear(list);
    e.nodes = [];
    if (!e.lines.length) {
      list.append(R.el('div', 'empty', [
        R.el('h3', null, 'No lyrics yet'),
        R.el('p', null, 'Find them online, paste them, or add lines one by one.'),
        R.el('div', 'btns', [R.el('button', 'btn primary', 'Paste lyrics', { type: 'button', onclick: pastePlain }), R.el('button', 'btn ghost', 'Add a line', { type: 'button', onclick: addLine })]),
      ]));
      renderPreview();
      return;
    }
    e.lines.forEach((l, i) => {
      const stamp = R.el('button', 'stamp', '', { type: 'button', title: 'Set to the playhead', onclick: () => stampLine(i) });
      const text = R.el('input', 'line-text', null, { type: 'text', value: l.text, 'aria-label': 'Line ' + (i + 1), spellcheck: 'false' });
      text.addEventListener('focus', () => select(i));
      text.addEventListener('input', () => {
        if (!text.dataset.editing) { e.undo.push(snapshot()); text.dataset.editing = '1'; }
        e.lines[i].text = text.value; e.dirty = true; renderDirty(); renderPreview();
      });
      text.addEventListener('blur', () => { delete text.dataset.editing; });
      const playFrom = R.iconButton('play', 'Play from line ' + (i + 1), () => { if (l.t !== null) { Player.seekTo(l.t); if (!Player.isPlaying()) Player.toggle(); } }, 'play-from');
      const del = R.iconButton('close', 'Delete line ' + (i + 1), () => deleteLine(i));
      const row = R.el('div', 'line' + (i === e.sel ? ' selected' : ''), [R.el('span', 'line-n', String(i + 1)), stamp, text, playFrom, del]);
      row.addEventListener('mousedown', (ev) => { if (ev.target === row) select(i); });
      list.append(row);
      e.nodes.push({ row, stamp, text, playFrom });
      updateLineRow(i);
    });
    renderPreview();
    highlight(Player.positionMs(), true);
  }
  function updateLineRow(i) {
    const n = e.nodes[i]; const l = e.lines[i];
    if (!n || !l) return;
    n.stamp.textContent = l.t === null ? '--:--.--' : lrcStamp(l.t);
    n.stamp.classList.toggle('unset', l.t === null);
    n.playFrom.disabled = l.t === null;
    if (n.text.value !== l.text) n.text.value = l.text;
    renderPreview();
  }
  function timedForPreview() {
    return e.lines.map((l, i) => ({ ms: l.t, text: l.text, i })).filter((l) => l.ms !== null).sort((a, b) => a.ms - b.ms);
  }
  function renderPreview() {
    if (!refs.preview) return;
    highlight(Player.positionMs(), true);
  }
  let lastLive = -2;
  function highlight(ms, force) {
    const timed = timedForPreview();
    const a = Player.activeLine(timed, ms);
    const liveIndex = a >= 0 ? timed[a].i : -1;
    if (liveIndex !== lastLive || force) {
      lastLive = liveIndex;
      e.nodes.forEach((n, i) => n.row.classList.toggle('live', i === liveIndex));
      if (refs.preview) {
        R.clear(refs.preview);
        if (!timed.length) {
          refs.preview.append(R.el('p', 'muted', 'Timed lines show here as the song plays.'));
        } else {
          for (let k = Math.max(0, a - 1); k <= Math.min(timed.length - 1, Math.max(a, 0) + 2); k++) {
            refs.preview.append(R.el('p', 'preview-line' + (k === a ? ' active' : k < a ? ' past' : ''), timed[k].text || '♪'));
          }
        }
      }
    }
    if (refs.clock) {
      R.clear(refs.clock);
      refs.clock.append(lrcStamp(ms), ' ', R.el('span', null, '/ ' + R.fmtTime(Player.durationMs())));
    }
    if (refs.seek && refs.seek.dataset.dragging !== '1') {
      const d = Player.durationMs();
      refs.seek.value = d ? String(Math.round(ms / d * 1000)) : '0';
      refs.seek.style.setProperty('--fill', (refs.seek.value / 10) + '%');
    }
  }
  function renderPlayButton() {
    if (!refs.play) return;
    R.clear(refs.play);
    refs.play.append(R.icon(Player.isPlaying() ? 'pause' : 'play'));
    refs.play.setAttribute('aria-label', Player.isPlaying() ? 'Pause' : 'Play');
  }

  async function open(trackId, opts) {
    leave(true);
    await Library.load();
    const v = R.clear(document.getElementById('view'));
    Library.setTint(null);
    const track = Library.trackById(trackId) || (Player.current() && Player.current().id === trackId ? Player.current() : null);
    if (!track) {
      v.append(R.el('div', 'empty', [R.el('h3', null, 'Song not found'), R.el('a', 'btn', 'Go home', { href: '#/home' })]));
      return;
    }
    e.track = track; e.undo = []; e.dirty = false; e.sel = 0; e.active = true; lastLive = -2;
    Player.cue(track, false);
    let synced = ''; let plain = '';
    const res = await R.get('/api/lyrics?trackId=' + encodeURIComponent(track.id));
    if (res.ok && res.data) { synced = res.data.synced || ''; plain = res.data.plain || ''; }
    if (!e.active || e.track !== track) return;
    e.lines = fromText(synced, plain);

    refs = {};
    refs.dirty = R.el('span', 'dirty hidden', 'Unsaved changes');
    refs.undo = R.el('button', 'btn ghost', [R.icon('undo', 'sm'), 'Undo'], { type: 'button', onclick: undo, title: 'Undo (Ctrl+Z)' });
    const head = R.el('div', 'editor-head', [
      R.iconButton('back', 'Back', () => history.back(), 'filled'),
      R.trackArt(track),
      R.el('div', 'ellipsis', [R.el('div', 'editor-kicker', 'Lyrics editor'), R.el('div', 'editor-title ellipsis', [track.title, ' ', R.el('span', null, '· ' + track.artistName)])]),
      refs.dirty,
      R.el('div', 'btns', [
        refs.undo,
        R.el('button', 'btn danger', 'Remove lyrics', { type: 'button', onclick: removeAll }),
        R.el('button', 'btn primary', 'Save', { type: 'button', onclick: save, title: 'Save (Ctrl+S)' }),
      ]),
    ]);

    refs.play = R.el('button', 'play-btn', null, { type: 'button', onclick: () => Player.toggle() });
    refs.clock = R.el('div', 'editor-clock tabular');
    refs.seek = R.el('input', null, null, { type: 'range', min: '0', max: '1000', value: '0', 'aria-label': 'Seek' });
    refs.seek.addEventListener('input', () => { refs.seek.dataset.dragging = '1'; refs.seek.style.setProperty('--fill', (refs.seek.value / 10) + '%'); });
    refs.seek.addEventListener('change', () => { Player.seekTo(Number(refs.seek.value) / 1000 * Player.durationMs()); delete refs.seek.dataset.dragging; });
    const speed = R.el('select', null, [['1', '1×'], ['0.75', '0.75×'], ['0.5', '0.5×']].map(([val, label]) => R.el('option', null, label, { value: val })), { 'aria-label': 'Playback speed' });
    speed.addEventListener('change', () => { Player.media().playbackRate = Number(speed.value); });
    const transport = R.el('div', 'editor-transport', [refs.play, refs.clock, refs.seek, R.el('label', 'field', ['Speed', speed], { style: { flexDirection: 'row', alignItems: 'center' } })]);

    const tool = (label, fn, cls, title) => R.el('button', 'btn small ' + (cls || ''), label, { type: 'button', onclick: fn, title: title || null });
    const tools = R.el('div', 'editor-tools', [
      R.el('button', 'btn small primary', ['Stamp & next', R.el('kbd', null, 'Enter')], { type: 'button', onclick: stampAndNext, title: 'Set the selected line to the playhead and move to the next line' }),
      tool('−1s', () => nudge(-1000)), tool('−0.1', () => nudge(-100), '', 'Nudge earlier ( [ )'), tool('+0.1', () => nudge(100), '', 'Nudge later ( ] )'), tool('+1s', () => nudge(1000)),
      R.el('span', 'sep'),
      tool('Align all to playhead', alignAll, '', 'Move every line so the selected one starts at the playhead'),
      tool('Shift all…', shiftAll),
      tool('+ Add line', addLine),
      tool('Paste lyrics', pastePlain),
      tool('Clear timings', clearTimes),
    ]);
    refs.list = R.el('div', 'line-list', null, { role: 'list', 'aria-label': 'Lyric lines' });
    const keys = R.el('div', 'editor-keys', [
      [['Space', 'play / pause'], ['Enter', 'stamp & next line'], ['Shift+Enter', 'new line'], ['↑ ↓', 'select line'], ['[ ]', 'nudge ±0.1s'], ['Ctrl+S', 'save'], ['Ctrl+Z', 'undo']]
        .map(([k, d]) => R.el('span', null, [R.el('kbd', null, k), ' ' + d])),
    ]);
    const linesCol = R.el('section', 'editor-lines', [transport, tools, refs.list, keys], { 'aria-label': 'Lines' });

    const fTitle = R.el('input', null, null, { value: track.title, 'aria-label': 'Song title', placeholder: 'Title' });
    const fArtist = R.el('input', null, null, { value: track.artistName || '', 'aria-label': 'Artist', placeholder: 'Artist' });
    const results = R.el('div', null, null, { style: { display: 'flex', flexDirection: 'column', gap: '8px' } });
    const searchForm = R.el('form', null, [
      R.el('div', 'find-row', [R.el('label', 'pill-input', [R.icon('search', 'sm'), fTitle])]),
      R.el('div', 'find-row', [R.el('label', 'pill-input', [R.icon('users', 'sm'), fArtist]), R.el('button', 'btn light', 'Search', { type: 'submit' })]),
    ], { style: { display: 'flex', flexDirection: 'column', gap: '8px' } });
    searchForm.addEventListener('submit', (ev) => { ev.preventDefault(); findOnline(results, fTitle.value.trim(), fArtist.value.trim()); });
    refs.preview = R.el('div', null, null, { style: { display: 'flex', flexDirection: 'column', gap: '8px' }, 'aria-live': 'off' });
    const side = R.el('aside', 'editor-side', [
      R.el('section', 'panel-card', [R.el('div', 'section-head', [R.el('h2', null, 'Find lyrics online'), R.el('span', 'muted', 'LrcLib')]), searchForm, results]),
      R.el('section', 'panel-card preview-card', [R.el('h2', null, 'Live preview'), refs.preview, R.el('p', 'muted', 'Saved lyrics are stored on the server and show in every Resona player.', { style: { fontSize: '12px' } })]),
    ]);
    v.append(R.el('div', 'editor', [head, R.el('div', 'editor-body', [linesCol, side])]));

    renderLines(); renderDirty(); renderPlayButton(); highlight(Player.positionMs(), true);
    e.cleanup.push(Player.on('time', (ms) => highlight(ms)));
    e.cleanup.push(Player.on('state', renderPlayButton));
    document.addEventListener('keydown', onKey);
    e.cleanup.push(() => document.removeEventListener('keydown', onKey));
    window.addEventListener('beforeunload', onBeforeUnload);
    e.cleanup.push(() => window.removeEventListener('beforeunload', onBeforeUnload));
    if ((opts && opts.find) || !e.lines.length) findOnline(results, fTitle.value.trim(), fArtist.value.trim());
  }

  function onBeforeUnload(ev) { if (e.dirty) { ev.preventDefault(); ev.returnValue = ''; } }

  function onKey(ev) {
    if (!e.active || document.querySelector('dialog[open]')) return;
    const tag = (ev.target && ev.target.tagName) || '';
    const inLine = ev.target && ev.target.classList && ev.target.classList.contains('line-text');
    const inOther = /INPUT|TEXTAREA|SELECT/.test(tag) && !inLine;
    const mod = ev.ctrlKey || ev.metaKey;
    if (mod && ev.key.toLowerCase() === 's') { ev.preventDefault(); save(); return; }
    if (inOther) return;
    if (mod && ev.key.toLowerCase() === 'z' && !inLine) { ev.preventDefault(); undo(); return; }
    if (ev.key === 'Enter' && ev.shiftKey) { ev.preventDefault(); addLine(); return; }
    if (ev.key === 'Enter') { ev.preventDefault(); stampAndNext(); return; }
    if (ev.key === 'ArrowDown') { ev.preventDefault(); select(e.sel + 1, inLine); return; }
    if (ev.key === 'ArrowUp') { ev.preventDefault(); select(e.sel - 1, inLine); return; }
    if (inLine) return;
    if (ev.code === 'Space') { ev.preventDefault(); Player.toggle(); return; }
    if (ev.key === '[') { ev.preventDefault(); nudge(-100); return; }
    if (ev.key === ']') { ev.preventDefault(); nudge(100); }
  }

  /** Leaves the editor. Returns false when the user chose to stay because of unsaved changes. */
  function leave(force) {
    if (!e.active) return true;
    if (!force && e.dirty && !window.confirm('Leave the lyrics editor? Your unsaved changes will be lost.')) return false;
    e.cleanup.forEach((f) => f()); e.cleanup = [];
    e.active = false; e.dirty = false; refs = {}; e.nodes = [];
    const m = Player.media(); if (m) m.playbackRate = 1;
    return true;
  }

  return { open, leave, isActive: () => e.active, isDirty: () => e.dirty };
})();
