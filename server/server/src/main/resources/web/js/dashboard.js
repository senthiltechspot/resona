/* Admin dashboard: overview, library health, uploads & imports, analytics, users, sessions, activity, settings, account. */
(() => {
  const R = RESONA;
  const $ = (id) => document.getElementById(id);
  const mainEl = () => $('dashMain');
  const AVATAR_COLORS = ['#2FD67B', '#E0A458', '#D77A8F', '#7E8BC4', '#6EE7B7'];
  const avatarColor = (name) => AVATAR_COLORS[R.artworkGradientIndex(name) % AVATAR_COLORS.length];

  const SECTIONS = [
    { id: 'overview', label: 'Overview', icon: 'gauge', admin: true },
    { id: 'library', label: 'Library', icon: 'music', admin: true },
    { id: 'uploads', label: 'Uploads & imports', icon: 'upload', admin: true },
    { id: 'analytics', label: 'Analytics', icon: 'chart', admin: true },
    { id: 'users', label: 'Users', icon: 'users', admin: true },
    { id: 'sessions', label: 'Sessions & devices', icon: 'devices', admin: true },
    { id: 'activity', label: 'Activity', icon: 'activity', admin: true },
    { id: 'settings', label: 'Server settings', icon: 'settings', admin: true },
    { id: 'account', label: 'My account', icon: 'edit', admin: false },
  ];

  let timers = [];
  function stopTimers() { timers.forEach(clearInterval); timers = []; }
  const isAdmin = () => { const u = R.user(); return !!u && u.role === 'admin'; };

  function pageHead(title, sub, actions) {
    return R.el('div', 'page-head', [
      R.el('div', null, [R.el('h1', null, title), sub ? R.el('div', 'page-sub', sub) : null]),
      actions && actions.length ? R.el('div', 'actions', actions) : null,
    ]);
  }
  /** Placeholder stat tiles and cards while a section loads. */
  function skeletonDash() {
    return R.el('div', 'skeleton-dash', [
      R.el('div', 'stats', Array.from({ length: 6 }, () => R.el('div', 'stat', [R.el('div', 'skeleton line short'), R.el('div', 'skeleton big'), R.el('div', 'skeleton line')]))),
      R.el('div', 'cards', Array.from({ length: 2 }, () => R.el('div', 'dcard', [R.el('div', 'skeleton line short'), R.el('div', 'skeleton block')]))),
    ]);
  }
  const card = (title, link, children) => R.el('section', 'dcard', [R.el('div', 'dcard-head', [R.el('h2', null, title), link]), children]);
  const pct = (a, b) => (b ? Math.round((a / b) * 100) : 0);
  function bar(value, thin) { return R.el('div', 'bar' + (thin ? ' thin' : ''), R.el('span', null, null, { style: { width: Math.max(0, Math.min(100, value)) + '%' } })); }
  function kv(k, v, cls) { return R.el('div', 'kv', [R.el('span', null, k), R.el('span', cls || null, v)]); }
  function failed(container, res) { R.clear(container); container.append(R.el('div', 'empty', [R.el('h3', null, 'Couldn’t load this'), R.el('p', null, R.errorOf(res, 'The server didn’t answer.'))])); }

  // --- jobs (shared by overview and library) ---------------------------------------------------
  async function startJob(kind, trackIds) {
    const res = await R.post('/api/admin/jobs/' + kind, trackIds && trackIds.length ? { trackIds } : {});
    if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t start that job'), true); return false; }
    if (res.data && res.data.started === false) { R.toast(res.data.message || 'Nothing to do'); return false; }
    R.toast(kind === 'lyrics' ? 'Looking up lyrics in the background' : 'Looking up artwork in the background');
    return true;
  }
  function jobView(j) {
    const done = j.total ? pct(j.processed, j.total) : 100;
    const stateLabel = { running: 'Running', done: 'Done', failed: 'Failed', cancelled: 'Stopped' }[j.state] || j.state;
    const detail = j.state === 'running' ? j.processed + ' of ' + j.total + ' · ' + j.succeeded + ' found' : (j.message || '');
    const cancel = j.state === 'running' ? R.el('button', 'btn tiny ghost', 'Stop', { type: 'button', onclick: async () => { await R.post('/api/admin/jobs/' + encodeURIComponent(j.id) + '/cancel'); } }) : null;
    return R.el('div', 'job', [
      R.el('div', 'job-top', [R.el('strong', null, j.title), R.el('span', 'job-state ' + j.state, stateLabel)]),
      bar(done, true),
      R.el('div', 'job-detail', [R.el('span', null, detail), R.el('span', null, [j.finishedAtMs ? R.timeAgo(j.finishedAtMs) : R.timeAgo(j.startedAtMs), cancel ? ' ' : null, cancel])]),
    ]);
  }

  // --- overview --------------------------------------------------------------------------------
  async function overview() {
    const m = R.clear(mainEl());
    const rescan = R.el('button', 'btn primary', [R.icon('refresh', 'sm'), 'Rescan library'], { type: 'button' });
    rescan.addEventListener('click', async () => {
      rescan.disabled = true; rescan.lastChild.textContent = 'Scanning…';
      const res = await R.post('/api/admin/rescan');
      rescan.disabled = false; rescan.lastChild.textContent = 'Rescan library';
      if (!res.ok) { R.toast(R.errorOf(res, 'Scan failed'), true); return; }
      R.toast('Scan finished: ' + res.data.tracks + ' songs');
      overview();
    });
    const title = R.el('h1', null, 'Overview');
    const sub = R.el('div', 'page-sub', 'Loading…');
    const head = R.el('div', 'page-head', [
      R.el('div', null, [R.el('div', null, [title], { style: { display: 'flex', alignItems: 'center', gap: '12px', flexWrap: 'wrap' } }), sub]),
      R.el('div', 'actions', [R.el('a', 'btn ghost', [R.icon('upload', 'sm'), 'Upload music'], { href: '#/uploads' }), rescan]),
    ]);
    m.append(head);
    const body = R.el('div', null, null, { style: { display: 'flex', flexDirection: 'column', gap: '20px' } });
    m.append(body);
    const sk = skeletonDash(); body.append(sk);
    const [ov, jobs, act] = await Promise.all([R.get('/api/admin/overview'), R.get('/api/admin/jobs'), R.get('/api/admin/activity?limit=6')]);
    sk.remove();
    if (!ov.ok) { failed(body, ov); return; }
    const o = ov.data; const lib = o.library; const srv = o.server;
    sub.textContent = 'Version ' + srv.version + ' · running since ' + R.fmtDateTime(srv.startedAtMs);
    title.after(R.el('span', 'online', [R.el('span', 'dot'), 'Online']));

    const stat = (label, value, hint) => R.el('div', 'stat', [R.el('span', 'stat-label', label), R.el('span', 'stat-value', value), R.el('span', 'stat-hint', hint || ' ')]);
    body.append(R.el('div', 'stats', [
      stat('Songs', lib.tracks.toLocaleString(), lib.addedLast7Days ? '+' + lib.addedLast7Days + ' this week' : 'Nothing new this week'),
      stat('Albums', lib.albums.toLocaleString()),
      stat('Artists', lib.artists.toLocaleString()),
      stat('Videos', lib.videos.toLocaleString(), 'MP4 · WebM · MKV'),
      stat('Library size', R.fmtBytes(lib.totalBytes), 'Uploads ' + R.fmtBytes(lib.uploadsBytes)),
      stat('Users', String(o.users.total), o.users.activeUsers + ' signed in · ' + o.users.admins + (o.users.admins === 1 ? ' admin' : ' admins')),
    ]));

    const missingLyrics = lib.tracks - lib.withLyrics;
    const missingArt = lib.tracks - lib.withArtwork;
    const health = card('Library health', R.el('a', null, 'Open library →', { href: '#/library' }), [
      healthRow('Lyrics', lib.withLyrics, lib.tracks),
      healthRow('Synced lyrics', lib.withSyncedLyrics, lib.tracks),
      healthRow('Artwork', lib.withArtwork, lib.tracks),
      R.el('div', 'btn-row', [
        missingLyrics ? R.el('button', 'btn light small', 'Fetch ' + missingLyrics + ' missing lyrics', { type: 'button', onclick: async () => { if (await startJob('lyrics')) overview(); } }) : R.el('span', 'status ok', [R.icon('check', 'sm'), 'Every song has lyrics']),
        missingArt ? R.el('button', 'btn small', 'Find ' + missingArt + ' missing covers', { type: 'button', onclick: async () => { if (await startJob('artwork')) overview(); } }) : null,
      ]),
    ]);
    const jobsBox = R.el('div', null, null, { style: { display: 'flex', flexDirection: 'column', gap: '10px' } });
    const drawJobs = (list) => {
      R.clear(jobsBox);
      if (!list.length) jobsBox.append(R.el('p', null, 'No background jobs yet. Bulk lyric and artwork lookups show up here.'));
      list.slice(0, 4).forEach((j) => jobsBox.append(jobView(j)));
    };
    drawJobs(jobs.ok ? jobs.data : []);
    if (jobs.ok && jobs.data.some((j) => j.state === 'running')) {
      timers.push(setInterval(async () => { const r = await R.get('/api/admin/jobs'); if (r.ok) { drawJobs(r.data); if (!r.data.some((j) => j.state === 'running')) stopTimers(); } }, 2000));
    }
    const scan = o.scan;
    const roots = card('Library folders', R.el('a', null, 'Settings →', { href: '#/settings' }), [
      R.el('p', null, scan.running ? 'Scanning now…' : scan.lastAtMs ? 'Last scan ' + R.timeAgo(scan.lastAtMs) + ' · took ' + ((scan.lastDurationMs || 0) / 1000).toFixed(1) + ' s · ' + scan.lastTrackCount + ' songs' : 'Not scanned yet'),
      ...scan.roots.map((r) => R.el('div', 'root', [
        R.icon(r.kind === 'webdav' ? 'link' : r.kind === 'uploads' ? 'upload' : 'folder'),
        R.el('div', 'ellipsis', [R.el('div', 'root-path ellipsis', r.label), R.el('div', 'root-sub', r.tracks + ' songs' + (r.available === false ? ' · folder not found' : ''))], { style: { flex: '1' } }),
        R.el('span', 'badge', r.kind === 'uploads' ? 'Uploads' : r.kind === 'webdav' ? 'WebDAV' : 'Folder'),
      ])),
    ]);
    const feed = R.el('div', 'feed');
    (act.ok ? act.data : []).forEach((a) => feed.append(feedItem(a)));
    if (!feed.childNodes.length) feed.append(R.el('p', null, 'Nothing has happened yet.'));
    const system = card('System', null, [
      kv('Version', srv.version), kv('Listening on', srv.host + ':' + srv.port), kv('Data folder', srv.dataDir),
      kv('yt-dlp', srv.ytDlp ? 'Installed' : 'Not found', srv.ytDlp ? 'yes' : 'no'),
      kv('ffmpeg', srv.ffmpeg ? 'Installed' : 'Not found', srv.ffmpeg ? 'yes' : 'no'),
      kv('Online lookups', (srv.lookups || []).join(', ')),
    ]);
    body.append(R.el('div', 'cards', [health, card('Background jobs', null, jobsBox), roots, card('Recent activity', R.el('a', null, 'View all', { href: '#/activity' }), feed), system]));
  }
  function healthRow(label, have, total) {
    return R.el('div', 'health-row', [R.el('div', 'line', [R.el('span', null, label), R.el('span', null, have.toLocaleString() + ' of ' + total.toLocaleString() + ' · ' + pct(have, total) + '%')]), bar(pct(have, total))]);
  }
  function feedItem(a) {
    const dotCls = a.level === 'error' ? 'error' : a.level === 'warn' ? 'warn' : a.kind === 'lyrics' || a.kind === 'library' ? 'lyrics' : 'info';
    const text = (a.actor ? a.actor + ': ' : '') + a.message;
    return R.el('div', 'feed-item', [R.el('span', 'dot ' + dotCls), R.el('div', null, [R.el('div', null, text), R.el('div', 'feed-meta', R.timeAgo(a.atMs) + ' · ' + a.kind)])]);
  }

  // --- library ---------------------------------------------------------------------------------
  const libState = { filter: 'missing-lyrics', q: '', offset: 0, selected: new Set() };
  async function library() {
    const m = R.clear(mainEl());
    const head = pageHead('Library', null, []);
    m.append(head);
    const counts = R.el('div', 'chips');
    const search = R.el('input', null, null, { type: 'search', placeholder: 'Filter songs', 'aria-label': 'Filter songs', value: libState.q });
    const toolbar = R.el('div', 'toolbar', [counts, R.el('label', 'pill-input', [R.icon('search', 'sm'), search])]);
    const selBar = R.el('div', 'selection-bar hidden');
    const tableBox = R.el('div', 'table-wrap');
    const pager = R.el('div', 'pager');
    const panel = R.el('section', 'dcard', [toolbar, selBar, tableBox, pager]);
    m.append(panel);
    const PAGE = 100;

    async function draw() {
      if (!tableBox.firstChild) tableBox.append(R.skeletonRows(10));
      const res = await R.get('/api/admin/library?filter=' + libState.filter + '&q=' + encodeURIComponent(libState.q) + '&offset=' + libState.offset + '&limit=' + PAGE);
      if (!res.ok) { failed(tableBox, res); return; }
      const d = res.data;
      R.clear(head);
      head.append(R.el('div', null, [R.el('h1', null, ['Library ', R.el('span', 'muted', d.counts.all.toLocaleString() + ' songs')])]));
      const actions = R.el('div', 'actions', [
        R.el('button', 'btn', [R.icon('refresh', 'sm'), 'Rescan'], { type: 'button', onclick: async (e) => { const b = e.currentTarget; b.disabled = true; const r = await R.post('/api/admin/rescan'); b.disabled = false; R.toast(r.ok ? 'Scan finished: ' + r.data.tracks + ' songs' : R.errorOf(r, 'Scan failed'), !r.ok); draw(); } }),
        d.counts['missing-lyrics'] ? R.el('button', 'btn primary', 'Fetch lyrics for ' + d.counts['missing-lyrics'] + ' songs', { type: 'button', onclick: () => startJob('lyrics') }) : null,
      ]);
      head.append(actions);
      R.clear(counts);
      for (const [id, label] of [['all', 'All'], ['missing-lyrics', 'Missing lyrics'], ['plain-only', 'Plain lyrics only'], ['missing-artwork', 'Missing artwork'], ['videos', 'Videos']]) {
        counts.append(R.el('button', 'chip' + (libState.filter === id ? ' active' : ''), label + ' · ' + d.counts[id].toLocaleString(), { type: 'button', onclick: () => { libState.filter = id; libState.offset = 0; libState.selected.clear(); draw(); } }));
      }
      R.clear(tableBox);
      if (!d.items.length) {
        tableBox.append(R.el('div', 'empty', [R.icon('check', 'lg'), R.el('h3', null, libState.q ? 'No songs match' : 'Nothing here'), R.el('p', null, libState.filter === 'all' ? 'Upload music or rescan to fill your library.' : 'Every song passes this check.')]));
        R.clear(pager); renderSel(); return;
      }
      const all = R.el('input', null, null, { type: 'checkbox', 'aria-label': 'Select all on this page' });
      all.checked = d.items.every((t) => libState.selected.has(t.id));
      all.addEventListener('change', () => { d.items.forEach((t) => (all.checked ? libState.selected.add(t.id) : libState.selected.delete(t.id))); draw(); });
      const table = R.el('table', 'list', [
        R.el('thead', null, R.el('tr', null, [R.el('th', null, all), R.el('th', null, 'Song'), R.el('th', null, 'Album'), R.el('th', null, 'Format'), R.el('th', null, 'Lyrics'), R.el('th', null, 'Artwork'), R.el('th', null, 'Added'), R.el('th', 'actions-td', R.el('span', 'sr-only', 'Actions'))])),
      ]);
      const tbody = R.el('tbody');
      for (const t of d.items) {
        const cb = R.el('input', null, null, { type: 'checkbox', 'aria-label': 'Select ' + t.title });
        cb.checked = libState.selected.has(t.id);
        cb.addEventListener('change', () => { cb.checked ? libState.selected.add(t.id) : libState.selected.delete(t.id); renderSel(); });
        const ly = t.lyrics;
        tbody.append(R.el('tr', null, [
          R.el('td', null, cb),
          R.el('td', 'song-td', R.el('div', 'song-cell', [R.trackArt(t), R.el('div', 'ellipsis', [R.el('div', 'song-title ellipsis', t.title, { title: t.title }), R.el('div', 'song-sub ellipsis', t.artistName)])])),
          R.el('td', 'muted ellipsis', t.albumTitle || '—', { style: { maxWidth: '220px' } }),
          R.el('td', null, R.el('span', 'badge', R.formatOf(t))),
          R.el('td', null, R.el('span', 'status ' + (ly === 'none' ? 'bad' : ly), ly === 'synced' ? 'Synced' : ly === 'plain' ? 'Plain' : 'Missing')),
          R.el('td', null, t.hasArtwork ? R.el('span', 'muted', 'Yes') : R.el('span', 'status bad', 'Missing')),
          R.el('td', 'muted', R.fmtDate(t.addedAtMs)),
          R.el('td', 'actions-td', R.el('div', 'row-actions', [
            R.el('button', 'btn tiny ghost', [R.icon('edit', 'sm'), R.el('span', 'lbl', 'Details')], { type: 'button', title: 'Edit title, artist, album and year', 'aria-label': 'Edit details of ' + t.title, onclick: () => editDetails(t, draw) }),
            R.el('button', 'btn tiny ghost', [R.icon('music', 'sm'), R.el('span', 'lbl', 'Artwork')], { type: 'button', title: 'Search or upload artwork', 'aria-label': 'Change artwork of ' + t.title, onclick: () => artworkPicker(t, draw) }),
            R.el('a', 'btn tiny ghost', [R.icon('lyrics', 'sm'), R.el('span', 'lbl', 'Lyrics')], { 'aria-label': 'Edit lyrics of ' + t.title, href: '/#/lyrics/' + encodeURIComponent(t.id), title: 'Edit lyrics' }),
          ])),
        ]));
      }
      table.append(tbody);
      tableBox.append(table);
      R.clear(pager);
      const from = libState.offset + 1; const to = libState.offset + d.items.length;
      pager.append(R.el('span', null, from + '–' + to + ' of ' + d.total.toLocaleString()), R.el('div', 'btn-row', [
        R.el('button', 'btn tiny', 'Previous', { type: 'button', disabled: libState.offset === 0, onclick: () => { libState.offset = Math.max(0, libState.offset - PAGE); draw(); } }),
        R.el('button', 'btn tiny', 'Next', { type: 'button', disabled: to >= d.total, onclick: () => { libState.offset += PAGE; draw(); } }),
      ]));
      renderSel();
    }
    function renderSel() {
      const n = libState.selected.size;
      selBar.classList.toggle('hidden', !n);
      R.clear(selBar);
      if (!n) return;
      const ids = Array.from(libState.selected);
      selBar.append(
        R.el('strong', null, n + ' selected'),
        R.el('button', 'btn light tiny', 'Fetch lyrics', { type: 'button', onclick: () => startJob('lyrics', ids) }),
        R.el('button', 'btn tiny', 'Find artwork', { type: 'button', onclick: () => startJob('artwork', ids) }),
        R.el('span', 'spacer'),
        R.el('button', 'btn ghost tiny', 'Clear', { type: 'button', onclick: () => { libState.selected.clear(); draw(); } }),
      );
    }
    search.addEventListener('input', R.debounce(() => { libState.q = search.value.trim(); libState.offset = 0; draw(); }, 250));
    draw();
  }

  // --- track details & artwork dialogs --------------------------------------------------------
  function openModal(title, wide) {
    const d = R.el('dialog', 'modal' + (wide ? ' wide' : ''));
    const body = R.el('div', 'modal-body');
    const close = R.iconButton('close', 'Close', () => d.close(), 'modal-close');
    body.append(R.el('div', 'modal-head', [R.el('h2', null, title), close]));
    d.append(body);
    d.addEventListener('close', () => setTimeout(() => d.remove(), 0));
    document.body.append(d);
    d.showModal();
    return { d, body };
  }

  /** Edit what the library shows for a song. The media file is never changed. */
  async function editDetails(t, onSaved) {
    const { d, body } = openModal('Edit details');
    const loading = R.el('div', 'skeleton-stack', [R.el('div', 'skeleton line'), R.el('div', 'skeleton line'), R.el('div', 'skeleton line short')]);
    body.append(loading);
    const res = await R.get('/api/tracks/details?trackId=' + encodeURIComponent(t.id));
    loading.remove();
    if (!res.ok) { body.append(R.el('p', 'error', R.errorOf(res, 'Couldn’t load this song'))); return; }
    const cur = res.data;
    const field = (label, value, attrs) => { const i = R.el('input', null, null, Object.assign({ value: value == null ? '' : String(value) }, attrs || {})); return [R.el('label', 'field', [label, i]), i]; };
    const [fTitle, iTitle] = field('Title', cur.title, { required: true, maxlength: '300' });
    const [fArtist, iArtist] = field('Artist', cur.artistName === 'Unknown artist' ? '' : cur.artistName, { placeholder: 'Unknown artist', maxlength: '300' });
    const [fAlbum, iAlbum] = field('Album', cur.albumTitle, { placeholder: 'No album', maxlength: '300' });
    const [fYear, iYear] = field('Year', cur.year, { inputmode: 'numeric', placeholder: 'e.g. 2024', maxlength: '4', pattern: '[0-9]{4}' });
    const err = R.el('p', 'error', null, { role: 'alert' });
    const form = R.el('form', 'edit-form', [
      R.el('p', 'muted', ['Changes how this ' + (R.isVideo(cur) ? 'video' : 'song') + ' appears everywhere. The file itself isn’t changed, and your edits are kept when the library is rescanned.']),
      fTitle, R.el('div', 'two-col', [fArtist, fAlbum]), R.el('div', 'two-col', [fYear, R.el('div', 'field file-path', ['File', R.el('span', 'ellipsis', cur.path.split(/[\\/]/).pop(), { title: cur.path })])]),
      err,
    ]);
    const reset = cur.edited ? R.el('button', 'btn ghost', 'Restore file’s details', { type: 'button' }) : null;
    const save = R.el('button', 'btn primary', 'Save', { type: 'submit' });
    form.append(R.el('div', 'modal-actions', [reset, R.el('span', 'spacer'), R.el('button', 'btn ghost', 'Cancel', { type: 'button', onclick: () => d.close() }), save]));
    body.append(form);
    iTitle.focus(); iTitle.select();
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      err.textContent = '';
      if (!iTitle.value.trim()) { err.textContent = 'A title is required.'; iTitle.focus(); return; }
      save.disabled = true; save.textContent = 'Saving…';
      const r = await R.put('/api/tracks/details?trackId=' + encodeURIComponent(t.id), { title: iTitle.value, artistName: iArtist.value, albumTitle: iAlbum.value, year: iYear.value.trim() || null });
      save.disabled = false; save.textContent = 'Save';
      if (!r.ok) { err.textContent = R.errorOf(r, 'Couldn’t save'); return; }
      d.close(); R.toast('Saved “' + r.data.title + '”'); onSaved && onSaved();
    });
    if (reset) reset.addEventListener('click', async () => {
      reset.disabled = true;
      const r = await R.del('/api/tracks/details?trackId=' + encodeURIComponent(t.id));
      if (!r.ok) { reset.disabled = false; err.textContent = R.errorOf(r, 'Couldn’t restore'); return; }
      d.close(); R.toast('Restored the file’s details'); onSaved && onSaved();
    });
  }

  /** Search album covers and YouTube, upload an image, or capture a video frame. */
  async function artworkPicker(t, onSaved) {
    const { d, body } = openModal('Artwork', true);
    const isVid = R.isVideo(t);
    const preview = R.el('div', 'art-current', [R.artwork(t.title, t.hasArtwork ? R.artUrl(t) + '&v=' + Date.now() : null, null, { eager: true })]);
    const iTitle = R.el('input', null, null, { value: t.title, 'aria-label': 'Title' });
    const iArtist = R.el('input', null, null, { value: t.artistName === 'Unknown artist' ? '' : t.artistName, placeholder: 'Artist', 'aria-label': 'Artist' });
    const searchBtn = R.el('button', 'btn light', [R.icon('search', 'sm'), 'Search'], { type: 'submit' });
    const file = R.el('input', null, null, { type: 'file', accept: 'image/jpeg,image/png', hidden: true });
    const uploadBtn = R.el('button', 'btn ghost small', [R.icon('upload', 'sm'), 'Upload image'], { type: 'button', onclick: () => file.click() });
    const frameBtn = isVid ? R.el('button', 'btn ghost small', [R.icon('video', 'sm'), 'Use a video frame'], { type: 'button' }) : null;
    const removeBtn = t.hasArtwork ? R.el('button', 'btn ghost small', [R.icon('trash', 'sm'), 'Remove'], { type: 'button' }) : null;
    const results = R.el('div', 'art-results');
    const status = R.el('p', 'muted art-status', null, { role: 'status' });
    body.append(
      R.el('div', 'art-top', [preview, R.el('div', 'art-top-text', [
        R.el('div', 'song-title ellipsis', t.title), R.el('div', 'song-sub ellipsis', t.artistName),
        R.el('div', 'btn-row', [uploadBtn, frameBtn, removeBtn]), file,
      ])]),
      R.el('form', 'art-search', [R.el('label', 'pill-input', [R.icon('music', 'sm'), iTitle]), R.el('label', 'pill-input', [R.icon('users', 'sm'), iArtist]), searchBtn], { onsubmit: (e) => { e.preventDefault(); search(); } }),
      status, results,
    );
    const done = (msg) => { d.close(); R.toast(msg); onSaved && onSaved(); };
    async function save(blob) {
      const r = await R.request('PUT', '/api/thumbnails?trackId=' + encodeURIComponent(t.id), blob, true);
      if (r.ok) done('Artwork updated'); else R.toast(R.errorOf(r, 'Couldn’t save that image'), true);
    }
    file.addEventListener('change', () => {
      const f = file.files && file.files[0];
      if (!f) return;
      if (f.size > 2 * 1024 * 1024) { R.toast('Pick an image under 2 MB', true); return; }
      save(f);
    });
    if (frameBtn) frameBtn.addEventListener('click', async () => {
      frameBtn.disabled = true; frameBtn.lastChild.textContent = 'Capturing…';
      const blob = await R.grabFrame(t);
      frameBtn.disabled = false; frameBtn.lastChild.textContent = 'Use a video frame';
      if (blob) save(blob); else R.toast('Couldn’t read a frame from this video', true);
    });
    if (removeBtn) removeBtn.addEventListener('click', async () => {
      const r = await R.del('/api/thumbnails?trackId=' + encodeURIComponent(t.id));
      if (r.ok) done(r.data.embedded ? 'Back to the file’s own artwork' : 'Artwork removed'); else R.toast(R.errorOf(r, 'Couldn’t remove it'), true);
    });
    let searchSeq = 0;
    async function search() {
      const seq = ++searchSeq;
      R.clear(results);
      status.textContent = '';
      for (let i = 0; i < 8; i++) results.append(R.el('div', 'art-cand skeleton-card', [R.el('div', 'skeleton art-sq'), R.el('div', 'skeleton line'), R.el('div', 'skeleton line short')]));
      const q = '?trackId=' + encodeURIComponent(t.id) + '&title=' + encodeURIComponent(iTitle.value.trim()) + '&artist=' + encodeURIComponent(iArtist.value.trim());
      const r = await R.get('/api/artwork/search' + q);
      if (seq !== searchSeq || !d.open) return; // a newer search replaced this one
      R.clear(results);
      if (!r.ok) { status.textContent = R.errorOf(r, 'Search failed'); return; }
      if (!r.data.length) { status.textContent = 'Nothing found. Try a shorter title, or upload an image.'; return; }
      status.textContent = 'Pick one to use it. Covers come from MusicBrainz and the Cover Art Archive' + (r.data.some((c) => c.source === 'youtube') ? '; video thumbnails from YouTube.' : '.');
      r.data.forEach((c, i) => {
        const img = R.el('img', null, null, { alt: '', loading: 'lazy', decoding: 'async', src: '/api/artwork/preview?source=' + c.source + '&id=' + encodeURIComponent(c.id) + '&mt=' + encodeURIComponent(R.mediaToken()) });
        const sq = R.el('div', 'art-sq skeleton', img);
        img.addEventListener('load', () => sq.classList.remove('skeleton'), { once: true });
        const btn = R.el('button', 'art-cand' + (c.source === 'youtube' ? ' wide' : ''), [
          sq,
          R.el('div', 'art-cand-title ellipsis', c.title, { title: c.title }),
          R.el('div', 'art-cand-sub ellipsis', c.subtitle || (c.source === 'youtube' ? 'YouTube' : 'Album cover')),
        ], { type: 'button', style: { animationDelay: (i * 30) + 'ms' } });
        img.addEventListener('error', () => btn.remove(), { once: true }); // no cover for this release
        btn.addEventListener('click', async () => {
          results.querySelectorAll('.art-cand').forEach((b) => (b.disabled = true));
          btn.classList.add('busy');
          const a = await R.post('/api/artwork/apply', { trackId: t.id, source: c.source, id: c.id });
          results.querySelectorAll('.art-cand').forEach((b) => (b.disabled = false));
          btn.classList.remove('busy');
          if (a.ok) done('Artwork updated'); else R.toast(R.errorOf(a, 'Couldn’t use that image'), true);
        });
        results.append(btn);
      });
    }
    search();
  }

  // --- uploads & imports -----------------------------------------------------------------------
  const ACCEPT = '.mp3,.m4a,.m4b,.mp4,.aac,.flac,.wav,.ogg,.oga,.opus,.aiff,.aif,.wma,.ape,.wv,.webm,.mkv,.alac,.mpc,.dsf,.dff';
  async function uploads() {
    const m = R.clear(mainEl());
    m.append(pageHead('Uploads & imports', 'Add files to the server. They land in the uploads folder and are scanned straight away.'));
    const input = R.el('input', 'sr-only', null, { type: 'file', multiple: true, accept: ACCEPT, id: 'fileInput' });
    const list = R.el('div', 'uploads');
    const drop = R.el('div', 'dropzone', [
      R.icon('upload'), R.el('strong', null, 'Drop music or video files here'),
      R.el('small', null, 'MP3, FLAC, M4A, OGG, OPUS, WAV, MP4, MKV, WebM and more'),
      R.el('label', 'btn light', ['Choose files', input], { for: 'fileInput' }),
    ]);
    const send = async (files) => {
      for (const file of files) {
        const fillBar = R.el('span', null, null, { style: { width: '0%' } });
        const status = R.el('span', 'muted', 'Waiting…');
        const row = R.el('div', 'upload-row', [R.el('div', 'line', [R.el('span', 'ellipsis', file.name), status]), R.el('div', 'bar thin', fillBar)]);
        list.prepend(row);
        status.textContent = '0%';
        const res = await R.upload('/api/tracks/upload?file=' + encodeURIComponent(file.name), file, (p) => { fillBar.style.width = Math.round(p * 100) + '%'; status.textContent = Math.round(p * 100) + '%'; });
        if (res.ok) { fillBar.style.width = '100%'; status.textContent = 'Added'; status.className = 'status ok'; }
        else { status.textContent = R.errorOf(res, 'Upload failed'); status.className = 'err'; }
      }
    };
    input.addEventListener('change', () => { send(Array.from(input.files || [])); input.value = ''; });
    drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
    drop.addEventListener('dragleave', () => drop.classList.remove('over'));
    drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); send(Array.from(e.dataTransfer.files || [])); });

    let format = 'audio';
    const seg = R.el('div', 'seg', [['audio', 'Music only (MP3)'], ['video', 'Video + music (one MP4)']].map(([id, label]) => R.el('button', id === format ? 'active' : '', label, { type: 'button', onclick: (e) => { format = id; seg.querySelectorAll('button').forEach((b) => b.classList.toggle('active', b === e.currentTarget)); } })));
    const url = R.el('input', null, null, { type: 'text', inputmode: 'url', autocomplete: 'off', spellcheck: 'false', placeholder: 'YouTube, Dailymotion, SoundCloud, a file link or magnet:…', 'aria-label': 'Link', required: true });
    const jobsBox = R.el('div', 'uploads import-jobs');
    const go = R.el('button', 'btn primary', 'Import', { type: 'submit' });
    const hint = R.el('p', 'muted import-hint');
    const describe = () => {
      const v = url.value.trim().toLowerCase();
      hint.textContent = !v ? 'Video and music sites download with yt-dlp; links straight to a file download as they are; magnet links need aria2 on the server.'
        : v.startsWith('magnet:') ? 'Magnet link: every audio and video file in the torrent is added.'
        : /\.(mp3|m4a|aac|flac|wav|ogg|opus|mp4|m4v|mkv|webm|mov)(\?|#|$)/.test(v) ? 'Direct file: downloaded as it is.'
        : 'Page on a video or music site: downloaded with yt-dlp in the format you pick.';
      seg.classList.toggle('hidden', v.startsWith('magnet:') || /\.(mp3|m4a|aac|flac|wav|ogg|opus|mp4|m4v|mkv|webm|mov)(\?|#|$)/.test(v));
    };
    url.addEventListener('input', describe);
    const form = R.el('form', 'import-form', [
      R.el('label', 'field', ['Link', url]), seg, go, hint,
      R.el('p', 'muted', 'Only import media you have the right to keep. DRM services such as Spotify or Apple Music can’t be downloaded.', { style: { fontSize: '12px' } }),
    ]);
    const jobRow = (j) => {
      const pct = j.progress == null ? null : Math.round(j.progress * 100);
      const state = j.state === 'done' ? R.el('span', 'status ok', j.message || 'Added')
        : j.state === 'error' ? R.el('span', 'err', j.message || 'Failed')
        : j.state === 'cancelled' ? R.el('span', 'muted', 'Cancelled')
        : R.el('span', 'muted', j.state === 'queued' ? 'Waiting…' : (pct == null ? 'Starting…' : pct + '%'));
      const active = j.state === 'queued' || j.state === 'running';
      const icon = j.source === 'magnet' ? 'link' : j.source === 'direct' ? 'download' : 'video';
      return R.el('div', 'upload-row import-job' + (active ? ' active' : ''), [
        R.el('div', 'line', [
          R.el('span', 'ellipsis job-label', [R.icon(icon, 'sm'), j.label], { title: j.label }),
          R.el('span', 'job-right', [state, R.iconButton('close', active ? 'Cancel import' : 'Clear', async () => { await R.del('/api/imports/' + j.id); refresh(); }, 'tiny')]),
        ]),
        active ? R.el('div', 'bar thin' + (pct == null ? ' indeterminate' : ''), R.el('span', null, null, { style: { width: (pct == null ? 30 : pct) + '%' } })) : null,
        active && j.detail ? R.el('div', 'muted job-detail ellipsis', j.detail) : null,
        j.state === 'done' && j.files.length ? R.el('div', 'muted job-detail ellipsis', j.files.join(', ')) : null,
      ]);
    };
    // Rows are kept per job and only rebuilt when the job's state changes; while it runs, just the
    // bar, percentage and detail line update, so the list doesn't flicker on every poll.
    const rows = new Map();
    const patchRow = (row, j) => {
      const pct = j.progress == null ? null : Math.round(j.progress * 100);
      const bar = row.querySelector('.bar');
      if (bar) {
        bar.classList.toggle('indeterminate', pct == null);
        bar.firstChild.style.width = (pct == null ? 30 : pct) + '%';
      }
      const label = row.querySelector('.job-right > span');
      if (label && j.state === 'running') label.textContent = pct == null ? 'Starting…' : pct + '%';
      let detail = row.querySelector('.job-detail');
      if (j.detail) {
        if (!detail) { detail = R.el('div', 'muted job-detail ellipsis'); row.append(detail); }
        detail.textContent = j.detail;
      } else if (detail) detail.remove();
    };
    let timer = null; let mounted = false;
    async function refresh() {
      const r = await R.get('/api/imports');
      if (!r.ok) return null;
      if (mounted && !document.body.contains(jobsBox)) return null; // left the page
      const seen = new Set();
      let prev = null;
      r.data.jobs.forEach((j) => {
        seen.add(j.id);
        const known = rows.get(j.id);
        let el;
        if (known && known.state === j.state && (j.state === 'running' || j.state === 'queued')) { el = known.el; patchRow(el, j); }
        else if (known && known.state === j.state) el = known.el;
        else { el = jobRow(j); if (known) known.el.replaceWith(el); }
        rows.set(j.id, { el, state: j.state });
        // Keep the server's order without re-inserting rows that are already in place.
        const want = prev ? prev.nextSibling : jobsBox.firstChild;
        if (want !== el) jobsBox.insertBefore(el, want);
        prev = el;
      });
      for (const [id, v] of rows) if (!seen.has(id)) { v.el.remove(); rows.delete(id); }
      clearTimeout(timer);
      if (r.data.jobs.some((j) => j.state === 'queued' || j.state === 'running')) timer = setTimeout(refresh, 1000);
      return r.data;
    }
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!url.value.trim()) return;
      go.disabled = true; go.classList.add('busy');
      const res = await R.post('/api/tracks/import?url=' + encodeURIComponent(url.value.trim()) + '&format=' + format);
      go.disabled = false; go.classList.remove('busy');
      if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t start the import'), true); return; }
      url.value = ''; describe();
      refresh();
    });
    const importCard = R.el('div', 'aside', card('Import from a link', null, R.skeletonRows(2)));
    m.append(R.el('div', 'split', [R.el('div', 'grow', card('Upload files', null, [drop, list])), importCard]));
    const st = await refresh();
    R.clear(importCard);
    describe();
    if (st && st.enabled) {
      const missing = [!st.ytDlp && 'yt-dlp (video and music sites)', !st.ffmpeg && 'ffmpeg (MP3 conversion)', !st.aria2c && 'aria2 (magnet links)'].filter(Boolean);
      mounted = true;
      importCard.append(card('Import from a link', null, [form,
        missing.length ? R.el('p', 'muted', ['Not installed: ' + missing.join(', ') + '. ', R.el('a', null, 'Install tools', { href: '#/settings' })], { style: { fontSize: '12px' } }) : null,
        jobsBox]));
    } else {
      const turnOn = R.el('button', 'btn primary', 'Turn on link import', { type: 'button' });
      turnOn.addEventListener('click', async () => {
        const r = await R.request('PUT', '/api/admin/settings', { linkImport: true });
        if (r.ok) { R.toast('Link import is on'); uploads(); } else R.toast(R.errorOf(r, 'Couldn’t turn it on'), true);
      });
      importCard.append(card('Import from a link', null, [
        R.el('p', null, 'Download songs and videos from YouTube, Dailymotion, SoundCloud and other sites, direct file links or magnet links.'),
        R.el('p', null, 'Only import media you have the right to keep. That’s why it’s off until you turn it on.', { style: { fontSize: '13px' } }),
        R.el('div', 'btn-row', [turnOn]),
      ]));
    }

    // Streaming copies: the audio-only and 720p versions of videos the server makes in the background.
    const streamBox = R.el('div', 'uploads');
    m.append(card('Streaming copies', null, [
      R.el('p', 'muted', 'Videos also get a sound-only copy (for playing them as songs) and a 720p H.264 copy that starts at once on phones and TVs. Originals are never changed.', { style: { fontSize: '13px' } }),
      streamBox,
    ]));
    let streamTimer = null;
    async function streamStatus() {
      if (!document.body.contains(streamBox)) return;
      const r = await R.get('/api/streams');
      if (!r.ok) return;
      const st = r.data.status;
      R.clear(streamBox);
      if (!st.enabled) { streamBox.append(R.el('p', 'muted', 'Turned off on this server (RESONA_STREAM_OPTIMIZE).')); return; }
      if (!st.videos) { streamBox.append(R.el('p', 'muted', 'No videos in the library.')); return; }
      const line = (label, n) => R.el('div', 'upload-row', [
        R.el('div', 'line', [R.el('span', null, label), R.el('span', n === st.videos ? 'status ok' : 'muted', n + ' of ' + st.videos)]),
        R.el('div', 'bar thin', R.el('span', null, null, { style: { width: Math.round(100 * n / st.videos) + '%' } })),
      ]);
      streamBox.append(line('Sound only', st.audioReady), line('720p video', st.videoReady));
      if (st.running && st.currentTitle) {
        const pct = st.currentProgress == null ? null : Math.round(st.currentProgress * 100);
        streamBox.append(R.el('div', 'muted job-detail ellipsis', 'Making ' + (st.currentKind === 'audio' ? 'sound-only' : '720p') + ' copy of “' + st.currentTitle + '”' + (pct == null ? '…' : ' · ' + pct + '%')));
      }
      streamBox.append(R.el('div', 'muted job-detail', R.fmtBytes(st.bytesOnDisk) + ' on disk' + (st.failed ? ' · ' + st.failed + ' couldn’t be made (see the server log)' : '')));
      clearTimeout(streamTimer);
      if (st.running) streamTimer = setTimeout(streamStatus, 3000);
    }
    streamStatus();
  }

  // --- users -----------------------------------------------------------------------------------
  let selectedUser = null;
  async function users() {
    const m = R.clear(mainEl());
    const addBtn = R.el('button', 'btn primary', [R.icon('plus', 'sm'), 'Add user'], { type: 'button' });
    const head = pageHead('Users', 'Everyone shares one library. Admins can manage users, uploads and the server.', [addBtn]);
    m.append(head);
    const [ur, sr] = await Promise.all([R.get('/api/users'), R.get('/api/admin/sessions')]);
    if (!ur.ok) { failed(m, ur); return; }
    const sessions = sr.ok ? sr.data : [];
    const list = ur.data;
    head.querySelector('h1').append(' ', R.el('span', 'muted', String(list.length)));
    const me = R.user();
    if (!selectedUser || !list.find((u) => u.id === selectedUser)) selectedUser = (list.find((u) => u.id !== (me && me.id)) || list[0] || {}).id;
    const detail = R.el('div', 'aside');
    const table = R.el('table', 'list');
    table.append(R.el('thead', null, R.el('tr', null, [R.el('th', null, 'User'), R.el('th', null, 'Role'), R.el('th', null, 'Last active'), R.el('th', null, 'Devices')])));
    const tbody = R.el('tbody');
    for (const u of list) {
      const mine = sessions.filter((s) => s.userId === u.id);
      const last = mine.reduce((acc, s) => Math.max(acc, s.lastSeenMs || s.createdAtMs || 0), 0);
      const row = R.el('tr', 'clickable' + (u.id === selectedUser ? ' selected-row' : ''), [
        R.el('td', null, R.el('div', 'user-cell', [R.el('span', 'avatar-lg', u.username.charAt(0).toUpperCase(), { style: { background: avatarColor(u.username) } }), R.el('div', null, [R.el('div', 'song-title', [u.username, me && me.id === u.id ? R.el('span', 'muted', ' (you)') : null]), R.el('div', 'song-sub', 'Added ' + R.fmtDate(u.createdAtMs))])])),
        R.el('td', null, R.el('span', 'status ' + (u.role === 'admin' ? 'synced' : 'plain'), u.role === 'admin' ? 'Admin' : 'User')),
        R.el('td', 'muted', last ? R.timeAgo(last) : 'Not signed in'),
        R.el('td', 'muted', mine.length ? mine.length + (mine.length === 1 ? ' device' : ' devices') : 'None'),
      ], { tabindex: '0' });
      const pick = () => { selectedUser = u.id; tbody.querySelectorAll('tr').forEach((r) => r.classList.toggle('selected-row', r === row)); drawDetail(u); };
      row.addEventListener('click', pick);
      row.addEventListener('keydown', (e) => { if (e.key === 'Enter') pick(); });
      tbody.append(row);
    }
    table.append(tbody);
    m.append(R.el('div', 'split', [R.el('section', 'dcard grow', R.el('div', 'table-wrap', table)), detail]));

    function drawDetail(u) {
      R.clear(detail);
      if (!u) return;
      const isMe = me && me.id === u.id;
      const role = R.el('select', null, [R.el('option', null, 'User', { value: 'user' }), R.el('option', null, 'Admin', { value: 'admin' })], { 'aria-label': 'Role', disabled: isMe });
      role.value = u.role;
      role.addEventListener('change', async () => {
        const res = await R.post('/api/users/' + encodeURIComponent(u.id) + '/role', { role: role.value });
        if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t change the role'), true); role.value = u.role; return; }
        R.toast(u.username + ' is now ' + (role.value === 'admin' ? 'an admin' : 'a user'));
        users();
      });
      const pw = R.el('input', null, null, { type: 'password', placeholder: 'At least 8 characters', 'aria-label': 'New password', autocomplete: 'new-password' });
      const reset = R.el('button', 'btn light', 'Reset password', { type: 'button' });
      reset.addEventListener('click', async () => {
        if (pw.value.length < 8) { R.toast('Use at least 8 characters', true); pw.focus(); return; }
        const res = await R.post('/api/users/' + encodeURIComponent(u.id) + '/password', { password: pw.value });
        if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t reset the password'), true); return; }
        pw.value = '';
        R.toast('Password reset. ' + u.username + ' was signed out everywhere.');
        users();
      });
      detail.append(R.el('section', 'dcard', [
        R.el('div', 'user-cell', [R.el('span', 'avatar-lg avatar-xl', u.username.charAt(0).toUpperCase(), { style: { background: avatarColor(u.username) } }), R.el('div', null, [R.el('h2', null, u.username), R.el('div', 'song-sub', (u.role === 'admin' ? 'Admin' : 'User') + ' · added ' + R.fmtDate(u.createdAtMs))])]),
        R.el('label', 'field', ['Role', role]),
        isMe ? R.el('p', null, 'You can’t change your own role. Change your password under My account.', { style: { fontSize: '12px' } }) : null,
        isMe ? null : R.el('label', 'field', ['New password', pw]),
        isMe ? null : reset,
        isMe ? null : R.el('p', null, 'Resetting a password signs the user out everywhere.', { style: { fontSize: '12px' } }),
        isMe ? null : R.el('button', 'btn ghost', [R.icon('signout', 'sm'), 'Sign out of all devices'], { type: 'button', onclick: async () => { const r = await R.post('/api/users/' + encodeURIComponent(u.id) + '/signout'); R.toast(r.ok ? u.username + ' was signed out everywhere' : R.errorOf(r, 'Failed'), !r.ok); users(); } }),
        isMe ? null : R.el('button', 'btn danger', [R.icon('trash', 'sm'), 'Delete user'], { type: 'button', onclick: async () => {
          const ok = await R.dialog({ title: 'Delete ' + u.username + '?', message: 'They lose access straight away. Their lyrics edits stay. This can’t be undone.', confirmLabel: 'Delete user', danger: true });
          if (!ok) return;
          const r = await R.del('/api/users/' + encodeURIComponent(u.id));
          R.toast(r.ok ? u.username + ' was deleted' : R.errorOf(r, 'Couldn’t delete the user'), !r.ok);
          selectedUser = null; users();
        } }),
      ]));
    }
    drawDetail(list.find((u) => u.id === selectedUser));

    addBtn.addEventListener('click', async () => {
      const d = R.el('dialog', 'modal');
      const name = R.el('input', null, null, { required: true, autocomplete: 'off', 'aria-label': 'Username' });
      const pass = R.el('input', null, null, { type: 'password', required: true, minlength: '8', autocomplete: 'new-password', 'aria-label': 'Password' });
      const role = R.el('select', null, [R.el('option', null, 'User', { value: 'user' }), R.el('option', null, 'Admin', { value: 'admin' })], { 'aria-label': 'Role' });
      const err = R.el('p', 'error');
      const form = R.el('form', 'modal-body', [
        R.el('h2', null, 'Add a user'),
        R.el('p', null, 'They sign in with these details on the web player and the Resona apps.'),
        R.el('label', 'field', ['Username', name]), R.el('label', 'field', ['Password', pass]), R.el('label', 'field', ['Role', role]), err,
        R.el('div', 'modal-actions', [R.el('button', 'btn ghost', 'Cancel', { type: 'button', onclick: () => d.close() }), R.el('button', 'btn primary', 'Add user', { type: 'submit' })]),
      ]);
      form.addEventListener('submit', async (e) => {
        e.preventDefault();
        if (pass.value.length < 8) { err.textContent = 'Use at least 8 characters for the password.'; return; }
        const res = await R.post('/api/users', { username: name.value.trim(), password: pass.value, role: role.value });
        if (!res.ok) { err.textContent = R.errorOf(res, 'Couldn’t add the user'); return; }
        d.close();
        R.toast(name.value.trim() + ' was added');
        selectedUser = res.data.id; users();
      });
      d.addEventListener('close', () => d.remove());
      d.append(form); document.body.append(d); d.showModal(); name.focus();
    });
  }

  // --- sessions --------------------------------------------------------------------------------
  async function sessionsView() {
    const m = R.clear(mainEl());
    m.append(pageHead('Sessions & devices', 'Everywhere someone is signed in. A session ends after 7 days without use, and 30 days after sign-in at the latest.'));
    const res = await R.get('/api/admin/sessions');
    if (!res.ok) { failed(m, res); return; }
    const table = R.el('table', 'list', [R.el('thead', null, R.el('tr', null, [R.el('th', null, 'Device'), R.el('th', null, 'User'), R.el('th', null, 'Address'), R.el('th', null, 'Signed in'), R.el('th', null, 'Last seen'), R.el('th', null, 'Expires'), R.el('th')]))]);
    const tbody = R.el('tbody');
    for (const s of res.data) {
      tbody.append(R.el('tr', null, [
        R.el('td', null, [R.el('div', 'song-title', R.deviceName(s.userAgent)), s.current ? R.el('div', 'song-sub', 'This device', { style: { color: 'var(--ok)', fontWeight: '700' } }) : null]),
        R.el('td', null, s.username),
        R.el('td', 'muted', s.ip || '—', { style: { fontFamily: 'ui-monospace, Menlo, monospace', fontSize: '13px' } }),
        R.el('td', 'muted', R.fmtDateTime(s.createdAtMs)),
        R.el('td', 'muted', R.timeAgo(s.lastSeenMs || s.createdAtMs)),
        R.el('td', 'muted', R.fmtDate(s.expiresAtMs)),
        R.el('td', null, s.current ? R.el('span', 'muted', '—') : R.el('button', 'btn tiny', 'Sign out', { type: 'button', onclick: async () => {
          const r = await R.del('/api/admin/sessions/' + encodeURIComponent(s.id));
          R.toast(r.ok ? 'Signed out' : R.errorOf(r, 'Couldn’t sign out that session'), !r.ok);
          sessionsView();
        } })),
      ]));
    }
    table.append(tbody);
    m.append(R.el('section', 'dcard', res.data.length ? R.el('div', 'table-wrap', table) : R.el('div', 'empty', [R.el('h3', null, 'Nobody is signed in')])));
  }

  // --- activity --------------------------------------------------------------------------------
  async function activity() {
    const m = R.clear(mainEl());
    m.append(pageHead('Activity', 'Recent events since the server started. Kept in memory only.'));
    const res = await R.get('/api/admin/activity?limit=300');
    if (!res.ok) { failed(m, res); return; }
    const chips = R.el('div', 'chips');
    const feed = R.el('div', 'feed');
    const kinds = ['all'].concat(Array.from(new Set(res.data.map((a) => a.kind))));
    let kind = 'all';
    const draw = () => {
      R.clear(feed);
      const items = res.data.filter((a) => kind === 'all' || a.kind === kind);
      if (!items.length) feed.append(R.el('p', 'muted', 'Nothing has happened yet.'));
      items.forEach((a) => feed.append(feedItem(a)));
      chips.querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c.dataset.kind === kind));
    };
    kinds.forEach((k) => chips.append(R.el('button', 'chip', k === 'all' ? 'All' : k.charAt(0).toUpperCase() + k.slice(1), { type: 'button', 'data-kind': k, onclick: () => { kind = k; draw(); } })));
    m.append(R.el('section', 'dcard', [chips, feed]));
    draw();
  }

  // --- analytics -------------------------------------------------------------------------------
  // Built from the server's own play history; nothing is sent anywhere else.
  const anState = { days: 30, userId: '', deviceKey: '' };
  function fmtHours(ms) {
    if (ms > 0 && ms < 60000) return Math.max(1, Math.round(ms / 1000)) + ' s';
    const mins = Math.round(ms / 60000);
    if (mins < 60) return mins + ' min';
    const h = mins / 60;
    return (h < 10 ? h.toFixed(1) : Math.round(h).toLocaleString()) + ' h';
  }
  function columnChart(values, labels, titles, cls) {
    const max = Math.max(1, ...values);
    return R.el('div', 'colchart' + (cls ? ' ' + cls : ''), values.map((v, i) => R.el('div', 'col', [
      R.el('div', 'col-bar', R.el('span', null, null, { style: { height: (v / max * 100) + '%' } })),
      labels[i] ? R.el('div', 'col-label', labels[i]) : R.el('div', 'col-label', ' '),
    ], { title: titles[i] })));
  }
  function rankList(items, label, sub, value) {
    if (!items.length) return R.el('p', 'muted', 'No plays in this period.');
    const max = Math.max(1, ...items.map(value));
    return R.el('ol', 'rank', items.map((it, i) => R.el('li', null, [
      R.el('span', 'rank-n', String(i + 1)),
      R.el('div', 'rank-body', [
        R.el('div', 'rank-line', [R.el('span', 'ellipsis rank-title', label(it)), R.el('span', 'rank-val', sub(it))]),
        bar(value(it) / max * 100, true),
      ]),
    ])));
  }
  async function analytics() {
    const m = R.clear(mainEl());
    const userSel = R.el('select', null, [R.el('option', null, 'Everyone', { value: '' })], { 'aria-label': 'Listener' });
    const chips = R.el('div', 'chips');
    [[7, '7 days'], [30, '30 days'], [90, '90 days'], [365, '12 months']].forEach(([d, label]) => chips.append(
      R.el('button', 'chip' + (anState.days === d ? ' active' : ''), label, { type: 'button', onclick: () => { anState.days = d; analytics(); } })));
    m.append(pageHead('Analytics', 'What people play on this server. Stored on the server only; nothing is sent anywhere.', [chips, userSel]));
    const body = R.el('div', null, null, { style: { display: 'flex', flexDirection: 'column', gap: '20px' } });
    m.append(body);
    const q = '?days=' + anState.days + (anState.userId ? '&userId=' + encodeURIComponent(anState.userId) : '');
    const sk = skeletonDash(); body.append(sk);
    const [an, users] = await Promise.all([R.get('/api/admin/analytics' + q), R.get('/api/users')]);
    sk.remove();
    if (users.ok) (users.data || []).forEach((u) => userSel.append(R.el('option', null, u.username, { value: u.id, selected: u.id === anState.userId ? true : null })));
    userSel.addEventListener('change', () => { anState.userId = userSel.value; anState.deviceKey = ''; analytics(); });
    if (!an.ok) { failed(body, an); return; }
    const a = an.data; const t = a.totals;

    const stat = (label, value, hint) => R.el('div', 'stat', [R.el('span', 'stat-label', label), R.el('span', 'stat-value', value), R.el('span', 'stat-hint', hint || ' ')]);
    body.append(R.el('div', 'stats', [
      stat('Plays', t.plays.toLocaleString(), 'Counted after 30 s or half a song'),
      stat('Time played', fmtHours(t.listenedMs), fmtHours(t.audioMs) + ' music · ' + fmtHours(t.videoMs) + ' video'),
      stat('Video watched', fmtHours(t.videoMs)),
      stat('Listeners', String(t.activeUsers), anState.userId ? 'Filtered to one person' : 'People who played anything'),
      stat('Different songs', t.uniqueTracks.toLocaleString()),
      stat('Played to the end', t.completionRate + '%', t.sessions.toLocaleString() + ' plays started'),
    ]));

    if (!t.sessions) {
      body.append(R.el('section', 'dcard', R.el('div', 'empty', [R.icon('chart', 'lg'), R.el('h3', null, 'No plays yet'), R.el('p', null, 'Once people listen or watch in the web player, charts show up here.')])));
    } else {
      const days = a.perDay;
      const step = days.length > 60 ? 30 : days.length > 14 ? 7 : 1;
      const dayLabels = days.map((d, i) => (i % step === 0 ? new Date(d.day + 'T00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short' }) : ''));
      const dayTitles = days.map((d) => new Date(d.day + 'T00:00').toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' }) + ': ' + d.plays + ' plays · ' + fmtHours(d.ms));
      const hourLabels = a.byHour.map((_, h) => (h % 6 === 0 ? String(h).padStart(2, '0') + ':00' : ''));
      const hourTitles = a.byHour.map((n, h) => String(h).padStart(2, '0') + ':00–' + String(h).padStart(2, '0') + ':59: ' + n + ' plays');
      body.append(card('Plays per day', R.el('span', 'muted', a.timeZone), columnChart(days.map((d) => d.plays), dayLabels, dayTitles, days.length > 90 ? 'dense' : '')));
      body.append(R.el('div', 'cards', [
        card('Top songs', null, rankList(a.topTracks, (x) => x.title + (x.isVideo ? ' (video)' : ''), (x) => x.plays + ' · ' + x.artistName, (x) => x.plays)),
        card('Top artists', null, rankList(a.topArtists, (x) => x.artistName, (x) => x.plays + ' plays', (x) => x.plays)),
        card('Top listeners', null, rankList(a.topUsers, (x) => x.username, (x) => fmtHours(x.ms) + ' · ' + R.timeAgo(x.lastPlayedMs), (x) => x.ms)),
        card('Time of day', null, columnChart(a.byHour, hourLabels, hourTitles, 'hours')),
      ]));
    }

    // Devices: where each person listens, all time. Picking one filters the play log.
    const deviceLabel = (d) => (d.deviceId === '' ? 'Earlier plays (no device recorded)' : d.deviceName || d.client || 'Unknown device');
    const deviceSel = R.el('select', null, [R.el('option', null, 'All devices', { value: '' })], { 'aria-label': 'Device' });
    const devicesBox = R.el('div', 'table-wrap', R.skeletonRows(3));
    body.append(card('Devices', R.el('span', 'muted', 'All time'), devicesBox));
    R.get('/api/admin/history/devices' + (anState.userId ? '?userId=' + encodeURIComponent(anState.userId) : '')).then((res) => {
      R.clear(devicesBox);
      const list = (res.ok && res.data) || [];
      if (!list.length) { devicesBox.append(R.el('p', 'muted', 'No plays yet.')); return; }
      const rows = list.map((d) => {
        const key = d.userId + '|' + d.deviceId;
        deviceSel.append(R.el('option', null, (anState.userId ? '' : (d.username || 'Deleted user') + ' · ') + deviceLabel(d), { value: key, selected: key === anState.deviceKey ? true : null }));
        return R.el('tr', key === anState.deviceKey ? 'selected' : null, [
          R.el('td', null, R.el('div', 'song-title', [R.icon(/android|ios|iphone|ipad|pixel|phone|app/i.test((d.deviceName || '') + ' ' + (d.client || '')) ? 'phone' : 'monitor', 'sm'), ' ', deviceLabel(d)])),
          R.el('td', 'nowrap', d.username || 'Deleted user'),
          R.el('td', 'nowrap', d.plays.toLocaleString() + (d.plays === 1 ? ' play' : ' plays')),
          R.el('td', 'nowrap', fmtHours(d.playedMs)),
          R.el('td', 'muted nowrap', R.timeAgo(d.lastPlayedMs)),
          R.el('td', 'actions-td', R.el('button', 'btn ghost small', 'Show plays', { type: 'button', onclick: () => { deviceSel.value = key; deviceSel.dispatchEvent(new Event('change')); logCard.scrollIntoView({ behavior: 'smooth', block: 'start' }); } })),
        ]);
      });
      devicesBox.append(R.el('table', 'list', [R.el('thead', null, R.el('tr', null, [R.el('th', null, 'Device'), R.el('th', null, 'Who'), R.el('th', null, 'Plays'), R.el('th', null, 'Time'), R.el('th', null, 'Last played'), R.el('th', null, '')])), R.el('tbody', null, rows)]));
    });

    // Play log: every play, newest first, with paging.
    const tbody = R.el('tbody');
    const table = R.el('table', 'list play-log', [R.el('thead', null, R.el('tr', null, [R.el('th', null, 'When'), R.el('th', null, 'Who'), R.el('th', null, 'What'), R.el('th', null, 'Played'), R.el('th', null, 'Device')])), tbody]);
    const more = R.el('button', 'btn ghost small hidden', 'Show more', { type: 'button' });
    let before = null;
    deviceSel.addEventListener('change', () => { anState.deviceKey = deviceSel.value; before = null; R.clear(tbody); loadLog(); });
    async function loadLog() {
      more.disabled = true;
      const [devUser, devId] = anState.deviceKey ? [anState.deviceKey.slice(0, anState.deviceKey.indexOf('|')), anState.deviceKey.slice(anState.deviceKey.indexOf('|') + 1)] : [anState.userId, null];
      const res = await R.get('/api/admin/history?limit=100' + (devUser ? '&userId=' + encodeURIComponent(devUser) : '') + (devId !== null ? '&deviceId=' + encodeURIComponent(devId) : '') + (before ? '&before=' + before : ''));
      more.disabled = false;
      if (!res.ok) { R.toast(R.errorOf(res, 'Couldn’t load the play log'), true); return; }
      for (const e of res.data) {
        tbody.append(R.el('tr', null, [
          R.el('td', 'nowrap', R.fmtDateTime(e.startedAtMs)),
          R.el('td', 'nowrap', e.username || 'Deleted user'),
          R.el('td', 'log-what', R.el('div', 'ellipsis', [R.el('div', 'song-title ellipsis', [e.isVideo ? R.icon('video', 'sm') : null, e.isVideo ? ' ' : null, e.title]), R.el('div', 'song-sub ellipsis', e.artistName)])),
          R.el('td', 'nowrap', e.completed ? R.el('span', 'status ok', [R.icon('check', 'sm'), 'Finished']) : R.fmtTime(e.playedMs) + (e.durationMs ? ' of ' + R.fmtTime(e.durationMs) : '')),
          R.el('td', 'muted nowrap', [e.deviceName || '—', e.client && e.deviceName ? R.el('div', 'song-sub', e.client) : (!e.deviceName && e.client ? ' ' + e.client : null)]),
        ]));
      }
      if (res.data.length) before = res.data[res.data.length - 1].startedAtMs;
      more.classList.toggle('hidden', res.data.length < 100);
      if (!tbody.childNodes.length) tbody.append(R.el('tr', null, R.el('td', 'muted', 'No plays yet.', { colspan: '5' })));
    }
    more.addEventListener('click', loadLog);
    const logCard = card('Play log', deviceSel, [R.el('div', 'table-wrap', table), more]);
    body.append(logCard);
    loadLog();
  }

  // --- settings --------------------------------------------------------------------------------
  async function settings() {
    const m = R.clear(mainEl());
    m.append(pageHead('Server settings', 'Set with command-line flags or RESONA_* environment variables. Restart the server to apply changes.'));
    const res = await R.get('/api/admin/overview');
    if (!res.ok) { failed(m, res); return; }
    const srv = res.data.server; const scan = res.data.scan;
    const importsCard = card('Imports and tools', null, R.skeletonRows(3));
    loadTools(importsCard);
    m.append(R.el('div', 'cards', [
      card('Network', null, [kv('Listening on', srv.host + ':' + srv.port), kv('Flag', '--host / --port'), kv('Environment', 'RESONA_HOST / RESONA_PORT'),
        R.el('p', null, srv.host === '127.0.0.1' || srv.host === 'localhost' ? 'Only this computer can connect. Put a reverse proxy with HTTPS in front to reach it from other devices.' : 'Other devices on your network can connect. Use HTTPS if it is reachable from the internet.', { style: { fontSize: '13px' } })]),
      card('Library folders', null, [
        ...scan.roots.map((r) => kv(r.kind === 'uploads' ? 'Uploads' : r.kind === 'webdav' ? 'WebDAV' : 'Folder', r.label)),
        kv('Flag', '--scan-root (repeatable)'), kv('Environment', 'RESONA_SCAN_ROOTS'),
      ]),
      card('Storage', null, [kv('Data folder', srv.dataDir), kv('Flag', '--data-dir'), kv('Upload limit', 'RESONA_MAX_UPLOAD_MB (default 512 MB)')]),
      importsCard,
      card('Privacy', null, [
        kv('Telemetry', 'None'), kv('Online lookups', (srv.lookups || []).join(', ')),
        R.el('p', null, 'Lookups send a song’s title, artist and length to these services to find lyrics and artwork. No account or personal data is sent.', { style: { fontSize: '13px' } }),
      ]),
    ]));
  }

  async function loadTools(box) {
    const [tr, sr] = await Promise.all([R.get('/api/admin/tools'), R.get('/api/admin/settings')]);
    if (!tr.ok || !sr.ok) return;
    const set = sr.data;
    const toggle = R.el('input', null, null, { type: 'checkbox', role: 'switch', checked: set.linkImport, disabled: set.linkImportLockedOn, 'aria-label': 'Allow link import' });
    toggle.addEventListener('change', async () => {
      const r = await R.request('PUT', '/api/admin/settings', { linkImport: toggle.checked });
      if (r.ok) R.toast(toggle.checked ? 'Link import is on' : 'Link import is off'); else { toggle.checked = !toggle.checked; R.toast(R.errorOf(r, 'Couldn’t change it'), true); }
    });
    const what = { 'yt-dlp': 'Downloads from YouTube, Dailymotion, SoundCloud and other sites', ffmpeg: 'Converts to MP3 and makes video thumbnails', aria2c: 'Downloads magnet links' };
    const rows = tr.data.map((t) => {
      const btn = t.installable ? R.el('button', 'btn small ' + (t.available ? 'ghost' : 'light'), t.installing ? 'Installing…' : t.available ? 'Update' : 'Install', { type: 'button', disabled: t.installing }) : null;
      if (btn) btn.addEventListener('click', async () => {
        btn.disabled = true; btn.classList.add('busy');
        const r = await R.post('/api/admin/tools/' + t.id + '/install');
        if (!r.ok) { btn.disabled = false; btn.classList.remove('busy'); R.toast(R.errorOf(r, 'Couldn’t start'), true); return; }
        R.toast((t.available ? 'Updating ' : 'Installing ') + t.id + '… this can take a minute');
        const poll = async () => {
          const s = await R.get('/api/admin/tools?fresh=1');
          const now = s.ok && s.data.find((x) => x.id === t.id);
          if (now && now.installing) { setTimeout(poll, 1500); return; }
          if (now && now.available) R.toast(t.id + ' ' + (now.version || '') + ' is ready');
          else R.toast('Couldn’t install ' + t.id + '. See Activity for details.', true);
          loadTools(box);
        };
        setTimeout(poll, 1500);
      });
      return R.el('div', 'tool-row', [
        R.el('div', 'tool-text', [
          R.el('div', 'tool-name', [t.id, R.el('span', t.available ? 'status ok' : 'status bad', t.available ? (t.version || 'Installed') : 'Not found')]),
          R.el('div', 'muted tool-sub', what[t.id] + (t.available && t.source === 'managed' ? ' · installed by Resona' : '')),
          !t.available && !t.installable ? R.el('code', 'tool-hint', t.hint) : null,
        ]),
        btn,
      ]);
    });
    R.clear(box);
    box.append(
      R.el('div', 'dcard-head', R.el('h2', null, 'Imports and tools')),
      R.el('label', 'switch-row', [R.el('span', null, [R.el('strong', null, 'Allow link import'), R.el('span', 'muted', set.linkImportLockedOn ? 'Turned on by --enable-link-import' : 'Signed-in users can add media from links')]), toggle]),
      ...rows,
    );
  }

  // --- account ---------------------------------------------------------------------------------
  function account() {
    const m = R.clear(mainEl());
    const u = R.user() || {};
    m.append(pageHead('My account', 'Signed in as ' + (u.username || '') + (u.role === 'admin' ? ' · Admin' : '')));
    const cur = R.el('input', null, null, { type: 'password', autocomplete: 'current-password', required: true, 'aria-label': 'Current password' });
    const next = R.el('input', null, null, { type: 'password', autocomplete: 'new-password', required: true, minlength: '8', 'aria-label': 'New password' });
    const again = R.el('input', null, null, { type: 'password', autocomplete: 'new-password', required: true, 'aria-label': 'Repeat new password' });
    const err = R.el('p', 'error');
    const form = R.el('form', null, [
      R.el('label', 'field', ['Current password', cur]), R.el('label', 'field', ['New password', next]), R.el('label', 'field', ['Repeat new password', again]), err,
      R.el('div', 'btn-row', [R.el('button', 'btn primary', 'Change password', { type: 'submit' })]),
    ], { style: { display: 'flex', flexDirection: 'column', gap: '12px', maxWidth: '420px' } });
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      err.textContent = '';
      if (next.value.length < 8) { err.textContent = 'Use at least 8 characters.'; return; }
      if (next.value !== again.value) { err.textContent = 'The new passwords don’t match.'; return; }
      const res = await R.post('/api/auth/password', { currentPassword: cur.value, newPassword: next.value });
      if (!res.ok) { err.textContent = R.errorOf(res, 'Couldn’t change your password'); return; }
      form.reset();
      R.toast('Password changed. Your other devices were signed out.');
    });
    m.append(R.el('div', 'cards', [card('Change password', null, [R.el('p', null, 'Changing it signs you out on your other devices.'), form])]));
  }

  // --- shell -----------------------------------------------------------------------------------
  function renderNav(active) {
    const nav = R.clear($('dashNav'));
    for (const s of SECTIONS) {
      if (s.admin && !isAdmin()) continue;
      nav.append(R.el('a', 'dash-link' + (s.id === active ? ' active' : ''), [R.icon(s.icon, 'sm'), s.label], { href: '#/' + s.id, 'aria-current': s.id === active ? 'page' : null }));
    }
  }
  async function route() {
    stopTimers();
    const id = (location.hash.replace(/^#\/?/, '').split(/[/?]/)[0]) || (isAdmin() ? 'overview' : 'account');
    const section = SECTIONS.find((s) => s.id === id) || SECTIONS[0];
    if (section.admin && !isAdmin()) {
      renderNav('account');
      const m = R.clear(mainEl());
      m.append(R.el('div', 'empty', [R.icon('users', 'lg'), R.el('h3', null, 'Admins only'), R.el('p', null, 'Ask an admin if you need to manage the server. You can still change your password.'), R.el('div', 'btns', [R.el('a', 'btn primary', 'My account', { href: '#/account' }), R.el('a', 'btn ghost', 'Open player', { href: '/' })])]));
      return;
    }
    renderNav(section.id);
    document.title = section.label + ' — Resona Server';
    mainEl().focus({ preventScroll: true });
    window.scrollTo(0, 0);
    const me = mainEl(); me.classList.remove('enter'); void me.offsetWidth; me.classList.add('enter');
    ({ overview, library, uploads, analytics, users, sessions: sessionsView, activity, settings, account })[section.id]();
  }

  async function showDash() {
    await R.refreshMediaToken();
    $('login').classList.add('hidden');
    $('dash').classList.remove('hidden');
    const u = R.user();
    R.clear($('who'));
    if (u) $('who').append(R.el('strong', null, u.username), u.role === 'admin' ? 'Admin' : 'User');
    route();
  }
  function showLogin(message) {
    $('dash').classList.add('hidden');
    $('login').classList.remove('hidden');
    ResonaAuth.show(message, { title: 'Server dashboard', sub: 'Sign in to manage your server', onSignedIn: showDash });
  }
  $('brandMark').append(R.icon('logo'));
  $('signOut').addEventListener('click', async () => { await R.signOut(); location.hash = ''; location.reload(); });
  window.addEventListener('hashchange', route);
  window.addEventListener('resona:unauthorized', () => { if (!R.token()) return; R.clearSession(); showLogin('Your session ended. Sign in again.'); });

  (async () => {
    if (!R.token() || ResonaAuth.isRecoverLink()) { showLogin(''); return; }
    const res = await R.get('/api/auth/me');
    if (!res.ok) { R.clearSession(); showLogin(res.status === 0 ? 'Can’t reach the server.' : 'Your session ended. Sign in again.'); return; }
    R.setSession(R.token(), res.data);
    showDash();
  })();
})();
