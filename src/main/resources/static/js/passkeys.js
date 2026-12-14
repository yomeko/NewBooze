(() => {
  const form = document.querySelector('[data-passkeys]');
  if (!form) return;
  const status = form.querySelector('[role="status"]');
  const buttons = form.querySelectorAll('button');
  const login = form.dataset.passkeys === 'login';
  const credentialType = window.PublicKeyCredential;
  if (!window.isSecureContext || !credentialType?.prototype.toJSON ||
      !credentialType.parseCreationOptionsFromJSON || !credentialType.parseRequestOptionsFromJSON) {
    status.textContent = 'この環境ではパスキーを利用できません。パスワードをご利用ください。';
    buttons.forEach(button => { button.disabled = true; });
    return;
  }
  const post = async (step, credential) => {
    const body = new URLSearchParams(new FormData(form));
    if (credential) body.set('credential', JSON.stringify(credential.toJSON()));
    const result = await fetch(form.action + '/' + step, {
      method: 'POST', body, credentials: 'same-origin', redirect: 'error'
    });
    if (!result.ok) throw new Error('request');
    return result;
  };
  form.addEventListener('submit', async event => {
    event.preventDefault();
    buttons.forEach(button => { button.disabled = true; });
    try {
      if (event.submitter?.value === 'remove') {
        if (!window.confirm('登録したパスキーを削除しますか？')) return;
        await post('remove');
        status.textContent = 'パスキーを削除しました。';
        return;
      }
      status.textContent = '端末で本人確認をしてください。';
      const { publicKey } = await (await post('options')).json();
      const key = login
        ? await navigator.credentials.get({publicKey: credentialType.parseRequestOptionsFromJSON(publicKey)})
        : await navigator.credentials.create({publicKey: credentialType.parseCreationOptionsFromJSON(publicKey)});
      await post(login ? 'login' : 'register', key);
      if (login) window.location.assign(form.dataset.destination);
      else status.textContent = 'パスキーを登録しました。';
    } catch {
      status.textContent = '操作を完了できませんでした。パスワードや端末の設定を確認して再度お試しください。';
    } finally {
      form.reset();
      buttons.forEach(button => { button.disabled = false; });
    }
  });
})();
