// 全画面から読み込む操作用スクリプト。メニュー、ヘッダー、画像編集、診断を担当する。
// Javaが用意したHTMLに対して、クリックや入力に応じた表示の切り替えを行う。
// HTMLの読み込みが終わってから動かす。querySelectorは指定したIDやクラスの要素を探す。
// ページごとに存在する要素が違うので、見つかった機能だけを初期化する。
document.addEventListener('DOMContentLoaded', () => {
  // 通常ナビゲーションとは別に、共通のサイトメニューを開く。
  const toggle = document.querySelector('.menu-toggle');
  const menu = document.querySelector('#site-menu');
  if (toggle && menu) {
    const closeButton = menu.querySelector('.site-menu-close');
    let closeTimer;
    let openedByHover = false;
    const cancelClose = () => window.clearTimeout(closeTimer);
    const positionMenu = () => {
      const bounds = toggle.getBoundingClientRect();
      menu.style.top = `${bounds.bottom}px`;
      menu.style.right = '0px';
      menu.style.maxHeight = `calc(100dvh - ${bounds.bottom}px - 12px)`;
    };
    const openMenu = (hover = false) => {
      cancelClose();
      positionMenu();
      if (!menu.open) {
        const previousFocus = document.activeElement;
        menu.show();
        // ホバーだけではキーボードのフォーカスを移さない。
        if (hover && previousFocus instanceof HTMLElement) {
          previousFocus.focus({ preventScroll: true });
          if (menu.contains(document.activeElement)) document.activeElement.blur();
        }
        openedByHover = hover;
      } else if (!hover) {
        // ホバーで既に開いている場合も、明示操作からメニュー内へ進めるようにする。
        closeButton.focus({ preventScroll: true });
        openedByHover = false;
      }
      cancelClose();
      toggle.setAttribute('aria-expanded', 'true');
      toggle.setAttribute('aria-label', 'メニューを閉じる');
    };
    const closeMenu = (restoreFocus = false) => {
      cancelClose();
      menu.close();
      toggle.setAttribute('aria-expanded', 'false');
      toggle.setAttribute('aria-label', 'その他のメニューを開く');
      if (restoreFocus) toggle.focus({ preventScroll: true });
    };
    const scheduleClose = () => {
      cancelClose();
      closeTimer = window.setTimeout(() => {
        if (!menu.contains(document.activeElement)) closeMenu();
      }, 180);
    };
    toggle.addEventListener('pointerenter', event => {
      if (event.pointerType === 'mouse') openMenu(true);
    });
    toggle.addEventListener('pointerleave', scheduleClose);
    menu.addEventListener('pointerenter', cancelClose);
    menu.addEventListener('pointerleave', scheduleClose);
    toggle.addEventListener('click', () => {
      if (menu.open && !openedByHover) closeMenu(true);
      else openMenu();
    });
    toggle.addEventListener('keydown', event => {
      if (event.key === 'ArrowDown') { event.preventDefault(); openMenu(); }
    });
    closeButton.addEventListener('click', () => closeMenu(true));
    document.addEventListener('pointerdown', event => {
      if (menu.open && !menu.contains(event.target) && !toggle.contains(event.target)) closeMenu();
    });
    document.addEventListener('keydown', event => {
      if (event.key === 'Escape' && menu.open) { event.preventDefault(); closeMenu(true); }
    });
    [toggle, menu].forEach(element => element.addEventListener('focusout', event => {
      if (!menu.contains(event.relatedTarget) && !toggle.contains(event.relatedTarget)) scheduleClose();
    }));
    menu.addEventListener('close', () => {
      toggle.setAttribute('aria-expanded', 'false');
      toggle.setAttribute('aria-label', 'その他のメニューを開く');
    });
    window.addEventListener('resize', () => { if (menu.open) positionMenu(); });
    window.addEventListener('scroll', () => { if (menu.open) positionMenu(); }, { passive: true });
  }

  // URLや入力内容を変えず、スクロール位置だけを先頭へ戻す。
  const backToTop = document.querySelector('.back-to-top');
  if (backToTop) {
    const updateBackToTop = () => { backToTop.hidden = window.scrollY < 300; };
    window.addEventListener('scroll', updateBackToTop, { passive: true });
    window.addEventListener('pageshow', updateBackToTop);
    backToTop.addEventListener('click', () => {
      // 非表示になるボタンにフォーカスを残さず、ヘッダーの先頭へ戻す。
      document.querySelector('.site-header .logo')?.focus({ preventScroll: true });
      window.scrollTo({ top: 0,
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
    });
    updateBackToTop();
  }

  const header = document.querySelector('.site-header');
  if (header) {
    // 縮小による高さの変化で切り替えが往復しないよう、閾値を離す。
    const compact = () => {
      if (window.scrollY > 160) header.classList.add('is-compact');
      else if (window.scrollY < 24) header.classList.remove('is-compact');
    };
    window.addEventListener('scroll', compact, { passive: true });
    compact();
    const navigation = header.querySelector('#main-navigation');
    const previous = header.querySelector('.nav-previous');
    const next = header.querySelector('.nav-next');
    const hint = header.querySelector('.nav-scroll-hint');
    if (navigation && previous && next && hint) {
      // メニュー項目が横幅に収まらないときだけ矢印と案内を出し、端まで来た矢印は押せなくする。
      const updateNavigation = () => {
        const overflow = navigation.scrollWidth > navigation.clientWidth + 2;
        previous.hidden = !overflow;
        next.hidden = !overflow;
        previous.disabled = navigation.scrollLeft <= 2;
        next.disabled = navigation.scrollLeft + navigation.clientWidth >= navigation.scrollWidth - 2;
        hint.hidden = !overflow;
      };
      navigation.scrollLeft = 0;
      navigation.addEventListener('scroll', updateNavigation, { passive: true });
      window.addEventListener('resize', updateNavigation);
      [previous, next].forEach((button, index) => button.addEventListener('click', () => {
        // 表示幅の70%ずつ横へ移動する。動きを減らす設定の人には、移動アニメーションを使わない。
        navigation.scrollBy({ left: (index === 0 ? -1 : 1) * navigation.clientWidth * 0.7,
          behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
      }));
      updateNavigation();
      document.fonts?.ready.then(updateNavigation);
    }
  }
  // 写真は確認画面で確定するまで送信せず、表示範囲と同じ正方形を保存する。
  const imageEditor = document.querySelector('#image-editor');
  if (imageEditor) {
    const preview = document.querySelector('#profile-position-preview');
    const stage = document.querySelector('#crop-stage');
    const fileInput = document.querySelector('#profile-image-file');
    const uploadForm = document.querySelector('#profile-image-upload');
    const zoom = document.querySelector('#image-zoom');
    const x = document.querySelector('#position-x');
    const y = document.querySelector('#position-y');
    const save = document.querySelector('#save-image-crop');
    const error = document.querySelector('#image-crop-error');
    const fileError = document.querySelector('#profile-image-error');
    const close = document.querySelector('.editor-close');
    // sourceUrlは選んだ画像をブラウザ内で見るための一時URL。busyは保存中の二重操作を防ぐ印。
    // requestIdは画像読み込みの順番を区別し、古い読み込みが後から完了しても画面へ反映しないために使う。
    let sourceUrl = null;
    let returnFocus = null;
    let busy = false;
    let requestId = 0;
    let drag = null;
    // 元の画像から切り抜く正方形の辺と左上位置を計算する。
    // 拡大率が上がるほど切り抜く範囲は小さくなり、x・yの0〜100で左右・上下の位置を決める。
    const crop = () => {
      const side = Math.min(preview.naturalWidth, preview.naturalHeight) * 100 / Number(zoom.value);
      return { side, left: (preview.naturalWidth - side) * Number(x.value) / 100,
        top: (preview.naturalHeight - side) * Number(y.value) / 100 };
    };
    // 切り抜く範囲をプレビュー枠いっぱいに拡大し、保存される部分を画面で確認できるようにする。
    const render = () => {
      if (!preview.naturalWidth) return;
      const { side, left, top } = crop();
      preview.style.width = `${preview.naturalWidth / side * 100}%`;
      preview.style.height = `${preview.naturalHeight / side * 100}%`;
      preview.style.left = `${-left / side * 100}%`;
      preview.style.top = `${-top / side * 100}%`;
    };
    const reset = () => { x.value = y.value = 50; zoom.value = 100; render(); };
    // 編集画面を閉じ、入力したファイルと一時URLを解放し、開いたときの操作位置へフォーカスを戻す。
    const dismiss = () => {
      if (busy) return;
      requestId++;
      imageEditor.hidden = true;
      document.body.classList.remove('modal-open');
      fileInput.value = '';
      if (sourceUrl) URL.revokeObjectURL(sourceUrl);
      sourceUrl = null;
      drag = null;
      returnFocus?.focus();
    };
    // 画像を読み込んでから編集画面を開く。既存画像の編集なら保存済みの位置・拡大率を復元する。
    const open = async (src, existing = false) => {
      const id = ++requestId;
      returnFocus = existing ? document.querySelector('#open-image-editor') : fileInput;
      fileError.hidden = true;
      preview.src = src;
      try {
        // 画像の読み込み完了を待つ。待っている間に別の画像を開いた・閉じた場合は古い処理を終了する。
        await preview.decode();
        if (id !== requestId) return;
        reset();
        if (existing) {
          x.value = x.dataset.currentValue || 50;
          y.value = y.dataset.currentValue || 50;
          zoom.value = save.dataset.currentZoom || 100;
        }
        error.hidden = true;
        imageEditor.hidden = false;
        document.body.classList.add('modal-open');
        render();
        close.focus();
      } catch {
        if (id !== requestId) return;
        dismiss();
        fileError.textContent = '画像を読み込めませんでした。別の写真を選択してください。';
        fileError.hidden = false;
      }
    };
    uploadForm.addEventListener('submit', event => event.preventDefault());
    // 画像を選んだら、送信前に形式と20MB以下かを確認し、一時URLでプレビューを開く。
    fileInput.addEventListener('change', () => {
      const file = fileInput.files[0];
      if (!file) return;
      if (!['image/jpeg', 'image/png', 'image/gif'].includes(file.type) || file.size > 20 * 1024 * 1024) {
        fileError.textContent = '20MB以下のJPEG・PNG・GIF画像を選択してください。';
        fileError.hidden = false;
        fileInput.value = '';
        return;
      }
      if (sourceUrl) URL.revokeObjectURL(sourceUrl);
      sourceUrl = URL.createObjectURL(file);
      open(sourceUrl);
    });
    document.querySelector('#open-image-editor')?.addEventListener('click', () => open(preview.dataset.currentSrc, true));
    close.addEventListener('click', dismiss);
    document.querySelector('#cancel-image-crop').addEventListener('click', dismiss);
    imageEditor.addEventListener('click', event => { if (event.target === imageEditor) dismiss(); });
    imageEditor.addEventListener('keydown', event => {
      if (event.key === 'Escape') { event.preventDefault(); dismiss(); }
      // Tabキーで操作しても編集画面の外へ移らないよう、最初と最後のボタンの間を循環させる。
      if (event.key === 'Tab') {
        const controls = [...imageEditor.querySelectorAll('button, input')].filter(el => !el.disabled);
        const first = controls[0], last = controls.at(-1);
        if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
        else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
      }
    });
    [x, y, zoom].forEach(control => control.addEventListener('input', render));
    document.querySelector('#reset-image-position').addEventListener('click', reset);
    // マウスや指で画像を動かすため、押した位置を記録する。枠の外に出ても動きを追跡する。
    stage.addEventListener('pointerdown', event => {
      if (busy || (event.pointerType === 'mouse' && event.button !== 0)) return;
      drag = { x: event.clientX, y: event.clientY };
      stage.setPointerCapture(event.pointerId);
    });
    stage.addEventListener('pointermove', event => {
      if (!drag) return;
      const { side } = crop();
      // 画面上の移動量を元画像のピクセル数へ換算し、位置スライダーの0〜100に収まる値へ変える。
      const scale = side / stage.clientWidth;
      const update = (control, delta, overflow) => {
        if (overflow > 0) control.value = Math.max(0, Math.min(100, Number(control.value) - delta * scale / overflow * 100));
      };
      update(x, event.clientX - drag.x, preview.naturalWidth - side);
      update(y, event.clientY - drag.y, preview.naturalHeight - side);
      drag = { x: event.clientX, y: event.clientY };
      render();
    });
    ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(type => stage.addEventListener(type, () => { drag = null; }));
    // 保存ボタンを押したら操作を止め、選んだ範囲をJPEGに変換してフォームへ入れる。
    save.addEventListener('click', async () => {
      if (busy) return;
      busy = true;
      save.disabled = true;
      save.textContent = '保存中…';
      error.hidden = true;
      try {
        const { side, left, top } = crop();
        // canvasはブラウザ内で画像を描く領域。プレビューと同じ部分を512×512pxの白背景に描く。
        const canvas = document.createElement('canvas');
        canvas.width = canvas.height = 512;
        const context = canvas.getContext('2d');
        context.fillStyle = '#fff';
        context.fillRect(0, 0, 512, 512);
        context.drawImage(preview, left, top, side, side, 0, 0, 512, 512);
        const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.92));
        if (!blob) throw new Error('crop');
        // 切り抜いたJPEGを新しいファイルとして作り、通常のファイル入力欄にセットする。
        const data = new DataTransfer();
        data.items.add(new File([blob], 'profile.jpg', { type: 'image/jpeg' }));
        fileInput.files = data.files;
        // 通常のフォームとして送信し、本人の操作を確認するCSRFトークンと保存後の画面移動を使う。
        HTMLFormElement.prototype.submit.call(uploadForm);
      } catch {
        busy = false;
        save.disabled = false;
        save.textContent = '切り抜いて使用';
        error.textContent = '画像を保存できませんでした。もう一度お試しください。';
        error.hidden = false;
      }
    });
  }

  // 読み込み失敗時は案内へ切り替え、写真のない枠をコンパクトにする。
  document.querySelectorAll('.sake-card-image img').forEach(img => {
    const fallback = () => {
      img.hidden = true;
      img.parentElement.querySelector('.sake-image-fallback').hidden = false;
    };
    img.addEventListener('error', fallback);
    if (img.complete && img.naturalWidth === 0) fallback();
  });

  // ここから好み診断の処理。質問画面以外には設問がないので、この時点で終了する。
  // ...は見つかった要素の一覧を配列へ変える書き方。
  const questions = [...document.querySelectorAll('#diagnosis-form .question')];
  if (!questions.length) return;
  const form = document.querySelector('#diagnosis-form');
  const back = document.querySelector('#quiz-back');
  const next = document.querySelector('#quiz-next');
  const position = document.querySelector('#quiz-position');
  const progress = document.querySelector('#quiz-progress');
  let route = questions;
  const parentChoices = new Set(questions.map(question => question.dataset?.conditionChoice).filter(Boolean));
  const parentQuestions = questions.filter(question =>
    [...question.querySelectorAll('input[type="radio"]')].some(radio => parentChoices.has(radio.value)));
  const updateRoute = () => {
    const selected = new Set();
    route = questions.filter(question => {
      const condition = question.dataset?.conditionChoice;
      const active = !condition || selected.has(condition);
      if (!active) {
        question.querySelectorAll('input[type="radio"]').forEach(radio => { radio.checked = false; });
        const answer = question.querySelector('input[type="hidden"][name="choice"]');
        answer.value = '';
        answer.disabled = true;
      } else {
        const radio = question.querySelector('input[type="radio"]:checked');
        if (radio) selected.add(radio.value);
      }
      return active;
    });
  };
  let step = 0;
  let submitted = false;
  let leaving = false;
  const leaveMessage = '診断中に他のページへ移動すると、また最初からになります。移動してもよろしいですか？';
  const confirmLeave = event => {
    if (submitted || leaving) return;
    if (window.confirm(leaveMessage)) leaving = true;
    else event.preventDefault();
  };
  // リンク・検索・ログアウトで質問画面を離れる前に確認する。
  document.addEventListener('click', event => {
    if (event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    const link = event.target.closest('a[href]');
    if (!link || link.hasAttribute('download') || (link.target && link.target !== '_self')) return;
    const href = link.getAttribute('href');
    if (href.startsWith('#')) return;
    const destination = new URL(link.href, window.location.href);
    if (!['http:', 'https:'].includes(destination.protocol)) return;
    if (destination.hash && destination.origin === window.location.origin &&
        destination.pathname === window.location.pathname && destination.search === window.location.search) return;
    confirmLeave(event);
  });
  document.addEventListener('submit', event => {
    if (event.defaultPrevented || event.target === form ||
        (event.target.target && event.target.target !== '_self')) return;
    confirmLeave(event);
  });
  // ブラウザの戻る・再読み込み・タブを閉じる操作には標準の離脱確認を使う。
  window.addEventListener('beforeunload', event => {
    if (submitted || leaving) return;
    event.preventDefault();
    event.returnValue = '';
  });

  // 質問ごとのラジオボタンの選択を、送信用の隠し入力（name=choice）に写す。
  // 未回答の隠し入力はdisabledにし、空の選択肢IDがサーバーへ届かないようにする。
  const syncAnswer = question => {
    const selected = question.querySelector('input[type="radio"]:checked');
    const answer = question.querySelector('input[type="hidden"][name="choice"]');
    answer.value = selected?.value || '';
    answer.disabled = !selected;
    return !!selected;
  };
  // 今の質問だけを表示し、何問目か・進捗・戻る/次へボタンの状態をそろえる。
  const render = (focus = false) => {
    updateRoute();
    questions.forEach(question => {
      question.classList.toggle('active', question === route[step]);
      question.hidden = question !== route[step];
    });
    // 「まだわからない」には掘り下げを出さず、残りの質問数も実際の経路に合わせる。
    const pendingParents = parentQuestions.filter(question => !question.querySelector('input[type="radio"]:checked')).length;
    const total = route.length + pendingParents;
    position.textContent = `全${total}問中 ${step + 1}問目`;
    progress.max = total;
    progress.value = step + 1;
    back.disabled = step === 0 || submitted;
    next.disabled = submitted || !syncAnswer(route[step]);
    next.textContent = step === route.length - 1 ? '診断結果を見る' : '次へ →';
    if (focus) route[step].querySelector('legend').focus({ preventScroll: true });
  };
  questions.forEach(question => {
    question.querySelectorAll('input[type="radio"]').forEach(radio => {
      radio.addEventListener('change', () => {
        syncAnswer(question);
        render();
      });
    });
  });
  back.addEventListener('click', () => {
    if (step === 0 || submitted) return;
    step--;
    render(true);
  });
  // 最後の質問までは送信を止めて次の質問へ進む。
  // 最後は全問回答済みか確認し、1回だけ回答一覧を送る。preventDefaultは通常の送信を止める命令。
  form.addEventListener('submit', event => {
    if (submitted) { event.preventDefault(); return; }
    if (!syncAnswer(route[step])) { event.preventDefault(); render(); return; }
    if (step < route.length - 1) {
      event.preventDefault();
      step++;
      render(true);
      return;
    }
    updateRoute();
    const incomplete = route.findIndex(question => !syncAnswer(question));
    if (incomplete !== -1) {
      event.preventDefault();
      step = incomplete;
      render(true);
      return;
    }
    submitted = true;
    back.disabled = next.disabled = true;
    next.textContent = '結果を準備中…';
  });
  // 戻る操作や履歴からの復帰でも回答を保持する。
  window.addEventListener('pageshow', () => { submitted = false; leaving = false; render(); });
  render();
});

document.addEventListener('click', event => {
  const draw = event.target.closest('a[data-gacha-draw]');
  if (!draw || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  const dialog = document.getElementById('gacha-animation');
  if (!dialog || !dialog.showModal) return;
  event.preventDefault();
  if (dialog.open) return;
  const image = dialog.querySelector('img');
  const reveal = () => location.assign(draw.href);
  dialog.oncancel = cancel => cancel.preventDefault();
  dialog.showModal();
  // The supplied GIF's frame delays total 3600 ms.
  image.onload = () => window.setTimeout(reveal, 3600);
  image.onerror = reveal;
  image.src = image.dataset.src + '?draw=' + Date.now();
});

window.addEventListener('pageshow', () => {
  document.querySelector('#gacha-animation[open]')?.close();
});
