(() => {
  const card = document.querySelector('[data-taste-card]');
  if (!card) return;

  const readText = (attribute) => card.querySelector(`[data-card-${attribute}]`)?.textContent.trim() ?? '';
  const choices = Array.from(card.querySelectorAll('[data-card-choice]'));
  const note = card.querySelector('[data-card-note]');
  const status = card.querySelector('[data-card-status]');
  const previewFavorites = card.querySelector('[data-card-preview-favorites]');
  const previewList = card.querySelector('[data-card-preview-list]');
  const previewNote = card.querySelector('[data-card-preview-note]');
  const previewText = card.querySelector('[data-card-preview-text]');
  const maxChoices = 3;
  const terms = Array.from(card.querySelectorAll('[data-card-term]'), (row) => ({
    name: row.querySelector('dt').textContent.trim(),
    description: row.querySelector('dd').textContent.trim(),
  }));

  function updatePreview() {
    const selected = choices.filter((choice) => choice.checked).slice(0, maxChoices);
    choices.forEach((choice) => {
      choice.checked = selected.includes(choice);
      choice.disabled = !choice.checked && selected.length === maxChoices;
    });
    const favorites = selected.map((choice) => choice.value);
    const memo = note.value.trim().replace(/\s+/gu, ' ');

    previewList.replaceChildren(...favorites.map((name) => {
      const item = document.createElement('li');
      item.textContent = name;
      return item;
    }));
    previewFavorites.hidden = favorites.length === 0;
    previewText.textContent = memo;
    previewNote.hidden = memo.length === 0;
    status.textContent = '';
    return { favorites, memo };
  }

  const fonts = '"Hiragino Sans", "Yu Gothic", "Noto Sans CJK JP", "Zen Kaku Gothic New", Meiryo, sans-serif';
  const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter('ja', { granularity: 'grapheme' }) : null;
  const avoidLineStart = '、。，．・？！：；…）］｝〉》」』】〕,.!?;:%)]}';
  const avoidLineEnd = '（［｛〈《「『【〔([{';

  function wrapText(context, text, width) {
    const segments = segmenter ? Array.from(segmenter.segment(text), ({ segment }) => segment) : Array.from(text);
    const lines = [];
    let line = [];
    for (const segment of segments) {
      if (line.length && context.measureText(line.join('') + segment).width > width) {
        let breakAt = line.length;
        while (breakAt > 1 && (avoidLineStart.includes(line[breakAt] ?? segment)
            || avoidLineEnd.includes(line[breakAt - 1]))) breakAt--;
        lines.push(line.slice(0, breakAt).join('').trimEnd());
        line = line.slice(breakAt);
      }
      if (line.length || segment.trim()) line.push(segment);
    }
    if (line.length) lines.push(line.join('').trimEnd());
    return lines;
  }

  function renderImage({ favorites, memo }) {
    const canvas = document.createElement('canvas');
    canvas.lang = 'ja';
    canvas.width = 900;
    const context = canvas.getContext('2d');
    if (!context) throw new Error('Canvas unavailable');

    const margin = 56;
    const width = canvas.width - 2 * margin;
    const ink = '#212018';
    const red = '#a63a2a';
    const lineColor = '#ded4c1';
    const draw = [];
    let y = margin;

    function textBlock(content, size, weight, color, gap) {
      if (!content) return;
      const font = `${weight} ${size}px ${fonts}`;
      const lineHeight = Math.ceil(size * 1.55);
      context.font = font;
      for (const line of wrapText(context, content, width)) {
        const top = y;
        draw.push(() => {
          context.font = font;
          context.fillStyle = color;
          context.fillText(line, margin, top);
        });
        y += lineHeight;
      }
      y += gap;
    }

    function divider() {
      const top = y + 8;
      draw.push(() => {
        context.fillStyle = lineColor;
        context.fillRect(margin, top, width, 2);
      });
      y = top + 24;
    }

    textBlock(readText('brand'), 25, 700, red, 7);
    textBlock(readText('title'), 48, 700, ink, 6);
    textBlock(readText('date'), 29, 400, ink, 0);
    divider();
    textBlock(readText('trend-title'), 34, 700, red, 4);
    textBlock(readText('basis'), 28, 400, '#5e5950', 12);
    terms.forEach(({ name, description }) => {
      textBlock(name, 32, 700, ink, 2);
      textBlock(description, 29, 400, ink, 12);
    });
    textBlock(readText('empty'), 29, 400, ink, 0);

    if (favorites.length > 0) {
      divider();
      textBlock(readText('favorite-title'), 34, 700, red, 4);
      favorites.forEach((name) => textBlock(`・${name}`, 30, 400, ink, 2));
    }
    if (memo) {
      divider();
      textBlock(readText('note-title'), 34, 700, red, 4);
      textBlock(memo, 30, 400, ink, 0);
    }

    canvas.height = Math.max(540, y + margin);
    context.fillStyle = '#f7f2e8';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.fillStyle = red;
    context.fillRect(0, 0, canvas.width, 10);
    context.textBaseline = 'top';
    draw.forEach((paint) => paint());
    const image = canvas.toDataURL('image/png');
    if (!image.startsWith('data:image/png;base64,')) throw new Error('PNG unavailable');
    return image;
  }

  choices.forEach((choice) => choice.addEventListener('change', updatePreview));
  note.addEventListener('input', updatePreview);
  const button = card.querySelector('[data-card-download]');
  button.addEventListener('click', () => {
    try {
      const download = document.createElement('a');
      download.href = renderImage(updatePreview());
      download.download = '日本酒の好みカード.png';
      download.hidden = true;
      card.append(download);
      download.click();
      download.remove();
      status.textContent = '画像の保存を開始しました。';
    } catch {
      status.textContent = 'このブラウザでは画像を作れませんでした。画面のプレビューは引き続き確認できます。';
    }
  });

  card.querySelector('[data-card-controls]').hidden = false;
  updatePreview();
})();
