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
  function setSession(t, u) { store.set(TOKEN_KEY, t); store.set(USER_KEY, JSON.stringify(u || null)); }
  function clearSession() { store.del(TOKEN_KEY); store.del(USER_KEY); media = ''; clearInterval(mediaTimer); }
  async function signOut() {
    if (token()) await request('POST', '/api/auth/logout').catch(() => {});
    clearSession();
  }

  // --- HTTP ---------------------------------------------------------------------------------
  async function request(method, path, body, raw) {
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
  async function refreshMediaToken() {
    const res = await request('GET', '/api/auth/media-token');
    media = res.ok && res.data ? res.data.token : '';
    clearInterval(mediaTimer);
    if (media) mediaTimer = setInterval(refreshMediaToken, 6 * 60 * 60 * 1000);
    return !!media;
  }
  const mediaToken = () => media;
  const q = encodeURIComponent;
  const streamUrl = (t) => '/api/tracks/stream?id=' + q(t.id) + '&mt=' + q(media);
  const artUrl = (t) => '/api/thumbnails?trackId=' + q(t.id) + '&mt=' + q(media);
  const albumCoverUrl = (id) => '/api/library/album-cover?albumId=' + q(id) + '&mt=' + q(media);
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
    home: 'M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
    search: 'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-3.5-3.5',
    library: 'M4 4v16M9 4v16M14 4l6 16',
    plus: 'M12 5v14M5 12h14',
    back: 'M15 18l-6-6 6-6',
    forward: 'M9 18l6-6-6-6',
    down: 'M6 9l6 6 6-6',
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
      const img = el('img', null, null, { alt: '', loading: opts && opts.eager ? 'eager' : 'lazy', decoding: 'async' });
      img.addEventListener('error', fallback, { once: true });
      img.src = url;
      box.append(img);
    } else fallback();
    return box;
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
        field = el('input', null, null, { type: input.type || 'text', value: input.value || '', placeholder: input.placeholder || '', 'aria-label': input.label || title, required: input.required ? true : null, minlength: input.minlength || null });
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
    request, get, post, put, del, upload, errorOf,
    streamUrl, artUrl, albumCoverUrl, subtitleUrl, isVideo, refreshMediaToken, mediaToken,
    fmtTime, fmtLong, fmtBytes, timeAgo, fmtDate, fmtDateTime, formatOf, deviceName,
    el, append, clear, icon, iconButton, artwork, artworkGradientIndex,
    toast, dialog, debounce,
  };
})();
