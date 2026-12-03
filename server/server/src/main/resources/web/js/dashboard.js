/* Admin dashboard: overview, library health, uploads & imports, users, sessions, activity, settings, account. */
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
    const [ov, jobs, act] = await Promise.all([R.get('/api/admin/overview'), R.get('/api/admin/jobs'), R.get('/api/admin/activity?limit=6')]);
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
        R.el('thead', null, R.el('tr', null, [R.el('th', null, all), R.el('th', null, 'Song'), R.el('th', null, 'Album'), R.el('th', null, 'Format'), R.el('th', null, 'Lyrics'), R.el('th', null, 'Artwork'), R.el('th', null, 'Added'), R.el('th')])),
      ]);
      const tbody = R.el('tbody');
      for (const t of d.items) {
        const cb = R.el('input', null, null, { type: 'checkbox', 'aria-label': 'Select ' + t.title });
        cb.checked = libState.selected.has(t.id);
        cb.addEventListener('change', () => { cb.checked ? libState.selected.add(t.id) : libState.selected.delete(t.id); renderSel(); });
        const ly = t.lyrics;
        tbody.append(R.el('tr', null, [
          R.el('td', null, cb),
          R.el('td', null, R.el('div', 'song-cell', [R.artwork(t.title, t.hasArtwork ? R.artUrl(t) : null), R.el('div', 'ellipsis', [R.el('div', 'song-title ellipsis', t.title), R.el('div', 'song-sub ellipsis', t.artistName)])])),
          R.el('td', 'muted ellipsis', t.albumTitle || '—', { style: { maxWidth: '220px' } }),
          R.el('td', null, R.el('span', 'badge', R.formatOf(t))),
          R.el('td', null, R.el('span', 'status ' + (ly === 'none' ? 'bad' : ly), ly === 'synced' ? 'Synced' : ly === 'plain' ? 'Plain' : 'Missing')),
          R.el('td', null, t.hasArtwork ? R.el('span', 'muted', 'Yes') : R.el('span', 'status bad', 'Missing')),
          R.el('td', 'muted', R.fmtDate(t.addedAtMs)),
          R.el('td', null, R.el('a', 'btn tiny ghost', 'Edit lyrics', { href: '/#/lyrics/' + encodeURIComponent(t.id) })),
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
    const seg = R.el('div', 'seg', [['audio', 'Audio (MP3)'], ['video', 'Video (MP4)'], ['both', 'Both']].map(([id, label]) => R.el('button', id === format ? 'active' : '', label, { type: 'button', onclick: (e) => { format = id; seg.querySelectorAll('button').forEach((b) => b.classList.toggle('active', b === e.currentTarget)); } })));
    const url = R.el('input', null, null, { type: 'url', placeholder: 'https://www.youtube.com/watch?v=…', 'aria-label': 'Video link', required: true });
    const result = R.el('div', 'uploads');
    const go = R.el('button', 'btn primary', 'Import', { type: 'submit' });
    const form = R.el('form', null, [R.el('label', 'field', ['Link', url]), seg, go, R.el('p', 'muted', 'Only import media you have the right to keep. Needs yt-dlp and ffmpeg on the server. Imports can take a few minutes.', { style: { fontSize: '12px' } }), result], { style: { display: 'flex', flexDirection: 'column', gap: '12px' } });
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!url.value.trim()) return;
      go.disabled = true; go.textContent = 'Importing…';
      const row = R.el('div', 'upload-row', [R.el('div', 'line', [R.el('span', 'ellipsis', url.value.trim()), R.el('span', 'muted', 'Working…')])]);
      result.prepend(row);
      const res = await R.post('/api/tracks/import?url=' + encodeURIComponent(url.value.trim()) + '&format=' + format);
      go.disabled = false; go.textContent = 'Import';
      const status = row.querySelector('.line span:last-child');
      if (res.ok && res.data && res.data.status === 'imported') { status.textContent = 'Added ' + res.data.trackCount + ' file(s)'; status.className = 'status ok'; url.value = ''; }
      else { status.textContent = (res.data && (res.data.message || res.data.error)) || 'Import failed'; status.className = 'err'; }
    });
    const importCard = R.el('div', 'aside', card('Import from a link', null, R.el('p', null, 'Checking…')));
    m.append(R.el('div', 'split', [R.el('div', 'grow', card('Upload files', null, [drop, list])), importCard]));
    const ov = await R.get('/api/admin/overview');
    const enabled = ov.ok && ov.data.server.linkImport;
    R.clear(importCard);
    importCard.append(card('Import from a link', null, enabled ? form : [
      R.el('p', null, 'Link import is turned off on this server.'),
      R.el('p', null, 'It downloads media with yt-dlp, which is only legal for media you have the right to keep, so it is off by default. To turn it on, restart the server with --enable-link-import or RESONA_ENABLE_LINK_IMPORT=1.', { style: { fontSize: '13px' } }),
    ]));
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
    m.append(pageHead('Sessions & devices', 'Everywhere someone is signed in. Sessions expire 7 days after sign-in.'));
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

  // --- settings --------------------------------------------------------------------------------
  async function settings() {
    const m = R.clear(mainEl());
    m.append(pageHead('Server settings', 'Set with command-line flags or RESONA_* environment variables. Restart the server to apply changes.'));
    const res = await R.get('/api/admin/overview');
    if (!res.ok) { failed(m, res); return; }
    const srv = res.data.server; const scan = res.data.scan;
    m.append(R.el('div', 'cards', [
      card('Network', null, [kv('Listening on', srv.host + ':' + srv.port), kv('Flag', '--host / --port'), kv('Environment', 'RESONA_HOST / RESONA_PORT'),
        R.el('p', null, srv.host === '127.0.0.1' || srv.host === 'localhost' ? 'Only this computer can connect. Put a reverse proxy with HTTPS in front to reach it from other devices.' : 'Other devices on your network can connect. Use HTTPS if it is reachable from the internet.', { style: { fontSize: '13px' } })]),
      card('Library folders', null, [
        ...scan.roots.map((r) => kv(r.kind === 'uploads' ? 'Uploads' : r.kind === 'webdav' ? 'WebDAV' : 'Folder', r.label)),
        kv('Flag', '--scan-root (repeatable)'), kv('Environment', 'RESONA_SCAN_ROOTS'),
      ]),
      card('Storage', null, [kv('Data folder', srv.dataDir), kv('Flag', '--data-dir'), kv('Upload limit', 'RESONA_MAX_UPLOAD_MB (default 512 MB)')]),
      card('Imports', null, [
        kv('Link import', srv.linkImport ? 'On' : 'Off', srv.linkImport ? 'yes' : null), kv('Turn on with', '--enable-link-import / RESONA_ENABLE_LINK_IMPORT=1'),
        kv('yt-dlp', srv.ytDlp ? 'Installed' : 'Not found', srv.ytDlp ? 'yes' : 'no'), kv('ffmpeg', srv.ffmpeg ? 'Installed' : 'Not found', srv.ffmpeg ? 'yes' : 'no'),
        kv('Custom path', 'RESONA_YTDLP_PATH'), kv('Timeout', 'RESONA_YTDLP_TIMEOUT_SECONDS'),
      ]),
      card('Privacy', null, [
        kv('Telemetry', 'None'), kv('Online lookups', (srv.lookups || []).join(', ')),
        R.el('p', null, 'Lookups send a song’s title, artist and length to these services to find lyrics and artwork. No account or personal data is sent.', { style: { fontSize: '13px' } }),
      ]),
    ]));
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
    ({ overview, library, uploads, users, sessions: sessionsView, activity, settings, account })[section.id]();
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
    $('loginError').textContent = message || '';
    setTimeout(() => $('username').focus(), 0);
  }
  $('brandMark').append(R.icon('logo'));
  $('loginMark').append(R.icon('logo'));
  $('loginForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const btn = $('loginSubmit');
    btn.disabled = true; btn.textContent = 'Signing in…';
    const res = await R.post('/api/auth/login', { username: $('username').value.trim(), password: $('password').value });
    btn.disabled = false; btn.textContent = 'Sign in';
    if (!res.ok) { $('loginError').textContent = R.errorOf(res, 'Sign in failed'); return; }
    R.setSession(res.data.token, res.data.user);
    $('password').value = '';
    showDash();
  });
  $('signOut').addEventListener('click', async () => { await R.signOut(); location.hash = ''; location.reload(); });
  window.addEventListener('hashchange', route);
  window.addEventListener('resona:unauthorized', () => { if (!R.token()) return; R.clearSession(); showLogin('Your session ended. Sign in again.'); });

  (async () => {
    if (!R.token()) { showLogin(''); return; }
    const res = await R.get('/api/auth/me');
    if (!res.ok) { R.clearSession(); showLogin(res.status === 0 ? 'Can’t reach the server.' : 'Your session ended. Sign in again.'); return; }
    R.setSession(R.token(), res.data);
    showDash();
  })();
})();
