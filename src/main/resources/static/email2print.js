(function () {
  const form = document.getElementById('email2printForm');
  const alertBox = document.getElementById('pageAlert');
  const logOutput = document.getElementById('logOutput');
  const fields = {
    enabled: document.getElementById('enabled'),
    emailAccount: document.getElementById('emailAccount'),
    emailPassword: document.getElementById('emailPassword'),
    smtpUsername: document.getElementById('smtpUsername'),
    smtpPassword: document.getElementById('smtpPassword'),
    fromAddress: document.getElementById('fromAddress'),
    imapServer: document.getElementById('imapServer'),
    imapPort: document.getElementById('imapPort'),
    smtpServer: document.getElementById('smtpServer'),
    smtpPort: document.getElementById('smtpPort'),
    printerName: document.getElementById('printerName'),
    sleepTime: document.getElementById('sleepTime'),
    confirmSubject: document.getElementById('confirmSubject'),
    printEmailBody: document.getElementById('printEmailBody'),
    securityWord: document.getElementById('securityWord'),
    allowedSenders: document.getElementById('allowedSenders'),
    allowedAttachmentTypes: document.getElementById('allowedAttachmentTypes'),
    detailedConfirmation: document.getElementById('detailedConfirmation')
  };

  let pendingPrinterName = '';

  function showAlert(message, kind = 'success') {
    alertBox.className = `alert alert-${kind}`;
    alertBox.textContent = message;
    alertBox.classList.remove('d-none');
  }

  function clearAlert() {
    alertBox.className = 'alert d-none';
    alertBox.textContent = '';
  }

  function parseMultiValue(value) {
    return String(value || '')
      .split(/[\n,]/)
      .map((v) => v.trim())
      .filter(Boolean);
  }

  function applyPendingPrinterSelection() {
    if (!pendingPrinterName) return;
    const hasOption = Array.from(fields.printerName.options).some((option) => option.value === pendingPrinterName);
    if (hasOption) {
      fields.printerName.value = pendingPrinterName;
    }
  }

  function fillForm(config) {
    fields.enabled.checked = !!config.enabled;
    fields.emailAccount.value = config.emailAccount || '';
    fields.emailPassword.value = '';
    fields.smtpUsername.value = config.smtpUsername || '';
    fields.smtpPassword.value = '';
    fields.fromAddress.value = config.fromAddress || '';
    fields.imapServer.value = config.imapServer || '';
    fields.imapPort.value = config.imapPort || 993;
    fields.smtpServer.value = config.smtpServer || '';
    fields.smtpPort.value = config.smtpPort || 587;
    pendingPrinterName = config.printerName || '';
    fields.printerName.value = pendingPrinterName;
    applyPendingPrinterSelection();
    fields.sleepTime.value = config.sleepTime || 60;
    fields.confirmSubject.value = config.confirmSubject || '';
    fields.printEmailBody.checked = !!config.printEmailBody;
    fields.securityWord.value = config.securityWord || '';
    fields.allowedSenders.value = (config.allowedSenders || []).join('\n');
    fields.allowedAttachmentTypes.value = (config.allowedAttachmentTypes || []).join(',');
    fields.detailedConfirmation.checked = !!config.detailedConfirmation;
  }

  function collectPayload() {
    return {
      enabled: fields.enabled.checked,
      emailAccount: fields.emailAccount.value.trim(),
      emailPassword: fields.emailPassword.value || undefined,
      smtpUsername: fields.smtpUsername.value.trim(),
      smtpPassword: fields.smtpPassword.value || undefined,
      fromAddress: fields.fromAddress.value.trim(),
      imapServer: fields.imapServer.value.trim(),
      imapPort: Number(fields.imapPort.value || 993),
      smtpServer: fields.smtpServer.value.trim(),
      smtpPort: Number(fields.smtpPort.value || 587),
      printerName: fields.printerName.value || pendingPrinterName,
      sleepTime: Number(fields.sleepTime.value || 60),
      confirmSubject: fields.confirmSubject.value.trim(),
      printEmailBody: fields.printEmailBody.checked,
      securityWord: fields.securityWord.value.trim(),
      allowedSenders: parseMultiValue(fields.allowedSenders.value),
      allowedAttachmentTypes: parseMultiValue(fields.allowedAttachmentTypes.value),
      detailedConfirmation: fields.detailedConfirmation.checked,
    };
  }

  function renderStatus(status) {
    document.getElementById('statusRunning').textContent = status.running ? 'Yes' : 'No';
    document.getElementById('statusPid').textContent = status.pid ?? '—';
    document.getElementById('statusLastCheck').textContent = status.lastMailboxCheckAt || '—';
    document.getElementById('statusLastPrint').textContent = status.lastSuccessfulPrintAt || '—';
    const senderEl = document.getElementById('statusLastSender');
    senderEl.textContent = status.lastProcessedFrom || '—';
    senderEl.title = status.lastProcessedFrom || ''; 
    document.getElementById('statusLastFiles').textContent = (status.lastPrintedFiles || []).join(', ') || '—';
    document.getElementById('statusLastError').textContent = status.lastError || '—';
  }

  async function parseErrorResponse(resp, fallback) {
    const text = await resp.text();
    try {
      const json = JSON.parse(text);
      return json.message || json.error || text || fallback;
    } catch (_error) {
      return text || fallback;
    }
  }

  async function loadConfig() {
    const resp = await fetch('/api/v1/email2print/config');
    if (!resp.ok) throw new Error(`Failed to load config (${resp.status})`);
    const config = await resp.json();
    fillForm(config);
    return config;
  }

  async function saveConfig() {
    const resp = await fetch('/api/v1/email2print/config', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(collectPayload())
    });

    if (!resp.ok) {
      throw new Error(await parseErrorResponse(resp, `Failed to save config (${resp.status})`));
    }

    const saved = await resp.json();
    fillForm(saved);
    return saved;
  }

  async function callAction(action) {
    const resp = await fetch(`/api/v1/email2print/${action}`, { method: 'POST' });
    if (!resp.ok) {
      throw new Error(await parseErrorResponse(resp, `Action ${action} failed (${resp.status})`));
    }
    const data = await resp.json();
    renderStatus(data.status);
    await loadLogs();
    return data;
  }

  async function loadStatus() {
    const resp = await fetch('/api/v1/email2print/status');
    if (!resp.ok) throw new Error(`Failed to load status (${resp.status})`);
    const status = await resp.json();
    renderStatus(status);
    return status;
  }

  async function loadLogs() {
    const resp = await fetch('/api/v1/email2print/logs?lines=200');
    if (!resp.ok) throw new Error(`Failed to load logs (${resp.status})`);
    const data = await resp.json();
    logOutput.textContent = data.logs || 'No logs yet.';
    return data;
  }

  async function initializePage() {
    clearAlert();
    try {
      await Promise.all([loadConfig(), loadStatus(), loadLogs()]);
      applyPendingPrinterSelection();
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  }

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    clearAlert();
    try {
      await saveConfig();
      await loadStatus();
      showAlert('Email2Print settings saved. The selected printer will be used on the next mailbox check without restarting the container.');
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.getElementById('saveRestartBtn').addEventListener('click', async () => {
    clearAlert();
    try {
      await saveConfig();
      const result = await callAction('restart');
      showAlert(result.message || 'Worker restarted.');
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.getElementById('startBtn').addEventListener('click', async () => {
    clearAlert();
    try {
      await saveConfig();
      const result = await callAction('start');
      showAlert(result.message || 'Worker started.');
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.getElementById('stopBtn').addEventListener('click', async () => {
    clearAlert();
    try {
      const result = await callAction('stop');
      showAlert(result.message || 'Worker stopped.', 'warning');
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.getElementById('checkNowBtn').addEventListener('click', async () => {
    clearAlert();
    try {
      await saveConfig();
      const result = await callAction('check-now');
      showAlert(result.message || 'Mailbox check completed.');
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.getElementById('reloadLogsBtn').addEventListener('click', async () => {
    clearAlert();
    try {
      await loadLogs();
    } catch (error) {
      console.error(error);
      showAlert(error.message || String(error), 'danger');
    }
  });

  document.addEventListener('printamos:printers-loaded', applyPendingPrinterSelection);

  document.addEventListener('DOMContentLoaded', () => {
    initializePage();
    setInterval(() => {
      loadStatus().catch((error) => console.error(error));
      loadLogs().catch((error) => console.error(error));
    }, 10000);
  });
})();
