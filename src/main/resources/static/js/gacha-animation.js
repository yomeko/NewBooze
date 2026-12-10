(() => {
  const dialog = document.querySelector('#gacha-animation');
  if (!dialog) return;

  const image = dialog.querySelector('img');
  const skipButton = dialog.querySelector('[data-gacha-skip]');
  const animation = document.querySelector('[data-option="animation"]');
  const skip = document.querySelector('[data-option="skip"]');
  for (const input of [animation, skip]) {
    const key = 'gacha.option.' + input.dataset.option;
    try { input.checked = localStorage.getItem(key) !== 'off'; } catch {}
    input.addEventListener('change', () => {
      skip.disabled = !animation.checked;
      try { localStorage.setItem(key, input.checked ? 'on' : 'off'); } catch {}
    });
  }
  skip.disabled = !animation.checked;

  let destination;
  let timer;
  function reset() {
    clearTimeout(timer);
    image.onload = image.onerror = null;
    destination = null;
  }
  function reveal() {
    if (!destination) return;
    const href = destination;
    reset();
    location.assign(href);
  }
  skipButton.addEventListener('click', reveal);
  dialog.addEventListener('cancel', event => {
    event.preventDefault();
    if (skip.checked) reveal();
  });
  document.addEventListener('click', event => {
    const draw = event.target.closest('a[data-gacha-draw]');
    if (!draw || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    if (!animation.checked || !dialog.showModal) return;
    event.preventDefault();
    if (dialog.open) return;
    destination = draw.href;
    skipButton.hidden = !skip.checked;
    dialog.showModal();
    // One full cycle of kagami-gacha.gif takes 3600 ms.
    image.onload = () => { timer = setTimeout(reveal, 3600); };
    image.onerror = reveal;
    image.src = image.dataset.src + '?draw=' + Date.now();
  });
  window.addEventListener('pagehide', reset);
  window.addEventListener('pageshow', () => {
    if (dialog.open) dialog.close();
  });
})();
