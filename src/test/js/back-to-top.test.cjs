const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function setup(reduced = false, initialScroll = 0) {
  const events = {}, clicks = {}, scrolls = [];
  let focused = false;
  const button = { hidden: true, addEventListener(type, callback) { clicks[type] = callback; } };
  const logo = { focus(options) { assert.equal(options.preventScroll, true); focused = true; } };
  const window = {
    scrollY: initialScroll,
    addEventListener(type, callback) { events[type] = callback; },
    matchMedia() { return { matches: reduced }; },
    scrollTo(options) { scrolls.push(options); },
  };
  const document = {
    addEventListener(type, callback) { if (type === 'DOMContentLoaded') callback(); },
    querySelector(selector) { return { '.back-to-top': button, '.site-header .logo': logo }[selector] ?? null; },
    querySelectorAll() { return []; },
  };
  vm.runInNewContext(fs.readFileSync('src/main/resources/static/js/main.js', 'utf8'), { document, window });
  return { button, window, events, clicks, scrolls, get focused() { return focused; } };
}

test('back-to-top appears at 300px, hides above it and updates on history restoration', () => {
  const app = setup();
  assert.equal(app.button.hidden, true);
  app.window.scrollY = 300; app.events.scroll();
  assert.equal(app.button.hidden, false);
  app.window.scrollY = 299; app.events.scroll();
  assert.equal(app.button.hidden, true);
  app.window.scrollY = 800; app.events.pageshow();
  assert.equal(app.button.hidden, false);
});

test('click scrolls without navigation, restores focus and respects reduced motion', () => {
  for (const reduced of [false, true]) {
    const app = setup(reduced, 500);
    assert.equal(app.button.hidden, false);
    app.clicks.click();
    assert.equal(app.scrolls.length, 1);
    assert.equal(app.scrolls[0].top, 0);
    assert.equal(app.scrolls[0].behavior, reduced ? 'instant' : 'smooth');
    assert.equal(app.focused, true);
  }
});
