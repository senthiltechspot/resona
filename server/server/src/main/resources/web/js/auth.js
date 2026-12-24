/*
 * The card shown before anyone is signed in, shared by the player and the dashboard:
 *  - "Create your account" when the server has no accounts yet (first run only);
 *  - "Sign in" otherwise, with "Forgot username or password?";
 *  - "Reset a password" with a one-time code made on the server's own computer (#/recover/CODE).
 */
(() => {
  const R = RESONA;
  const MIN = 8;
  let opts = { title: 'Sign in', sub: '', onSignedIn: () => {} };

  const card = () => document.getElementById('loginForm');
  const recoverCode = () => { const m = /^#\/recover\/([A-Za-z0-9-]+)/.exec(location.hash); return m ? m[1] : null; };
  const leaveRecoverRoute = () => { if (recoverCode() !== null) history.replaceState(null, '', location.pathname + location.search); };

  function field(label, attrs) {
    const input = R.el('input', null, null, attrs);
    return { wrap: R.el('label', 'field', [label, input]), input };
  }
  function head(title, sub) {
    return [
      R.el('div', 'brand', [R.el('span', 'brand-mark', R.icon('logo')), 'Resona']),
      R.el('h1', null, title),
      sub ? R.el('p', 'sub', sub) : null,
    ];
  }
  function linkButton(text, onclick) { return R.el('button', 'login-link', text, { type: 'button', onclick }); }
  function render(nodes, onsubmit) {
    const form = card();
    R.clear(form);
    form.append(...nodes.flat().filter(Boolean));
    form.onsubmit = (e) => { e.preventDefault(); onsubmit && onsubmit(); };
    const first = form.querySelector('input:not([readonly])');
    if (first) setTimeout(() => first.focus(), 0);
  }
  async function busy(button, label, work) {
    const was = button.textContent;
    button.disabled = true; button.textContent = label;
    try { return await work(); } finally { button.disabled = false; button.textContent = was; }
  }
  function signedIn(data) {
    R.setSession(data.token, data.user);
    leaveRecoverRoute();
    opts.onSignedIn();
  }
  function passwordProblem(pw, again) {
    if (pw.length < MIN) return `Use at least ${MIN} characters.`;
    if (again !== undefined && pw !== again) return 'The two passwords don’t match.';
    return '';
  }

  // --- sign in ----------------------------------------------------------------------------------
  function signIn(message) {
    const user = field('Username', { autocomplete: 'username', autocapitalize: 'none', autocorrect: 'off', spellcheck: 'false', required: true, id: 'username' });
    const pw = field('Password', { type: 'password', autocomplete: 'current-password', required: true, id: 'password' });
    const button = R.el('button', 'btn primary', 'Sign in', { type: 'submit' });
    const error = R.el('p', 'error', message || '', { role: 'alert' });
    render([head(opts.title, opts.sub), user.wrap, pw.wrap, button, error, linkButton('Forgot username or password?', () => forgot())], async () => {
      error.textContent = '';
      const res = await busy(button, 'Signing in…', () => R.post('/api/auth/login', { username: user.input.value.trim(), password: pw.input.value }));
      if (!res.ok) { error.textContent = R.errorOf(res, 'Sign in failed'); return; }
      signedIn(res.data);
    });
  }

  // --- first run --------------------------------------------------------------------------------
  function setup() {
    const user = field('Username', { autocomplete: 'username', autocapitalize: 'none', autocorrect: 'off', spellcheck: 'false', required: true, minlength: 2, maxlength: 40 });
    const pw = field('Password', { type: 'password', autocomplete: 'new-password', required: true, minlength: MIN });
    const again = field('Password again', { type: 'password', autocomplete: 'new-password', required: true });
    const button = R.el('button', 'btn primary', 'Create account', { type: 'submit' });
    const error = R.el('p', 'error', '', { role: 'alert' });
    render([
      head('Welcome to Resona', 'Create the admin account for this server. You can add accounts for family and friends later.'),
      user.wrap, pw.wrap, again.wrap,
      R.el('p', 'login-note', 'Pick something you’ll remember: if you forget it, a reset needs the computer Resona runs on.'),
      button, error,
    ], async () => {
      error.textContent = passwordProblem(pw.input.value, again.input.value);
      if (error.textContent) return;
      const res = await busy(button, 'Creating…', () => R.post('/api/auth/setup', { username: user.input.value.trim(), password: pw.input.value }));
      if (res.status === 409) { signIn('This server already has an account. Sign in.'); return; }
      if (!res.ok) { error.textContent = R.errorOf(res, 'Couldn’t create the account'); return; }
      signedIn(res.data);
    });
  }

  // --- forgot -----------------------------------------------------------------------------------
  function forgot() {
    const code = field('Recovery code', { autocomplete: 'one-time-code', placeholder: 'XXXX-XXXX-XXXX', required: true, spellcheck: 'false' });
    const button = R.el('button', 'btn primary', 'Continue', { type: 'submit' });
    const step = (title, body) => R.el('li', null, [R.el('strong', null, title), R.el('span', null, body)]);
    render([
      head('Forgot your username or password?', 'For your safety, a reset starts on the computer Resona runs on. It gives you a one-time code.'),
      R.el('ul', 'login-steps', [
        step('Desktop app', 'Open the Resona menu (menu bar or system tray) → “Forgot a username or password…”. The browser opens with the code filled in.'),
        step('Linux service (install.sh)', R.el('code', null, 'sudo resona-reset-password')),
        step('Docker', R.el('code', null, 'docker exec resona /app/bin/resona-server --recovery-code')),
        step('Anything else', R.el('code', null, 'resona-server --recovery-code --data-dir <your data folder>')),
      ]),
      R.el('p', 'login-note', 'Someone else is an admin? They can set a new password for you from Dashboard → Users.'),
      code.wrap, button,
      linkButton('Back to sign in', () => { leaveRecoverRoute(); signIn(''); }),
    ], () => recover(code.input.value.trim()));
  }

  // --- recover with a code ----------------------------------------------------------------------
  async function recover(code) {
    render([head('Reset a password', 'Checking your code…')]);
    const res = await R.post('/api/auth/recover/check', { code });
    if (!res.ok) {
      forgot();
      const err = R.el('p', 'error', R.errorOf(res, 'That code didn’t work'), { role: 'alert' });
      card().querySelector('button[type=submit]').after(err);
      return;
    }
    const accounts = res.data.accounts || [];
    const select = R.el('select', null, accounts.map((a) => R.el('option', null, a.role === 'admin' ? `${a.username} (admin)` : a.username, { value: a.username })));
    const pw = field('New password', { type: 'password', autocomplete: 'new-password', required: true, minlength: MIN });
    const again = field('New password again', { type: 'password', autocomplete: 'new-password', required: true });
    const button = R.el('button', 'btn primary', 'Set password and sign in', { type: 'submit' });
    const error = R.el('p', 'error', '', { role: 'alert' });
    render([
      head('Reset a password', accounts.length === 1 ? 'This server has one account:' : `This server has ${accounts.length} accounts. Choose yours:`),
      R.el('label', 'field', ['Account', select]),
      pw.wrap, again.wrap,
      R.el('p', 'login-note', 'The account is signed out everywhere else. The code stops working once used.'),
      button, error,
      linkButton('Back to sign in', () => { leaveRecoverRoute(); signIn(''); }),
    ], async () => {
      error.textContent = passwordProblem(pw.input.value, again.input.value);
      if (error.textContent) return;
      const r = await busy(button, 'Saving…', () => R.post('/api/auth/recover', { code, username: select.value, password: pw.input.value }));
      if (!r.ok) { error.textContent = R.errorOf(r, 'Couldn’t set the password'); return; }
      signedIn(r.data);
    });
  }

  /**
   * Shows the right card in #loginForm: first-run account creation, a recovery link's form, or
   * sign-in with [message]. [options]: title, sub (sign-in headings), onSignedIn().
   */
  async function show(message, options) {
    if (options) opts = Object.assign(opts, options);
    const setupState = await R.get('/api/auth/setup');
    if (setupState.ok && setupState.data && setupState.data.needsSetup) { leaveRecoverRoute(); setup(); return; }
    const code = recoverCode();
    if (code) { recover(code); return; }
    signIn(message);
  }

  window.ResonaAuth = { show, isRecoverLink: () => recoverCode() !== null };
  // A recovery link opened in a tab that already has Resona: start over on the recovery form.
  window.addEventListener('hashchange', () => { if (recoverCode() !== null) location.reload(); });
})();
