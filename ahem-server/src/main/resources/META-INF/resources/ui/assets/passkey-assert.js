'use strict';

(() => {
  const form = document.getElementById('passkey-form');
  const button = form.querySelector('button[type="submit"]');
  const status = document.getElementById('passkey-status');

  const decode = (text) => Uint8Array.from(atob(text.replace(/-/g, '+').replace(/_/g, '/')),
    (character) => character.charCodeAt(0));

  const encode = (buffer) => btoa(String.fromCharCode(...new Uint8Array(buffer)))
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

  const report = (message) => {
    status.textContent = message;
    status.hidden = false;
  };

  const requestOptions = () => {
    const options = JSON.parse(form.dataset.options, (key, value) => value === null ? undefined : value);
    options.challenge = decode(options.challenge);
    options.allowCredentials = (options.allowCredentials || [])
      .map((credential) => ({ ...credential, id: decode(credential.id) }));
    return options;
  };

  const explain = (error) => {
    if (error.name === 'SecurityError') {
      return 'The browser refused this address. Open Ahem at the address shown on this page.';
    }
    return 'No passkey was used. Try again, or enter a code instead.';
  };

  const answer = (credential) => {
    const response = credential.response;
    const fields = {
      id: credential.id,
      rawId: encode(credential.rawId),
      type: credential.type,
      clientDataJSON: encode(response.clientDataJSON),
      authenticatorData: encode(response.authenticatorData),
      signature: encode(response.signature),
      userHandle: response.userHandle ? encode(response.userHandle) : ''
    };
    Object.entries(fields).forEach(([name, value]) => {
      form.elements.namedItem(name).value = value;
    });
  };

  if (!window.PublicKeyCredential) {
    report('This browser cannot use passkeys here.');
    return;
  }

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    button.disabled = true;
    status.hidden = true;
    try {
      answer(await navigator.credentials.get({ publicKey: requestOptions() }));
      form.submit();
    } catch (error) {
      report(explain(error));
      button.disabled = false;
    }
  });
  button.disabled = false;
})();
