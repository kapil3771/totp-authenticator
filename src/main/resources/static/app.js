const API = '/api/v1/accounts';
const state = {
  accounts: [],
  codes: new Map(),
  apiKey: sessionStorage.getItem('totp-api-key') || '',
  refreshing: false,
  timer: null,
};

const els = {
  enrollForm: document.getElementById('enroll-form'),
  enrollButton: document.getElementById('enroll-button'),
  enrollError: document.getElementById('enroll-error'),
  name: document.getElementById('name-input'),
  issuer: document.getElementById('issuer-input'),
  algorithm: document.getElementById('algorithm-input'),
  digits: document.getElementById('digits-input'),
  period: document.getElementById('period-input'),
  list: document.getElementById('accounts-list'),
  empty: document.getElementById('empty-state'),
  count: document.getElementById('account-count'),
  refresh: document.getElementById('refresh-button'),
  connection: document.getElementById('connection-pill'),
  settings: document.getElementById('settings-button'),
  template: document.getElementById('account-template'),
  backdrop: document.getElementById('modal-backdrop'),
  modalContent: document.getElementById('modal-content'),
  modalClose: document.getElementById('modal-close'),
  toasts: document.getElementById('toast-region'),
};

async function api(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (options.body) headers['Content-Type'] = 'application/json';
  if (state.apiKey) headers['X-API-Key'] = state.apiKey;
  const response = await fetch(path, { ...options, headers });
  if (response.status === 401) {
    openSettings();
    throw new Error('API key required. Update it in settings.');
  }
  if (!response.ok) {
    let message = `Request failed (${response.status})`;
    try {
      const body = await response.json();
      if (body.fieldErrors) message = Object.values(body.fieldErrors).join(' ');
      else if (body.message) message = body.message;
    } catch { /* non-JSON response */ }
    const error = new Error(message);
    error.status = response.status;
    throw error;
  }
  if (response.status === 204) return null;
  return response.json();
}

function setConnection(ok, label) {
  els.connection.className = `pill ${ok ? 'pill-success' : 'pill-danger'}`;
  els.connection.innerHTML = '<span class="dot"></span>';
  els.connection.append(document.createTextNode(label));
}

function toast(message, kind = '') {
  const node = document.createElement('div');
  node.className = `toast ${kind}`;
  node.textContent = message;
  els.toasts.append(node);
  setTimeout(() => node.remove(), 4200);
}

function formatCode(code) {
  if (!code) return '--- ---';
  const middle = Math.ceil(code.length / 2);
  return `${code.slice(0, middle)} ${code.slice(middle)}`;
}

function initials(name) {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  return (parts[0]?.[0] || '?').toUpperCase() + (parts[1]?.[0] || '').toUpperCase();
}

function statusPill(card, status) {
  const pill = card.querySelector('.status-pill');
  const active = status === 'ACTIVE';
  pill.className = `pill status-pill ${active ? 'pill-success' : 'pill-warning'}`;
  pill.textContent = active ? 'Active' : 'Pending';
}

function renderAccounts() {
  els.list.replaceChildren();
  els.count.textContent = String(state.accounts.length);
  els.empty.hidden = state.accounts.length > 0;

  for (const account of state.accounts) {
    const card = els.template.content.firstElementChild.cloneNode(true);
    card.dataset.id = account.id;
    card.querySelector('.account-avatar').textContent = initials(account.name);
    card.querySelector('.account-name').textContent = account.name;
    card.querySelector('.account-issuer').textContent =
      `${account.issuer} · ${account.algorithm.replace('SHA', 'SHA-')} · ${account.digits} digits`;
    statusPill(card, account.status);
    card.querySelector('.delete-button').addEventListener('click', () => deleteAccount(account, card));

    const form = card.querySelector('.verify-form');
    const input = card.querySelector('.verify-input');
    input.maxLength = account.digits + 1;
    input.placeholder = `Enter ${account.digits}-digit code`;
    form.addEventListener('submit', (event) => verifyAccount(event, account, card));

    const codeButton = card.querySelector('.code-value');
    codeButton.title = 'Click to copy';
    codeButton.addEventListener('click', () => copyText(
      (state.codes.get(account.id)?.code || ''), 'Code copied'));

    els.list.append(card);
    applyCode(card, state.codes.get(account.id));
  }
}

function applyCode(card, payload) {
  const codeEl = card.querySelector('[data-code]');
  const secondsEl = card.querySelector('[data-seconds]');
  const progressEl = card.querySelector('[data-progress]');
  if (!payload) {
    codeEl.textContent = '--- ---';
    secondsEl.textContent = '--';
    progressEl.style.width = '0%';
    return;
  }
  codeEl.textContent = formatCode(payload.code);
  secondsEl.textContent = String(payload.secondsRemaining);
  const pct = Math.max(0, Math.min(100, (payload.secondsRemaining / payload.periodSeconds) * 100));
  progressEl.style.width = `${pct}%`;
  progressEl.classList.toggle('low', payload.secondsRemaining <= 5);
}

async function loadAccounts({ silent = false } = {}) {
  try {
    state.accounts = await api(API);
    setConnection(true, 'Connected');
    renderAccounts();
    await refreshCodes();
  } catch (error) {
    setConnection(false, 'Offline');
    if (!silent) toast(error.message, 'error');
  }
}

async function refreshCodes() {
  if (state.refreshing || state.accounts.length === 0) return;
  state.refreshing = true;
  try {
    const results = await Promise.all(state.accounts.map(async (account) => {
      try {
        return [account.id, await api(`${API}/${account.id}/code`)];
      } catch {
        return [account.id, null];
      }
    }));
    for (const [id, payload] of results) {
      if (payload) state.codes.set(id, payload);
    }
    for (const card of els.list.querySelectorAll('.account-card')) {
      applyCode(card, state.codes.get(card.dataset.id));
    }
  } finally {
    state.refreshing = false;
  }
}

async function deleteAccount(account, card) {
  if (!confirm(`Delete "${account.name}"? Codes for this account will stop working.`)) return;
  try {
    await api(`${API}/${account.id}`, { method: 'DELETE' });
    card.remove();
    state.codes.delete(account.id);
    state.accounts = state.accounts.filter((item) => item.id !== account.id);
    renderAccounts();
    toast('Account deleted', 'success');
  } catch (error) {
    toast(error.message, 'error');
  }
}

async function verifyAccount(event, account, card) {
  event.preventDefault();
  const input = card.querySelector('.verify-input');
  const result = card.querySelector('.verify-result');
  const button = card.querySelector('.verify-button');
  const code = input.value.replace(/\D/g, '');
  if (code.length !== account.digits) {
    showResult(result, `Enter exactly ${account.digits} digits.`, false);
    return;
  }
  button.disabled = true;
  button.textContent = 'Checking…';
  try {
    const response = await api(`${API}/${account.id}/verify`, {
      method: 'POST',
      body: JSON.stringify({ code }),
    });
    if (response.valid) {
      showResult(result, `Verified${response.drift === 0 ? '' : ` with ${response.drift > 0 ? 'ahead' : 'behind'} clock drift`}.`, true);
      input.value = '';
      account.status = 'ACTIVE';
      statusPill(card, 'ACTIVE');
      toast('OTP verified successfully', 'success');
    } else {
      showResult(result, response.message || 'Invalid or expired code.', false);
    }
  } catch (error) {
    showResult(result, error.status === 409
      ? 'This code was already used. Wait for the next code.'
      : error.message, false);
  } finally {
    button.disabled = false;
    button.textContent = 'Verify';
  }
}

function showResult(node, message, ok) {
  node.textContent = message;
  node.className = `verify-result ${ok ? 'ok' : 'bad'}`;
  node.hidden = false;
}

async function enroll(event) {
  event.preventDefault();
  els.enrollError.hidden = true;
  const name = els.name.value.trim();
  if (!name) {
    showEnrollError('Enter an account name.');
    return;
  }
  els.enrollButton.disabled = true;
  els.enrollButton.firstElementChild.textContent = 'Generating…';
  try {
    const created = await api(API, {
      method: 'POST',
      body: JSON.stringify({
        name,
        issuer: els.issuer.value.trim() || undefined,
        algorithm: els.algorithm.value,
        digits: Number(els.digits.value),
        periodSeconds: Number(els.period.value),
      }),
    });
    els.enrollForm.reset();
    await loadAccounts({ silent: true });
    showEnrollment(created);
    toast('Account created. Scan the QR code to activate it.', 'success');
  } catch (error) {
    showEnrollError(error.message);
  } finally {
    els.enrollButton.disabled = false;
    els.enrollButton.firstElementChild.textContent = 'Generate secret & QR code';
  }
}

function showEnrollError(message) {
  els.enrollError.textContent = message;
  els.enrollError.hidden = false;
}

function showEnrollment(account) {
  const wrapper = document.createElement('div');
  const title = document.createElement('h2');
  title.textContent = 'Scan to enroll';
  const intro = document.createElement('p');
  intro.className = 'muted';
  intro.textContent = `Add "${account.name}" to your authenticator app. The secret is shown only once.`;

  const qrFrame = document.createElement('div');
  qrFrame.className = 'qr-frame';
  const img = document.createElement('img');
  img.src = account.qrCodeDataUri;
  img.alt = 'TOTP enrollment QR code';
  qrFrame.append(img);

  const meta = document.createElement('div');
  meta.className = 'enrollment-meta';
  meta.append(copyRow('Secret (Base32)', account.secretBase32));
  meta.append(copyRow('Setup URI', account.otpauthUri));

  const warning = document.createElement('div');
  warning.className = 'warning-box';
  warning.textContent = 'Keep this secret private. Anyone with it can generate valid codes. After closing this dialog, the plaintext secret cannot be retrieved.';

  const actions = document.createElement('div');
  actions.className = 'modal-actions';
  const done = document.createElement('button');
  done.className = 'button button-primary';
  done.textContent = 'I have scanned it';
  done.addEventListener('click', closeModal);
  actions.append(done);

  wrapper.append(title, intro, qrFrame, meta, warning, actions);
  openModal(wrapper);
}

function copyRow(labelText, value) {
  const wrap = document.createElement('div');
  const label = document.createElement('div');
  label.className = 'field';
  const span = document.createElement('span');
  span.textContent = labelText;
  label.append(span);

  const row = document.createElement('div');
  row.className = 'copy-row';
  const valueNode = document.createElement('div');
  valueNode.className = 'copy-value';
  valueNode.textContent = value;
  const button = document.createElement('button');
  button.className = 'copy-button';
  button.textContent = 'Copy';
  button.addEventListener('click', () => copyText(value, `${labelText} copied`));
  row.append(valueNode, button);
  wrap.append(label, row);
  return wrap;
}

async function copyText(text, message) {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    toast(message, 'success');
  } catch {
    toast('Copy failed. Select the text manually.', 'error');
  }
}

function openModal(content) {
  els.modalContent.replaceChildren(content);
  els.backdrop.hidden = false;
  document.body.style.overflow = 'hidden';
}

function closeModal() {
  els.backdrop.hidden = true;
  els.modalContent.replaceChildren();
  document.body.style.overflow = '';
}

function openSettings() {
  const wrapper = document.createElement('div');
  const title = document.createElement('h2');
  title.textContent = 'API settings';
  const note = document.createElement('p');
  note.className = 'settings-note';
  note.textContent = state.apiKey
    ? 'An API key is configured for this browser session.'
    : 'If the server was started with TOTP_API_KEY, enter it here. It is kept in session storage only.';

  const field = document.createElement('label');
  field.className = 'field';
  const label = document.createElement('span');
  label.textContent = 'X-API-Key';
  const input = document.createElement('input');
  input.type = 'password';
  input.autocomplete = 'off';
  input.value = state.apiKey;
  input.placeholder = 'Optional API key';
  field.append(label, input);

  const actions = document.createElement('div');
  actions.className = 'modal-actions';
  const clear = document.createElement('button');
  clear.className = 'button button-secondary';
  clear.textContent = 'Clear';
  clear.addEventListener('click', () => {
    state.apiKey = '';
    sessionStorage.removeItem('totp-api-key');
    closeModal();
    loadAccounts({ silent: true });
    toast('API key cleared');
  });
  const save = document.createElement('button');
  save.className = 'button button-primary';
  save.textContent = 'Save & reconnect';
  save.addEventListener('click', () => {
    state.apiKey = input.value.trim();
    if (state.apiKey) sessionStorage.setItem('totp-api-key', state.apiKey);
    else sessionStorage.removeItem('totp-api-key');
    closeModal();
    loadAccounts({ silent: true });
  });
  actions.append(clear, save);
  wrapper.append(title, note, field, actions);
  openModal(wrapper);
}

els.enrollForm.addEventListener('submit', enroll);
els.refresh.addEventListener('click', () => loadAccounts());
els.settings.addEventListener('click', openSettings);
els.modalClose.addEventListener('click', closeModal);
els.backdrop.addEventListener('click', (event) => {
  if (event.target === els.backdrop) closeModal();
});
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && !els.backdrop.hidden) closeModal();
});

state.timer = setInterval(() => {
  if (!document.hidden) refreshCodes();
}, 1000);

loadAccounts();
