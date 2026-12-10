const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const script = fs.readFileSync('src/main/resources/static/js/gacha-animation.js', 'utf8');

for (const [animationOn, skipOn] of [[false, true], [true, true], [true, false]]) {
  test('draw with animation=' + animationOn + ' and skip=' + skipOn, () => {
    function element() {
      return { addEventListener(type, callback) { this[type] = callback; } };
    }
    const skipButton = element();
    const image = { dataset: { src: 'animation.gif' } };
    const dialog = Object.assign(element(), {
      querySelector: selector => selector === 'img' ? image : skipButton,
      showModal() { this.open = true; }
    });
    const option = name => Object.assign(element(), { dataset: { option: name } });
    const animation = option('animation');
    const skip = option('skip');
    const document = Object.assign(element(), {
      querySelector: selector => selector.startsWith('#') ? dialog :
        selector.includes('animation') ? animation : skip
    });
    const visits = [];
    let finish;
    vm.runInNewContext(script, {
      document, window: element(), location: { assign: href => visits.push(href) },
      localStorage: { getItem: key => (key.endsWith('skip') ? skipOn : animationOn) ? 'on' : 'off' },
      setTimeout: callback => { finish = callback; }, clearTimeout() {}
    });
    let prevented = false;
    document.click({ target: { closest: () => ({ href: '/result' }) }, preventDefault() { prevented = true; } });
    assert.equal(prevented, animationOn);
    assert.equal(skip.disabled, !animationOn);
    if (!animationOn) return;
    assert.equal(dialog.open, true);
    assert.equal(skipButton.hidden, !skipOn);
    image.onload();
    if (skipOn) skipButton.click();
    assert.equal(visits.length, skipOn ? 1 : 0);
    finish();
    assert.deepEqual(visits, ['/result']);
  });
}
