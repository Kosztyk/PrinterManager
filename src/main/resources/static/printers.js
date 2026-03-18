(function () {
  function getPrinterSelects() {
    return Array.from(document.querySelectorAll('[data-printer-select="true"]'));
  }

  function fillSelect(select, printers) {
    const current = select.value;
    select.innerHTML = '<option value="" disabled selected>Select a printer...</option>';
    printers.forEach((printer) => {
      const opt = document.createElement('option');
      opt.value = printer.name;
      opt.textContent = printer.name;
      select.appendChild(opt);
    });
    if (current && printers.some(p => p.name === current)) {
      select.value = current;
    }
  }

  function setError(message) {
    getPrinterSelects().forEach((select) => {
      select.innerHTML = `<option value="" disabled selected>${message}</option>`;
    });
  }

  async function loadPrinters() {
    try {
      const resp = await fetch('/api/v1/printers');
      if (!resp.ok) {
        setError(`Error (${resp.status})`);
        return;
      }
      const printers = await resp.json();
      window.PrintamosPrinters = printers;
      getPrinterSelects().forEach((select) => fillSelect(select, printers));
      document.dispatchEvent(new CustomEvent('printamos:printers-loaded', { detail: printers }));
    } catch (err) {
      console.error('Failed to load printers:', err);
      setError('Failed to load printers');
    }
  }

  document.addEventListener('DOMContentLoaded', loadPrinters);
  window.reloadPrintamosPrinters = loadPrinters;
})();
