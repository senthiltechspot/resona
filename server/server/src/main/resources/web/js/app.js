/* Player bootstrap: sign-in, hash routing, top bar, account menu and global shortcuts. */
(() => {
  const R = RESONA;
  const $ = (id) => document.getElementById(id);
  const login = $('login');
  const app = $('app');

  // Static icons in the markup: <span data-icon="name">.
  function hydrateIcons(root) {
    (root || document).querySelectorAll('[data-icon]').forEach((span) => {
      span.replaceWith(R.icon(span.dataset.icon));
    });
  }
  hydrateIcons();
  $('brandMark').append(R.icon('logo'));
  $('loginMark').append(R.icon('logo'));

  // --- routing ---------------------------------------------------------------------------------
  let currentHash = '';
  let suppressNext = false;
  function parse(hash) {
    const raw = (hash || '').replace(/^#\/?/, '');
    const [pathPart, query] = raw.split('?');
    const parts = pathPart.split('/').map((p) => { try { return decodeURIComponent(p); } catch (e) { return p; } });
    const params = new URLSearchParams(query || '');
    return { name: parts[0] || 'home', arg: parts.slice(1).join('/'), params };
  }
  async function route(opts) {
    const quiet = !!(opts && opts.quiet);
    if (suppressNext) { suppressNext = false; return; }
    const r = parse(location.hash);
    const wasEditor = parse(currentHash).name === 'lyrics';
    if (wasEditor && !(r.name === 'lyrics' && parse(currentHash).arg === r.arg)) {
      if (!LyricsEditor.leave(false)) { suppressNext = true; location.hash = currentHash; return; }
    }
    if (parse(currentHash).name === 'now-playing' && r.name !== 'now-playing') Player.leaveNowPlaying();
    if (parse(currentHash).name === 'video' && !(r.name === 'video' && parse(currentHash).arg === r.arg)) VideoView.leave();
    currentHash = location.hash;
    setActive(r);
    const viewEl = $('view');
    if (!quiet) {
      $('main').scrollTop = 0;
      // Re-run the page's entrance animation.
      viewEl.classList.remove('enter'); void viewEl.offsetWidth; viewEl.classList.add('enter');
    }
    const search = $('search');
    if (r.name !== 'search' && document.activeElement !== search) search.value = '';
    switch (r.name) {
      case 'search': if (search.value !== r.arg) search.value = r.arg; return Library.search(r.arg);
      case 'albums': return Library.albums();
      case 'album': return Library.album(r.arg);
      case 'artists': return Library.artists();
      case 'artist': return Library.artist(r.arg);
      case 'songs': return Library.songs();
      case 'recent': return Library.recent();
      case 'videos': return VideoView.page();
      case 'video': return VideoView.open(r.arg);
      case 'library': return Library.library();
      case 'history': return PlayHistory.page();
      case 'now-playing': return Player.renderNowPlaying(r.arg || null);
      case 'lyrics': return LyricsEditor.open(r.arg, { find: r.params.get('find') === '1' });
      default: return Library.home();
    }
  }
  function setActive(r) {
    document.querySelectorAll('[data-route]').forEach((a) => a.classList.toggle('active', a.dataset.route === r.name || (r.name === 'home' && a.dataset.route === 'home' && !location.hash)));
    const np = r.name === 'now-playing';
    const tab = np ? (r.arg || (Player.current() && R.isVideo(Player.current()) ? 'video' : 'lyrics')) : '';
    $('lyricsBtn').classList.toggle('on', np && tab === 'lyrics');
    $('queueBtn').classList.toggle('on', np && tab === 'queue');
    $('videoBtn').classList.toggle('on', r.name === 'video');
  }
  // The lyrics / queue / video buttons toggle: clicking the active one goes back.
  for (const id of ['lyricsBtn', 'queueBtn', 'videoBtn']) {
    $(id).addEventListener('click', (e) => {
      if ($(id).classList.contains('on')) { e.preventDefault(); history.length > 1 ? history.back() : (location.hash = '#/home'); }
    });
  }
  window.addEventListener('hashchange', route);
  $('navBack').addEventListener('click', () => history.back());
  $('navForward').addEventListener('click', () => history.forward());

  const search = $('search');
  const goSearch = R.debounce((value) => {
    const target = '#/search/' + encodeURIComponent(value.trim());
    if (parse(location.hash).name === 'search') { history.replaceState(null, '', target); route(); } else location.hash = target;
  }, 220);
  search.addEventListener('input', () => goSearch(search.value));
  search.addEventListener('focus', () => { if (parse(location.hash).name !== 'search') location.hash = '#/search/' + encodeURIComponent(search.value.trim()); });

  $('main').addEventListener('scroll', () => $('topbar').classList.toggle('scrolled', $('main').scrollTop > 40));

  document.querySelectorAll('#libChips .chip').forEach((chip) => chip.addEventListener('click', () => Library.renderSide(chip.dataset.kind)));

  // --- account ---------------------------------------------------------------------------------
  const menu = $('accountMenu');
  const avatar = $('avatarBtn');
  const setMenu = (open) => { menu.classList.toggle('hidden', !open); avatar.setAttribute('aria-expanded', String(open)); };
  avatar.addEventListener('click', (e) => { e.stopPropagation(); setMenu(menu.classList.contains('hidden')); });
  document.addEventListener('click', (e) => { if (!menu.contains(e.target)) setMenu(false); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') setMenu(false); });
  $('signOut').addEventListener('click', async () => { await R.signOut(); location.hash = ''; location.reload(); });

  function applyUser(user) {
    const isAdmin = !!user && user.role === 'admin';
    document.querySelectorAll('.admin-only').forEach((n) => n.classList.toggle('hidden', !isAdmin));
    avatar.textContent = user ? (user.username || '?').charAt(0).toUpperCase() : '?';
    R.clear($('menuUser'));
    if (user) $('menuUser').append(R.el('strong', null, user.username), isAdmin ? 'Admin' : 'Listener');
  }

  // --- sign-in ---------------------------------------------------------------------------------
  // Library pages redraw in place when the background refresh finds changes (or media URLs change).
  const LIST_ROUTES = new Set(['home', 'albums', 'album', 'artists', 'artist', 'songs', 'recent', 'videos', 'library', 'search']);
  function redrawQuietly() {
    if (app.classList.contains('hidden') || !LIST_ROUTES.has(parse(location.hash).name)) return;
    const top = $('main').scrollTop;
    Promise.resolve(route({ quiet: true })).then(() => { $('main').scrollTop = top; });
  }
  document.addEventListener('resona:library-changed', redrawQuietly);
  document.addEventListener('resona:media-token', redrawQuietly);

  async function showApp() {
    // With a token saved from the last visit the app draws at once; otherwise wait for one.
    if (R.loadSavedMediaToken()) R.refreshMediaToken(); else await R.refreshMediaToken();
    login.classList.add('hidden');
    app.classList.remove('hidden');
    applyUser(R.user());
    Library.load().then(() => Library.renderSide());
    route();
    PlaybackSync.start();
  }
  function showLogin(message) {
    PlaybackSync.stop();
    app.classList.add('hidden');
    login.classList.remove('hidden');
    $('loginError').textContent = message || '';
    setTimeout(() => $('username').focus(), 0);
  }
  $('loginForm').addEventListener('submit', async (event) => {
    event.preventDefault();
    const btn = $('loginSubmit');
    $('loginError').textContent = '';
    btn.disabled = true; btn.textContent = 'Signing in…';
    const res = await R.post('/api/auth/login', { username: $('username').value.trim(), password: $('password').value });
    btn.disabled = false; btn.textContent = 'Sign in';
    if (!res.ok) { $('loginError').textContent = R.errorOf(res, 'Sign in failed'); return; }
    R.setSession(res.data.token, res.data.user);
    $('password').value = '';
    showApp();
  });
  window.addEventListener('resona:unauthorized', () => {
    if (!R.token()) return;
    R.clearSession();
    showLogin('Your session ended. Sign in again.');
  });

  // Space plays/pauses anywhere outside text fields (the lyrics editor handles its own keys).
  document.addEventListener('keydown', (e) => {
    if (e.code !== 'Space' || LyricsEditor.isActive() || VideoView.isActive() || document.querySelector('dialog[open]')) return;
    const tag = (e.target && e.target.tagName) || '';
    if (['INPUT', 'TEXTAREA', 'SELECT', 'BUTTON', 'A'].includes(tag) || (e.target && e.target.isContentEditable)) return;
    e.preventDefault();
    Player.toggle();
  });

  Player.wire();
  PlayHistory.wire();
  PlaybackSync.wire();

  (async () => {
    if (!R.token()) { showLogin(''); return; }
    const res = await R.get('/api/auth/me');
    if (!res.ok) { R.clearSession(); showLogin(res.status === 0 ? 'Can’t reach the server.' : 'Your session ended. Sign in again.'); return; }
    R.setSession(R.token(), res.data);
    showApp();
  })();
})();
