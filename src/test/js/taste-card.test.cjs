const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const script = fs.readFileSync('src/main/resources/static/js/taste-card.js', 'utf8');

function setup({ names = [], terms = [], image = 'data:image/png;base64,cG5n' } = {}) {
  function element(textContent = '') {
    return {
      textContent,
      hidden: true,
      handlers: {},
      addEventListener(type, callback) { this.handlers[type] = callback; },
      replaceChildren(...children) { this.children = children; },
    };
  }

  const controls = {
    controls: element(),
    note: Object.assign(element(), { value: '' }),
    status: element(),
    'preview-favorites': element(),
    'preview-list': element(),
    'preview-note': element(),
    'preview-text': element(),
    download: element(),
    brand: element('一升の出会い'),
    title: element('日本酒の好みカード'),
    date: element('診断日 2026年12月8日'),
    'trend-title': element('好みに合いそうな特徴'),
    basis: element('診断の回答から見つけた、今の好みの目安です。'),
    'favorite-title': element('自分で選んだ気になる銘柄'),
    'note-title': element('メモ'),
  };
  if (terms.length === 0) controls.empty = element('回答から特徴を絞り込めませんでした。');

  const choices = names.map((value) => Object.assign(element(), { value, checked: false }));
  const rows = terms.map(([name, description]) => ({
    querySelector: (selector) => element(selector === 'dt' ? name : description),
  }));
  const card = {
    querySelector: (selector) => controls[selector.slice(11, -1)],
    querySelectorAll: (selector) => selector === '[data-card-choice]' ? choices : rows,
    append() {},
  };
  const drawn = [];
  const context = {
    measureText(value) {
      const size = Number(this.font.match(/(\d+)px/)[1]);
      return { width: Array.from(value).length * size };
    },
    fillText: (str, x, y) => drawn.push({ str, x, y }),
    fillRect() {},
  };
  const canvas = {
    getContext: () => context,
    toDataURL: (type) => {
      assert.equal(type, 'image/png');
      return image;
    },
  };
  const downloads = [];
  const document = {
    querySelector: () => card,
    createElement(tag) {
      if (tag === 'canvas') return canvas;
      if (tag === 'a') return { click() { downloads.push(this); }, remove() {} };
      return element();
    },
  };
  vm.runInNewContext(script, { document });
  return { choices, canvas, controls, drawn, downloads };
}

test('selects at most three favorites, re-enables choices after removal and mirrors the memo as plain text', () => {
  const { choices, controls } = setup({ names: ['春の酒', '夏の酒', '秋の酒', '冬の酒'] });
  assert.equal(controls.controls.hidden, false);
  assert.equal(controls['preview-favorites'].hidden, true);
  for (const choice of choices.slice(0, 3)) {
    choice.checked = true;
    choice.handlers.change();
  }
  assert.equal(choices[3].disabled, true);
  assert.equal(controls['preview-favorites'].hidden, false);
  assert.deepEqual(controls['preview-list'].children.map((row) => row.textContent), ['春の酒', '夏の酒', '秋の酒']);

  choices[1].checked = false;
  choices[1].handlers.change();
  assert.equal(choices[3].disabled, false);
  assert.deepEqual(controls['preview-list'].children.map((row) => row.textContent), ['春の酒', '秋の酒']);

  controls.note.value = ' お店で相談\n <好きな香り> ';
  controls.note.handlers.input();
  assert.equal(controls['preview-note'].hidden, false);
  assert.equal(controls['preview-text'].textContent, 'お店で相談 <好きな香り>');
});

test('exports a standalone Japanese PNG with just the chosen names and complete wrapped memo', () => {
  const { choices, controls, canvas, drawn, downloads } = setup({
    names: ['選んだ銘柄', '選ばない銘柄'],
    terms: [['甘口', '甘みを感じやすい味わい。']],
  });
  const memo = 'フルーティーな香りのお酒をお店で相談したい'.repeat(7);
  choices[0].checked = true;
  controls.note.value = memo;
  controls.download.handlers.click();
  assert.equal(downloads.length, 1);
  assert.equal(downloads[0].download, '日本酒の好みカード.png');
  assert.match(downloads[0].href, /^data:image\/png;base64,/);
  assert.equal(canvas.width, 900);
  assert.equal(canvas.lang, 'ja');
  const lines = drawn.map(({ str }) => str);
  assert.deepEqual(lines.slice(0, 5), [
    '一升の出会い', '日本酒の好みカード', '診断日 2026年12月8日',
    '好みに合いそうな特徴', '診断の回答から見つけた、今の好みの目安です。',
  ]);
  assert.ok(lines.includes('甘みを感じやすい味わい。'));
  assert.ok(lines.includes('・選んだ銘柄'));
  assert.ok(!lines.some((line) => line.includes('選ばない銘柄')));
  assert.equal(lines.slice(lines.indexOf('メモ') + 1).join(''), memo);
  assert.ok(canvas.height > drawn.at(-1).y + 56);
  assert.match(controls.status.textContent, /保存を開始/);
});

test('exports with no favorites or memo and reports failure when a PNG cannot be produced', () => {
  const { controls, drawn, downloads } = setup({ image: 'data:,' });
  controls.download.handlers.click();
  const lines = drawn.map(({ str }) => str).join('');
  assert.match(lines, /回答から特徴を絞り込めませんでした。/);
  assert.doesNotMatch(lines, /自分で選んだ気になる銘柄|メモ/);
  assert.equal(downloads.length, 0);
  assert.match(controls.status.textContent, /画像を作れませんでした/);
});

test('keeps sentence punctuation with the preceding character at the edge of the PNG', () => {
  const { controls, drawn } = setup();
  controls.note.value = `${'あ'.repeat(26)}。`;
  controls.download.handlers.click();
  assert.equal(drawn.at(-1).str, 'あ。');
});
