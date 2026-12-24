/* Shared API, formatting and UI helpers for the player and the dashboard (no dependencies). */
const RESONA = (() => {
  const TOKEN_KEY = 'resona.token';
  const USER_KEY = 'resona.user';

  // --- session ------------------------------------------------------------------------------
  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } },
    del(k) { try { localStorage.removeItem(k); } catch (e) { /* private mode */ } },
  };
  const token = () => store.get(TOKEN_KEY) || '';
  const user = () => { try { return JSON.parse(store.get(USER_KEY) || 'null'); } catch (e) { return null; } };
  const MEDIA_KEY = 'resona.media';
  function setSession(t, u) { store.set(TOKEN_KEY, t); store.set(USER_KEY, JSON.stringify(u || null)); store.del(MEDIA_KEY); }
  function clearSession() { store.del(TOKEN_KEY); store.del(USER_KEY); store.del(MEDIA_KEY); media = ''; clearInterval(mediaTimer); snapshot.clear(); }
  async function signOut() {
    if (token()) await request('POST', '/api/auth/logout').catch(() => {});
    clearSession();
  }

  // --- local snapshot (IndexedDB) --------------------------------------------------------------
  // The last library the server sent, so the player can draw it instantly on the next visit and
  // refresh in the background. Falls back to nothing when IndexedDB is unavailable.
  const snapshot = (() => {
    let dbp = null;
    const open = () => dbp || (dbp = new Promise((resolve) => {
      try {
        const req = indexedDB.open('resona', 1);
        req.onupgradeneeded = () => req.result.createObjectStore('kv');
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => resolve(null);
      } catch (e) { resolve(null); }
    }));
    const run = async (mode, fn) => {
      const db = await open();
      if (!db) return undefined;
      return new Promise((resolve) => {
        try {
          const tx = db.transaction('kv', mode);
          const r = fn(tx.objectStore('kv'));
          tx.oncomplete = () => resolve(r && 'result' in r ? r.result : undefined);
          tx.onerror = tx.onabort = () => resolve(undefined);
        } catch (e) { resolve(undefined); }
      });
    };
    const scope = (k) => k + ':' + ((user() || {}).id || 'anon');
    return {
      get: (k) => run('readonly', (st) => st.get(scope(k))),
      set: (k, v) => run('readwrite', (st) => st.put(v, scope(k))),
      clear: () => run('readwrite', (st) => st.clear()),
    };
  })();

  // --- HTTP ---------------------------------------------------------------------------------
  // A thin bar at the top of the page while requests take longer than a moment.
  let inflight = 0; let progressTimer = null;
  function progress(delta) {
    inflight = Math.max(0, inflight + delta);
    let bar = document.getElementById('topProgress');
    if (!bar) { bar = el('div', 'top-progress', null, { id: 'topProgress', 'aria-hidden': 'true' }); document.body.append(bar); }
    clearTimeout(progressTimer);
    if (inflight > 0) progressTimer = setTimeout(() => { bar.classList.remove('done'); bar.classList.add('active'); }, 150);
    else if (bar.classList.contains('active')) { bar.classList.add('done'); progressTimer = setTimeout(() => bar.classList.remove('active', 'done'), 350); }
  }

  async function request(method, path, body, raw) {
    progress(1);
    try { return await send(method, path, body, raw); } finally { progress(-1); }
  }
  async function send(method, path, body, raw) {
    const headers = {};
    if (token()) headers.Authorization = 'Bearer ' + token();
    if (body !== undefined && !raw) headers['Content-Type'] = 'application/json';
    let res;
    try {
      res = await fetch(path, {
        method, headers,
        body: body === undefined ? undefined : (raw ? body : JSON.stringify(body)),
      });
    } catch (e) {
      return { ok: false, status: 0, data: { error: 'Can’t reach the server' } };
    }
    const text = await res.text();
    let data = null;
    if (text) { try { data = JSON.parse(text); } catch (e) { data = text; } }
    if (res.status === 401 && path !== '/api/auth/login') window.dispatchEvent(new CustomEvent('resona:unauthorized'));
    return { ok: res.ok, status: res.status, data };
  }
  const get = (p) => request('GET', p);
  const post = (p, b, raw) => request('POST', p, b, raw);
  const put = (p, b) => request('PUT', p, b);
  const del = (p) => request('DELETE', p);
  /**
   * Background requests (playback sync, play history, token refresh) never show the top bar: only
   * what the user asked for does.
   */
  const quiet = {
    get: (p) => send('GET', p),
    post: (p, b) => send('POST', p, b),
    put: (p, b) => send('PUT', p, b),
  };
  const errorOf = (res, fallback) => (res && res.data && res.data.error) || fallback;

  /** Raw-body upload with progress (fetch can't report upload progress). */
  function upload(path, file, onProgress) {
    return new Promise((resolve) => {
      const xhr = new XMLHttpRequest();
      xhr.open('POST', path);
      if (token()) xhr.setRequestHeader('Authorization', 'Bearer ' + token());
      xhr.upload.onprogress = (e) => { if (e.lengthComputable && onProgress) onProgress(e.loaded / e.total); };
      xhr.onload = () => {
        let data = null;
        try { data = JSON.parse(xhr.responseText); } catch (e) { data = xhr.responseText; }
        resolve({ ok: xhr.status >= 200 && xhr.status < 300, status: xhr.status, data });
      };
      xhr.onerror = () => resolve({ ok: false, status: 0, data: { error: 'Upload failed' } });
      xhr.send(file);
    });
  }

  // --- URLs ---------------------------------------------------------------------------------
  // Media elements can't send headers, so media URLs carry a short-lived media-only token (`mt`).
  // The session token itself never goes into a URL.
  let media = '';
  let mediaTimer = null;
  // The token is kept across page loads (until an hour before it expires) so media URLs stay the
  // same and the browser can reuse cached artwork instead of downloading it again.
  /** Uses the token saved by an earlier visit, if it is still good for an hour. */
  function loadSavedMediaToken() {
    if (media) return true;
    try {
      const saved = JSON.parse(store.get(MEDIA_KEY) || 'null');
      if (saved && saved.token && saved.exp - Date.now() > 3600000) media = saved.token;
    } catch (e) { /* ignore */ }
    return !!media;
  }
  async function refreshMediaToken() {
    loadSavedMediaToken();
    const before = media;
    const res = await send('GET', '/api/auth/media-token' + (media ? '?current=' + encodeURIComponent(media) : ''));
    if (res.ok && res.data) {
      media = res.data.token;
      store.set(MEDIA_KEY, JSON.stringify({ token: media, exp: res.data.expiresAtMs }));
      if (before && before !== media) document.dispatchEvent(new CustomEvent('resona:media-token'));
    } else if (res.status === 401) {
      media = '';
    }
    clearInterval(mediaTimer);
    if (media) mediaTimer = setInterval(refreshMediaToken, 30 * 60 * 1000);
    return !!media;
  }
  const mediaToken = () => media;
  const q = encodeURIComponent;
  const streamUrl = (t, variant) => '/api/tracks/stream?id=' + q(t.id) + (variant ? '&variant=' + variant : '') + '&mt=' + q(media);
  // Videos whose 720p copy is ready. Only these may be asked for as `variant=video`: the server sends
  // the original for the others, and a copy finishing mid-play would swap files under the player.
  let lightVideos = new Set();
  async function loadLightVideos() {
    const res = await quiet.get('/api/streams');
    if (res.ok && res.data && Array.isArray(res.data.video)) lightVideos = new Set(res.data.video);
  }
  const hasLightVideo = (t) => lightVideos.has(t.id);
  // Lists and grids ask for small copies (`size`); `v` (the artwork's version) lets the browser
  // cache them for a long time. Pass size 0 for the original.
  const ART_SIZE = Math.round(320 * Math.min(2, window.devicePixelRatio || 1));
  const artUrl = (t, size) => '/api/thumbnails?trackId=' + q(t.id) + (size === 0 ? '' : '&size=' + (size || ART_SIZE))
    + (t.artVersion ? '&v=' + t.artVersion : '') + '&mt=' + q(media);
  const albumCoverUrl = (id, size, v) => '/api/library/album-cover?albumId=' + q(id) + (size === 0 ? '' : '&size=' + (size || ART_SIZE))
    + (v ? '&v=' + v : '') + '&mt=' + q(media);
  const subtitleUrl = (t, sub) => '/api/tracks/subtitle?id=' + q(t.id) + '&sub=' + q(sub) + '&mt=' + q(media);
  const isVideo = (t) => /^video\//i.test((t && t.mimeType) || '');

  // --- formatting ---------------------------------------------------------------------------
  function fmtTime(ms) {
    if (!ms || ms < 0) return '0:00';
    const total = Math.round(ms / 1000);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = String(total % 60).padStart(2, '0');
    return h > 0 ? h + ':' + String(m).padStart(2, '0') + ':' + s : m + ':' + s;
  }
  function fmtLong(ms) {
    const mins = Math.round((ms || 0) / 60000);
    if (mins < 60) return mins + ' min';
    return Math.floor(mins / 60) + ' hr ' + (mins % 60) + ' min';
  }
  function fmtBytes(n) {
    if (!n) return '0 B';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let i = 0; let v = n;
    while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
    return (v >= 100 || i === 0 ? Math.round(v) : v.toFixed(1)) + ' ' + units[i];
  }
  const rtf = (typeof Intl !== 'undefined' && Intl.RelativeTimeFormat) ? new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' }) : null;
  function timeAgo(ms) {
    if (!ms) return 'Never';
    const diff = (ms - Date.now()) / 1000;
    const abs = Math.abs(diff);
    if (abs < 45) return 'Just now';
    const steps = [[60, 'second'], [3600, 'minute'], [86400, 'hour'], [604800, 'day'], [2629800, 'week'], [31557600, 'month'], [Infinity, 'year']];
    const div = { second: 1, minute: 60, hour: 3600, day: 86400, week: 604800, month: 2629800, year: 31557600 };
    for (const [limit, unit] of steps) {
      if (abs < limit) {
        const value = Math.round(diff / div[unit]);
        return rtf ? rtf.format(value, unit) : Math.abs(value) + ' ' + unit + 's ago';
      }
    }
    return '';
  }
  const fmtDate = (ms) => (ms ? new Date(ms).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : '—');
  const fmtDateTime = (ms) => (ms ? new Date(ms).toLocaleString(undefined, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '—');
  function formatOf(t) {
    if (t.codec) return t.codec.toUpperCase();
    const sub = ((t.mimeType || '').split('/').pop() || '').replace(/^x-/, '');
    return ({ mpeg: 'MP3', mp4: 'MP4', 'x-m4a': 'M4A', flac: 'FLAC', ogg: 'OGG', opus: 'OPUS', wav: 'WAV', webm: 'WEBM', 'x-matroska': 'MKV', matroska: 'MKV' }[sub] || sub || 'AUDIO').toUpperCase();
  }
  /** "Firefox on Linux" / "Resona app" from a user agent. */
  function deviceName(ua) {
    if (!ua) return 'Unknown device';
    if (/okhttp|resona/i.test(ua)) return 'Resona app';
    const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox'
      : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : /curl/i.test(ua) ? 'curl' : 'Browser';
    const os = /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS' : /Mac OS X/.test(ua) ? 'macOS'
      : /Windows/.test(ua) ? 'Windows' : /Linux/.test(ua) ? 'Linux' : '';
    return os ? browser + ' on ' + os : browser;
  }

  /**
   * This browser as a device: a random id kept in localStorage (so history and playback sync can
   * tell devices apart) and a readable name like "Chrome on macOS".
   */
  let deviceCache = null;
  function device() {
    if (deviceCache) return deviceCache;
    let id = null;
    try { id = localStorage.getItem('resona.device'); } catch (e) { /* private mode */ }
    if (!id || !/^[A-Za-z0-9_-]{8,64}$/.test(id)) {
      const bytes = new Uint8Array(12);
      crypto.getRandomValues(bytes);
      id = 'web-' + Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
      try { localStorage.setItem('resona.device', id); } catch (e) { /* private mode */ }
    }
    deviceCache = { id, name: deviceName(navigator.userAgent) };
    return deviceCache;
  }

  // --- DOM ----------------------------------------------------------------------------------
  /** el('div', 'cls', 'text' | Node | [children], { attr: value, onclick: fn }) */
  function el(tag, className, content, attrs) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    append(node, content);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (v === undefined || v === null || v === false) continue;
        if (k.startsWith('on') && typeof v === 'function') node.addEventListener(k.slice(2), v);
        else if (k === 'style' && typeof v === 'object') Object.assign(node.style, v);
        else if (k in node && typeof v !== 'string') node[k] = v;
        else node.setAttribute(k, v === true ? '' : String(v));
      }
    }
    return node;
  }
  function append(node, content) {
    if (content === undefined || content === null || content === false) return;
    if (Array.isArray(content)) { content.forEach((c) => append(node, c)); return; }
    if (content instanceof Node) { node.append(content); return; }
    node.append(document.createTextNode(String(content)));
  }
  function clear(node) { while (node && node.firstChild) node.removeChild(node.firstChild); return node; }

  const ICONS = {
    logo: 'M4 14v-4M8 18V6M12 15V9M16 20V4M20 14v-4',
    phone: 'M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM11 18h2',
    monitor: 'M3 4h18v12H3zM8 20h8M12 16v4',
    speaker: 'M6 3h12a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM12 10a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7zM12 6.5v.01',
    home: 'M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
    search: 'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-3.5-3.5',
    history: 'M3 12a9 9 0 1 0 2.6-6.4M3 4v4h4M12 7v5l3 2',
    chart: 'M4 20V11M10 20V5M16 20v-6M21 20H3',
    library: 'M4 4v16M9 4v16M14 4l6 16',
    plus: 'M12 5v14M5 12h14',
    back: 'M15 18l-6-6 6-6',
    forward: 'M9 18l6-6-6-6',
    down: 'M6 9l6 6 6-6',
    share: 'M12 15V3M8 7l4-4 4 4M7 11H5v10h14V11h-2',
    addBox: 'M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3zM12 8v8M8 12h8',
    shuffle: 'M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5',
    repeat: 'M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3',
    lyrics: 'M4 5h16v11H8l-4 4zM8 9h8M8 12h5',
    queue: 'M3 6h13M3 12h13M3 18h9M19 14v6M16 17h6',
    volume: 'M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11',
    mute: 'M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6',
    video: 'M3 6h12v12H3zM15 10l6-3v10l-6-3',
    edit: 'M4 20h4L19 9l-4-4L4 16z',
    close: 'M6 6l12 12M18 6L6 18',
    clock: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7v5l3 2',
    upload: 'M12 16V4M7 9l5-5 5 5M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3',
    folder: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
    users: 'M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21v-1a6 6 0 0 1 12 0v1M16 3.5a4 4 0 0 1 0 7M22 21v-1a6 6 0 0 0-4-5.6',
    gauge: 'M12 14l4-4M3.5 18a9 9 0 1 1 17 0',
    devices: 'M3 5h13v10H3zM7 19h5M18 8h3v11h-3z',
    activity: 'M3 12h4l3-8 4 16 3-8h4',
    settings: 'M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.6 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.6-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z',
    download: 'M12 4v12M7 11l5 5 5-5M4 20h16',
    sort: 'M7 4v16M3 16l4 4 4-4M17 20V4M13 8l4-4 4 4',
    filter: 'M3 5h18l-7 8v6l-4 2v-8z',
    grid: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
    list: 'M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01',
    link: 'M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1',
    more: '',
    refresh: 'M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7',
    check: 'M5 12l5 5 9-11',
    trash: 'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13',
    signout: 'M15 4h4a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-4M10 17l5-5-5-5M15 12H3',
    music: 'M9 18V5l12-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM21 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z',
    undo: 'M9 14L4 9l5-5M4 9h11a5 5 0 0 1 0 10h-3',
    back10: 'M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5',
    fwd10: 'M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5',
    cc: 'M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM7 13h4M13 13h4M7 16h10',
    pip: 'M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM13 12h6v5h-6z',
    theatre: 'M3 7h18v10H3z',
    fullscreen: 'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5',
    exitFullscreen: 'M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5',
    gear: 'M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1',
  };
  const FILLED = {
    play: 'M7 4.5v15l13-7.5z',
    pause: 'M6 5h4v14H6zM14 5h4v14h-4z',
    prev: 'M6 5h2v14H6zM20 5v14L9 12z',
    next: 'M16 5h2v14h-2zM4 5v14l11-7z',
  };
  const SVG = 'http://www.w3.org/2000/svg';
  /** Inline SVG icon that follows the text colour. Decorative unless a label is given. */
  function icon(name, cls, label) {
    const svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('class', 'ico' + (cls ? ' ' + cls : ''));
    if (label) { svg.setAttribute('role', 'img'); svg.setAttribute('aria-label', label); } else svg.setAttribute('aria-hidden', 'true');
    if (name === 'more') {
      svg.setAttribute('fill', 'currentColor');
      for (const cx of [5, 12, 19]) {
        const c = document.createElementNS(SVG, 'circle');
        c.setAttribute('cx', cx); c.setAttribute('cy', 12); c.setAttribute('r', 1.8);
        svg.append(c);
      }
      return svg;
    }
    const path = document.createElementNS(SVG, 'path');
    if (FILLED[name]) {
      svg.setAttribute('fill', 'currentColor');
      path.setAttribute('d', FILLED[name]);
    } else {
      svg.setAttribute('fill', 'none');
      svg.setAttribute('stroke', 'currentColor');
      svg.setAttribute('stroke-width', '2');
      svg.setAttribute('stroke-linecap', 'round');
      svg.setAttribute('stroke-linejoin', 'round');
      path.setAttribute('d', ICONS[name] || ICONS.music);
    }
    svg.append(path);
    return svg;
  }
  function iconButton(name, label, onclick, cls) {
    return el('button', 'icon-btn' + (cls ? ' ' + cls : ''), icon(name), { type: 'button', 'aria-label': label, title: label, onclick });
  }

  // Same rule as the Android app's gradientFor(): Java/Kotlin String.hashCode() taken as
  // unsigned, modulo the number of artwork gradients in design/tokens.json.
  const ARTWORK_GRADIENTS = 4;
  function artworkGradientIndex(seed) {
    let h = 0;
    const text = String(seed || '');
    for (let i = 0; i < text.length; i++) h = (Math.imul(31, h) + text.charCodeAt(i)) | 0;
    return (h >>> 0) % ARTWORK_GRADIENTS;
  }
  /** Artwork box: the image when it loads, else the seed's gradient with its first letter. */
  function artwork(seed, url, cls, opts) {
    const box = el('div', 'art' + (cls ? ' ' + cls : ''));
    const letter = (String(seed || '?').trim().charAt(0) || '?').toUpperCase();
    const fallback = () => {
      clear(box);
      box.classList.add('fallback', 'g' + artworkGradientIndex(seed));
      box.append(el('span', null, letter, { 'aria-hidden': 'true' }));
    };
    if (url) {
      const loading = opts && opts.eager ? 'eager' : 'lazy';
      const img = el('img', null, null, { alt: '', loading, decoding: 'async' });
      box.classList.add('loading');
      // A tiny copy (about 1 KB) shows blurred while the real one loads; only for resized art.
      const tinyUrl = /[?&]size=\d+/.test(url) ? url.replace(/([?&]size=)\d+/, '$1' + 24) : null;
      let blur = null;
      if (tinyUrl) {
        // Placed inline too, so a stylesheet from an older cached version can never stack it above the cover.
        blur = el('img', 'art-blur', null, { alt: '', loading, decoding: 'async', 'aria-hidden': 'true', style: { position: 'absolute', inset: '0', zIndex: '0' } });
        blur.addEventListener('load', () => { if (!img.classList.contains('loaded')) { blur.classList.add('loaded'); box.classList.add('blurred'); } }, { once: true });
        blur.addEventListener('error', () => blur.remove(), { once: true });
        blur.src = tinyUrl;
        box.append(blur);
      }
      // Reveal the cover only once it is fully decoded, so it never paints in strips on a slow link.
      img.addEventListener('load', () => {
        const show = () => {
          img.classList.add('loaded');
          box.classList.remove('loading', 'blurred');
          if (blur) setTimeout(() => blur.remove(), 400);
        };
        if (img.decode) img.decode().then(show, show); else show();
      }, { once: true });
      const track = opts && opts.track;
      img.addEventListener('error', () => {
        box.classList.remove('loading', 'blurred');
        fallback();
        // A video with no thumbnail on the server: grab a frame here, upload it, then show it.
        if (track && isVideo(track)) captureThumbnail(track).then((ok) => {
          if (!ok || !box.isConnected) return;
          clear(box); box.classList.remove('fallback', 'g' + artworkGradientIndex(seed));
          const fresh = el('img', null, null, { alt: '', decoding: 'async' });
          fresh.addEventListener('load', () => fresh.classList.add('loaded'), { once: true });
          fresh.src = artUrl(track) + '&v=' + Date.now();
          box.append(fresh);
        });
      }, { once: true });
      img.src = url;
      box.append(img);
    } else fallback();
    return box;
  }
  // Placeholders shown while content loads.
  function skeletonGrid(n) {
    return el('div', 'skeleton-grid', Array.from({ length: n || 12 }, (_, i) => el('div', 'skeleton-card', [
      el('div', 'skeleton art-sq'), el('div', 'skeleton line'), el('div', 'skeleton line short'),
    ], { style: { animationDelay: (i * 40) + 'ms' } })));
  }
  function skeletonRows(n) {
    return el('div', 'skeleton-rows', Array.from({ length: n || 8 }, () => el('div', 'skeleton-row', [
      el('div', 'skeleton thumb'), el('div', 'skeleton-stack', [el('div', 'skeleton line'), el('div', 'skeleton line short')]),
    ])));
  }

  /** Artwork for a track; videos without a thumbnail get one captured from the video. */
  // Songs the library knows have no artwork skip the request; videos still try (and capture a frame).
  const trackArt = (t, cls, opts) => artwork(t.title, t.hasArtwork === false && !isVideo(t) ? null : artUrl(t), cls, Object.assign({}, opts, { track: t }));

  // Frame capture runs one video at a time and tries each track once per page load.
  // Every artwork box showing the same video waits on the same capture.
  const captures = new Map();
  let captureChain = Promise.resolve();
  function captureThumbnail(track) {
    if (captures.has(track.id)) return captures.get(track.id);
    const run = () => grabFrame(track).then((blob) => (blob ? request('PUT', '/api/thumbnails?trackId=' + q(track.id), blob, true) : null))
      .then((res) => !!(res && res.ok)).catch(() => false);
    const p = captureChain.then(run, run);
    captureChain = p;
    captures.set(track.id, p);
    return p;
  }
  function grabFrame(track) {
    return new Promise((resolve) => {
      const v = document.createElement('video');
      v.muted = true; v.preload = 'auto'; v.playsInline = true; v.crossOrigin = 'anonymous';
      let done = false;
      const finish = (blob) => {
        if (done) return; done = true; clearTimeout(timer);
        v.removeAttribute('src'); v.load();
        resolve(blob);
      };
      const timer = setTimeout(() => finish(null), 20000);
      v.addEventListener('loadedmetadata', () => {
        const d = isFinite(v.duration) ? v.duration : 0;
        // 10% in skips black intros and title cards.
        v.currentTime = d > 0 ? Math.min(Math.max(d * 0.1, 1), 60) : 3;
      }, { once: true });
      v.addEventListener('seeked', () => {
        const w = 640, h = Math.round(w * (v.videoHeight || 360) / (v.videoWidth || 640));
        if (!v.videoWidth) { finish(null); return; }
        const c = document.createElement('canvas'); c.width = w; c.height = h;
        try {
          c.getContext('2d').drawImage(v, 0, 0, w, h);
          c.toBlob((b) => finish(b && b.size > 1000 ? b : null), 'image/jpeg', 0.82);
        } catch (e) { finish(null); }
      }, { once: true });
      v.addEventListener('error', () => finish(null), { once: true });
      v.src = streamUrl(track);
    });
  }

  // --- feedback -----------------------------------------------------------------------------
  let toastTimer = null;
  function toast(message, isError) {
    let box = document.getElementById('toast');
    if (!box) { box = el('div', 'toast', null, { id: 'toast', role: 'status', 'aria-live': 'polite' }); document.body.append(box); }
    box.textContent = message;
    box.classList.toggle('error', !!isError);
    box.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => box.classList.remove('show'), 3200);
  }

  /** Modal dialog. Resolves to the input's value (prompt), true (confirm) or null when dismissed. */
  function dialog({ title, message, confirmLabel = 'OK', danger = false, input = null, textarea = null, cancelLabel = 'Cancel' }) {
    return new Promise((resolve) => {
      const d = el('dialog', 'modal');
      const form = el('form', 'modal-body', null, { method: 'dialog' });
      form.append(el('h2', null, title));
      if (message) form.append(el('p', null, message));
      let field = null;
      if (input) {
        field = el('input', null, null, { type: input.type || 'text', value: input.value || '', placeholder: input.placeholder || '', 'aria-label': input.label || title, required: input.required ? true : null, minlength: input.minlength || null, step: input.step || (input.type === 'number' ? 'any' : null), inputmode: input.inputmode || null });
        form.append(input.label ? el('label', 'field', [input.label, field]) : field);
      } else if (textarea) {
        field = el('textarea', null, null, { placeholder: textarea.placeholder || '', 'aria-label': textarea.label || title });
        field.value = textarea.value || '';
        form.append(field);
      }
      const cancel = el('button', 'btn ghost', cancelLabel, { type: 'button', onclick: () => { d.close(); resolve(null); } });
      const ok = el('button', 'btn ' + (danger ? 'danger' : 'primary'), confirmLabel, { type: 'submit' });
      form.append(el('div', 'modal-actions', [cancel, ok]));
      form.addEventListener('submit', (e) => {
        e.preventDefault();
        if (field && field.required && !field.value.trim()) { field.focus(); return; }
        d.close();
        resolve(field ? field.value : true);
      });
      d.addEventListener('cancel', () => resolve(null));
      d.addEventListener('close', () => setTimeout(() => d.remove(), 0));
      d.append(form);
      document.body.append(d);
      d.showModal();
      (field || ok).focus();
    });
  }

  const debounce = (fn, ms) => { let t = null; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };

  return {
    token, user, setSession, clearSession, signOut,
    request, get, post, put, del, quiet, upload, errorOf,
    grabFrame, snapshot, streamUrl, loadLightVideos, hasLightVideo, artUrl, trackArt, albumCoverUrl, subtitleUrl, isVideo, refreshMediaToken, loadSavedMediaToken, mediaToken,
    fmtTime, fmtLong, fmtBytes, timeAgo, fmtDate, fmtDateTime, formatOf, deviceName, device,
    el, append, clear, icon, iconButton, artwork, artworkGradientIndex, skeletonGrid, skeletonRows,
    toast, dialog, debounce,
  };
})();
