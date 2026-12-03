/* Library data and views: home, albums, artists, songs, videos, recently added, search. */
const Library = (() => {
  const R = RESONA;
  const view = () => document.getElementById('view');
  const main = () => document.getElementById('main');

  const state = { tracks: [], albums: [], artists: [], byAlbum: new Map(), byArtist: new Map(), loaded: false, loading: null };

  // Hero tints per placeholder gradient (darker versions of design/tokens.json artworkGradients).
  const GRADIENT_TINTS = ['#1D5C3C', '#33345A', '#5C4530', '#5B3B52'];

  async function load(force) {
    if (state.loaded && !force) return;
    if (state.loading && !force) return state.loading;
    state.loading = (async () => {
      const [t, a, r] = await Promise.all([R.get('/api/library/tracks'), R.get('/api/library/albums'), R.get('/api/library/artists')]);
      state.tracks = (t.ok && Array.isArray(t.data)) ? t.data : [];
      state.albums = (a.ok && Array.isArray(a.data)) ? a.data : [];
      state.artists = (r.ok && Array.isArray(r.data)) ? r.data : [];
      state.byAlbum = new Map();
      state.byArtist = new Map();
      for (const track of state.tracks) {
        if (track.albumId) push(state.byAlbum, track.albumId, track);
        push(state.byArtist, track.artistId, track);
      }
      for (const list of state.byAlbum.values()) list.sort(byTrackOrder);
      for (const album of state.albums) {
        const list = state.byAlbum.get(album.id) || [];
        album.trackCount = list.length;
        album.durationMs = list.reduce((s, x) => s + (x.durationMs || 0), 0);
        album.addedAtMs = list.reduce((m, x) => Math.max(m, x.addedAtMs || 0), 0);
        album.isVideo = list.length > 0 && list.every(R.isVideo);
      }
      state.loaded = true;
      state.loading = null;
      renderSide();
    })();
    return state.loading;
  }
  function push(map, key, value) { if (!map.has(key)) map.set(key, []); map.get(key).push(value); }
  function byTrackOrder(a, b) { return (a.title || '').localeCompare(b.title || '', undefined, { numeric: true }); }
  const albumById = (id) => state.albums.find((a) => a.id === id);
  const artistById = (id) => state.artists.find((a) => a.id === id);
  const videos = () => state.tracks.filter(R.isVideo);
  const recentAlbums = () => state.albums.slice().sort((a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0));

  // --- shared building blocks -----------------------------------------------------------------
  function setTint(color) {
    const m = main();
    m.classList.toggle('no-tint', !color);
    if (color) m.style.setProperty('--tint', color);
    else m.style.removeProperty('--tint');
  }
  /** Average colour of a same-origin image, darkened for use behind white text. */
  function tintFromImage(url, seed) {
    const fallback = GRADIENT_TINTS[R.artworkGradientIndex(seed)];
    setTint(fallback);
    if (!url) return;
    const img = new Image();
    img.onload = () => {
      try {
        const c = document.createElement('canvas');
        c.width = 12; c.height = 12;
        const ctx = c.getContext('2d', { willReadFrequently: true });
        ctx.drawImage(img, 0, 0, 12, 12);
        const d = ctx.getImageData(0, 0, 12, 12).data;
        let r = 0; let g = 0; let b = 0; let n = 0;
        for (let i = 0; i < d.length; i += 4) { r += d[i]; g += d[i + 1]; b += d[i + 2]; n++; }
        const k = 0.55;
        setTint('rgb(' + Math.round(r / n * k) + ' ' + Math.round(g / n * k) + ' ' + Math.round(b / n * k) + ')');
      } catch (e) { /* keep the gradient tint */ }
    };
    img.src = url;
  }

  function playFab(label, onclick, small) {
    const b = R.el('button', 'play-fab' + (small ? ' sm' : ''), R.icon('play'), { type: 'button', 'aria-label': label, title: label });
    b.addEventListener('click', (e) => { e.preventDefault(); e.stopPropagation(); onclick(); });
    return b;
  }

  function albumCard(album) {
    const tracks = state.byAlbum.get(album.id) || [];
    const card = R.el('a', 'card', null, { href: '#/album/' + encodeURIComponent(album.id) });
    const wrap = R.el('div', 'card-art-wrap', [R.artwork(album.title, R.albumCoverUrl(album.id)), playFab('Play ' + album.title, () => Player.playList(tracks, 0), true)]);
    card.append(wrap, R.el('div', 'card-title ellipsis', album.title), R.el('div', 'card-sub', [album.year, album.artistName].filter(Boolean).join(' · ') || 'Album'));
    return card;
  }
  function artistCard(artist) {
    const tracks = state.byArtist.get(artist.id) || [];
    const card = R.el('a', 'card', null, { href: '#/artist/' + encodeURIComponent(artist.id) });
    const cover = tracks.find((t) => t.albumId);
    const wrap = R.el('div', 'card-art-wrap', [R.artwork(artist.name, cover ? R.albumCoverUrl(cover.albumId) : null, 'round'), playFab('Play ' + artist.name, () => Player.playList(tracks, 0), true)]);
    card.append(wrap, R.el('div', 'card-title ellipsis', artist.name), R.el('div', 'card-sub', 'Artist'));
    return card;
  }
  function trackCard(track, list) {
    if (R.isVideo(track)) {
      // Videos get 16:9 thumbnails and open the video player page.
      const vcard = R.el('a', 'vcard', [VideoView.thumb(track), R.el('div', 'vcard-meta', R.el('div', 'ellipsis', [R.el('div', 'vcard-title', track.title), R.el('div', 'muted', track.artistName)]))], {
        href: '#/video/' + encodeURIComponent(track.id),
        onclick: (e) => { e.preventDefault(); Player.playList(list, list.indexOf(track)); location.hash = '#/video/' + encodeURIComponent(track.id); },
      });
      return vcard;
    }
    const card = R.el('a', 'card', null, { href: '#/now-playing', onclick: (e) => { e.preventDefault(); Player.playList(list, list.indexOf(track)); } });
    const wrap = R.el('div', 'card-art-wrap', [R.artwork(track.title, R.artUrl(track)), playFab('Play ' + track.title, () => Player.playList(list, list.indexOf(track)), true)]);
    card.append(wrap, R.el('div', 'card-title ellipsis', track.title), R.el('div', 'card-sub', [R.isVideo(track) ? 'Video' : null, track.artistName].filter(Boolean).join(' · ')));
    return card;
  }

  function section(title, link, content) {
    const head = R.el('div', 'section-head', [R.el('h2', null, title), link ? R.el('a', null, 'Show all', { href: link }) : null]);
    return R.el('section', 'section', [head, content]);
  }

  function emptyLibrary() {
    const user = R.user();
    return R.el('div', 'empty', [
      R.icon('music', 'lg'),
      R.el('h3', null, 'Your library is empty'),
      R.el('p', null, user && user.role === 'admin'
        ? 'Upload music or point the server at a folder, then rescan.'
        : 'Ask your server admin to add some music.'),
      user && user.role === 'admin' ? R.el('div', 'btns', [R.el('a', 'btn primary', 'Upload music', { href: '/dashboard#/library' })]) : null,
    ]);
  }

  /** Track table. opts: { album: bool, art: bool } */
  function trackTable(list, opts) {
    const o = Object.assign({ album: true, art: true }, opts);
    const table = R.el('table', 'tracks');
    const head = R.el('tr', null, [
      R.el('th', 'num', '#'), R.el('th', null, 'Title'),
      o.album ? R.el('th', 'album', 'Album') : null,
      R.el('th', 'fmt', 'Format'), R.el('th', 'ly', 'Lyrics'),
      R.el('th', 'dur', R.icon('clock', 'sm', 'Duration')),
    ]);
    table.append(R.el('thead', null, head));
    const body = R.el('tbody');
    const renderRow = (track, i) => {
      const playIt = () => Player.playList(list, i);
      const row = R.el('tr', 'track', null, { 'data-track-id': track.id, tabindex: '0' });
      row.addEventListener('dblclick', playIt);
      row.addEventListener('click', () => { body.querySelectorAll('tr.selected').forEach((r) => r.classList.remove('selected')); row.classList.add('selected'); });
      row.addEventListener('keydown', (e) => { if (e.key === 'Enter') playIt(); });
      const num = R.el('td', 'num', [R.el('span', 'n', String(i + 1)), R.el('button', 'row-play', R.icon('play', 'sm'), { type: 'button', 'aria-label': 'Play ' + track.title, onclick: playIt })]);
      const sub = R.el('div', 't-sub', [
        R.isVideo(track) ? R.el('span', 'badge', 'Video') : null, R.isVideo(track) ? ' ' : null,
        R.el('a', null, track.artistName, { href: '#/artist/' + encodeURIComponent(track.artistId), onclick: (e) => e.stopPropagation() }),
      ]);
      const cell = R.el('div', 't-cell', [o.art ? R.artwork(track.title, R.artUrl(track)) : null, R.el('div', 't-text', [R.el('div', 't-title', track.title), sub])]);
      const ly = track.lyrics || 'none';
      R.append(row, [
        num, R.el('td', null, cell),
        o.album ? R.el('td', 'album ellipsis', track.albumId ? R.el('a', null, track.albumTitle || '', { href: '#/album/' + encodeURIComponent(track.albumId), style: { color: 'inherit' } }) : '') : null,
        R.el('td', 'fmt', R.el('span', 'badge', R.formatOf(track))),
        R.el('td', 'ly', R.el('span', 'status ' + ly, ly === 'synced' ? 'Synced' : ly === 'plain' ? 'Plain' : 'None')),
        R.el('td', 'dur tabular', R.fmtTime(track.durationMs)),
      ]);
      body.append(row);
    };
    // Big libraries: render rows in pages as the user scrolls instead of thousands at once.
    const PAGE = 200;
    let shown = 0;
    const more = () => {
      const end = Math.min(list.length, shown + PAGE);
      for (let i = shown; i < end; i++) renderRow(list[i], i);
      shown = end;
      markPlaying();
      return shown < list.length;
    };
    more();
    table.append(body);
    if (shown < list.length && 'IntersectionObserver' in window) {
      const sentinel = R.el('div', null, null, { 'aria-hidden': 'true', style: { height: '1px' } });
      const io = new IntersectionObserver((entries) => {
        if (entries.some((en) => en.isIntersecting) && !more()) { io.disconnect(); sentinel.remove(); }
      }, { root: document.getElementById('main'), rootMargin: '1200px 0px' });
      setTimeout(() => io.observe(sentinel), 0);
      return R.el('div', 'table-wrap', [table, sentinel]);
    }
    while (shown < list.length) more();
    setTimeout(markPlaying, 0);
    return R.el('div', 'table-wrap', table);
  }

  function markPlaying() {
    const cur = Player.current();
    const playing = Player.isPlaying();
    document.querySelectorAll('tr.track').forEach((row) => {
      const on = !!cur && row.dataset.trackId === cur.id;
      row.classList.toggle('playing', on);
      const n = row.querySelector('.num .n');
      if (!n) return;
      if (on) {
        R.clear(n);
        n.append(R.el('span', 'eq' + (playing ? '' : ' paused'), [R.el('i'), R.el('i'), R.el('i')], { 'aria-label': playing ? 'Playing' : 'Paused' }));
      } else if (n.querySelector('.eq')) {
        n.textContent = String(Array.from(row.parentNode.children).indexOf(row) + 1);
      }
    });
    document.querySelectorAll('.side-item').forEach((item) => {
      item.classList.toggle('active', !!cur && (item.dataset.albumId === cur.albumId || item.dataset.trackId === cur.id));
    });
  }

  // --- sidebar library -------------------------------------------------------------------------
  let sideKind = 'albums';
  function renderSide(kind) {
    if (kind) sideKind = kind;
    const list = document.getElementById('libList');
    if (!list) return;
    R.clear(list);
    document.querySelectorAll('#libChips .chip').forEach((c) => {
      const on = c.dataset.kind === sideKind;
      c.classList.toggle('active', on);
      c.setAttribute('aria-selected', String(on));
    });
    let items = [];
    if (sideKind === 'artists') {
      items = state.artists.map((a) => {
        const cover = (state.byArtist.get(a.id) || []).find((t) => t.albumId);
        return sideItem('#/artist/' + encodeURIComponent(a.id), a.name, 'Artist', R.artwork(a.name, cover ? R.albumCoverUrl(cover.albumId) : null, 'round'));
      });
    } else if (sideKind === 'videos') {
      const vids = videos();
      items = vids.map((v) => {
        const item = sideItem('#/video/' + encodeURIComponent(v.id), v.title, 'Video · ' + v.artistName, R.artwork(v.title, R.artUrl(v)));
        item.dataset.trackId = v.id;
        item.addEventListener('click', (e) => { e.preventDefault(); Player.playList(vids, vids.indexOf(v)); location.hash = '#/video/' + encodeURIComponent(v.id); });
        return item;
      });
    } else {
      items = recentAlbums().map((a) => {
        const item = sideItem('#/album/' + encodeURIComponent(a.id), a.title, 'Album · ' + (a.artistName || ''), R.artwork(a.title, R.albumCoverUrl(a.id)));
        item.dataset.albumId = a.id;
        return item;
      });
    }
    if (!items.length) list.append(R.el('p', 'muted', state.loaded ? 'Nothing here yet.' : 'Loading…', { style: { padding: '8px 12px', fontSize: '14px' } }));
    items.forEach((i) => list.append(i));
    markPlaying();
  }
  function sideItem(href, title, sub, art) {
    return R.el('a', 'side-item', [art, R.el('div', 'ellipsis', [R.el('div', 'side-item-title ellipsis', title), R.el('div', 'side-item-sub ellipsis', sub)])], { href });
  }

  // --- views -----------------------------------------------------------------------------------
  function greeting() {
    const h = new Date().getHours();
    return h < 5 ? 'Good night' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening';
  }

  async function home() {
    setTint('var(--hero)');
    const v = R.clear(view());
    v.append(R.el('h1', 'page-title', greeting()));
    await load();
    if (!state.tracks.length) { v.append(emptyLibrary()); return; }
    const quick = R.el('div', 'quick-grid');
    const picks = recentAlbums().slice(0, 6);
    for (const album of picks) {
      const tracks = state.byAlbum.get(album.id) || [];
      const tile = R.el('a', 'quick', [R.artwork(album.title, R.albumCoverUrl(album.id)), R.el('span', 'quick-title ellipsis', album.title), playFab('Play ' + album.title, () => Player.playList(tracks, 0))], { href: '#/album/' + encodeURIComponent(album.id) });
      quick.append(tile);
    }
    if (picks.length) v.append(quick);
    const recentTracks = state.tracks.slice().sort((a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0)).slice(0, 12);
    v.append(section('Recently added', '#/recent', grid(recentAlbums().slice(0, 12).map(albumCard))));
    const vids = videos();
    if (vids.length) v.append(section('Videos', '#/videos', R.el('div', 'vgrid', vids.slice(0, 8).map((t) => trackCard(t, vids)))));
    if (state.artists.length) v.append(section('Artists', '#/artists', grid(state.artists.slice(0, 12).map(artistCard))));
    if (!state.albums.length) v.append(section('Songs', '#/songs', grid(recentTracks.map((t) => trackCard(t, recentTracks)))));
  }
  const grid = (cards) => R.el('div', 'card-grid', cards);

  async function albums() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Albums'));
    v.append(state.albums.length ? grid(state.albums.slice().sort((a, b) => a.title.localeCompare(b.title)).map(albumCard)) : emptyLibrary());
  }

  async function album(id) {
    const v = R.clear(view());
    await load();
    const a = albumById(id);
    if (!a) { setTint(null); v.append(R.el('div', 'empty', [R.el('h3', null, 'Album not found'), R.el('a', 'btn', 'Go home', { href: '#/home' })])); return; }
    const tracks = state.byAlbum.get(id) || [];
    tintFromImage(R.albumCoverUrl(id), a.title);
    const missing = tracks.filter((t) => (t.lyrics || 'none') === 'none').length;
    v.append(R.el('div', 'hero', [
      R.artwork(a.title, R.albumCoverUrl(id), null, { eager: true }),
      R.el('div', 'hero-text', [
        R.el('span', 'hero-kind', a.isVideo ? 'Videos' : 'Album'),
        R.el('h1', 'hero-title', a.title),
        R.el('div', 'hero-meta', [
          R.el('a', null, R.el('strong', null, a.artistName || 'Unknown artist'), { href: '#/artist/' + encodeURIComponent(a.artistId), style: { color: 'inherit' } }),
          a.year ? R.el('span', 'sep', '· ' + a.year) : null,
          R.el('span', 'sep', '· ' + tracks.length + (tracks.length === 1 ? ' song' : ' songs') + ', ' + R.fmtLong(a.durationMs)),
        ]),
      ]),
    ]));
    const actions = R.el('div', 'action-row', [
      playFab('Play ' + a.title, () => Player.playList(tracks, 0)),
      R.iconButton('shuffle', 'Shuffle play', () => Player.playList(tracks, 0, { shuffle: true })),
    ]);
    if (missing) {
      actions.append(R.el('a', 'btn ghost small', [R.icon('lyrics', 'sm'), missing + ' without lyrics'], {
        href: tracks.find((t) => (t.lyrics || 'none') === 'none') ? '#/lyrics/' + encodeURIComponent(tracks.find((t) => (t.lyrics || 'none') === 'none').id) : '#',
        title: 'Open the lyrics editor for the first song without lyrics',
      }));
    }
    v.append(actions, trackTable(tracks, { album: false, art: false }));
  }

  async function artists() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Artists'));
    v.append(state.artists.length ? grid(state.artists.map(artistCard)) : emptyLibrary());
  }

  async function artist(id) {
    const v = R.clear(view());
    await load();
    const a = artistById(id);
    if (!a) { setTint(null); v.append(R.el('div', 'empty', [R.el('h3', null, 'Artist not found'), R.el('a', 'btn', 'Go home', { href: '#/home' })])); return; }
    const tracks = (state.byArtist.get(id) || []).slice().sort(byTrackOrder);
    const albumsOf = state.albums.filter((x) => x.artistId === id);
    const cover = tracks.find((t) => t.albumId);
    tintFromImage(cover ? R.albumCoverUrl(cover.albumId) : null, a.name);
    v.append(R.el('div', 'hero', [
      R.artwork(a.name, cover ? R.albumCoverUrl(cover.albumId) : null, 'round', { eager: true }),
      R.el('div', 'hero-text', [
        R.el('span', 'hero-kind', 'Artist'),
        R.el('h1', 'hero-title', a.name),
        R.el('div', 'hero-meta', R.el('span', null, tracks.length + (tracks.length === 1 ? ' song' : ' songs') + (albumsOf.length ? ' · ' + albumsOf.length + (albumsOf.length === 1 ? ' album' : ' albums') : ''))),
      ]),
    ]));
    v.append(R.el('div', 'action-row', [playFab('Play ' + a.name, () => Player.playList(tracks, 0)), R.iconButton('shuffle', 'Shuffle play', () => Player.playList(tracks, 0, { shuffle: true }))]));
    v.append(section('Songs', null, trackTable(tracks.slice(0, 10))));
    if (albumsOf.length) v.append(section('Albums', null, grid(albumsOf.map(albumCard))));
  }

  async function songs() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Songs'));
    v.append(state.tracks.length ? trackTable(state.tracks) : emptyLibrary());
  }

  async function recent() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Recently added'));
    const list = state.tracks.slice().sort((a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0)).slice(0, 200);
    v.append(list.length ? trackTable(list) : emptyLibrary());
  }

  async function videosView() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Videos'));
    const vids = videos();
    v.append(vids.length ? grid(vids.map((t) => trackCard(t, vids))) : R.el('div', 'empty', [R.icon('video', 'lg'), R.el('h3', null, 'No videos yet'), R.el('p', null, 'MP4, WebM and MKV files show up here.')]));
  }

  async function libraryView() {
    setTint(null);
    const v = R.clear(view());
    await load();
    v.append(R.el('h1', 'page-title', 'Your library'));
    const chips = R.el('div', 'chips');
    const box = R.el('div');
    const show = (kind) => {
      chips.querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c.dataset.kind === kind));
      R.clear(box);
      if (kind === 'artists') box.append(grid(state.artists.map(artistCard)));
      else if (kind === 'songs') box.append(trackTable(state.tracks));
      else if (kind === 'videos') { const vids = videos(); box.append(R.el('div', 'vgrid', vids.map((t) => trackCard(t, vids)))); }
      else box.append(grid(recentAlbums().map(albumCard)));
    };
    for (const [kind, label] of [['albums', 'Albums'], ['artists', 'Artists'], ['songs', 'Songs'], ['videos', 'Videos']]) {
      chips.append(R.el('button', 'chip', label, { type: 'button', 'data-kind': kind, onclick: () => show(kind) }));
    }
    v.append(chips, box);
    show('albums');
  }

  async function search(query) {
    setTint(null);
    const v = R.clear(view());
    await load();
    const qText = (query || '').trim();
    if (!qText) {
      v.append(R.el('h1', 'page-title', 'Browse all'));
      const tiles = [
        ['Songs', '#/songs', 0], ['Albums', '#/albums', 1], ['Artists', '#/artists', 3],
        ['Recently added', '#/recent', 2], ['Videos', '#/videos', 1],
      ];
      v.append(R.el('div', 'browse-grid', tiles.map(([label, href, g]) => R.el('a', 'browse-tile fallback g' + g, label, { href, style: { placeItems: 'start', display: 'block' } }))));
      return;
    }
    const needle = qText.toLowerCase();
    const has = (s) => (s || '').toLowerCase().includes(needle);
    const tracks = state.tracks.filter((t) => has(t.title) || has(t.artistName) || has(t.albumTitle));
    const albumsHit = state.albums.filter((a) => has(a.title) || has(a.artistName));
    const artistsHit = state.artists.filter((a) => has(a.name));
    if (!tracks.length && !albumsHit.length && !artistsHit.length) {
      v.append(R.el('div', 'empty', [R.icon('search', 'lg'), R.el('h3', null, 'No results for “' + qText + '”'), R.el('p', null, 'Check the spelling, or try fewer words.')]));
      return;
    }
    const top = artistsHit[0] ? { kind: 'Artist', title: artistsHit[0].name, href: '#/artist/' + encodeURIComponent(artistsHit[0].id), art: R.artwork(artistsHit[0].name, null, 'round'), tracks: state.byArtist.get(artistsHit[0].id) || [] }
      : albumsHit[0] ? { kind: 'Album · ' + (albumsHit[0].artistName || ''), title: albumsHit[0].title, href: '#/album/' + encodeURIComponent(albumsHit[0].id), art: R.artwork(albumsHit[0].title, R.albumCoverUrl(albumsHit[0].id)), tracks: state.byAlbum.get(albumsHit[0].id) || [] }
        : { kind: 'Song · ' + tracks[0].artistName, title: tracks[0].title, href: '#/now-playing', art: R.artwork(tracks[0].title, R.artUrl(tracks[0])), tracks: [tracks[0]] };
    const topCard = R.el('a', 'top-result', [top.art, R.el('div', 'top-result-title ellipsis', top.title), R.el('span', 'badge', top.kind), playFab('Play ' + top.title, () => Player.playList(top.tracks, 0))], { href: top.href });
    v.append(R.el('div', 'search-top', [
      section('Top result', null, topCard),
      tracks.length ? section('Songs', null, trackTable(tracks.slice(0, 5), { album: false })) : R.el('div'),
    ]));
    if (artistsHit.length) v.append(section('Artists', null, grid(artistsHit.slice(0, 12).map(artistCard))));
    if (albumsHit.length) v.append(section('Albums', null, grid(albumsHit.slice(0, 12).map(albumCard))));
    if (tracks.length > 5) v.append(section('All songs', null, trackTable(tracks)));
  }

  /** Called after lyrics change so tables and the album page show the new state. */
  function setTrackLyrics(trackId, flag) {
    const t = state.tracks.find((x) => x.id === trackId);
    if (t) t.lyrics = flag;
  }

  return {
    state, load, home, albums, album, artists, artist, songs, recent, videos: videosView, library: libraryView, search,
    renderSide, markPlaying, setTint, setTrackLyrics, trackById: (id) => state.tracks.find((t) => t.id === id),
  };
})();
