/*
 * "Add to Home Screen": the player installs as an app. Chrome and Edge offer their own install
 * prompt; Safari on iPhone and iPad has none, so the account menu explains the steps there.
 */
(() => {
  const R = RESONA;
  const item = document.getElementById('installApp');
  const installed = () => navigator.standalone === true || window.matchMedia('(display-mode: standalone)').matches;
  // iPadOS reports itself as a Mac, but no Mac has a touch screen.
  const isIos = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  let prompt = null;
  const update = () => item.classList.toggle('hidden', installed() || !(prompt || isIos));

  window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); prompt = e; update(); });
  window.addEventListener('appinstalled', () => { prompt = null; update(); });

  function showSteps() {
    const step = (icon, text) => R.el('li', null, [R.icon(icon, 'lg'), R.el('span', null, text)]);
    const d = R.el('dialog', 'modal', null, { 'aria-label': 'Add Resona to your Home Screen' });
    d.append(R.el('div', 'modal-body', [
      R.el('h2', null, 'Add Resona to your Home Screen'),
      R.el('p', null, 'Resona then opens like an app, full screen and without browser bars.'),
      R.el('ol', 'install-steps', [
        step('share', 'Tap Share. If you don’t see it, open the menu next to the address first.'),
        step('addBox', 'Choose “Add to Home Screen”. It may be under “View More”.'),
        step('check', 'Tap Add, open Resona from its new icon and sign in once more.'),
      ]),
      R.el('div', 'modal-actions', [R.el('button', 'btn primary', 'Got it', { type: 'button', onclick: () => d.close() })]),
    ]));
    d.addEventListener('close', () => setTimeout(() => d.remove(), 0));
    document.body.append(d);
    d.showModal();
  }

  item.addEventListener('click', async () => {
    if (!prompt) { showSteps(); return; }
    const p = prompt;
    prompt = null; // a prompt can be shown only once
    await p.prompt();
    update();
  });
  update();
})();
