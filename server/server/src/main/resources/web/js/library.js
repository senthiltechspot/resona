/* Library data and views: home, albums, artists, songs, videos, recently added, search. */
const Library = (() => {
  const R = RESONA;
  const view = () => document.getElementById('view');
  const main = () => document.getElementById('main');

  const state = { tracks: [], albums: [], artists: [], byAlbum: new Map(), byArtist: new Map(), loaded: false, loading: null };

  // Hero tints per placeholder gradient (darker versions of design/tokens.json artworkGradients).
  const GRADIENT_TINTS = ['#1D5C3C', '#33345A', '#5C4530', '#5B3B52'];

  // Stale-while-revalidate: the last library seen (kept in IndexedDB) is shown at once, then the
  // server is asked for changes (an ETag makes "no changes" a tiny 304). If anything changed, the
  // current page is drawn again; playback is never interrupted.
  let revalidating = null;
  function apply(t, a, r) {
    state.tracks = Array.isArray(t) ? t : [];
    state.albums = Array.isArray(a) ? a : [];
    state.artists = Array.isArray(r) ? r : [];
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
      const withArt = list.find((x) => x.artVersion);
      album.artVersion = withArt ? withArt.artVersion : null;
    }
    buildPairs();
    state.version = (state.version || 0) + 1;
    state.loaded = true;
  }

  // --- song ↔ music video pairs --------------------------------------------------------------
  // A song and its video are the same title once the usual upload noise is removed ("Official
  // Video", "(Lyrics)", "[dQw4w9WgXcQ]", "｜ Movie name"…). Importing a link as "Both" makes exactly
  // such a pair. The pair lets people switch between listening and watching at the same moment.
  const NOISE = /\b(official|music|lyrics?|lyrical|video|audio|full|song|hd|4k|1080p|720p|remastered|visuali[sz]er|mv|hq)\b/g;
  const NOISE_ANY = new RegExp(NOISE.source);
  function songKey(title) {
    let t = String(title || '').toLowerCase();
    t = t.replace(/\[[^\]]*\]/g, ' ').replace(/\([^)]*\)/g, (m) => (NOISE_ANY.test(m) ? ' ' : m));
    t = t.split(/[｜|⧸]/)[0];
    t = t.replace(NOISE, ' ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    return t;
  }
  function buildPairs() {
    state.pairs = new Map();
    const songsByKey = new Map();
    for (const t of state.tracks) if (!R.isVideo(t)) { const k = songKey(t.title); if (k && !songsByKey.has(k)) songsByKey.set(k, t); }
    for (const v of state.tracks) {
      if (!R.isVideo(v)) continue;
      const song = songsByKey.get(songKey(v.title));
      if (song && !state.pairs.has(song.id)) { state.pairs.set(song.id, v); state.pairs.set(v.id, song); }
    }
  }
  /** The music and video versions of [t] (either may be null). */
  function versionsOf(t) {
    if (!t) return { music: null, video: null };
    const other = state.pairs && state.pairs.get(t.id);
    return R.isVideo(t) ? { music: other || null, video: t } : { music: t, video: other || null };
  }

  /**
   * Music · Video · Lyrics for what's playing. Music plays the song (or a video's sound with its
   * artwork), Video plays its music video, and switching keeps the position.
   */
  function modeSwitch(active) {
    const t = Player.current();
    const { music, video } = versionsOf(t);
    const go = (mode) => {
      const cur = Player.current();
      if (!cur) return;
      if (mode === 'video' && video) {
        if (cur.id !== video.id) Player.switchTo(video);
        location.hash = '#/video/' + encodeURIComponent(video.id);
      } else if (mode === 'music') {
        if (music && cur.id !== music.id) Player.switchTo(music);
        location.hash = '#/now-playing/music';
      } else if (mode === 'lyrics') {
        location.hash = '#/now-playing/lyrics';
      }
    };
    const btn = (mode, icon, label, enabled, title) => R.el('button', 'mode-btn' + (active === mode ? ' active' : ''), [R.icon(icon, 'sm'), label], {
      type: 'button', disabled: !enabled, title: title || label, 'aria-pressed': String(active === mode), onclick: () => go(mode),
    });
    return R.el('div', 'mode-switch', [
      btn('music', 'music', 'Music', !!t, video && !music ? 'Listen to this video' : 'Listen'),
      btn('video', 'video', 'Video', !!video, video ? 'Watch the video' : 'No video for this song'),
      btn('lyrics', 'lyrics', 'Lyrics', !!t),
    ], { role: 'group', 'aria-label': 'View as' });
  }
  async function fetchAll() {
    const [t, a, r] = await Promise.all([R.get('/api/library/tracks'), R.get('/api/library/albums'), R.get('/api/library/artists')]);
    if (!t.ok || !a.ok || !r.ok) return null;
    return { t: t.data, a: a.data, r: r.data };
  }
  function revalidate() {
    if (revalidating) return revalidating;
    revalidating = (async () => {
      const fresh = await fetchAll();
      revalidating = null;
      if (!fresh) return false;
      const sig = JSON.stringify([fresh.t, fresh.a, fresh.r]);
      R.snapshot.set('library', { sig, ...fresh, at: Date.now() });
      if (sig === state.sig) return false;
      state.sig = sig;
      apply(fresh.t, fresh.a, fresh.r);
      renderSide();
      return true;
    })();
    return revalidating;
  }
  async function load(force) {
    if (state.loaded && !force) return;
    if (state.loading && !force) return state.loading;
    state.loading = (async () => {
      const snap = !state.loaded ? await R.snapshot.get('library') : null;
      if (snap && snap.t) {
        state.sig = snap.sig;
        apply(snap.t, snap.a, snap.r);
        renderSide();
        // Draw from the snapshot now; redraw the page only if the server has something newer.
        revalidate().then((changed) => { if (changed) document.dispatchEvent(new CustomEvent('resona:library-changed')); });
      } else {
        await revalidate();
        if (!state.loaded) apply([], [], []);
      }
      state.loading = null;
    })();
    return state.loading;
  }
  function push(map, key, value) { if (!map.has(key)) map.set(key, []); map.get(key).push(value); }
  function byTrackOrder(a, b) { return (a.title || '').localeCompare(b.title || '', undefined, { numeric: true }); }
  const albumById = (id) => state.albums.find((a) => a.id === id);
  /** An album's cover URL, versioned so it caches; null when the library knows it has no artwork. */
  const coverUrl = (id) => {
    const a = albumById(id);
    if (a && state.loaded && !a.artVersion) return null;
    return R.albumCoverUrl(id, null, a && a.artVersion);
  };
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
    // On the card of what is already playing, the button pauses and resumes instead of starting over.
    b.addEventListener('click', (e) => { e.preventDefault(); e.stopPropagation(); if (b.closest('.is-live')) Player.toggle(); else onclick(); });
    return b;
  }

  function albumCard(album) {
    const tracks = state.byAlbum.get(album.id) || [];
    const card = R.el('a', 'card', null, { href: '#/album/' + encodeURIComponent(album.id), 'data-album-id': album.id });
    const wrap = R.el('div', 'card-art-wrap', [R.artwork(album.title, coverUrl(album.id)), playFab('Play ' + album.title, () => Player.playList(tracks, 0), true)]);
    card.append(wrap, R.el('div', 'card-title ellipsis', album.title), R.el('div', 'card-sub', [album.year, album.artistName].filter(Boolean).join(' · ') || 'Album'));
    return card;
  }
  function artistCard(artist) {
    const tracks = state.byArtist.get(artist.id) || [];
    const card = R.el('a', 'card', null, { href: '#/artist/' + encodeURIComponent(artist.id), 'data-artist-id': artist.id });
    const cover = tracks.find((t) => t.albumId);
    const wrap = R.el('div', 'card-art-wrap', [R.artwork(artist.name, cover ? coverUrl(cover.albumId) : null, 'round'), playFab('Play ' + artist.name, () => Player.playList(tracks, 0), true)]);
    card.append(wrap, R.el('div', 'card-title ellipsis', artist.name), R.el('div', 'card-sub', 'Artist'));
    return card;
  }
  function trackCard(track, list) {
    if (R.isVideo(track)) {
      // Videos get 16:9 thumbnails and open the video player page.
      const vcard = R.el('a', 'vcard', [VideoView.thumb(track), R.el('div', 'vcard-meta', R.el('div', 'ellipsis', [R.el('div', 'vcard-title', track.title), R.el('div', 'muted', track.artistName)]))], {
        href: '#/video/' + encodeURIComponent(track.id), 'data-track-id': track.id,
        onclick: (e) => { e.preventDefault(); if (!isCurrent(track)) Player.playList(list, list.indexOf(track)); location.hash = '#/video/' + encodeURIComponent(track.id); },
      });
      return vcard;
    }
    const card = R.el('a', 'card', null, { href: '#/now-playing', 'data-track-id': track.id, onclick: (e) => { e.preventDefault(); if (isCurrent(track)) location.hash = '#/now-playing'; else Player.playList(list, list.indexOf(track)); } });
    const wrap = R.el('div', 'card-art-wrap', [R.trackArt(track), playFab('Play ' + track.title, () => Player.playList(list, list.indexOf(track)), true)]);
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
      // A finger has no double-click: one tap plays. With a mouse, a click selects.
      row.addEventListener('click', (e) => { if (window.matchMedia('(pointer: coarse)').matches && !e.target.closest('a, button')) { playIt(); return; } body.querySelectorAll('tr.selected').forEach((r) => r.classList.remove('selected')); row.classList.add('selected'); });
      row.addEventListener('keydown', (e) => { if (e.key === 'Enter') playIt(); });
      const num = R.el('td', 'num', [R.el('span', 'n', String(i + 1)), R.el('button', 'row-play', R.icon('play', 'sm'), { type: 'button', 'aria-label': 'Play ' + track.title, onclick: playIt })]);
      const sub = R.el('div', 't-sub', [
        R.isVideo(track) ? R.el('span', 'badge', 'Video') : null, R.isVideo(track) ? ' ' : null,
        R.el('a', null, track.artistName, { href: '#/artist/' + encodeURIComponent(track.artistId), onclick: (e) => e.stopPropagation() }),
      ]);
      const cell = R.el('div', 't-cell', [o.art ? R.trackArt(track) : null, R.el('div', 't-text', [R.el('div', 't-title', track.title), sub])]);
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
      const eq = n.querySelector('.eq');
      if (on && eq) {
        eq.classList.toggle('paused', !playing);
        eq.setAttribute('aria-label', playing ? 'Playing' : 'Paused');
      } else if (on) {
        R.clear(n);
        n.append(R.el('span', 'eq' + (playing ? '' : ' paused'), [R.el('i'), R.el('i'), R.el('i')], { 'aria-label': playing ? 'Playing' : 'Paused' }));
      } else if (n.querySelector('.eq')) {
        n.textContent = String(Array.from(row.parentNode.children).indexOf(row) + 1);
      }
    });
    document.querySelectorAll('.side-item').forEach((item) => {
      item.classList.toggle('active', !!cur && (item.dataset.albumId === cur.albumId || item.dataset.trackId === cur.id));
    });
    // Cards and tiles for the playing song, its album or its artist show a live equaliser, and their play
    // button turns into pause, wherever they appear (home, search, grids, videos).
    document.querySelectorAll('.card, .quick, .vcard, .top-result, .vcontinue').forEach((el) => {
      const d = el.dataset;
      const on = !!cur && ((d.trackId && d.trackId === cur.id) || (d.albumId && d.albumId === cur.albumId) || (d.artistId && d.artistId === cur.artistId));
      el.classList.toggle('is-live', on);
      el.classList.toggle('live-paused', on && !playing);
      const host = el.querySelector('.card-art-wrap, .vthumb') || el;
      let badge = host.querySelector(':scope > .live-badge');
      if (on && !badge) {
        badge = R.el('span', 'live-badge', [R.el('span', 'eq', [R.el('i'), R.el('i'), R.el('i')]), R.el('span', 'live-text')]);
        host.append(badge);
      } else if (!on && badge) badge.remove();
      if (badge) {
        badge.querySelector('.eq').classList.toggle('paused', !playing);
        const txt = badge.querySelector('.live-text');
        const want = playing ? 'Playing' : 'Paused';
        if (txt.textContent !== want) txt.textContent = want;
      }
      const fab = el.querySelector('.play-fab');
      if (fab) {
        const want = on && playing ? 'pause' : 'play';
        if (fab.dataset.icon !== want) { fab.dataset.icon = want; R.clear(fab); fab.append(R.icon(want)); }
      }
      const resume = el.querySelector('.resume-btn');
      const label = on ? (playing ? 'Pause' : 'Play') : 'Resume';
      if (resume && resume.dataset.label !== label) { resume.dataset.label = label; R.clear(resume); resume.append(R.icon(on && playing ? 'pause' : 'play', 'sm'), label); }
    });
    watchView();
    if (viewObserver) viewObserver.takeRecords(); // our own badge changes are not new content
  }
  // Pages render cards at different times (async loads, infinite scroll), so re-mark whenever the view changes.
  let viewObserver = null;
  function watchView() {
    const v = document.getElementById('view');
    if (viewObserver || !v) return;
    let queued = false;
    viewObserver = new MutationObserver(() => {
      if (queued) return;
      queued = true;
      requestAnimationFrame(() => { queued = false; markPlaying(); });
    });
    viewObserver.observe(v, { childList: true, subtree: true });
  }
  const isCurrent = (t) => { const c = Player.current(); return !!c && c.id === t.id; };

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
    const sortHost = document.getElementById('libSort');
    if (sortHost) { R.clear(sortHost); sortHost.append(sortSelect(sideKind, () => renderSide())); }
    if (sideKind === 'artists') {
      items = sortedOf('artists', state.artists).map((a) => {
        const cover = (state.byArtist.get(a.id) || []).find((t) => t.albumId);
        return sideItem('#/artist/' + encodeURIComponent(a.id), a.name, 'Artist', R.artwork(a.name, cover ? coverUrl(cover.albumId) : null, 'round'));
      });
    } else if (sideKind === 'videos') {
      const vids = sortedOf('videos', videos());
      items = vids.map((v) => {
        const item = sideItem('#/video/' + encodeURIComponent(v.id), v.title, 'Video · ' + v.artistName, R.trackArt(v));
        item.dataset.trackId = v.id;
        item.addEventListener('click', (e) => { e.preventDefault(); Player.playList(vids, vids.indexOf(v)); location.hash = '#/video/' + encodeURIComponent(v.id); });
        return item;
      });
    } else {
      items = sortedOf('albums', state.albums).map((a) => {
        const item = sideItem('#/album/' + encodeURIComponent(a.id), a.title, 'Album · ' + (a.artistName || ''), R.artwork(a.title, coverUrl(a.id)));
        item.dataset.albumId = a.id;
        return item;
      });
    }
    if (state.tracks.length) {
      const all = sideItem('#/songs', 'All songs', 'Playlist · ' + state.tracks.length + (state.tracks.length === 1 ? ' song' : ' songs'), R.el('div', 'art all-songs-art', R.icon('music', 'sm')));
      all.classList.add('pinned');
      all.dataset.route = 'songs';
      list.append(all);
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

  /** Waits for the library, showing placeholder cards in [v] the first time it loads. */
  async function ready(v, kind) {
    if (state.loaded) return load();
    const sk = kind === 'rows' ? R.skeletonRows(10) : R.skeletonGrid(12);
    v.append(sk);
    try { await load(); } finally { sk.remove(); }
  }

  async function home() {
    setTint('var(--hero)');
    const v = R.clear(view());
    v.append(R.el('h1', 'page-title', greeting()));
    await ready(v);
    if (!state.tracks.length) { v.append(emptyLibrary()); return; }
    const quick = R.el('div', 'quick-grid');
    const picks = recentAlbums().slice(0, 6);
    for (const album of picks) {
      const tracks = state.byAlbum.get(album.id) || [];
      const tile = R.el('a', 'quick', [R.artwork(album.title, coverUrl(album.id)), R.el('span', 'quick-title ellipsis', album.title), playFab('Play ' + album.title, () => Player.playList(tracks, 0))], { href: '#/album/' + encodeURIComponent(album.id), 'data-album-id': album.id });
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

  // --- sorting for album, artist and video lists (pages, library and the desktop sidebar) ----------
  const byText = (x, y) => (x || '').localeCompare(y || '', undefined, { sensitivity: 'base', numeric: true });
  const artistAdded = (a) => (state.byArtist.get(a.id) || []).reduce((m, t) => Math.max(m, t.addedAtMs || 0), 0);
  const GRID_SORTS = {
    albums: {
      recent: ['Recently added', (a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0)],
      az: ['Title A–Z', (a, b) => byText(a.title, b.title)],
      artist: ['Artist', (a, b) => byText(a.artistName, b.artistName) || byText(a.title, b.title)],
      year: ['Year', (a, b) => (b.year || 0) - (a.year || 0) || byText(a.title, b.title)],
    },
    artists: {
      az: ['Name A–Z', (a, b) => byText(a.name, b.name)],
      recent: ['Recently added', (a, b) => artistAdded(b) - artistAdded(a)],
      songs: ['Most songs', (a, b) => (state.byArtist.get(b.id) || []).length - (state.byArtist.get(a.id) || []).length || byText(a.name, b.name)],
    },
    videos: {
      recent: ['Recently added', (a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0)],
      az: ['Title A–Z', (a, b) => byText(a.title, b.title)],
      artist: ['Artist', (a, b) => byText(a.artistName, b.artistName) || byText(a.title, b.title)],
    },
  };
  const GRID_SORT_KEY = 'resona.gridSort';
  const gridSort = (() => {
    const d = { albums: 'recent', artists: 'az', videos: 'recent' };
    try { return Object.assign(d, JSON.parse(localStorage.getItem(GRID_SORT_KEY) || '{}')); } catch (e) { return d; }
  })();
  function sortedOf(kind, list) {
    const sorts = GRID_SORTS[kind];
    const cmp = (sorts[gridSort[kind]] || Object.values(sorts)[0])[1];
    return list.slice().sort(cmp);
  }
  /** A "Sort by" select for [kind]; the choice is remembered and shared by every view of that kind. */
  function sortSelect(kind, onChange) {
    const sel = R.el('select', 'sort-select', Object.entries(GRID_SORTS[kind]).map(([k, [label]]) => R.el('option', null, label, { value: k })), { 'aria-label': 'Sort by', title: 'Sort by' });
    sel.value = GRID_SORTS[kind][gridSort[kind]] ? gridSort[kind] : Object.keys(GRID_SORTS[kind])[0];
    sel.addEventListener('change', () => {
      gridSort[kind] = sel.value;
      try { localStorage.setItem(GRID_SORT_KEY, JSON.stringify(gridSort)); } catch (e) { /* ignore */ }
      onChange();
      if (document.getElementById('libList') && sideKind === kind) renderSide();
    });
    return R.el('label', 'sort-wrap', [R.el('span', 'sr-only', 'Sort by'), sel]);
  }
  function sortedPage(title, kind, items, render) {
    const v = R.clear(view());
    const box = R.el('div');
    const draw = () => { R.clear(box); box.append(render(sortedOf(kind, items))); };
    v.append(R.el('div', 'page-head-row', [R.el('h1', 'page-title', title), R.el('span', 'spacer'), sortSelect(kind, draw)]), box);
    draw();
  }

  async function albums() {
    setTint(null);
    const v = R.clear(view());
    await ready(v);
    if (!state.albums.length) { v.append(R.el('h1', 'page-title', 'Albums'), emptyLibrary()); return; }
    sortedPage('Albums', 'albums', state.albums, (list) => grid(list.map(albumCard)));
  }

  async function album(id) {
    const v = R.clear(view());
    await ready(v);
    const a = albumById(id);
    if (!a) { setTint(null); v.append(R.el('div', 'empty', [R.el('h3', null, 'Album not found'), R.el('a', 'btn', 'Go home', { href: '#/home' })])); return; }
    const tracks = state.byAlbum.get(id) || [];
    tintFromImage(coverUrl(id), a.title);
    const missing = tracks.filter((t) => (t.lyrics || 'none') === 'none').length;
    v.append(R.el('div', 'hero', [
      R.artwork(a.title, coverUrl(id), null, { eager: true }),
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
    await ready(v);
    if (!state.artists.length) { v.append(R.el('h1', 'page-title', 'Artists'), emptyLibrary()); return; }
    sortedPage('Artists', 'artists', state.artists, (list) => grid(list.map(artistCard)));
  }

  async function artist(id) {
    const v = R.clear(view());
    await ready(v);
    const a = artistById(id);
    if (!a) { setTint(null); v.append(R.el('div', 'empty', [R.el('h3', null, 'Artist not found'), R.el('a', 'btn', 'Go home', { href: '#/home' })])); return; }
    const tracks = (state.byArtist.get(id) || []).slice().sort(byTrackOrder);
    const albumsOf = state.albums.filter((x) => x.artistId === id);
    const cover = tracks.find((t) => t.albumId);
    tintFromImage(cover ? coverUrl(cover.albumId) : null, a.name);
    v.append(R.el('div', 'hero', [
      R.artwork(a.name, cover ? coverUrl(cover.albumId) : null, 'round', { eager: true }),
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

  // --- all songs: sort, filter, play ----------------------------------------------------------
  const SONGS_KEY = 'resona.songs';
  const SORTS = {
    title: { label: 'Title', cmp: (a, b) => cmpText(a.title, b.title) },
    artist: { label: 'Artist', cmp: (a, b) => cmpText(a.artistName, b.artistName) || cmpText(a.albumTitle, b.albumTitle) || cmpText(a.title, b.title) },
    album: { label: 'Album', cmp: (a, b) => cmpText(a.albumTitle || '￿', b.albumTitle || '￿') || cmpText(a.title, b.title) },
    added: { label: 'Date added', cmp: (a, b) => (a.addedAtMs || 0) - (b.addedAtMs || 0), desc: true },
    duration: { label: 'Duration', cmp: (a, b) => (a.durationMs || 0) - (b.durationMs || 0) },
    year: { label: 'Year', cmp: (a, b) => (a.year || 0) - (b.year || 0) || cmpText(a.title, b.title), desc: true },
  };
  const FILTERS = {
    all: { label: 'All', test: () => true },
    music: { label: 'Music', test: (t) => !R.isVideo(t) },
    videos: { label: 'Videos', test: (t) => R.isVideo(t) },
    synced: { label: 'Synced lyrics', test: (t) => t.lyrics === 'synced' },
    nolyrics: { label: 'No lyrics', test: (t) => (t.lyrics || 'none') === 'none' },
    noart: { label: 'No artwork', test: (t) => t.hasArtwork === false },
  };
  function cmpText(a, b) { return String(a || '').localeCompare(String(b || ''), undefined, { numeric: true, sensitivity: 'base' }); }
  function songPrefs() {
    try { return Object.assign({ sort: 'title', desc: false, filter: 'all' }, JSON.parse(localStorage.getItem(SONGS_KEY) || '{}')); }
    catch (e) { return { sort: 'title', desc: false, filter: 'all' }; }
  }
  function saveSongPrefs(p) { try { localStorage.setItem(SONGS_KEY, JSON.stringify({ sort: p.sort, desc: p.desc, filter: p.filter })); } catch (e) { /* ignore */ } }

  async function songs() {
    setTint('#2D2A5C');
    const v = R.clear(view());
    await ready(v);
    if (!state.tracks.length) { v.append(R.el('h1', 'page-title', 'All songs'), emptyLibrary()); return; }
    const prefs = songPrefs();
    if (!SORTS[prefs.sort]) prefs.sort = 'title';
    if (!FILTERS[prefs.filter]) prefs.filter = 'all';
    let text = '';

    const meta = R.el('div', 'hero-meta');
    v.append(R.el('div', 'hero songs-hero', [
      R.el('div', 'art all-songs-art', R.icon('music', 'lg')),
      R.el('div', 'hero-text', [R.el('span', 'hero-kind', 'Playlist'), R.el('h1', 'hero-title', 'All songs'), meta]),
    ]));
    const current = () => {
      const f = FILTERS[prefs.filter].test;
      const needle = text.trim().toLowerCase();
      const list = state.tracks.filter((t) => f(t) && (!needle || (t.title + ' ' + t.artistName + ' ' + (t.albumTitle || '')).toLowerCase().includes(needle)));
      const cmp = SORTS[prefs.sort].cmp;
      list.sort((a, b) => (prefs.desc ? -cmp(a, b) : cmp(a, b)));
      return list;
    };

    const sortSel = R.el('select', 'sort-select', Object.entries(SORTS).map(([k, x]) => R.el('option', null, x.label, { value: k })), { 'aria-label': 'Sort by' });
    sortSel.value = prefs.sort;
    const dirBtn = R.el('button', 'icon-btn sort-dir', R.icon('sort', 'sm'), { type: 'button' });
    const setDirLabel = () => {
      const label = prefs.desc ? 'Descending' : 'Ascending';
      dirBtn.setAttribute('aria-label', 'Order: ' + label); dirBtn.title = label;
      dirBtn.classList.toggle('desc', prefs.desc);
    };
    const filterInput = R.el('input', null, null, { type: 'search', placeholder: 'Filter songs', 'aria-label': 'Filter songs' });
    const chips = R.el('div', 'chips songs-chips', Object.entries(FILTERS).map(([k, x]) =>
      R.el('button', 'chip' + (k === prefs.filter ? ' active' : ''), x.label, { type: 'button', 'data-kind': k, 'aria-pressed': String(k === prefs.filter) })));
    const box = R.el('div', 'songs-box');
    const actions = R.el('div', 'action-row songs-actions', [
      playFab('Play all songs', () => { const l = current(); if (l.length) Player.playList(l, 0); }),
      R.iconButton('shuffle', 'Shuffle all songs', () => { const l = current(); if (l.length) Player.playList(l, 0, { shuffle: true }); }),
      R.el('div', 'spacer'),
      R.el('label', 'pill-input songs-filter', [R.icon('search', 'sm'), filterInput]),
      R.el('label', 'sort-wrap', [R.el('span', 'sr-only', 'Sort by'), sortSel]), dirBtn,
    ]);
    v.append(actions, chips, box);

    const draw = () => {
      const list = current();
      R.clear(meta);
      const total = list.reduce((sum, t) => sum + (t.durationMs || 0), 0);
      R.append(meta, [R.el('strong', null, list.length + (list.length === 1 ? ' song' : ' songs')), R.el('span', 'sep', '· ' + R.fmtLong(total)),
        list.length !== state.tracks.length ? R.el('span', 'sep', '· of ' + state.tracks.length) : null]);
      R.clear(box);
      box.append(list.length ? trackTable(list) : R.el('div', 'empty', [R.icon('search', 'lg'), R.el('h3', null, 'No songs match'), R.el('p', null, 'Try another filter.')]));
    };
    sortSel.addEventListener('change', () => { prefs.sort = sortSel.value; prefs.desc = !!SORTS[prefs.sort].desc; setDirLabel(); saveSongPrefs(prefs); draw(); });
    dirBtn.addEventListener('click', () => { prefs.desc = !prefs.desc; setDirLabel(); saveSongPrefs(prefs); draw(); });
    chips.addEventListener('click', (e) => {
      const c = e.target.closest('.chip'); if (!c) return;
      prefs.filter = c.dataset.kind; saveSongPrefs(prefs);
      chips.querySelectorAll('.chip').forEach((x) => { const on = x === c; x.classList.toggle('active', on); x.setAttribute('aria-pressed', String(on)); });
      draw();
    });
    let t = null;
    filterInput.addEventListener('input', () => { clearTimeout(t); t = setTimeout(() => { text = filterInput.value; draw(); }, 120); });
    setDirLabel();
    draw();
  }

  async function recent() {
    setTint(null);
    const v = R.clear(view());
    await ready(v);
    v.append(R.el('h1', 'page-title', 'Recently added'));
    const list = state.tracks.slice().sort((a, b) => (b.addedAtMs || 0) - (a.addedAtMs || 0)).slice(0, 200);
    v.append(list.length ? trackTable(list) : emptyLibrary());
  }

  async function videosView() {
    setTint(null);
    const v = R.clear(view());
    await ready(v);
    v.append(R.el('h1', 'page-title', 'Videos'));
    const vids = videos();
    v.append(vids.length ? grid(vids.map((t) => trackCard(t, vids))) : R.el('div', 'empty', [R.icon('video', 'lg'), R.el('h3', null, 'No videos yet'), R.el('p', null, 'MP4, WebM and MKV files show up here.')]));
  }

  async function libraryView() {
    setTint(null);
    const v = R.clear(view());
    await ready(v);
    v.append(R.el('h1', 'page-title', 'Your library'));
    const chips = R.el('div', 'chips');
    const sortHost = R.el('div', 'lib-sort');
    const box = R.el('div');
    const show = (kind) => {
      if (kind === 'songs') { location.hash = '#/songs'; return; }
      chips.querySelectorAll('.chip').forEach((c) => c.classList.toggle('active', c.dataset.kind === kind));
      R.clear(sortHost); sortHost.append(sortSelect(kind, () => show(kind)));
      R.clear(box);
      if (kind === 'artists') box.append(grid(sortedOf('artists', state.artists).map(artistCard)));
      else if (kind === 'videos') { const vids = sortedOf('videos', videos()); box.append(R.el('div', 'vgrid', vids.map((t) => trackCard(t, vids)))); }
      else box.append(grid(sortedOf('albums', state.albums).map(albumCard)));
    };
    for (const [kind, label] of [['albums', 'Albums'], ['artists', 'Artists'], ['songs', 'Songs'], ['videos', 'Videos']]) {
      chips.append(R.el('button', 'chip', label, { type: 'button', 'data-kind': kind, onclick: () => show(kind) }));
    }
    v.append(R.el('div', 'lib-toolbar', [chips, R.el('span', 'spacer'), sortHost]), box);
    show('albums');
  }

  async function search(query) {
    setTint(null);
    const v = R.clear(view());
    await ready(v);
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
    const top = artistsHit[0] ? { live: { 'data-artist-id': artistsHit[0].id }, kind: 'Artist', title: artistsHit[0].name, href: '#/artist/' + encodeURIComponent(artistsHit[0].id), art: R.artwork(artistsHit[0].name, null, 'round'), tracks: state.byArtist.get(artistsHit[0].id) || [] }
      : albumsHit[0] ? { live: { 'data-album-id': albumsHit[0].id }, kind: 'Album · ' + (albumsHit[0].artistName || ''), title: albumsHit[0].title, href: '#/album/' + encodeURIComponent(albumsHit[0].id), art: R.artwork(albumsHit[0].title, coverUrl(albumsHit[0].id)), tracks: state.byAlbum.get(albumsHit[0].id) || [] }
        : { live: { 'data-track-id': tracks[0].id }, kind: 'Song · ' + tracks[0].artistName, title: tracks[0].title, href: '#/now-playing', art: R.trackArt(tracks[0]), tracks: [tracks[0]] };
    const topCard = R.el('a', 'top-result', [top.art, R.el('div', 'top-result-title ellipsis', top.title), R.el('span', 'badge', top.kind), playFab('Play ' + top.title, () => Player.playList(top.tracks, 0))], { href: top.href, title: top.title, ...top.live });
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
    state, load, ready, home, albums, album, artists, artist, songs, recent, videos: videosView, library: libraryView, search,
    renderSide, markPlaying, setTint, setTrackLyrics, trackById: (id) => state.tracks.find((t) => t.id === id),
    versionsOf, modeSwitch, songKey,
  };
})();
