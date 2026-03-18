
(async function(){
  const path = window.location.pathname;
  if (['/login.html','/forgot-password.html','/reset-password.html'].includes(path)) return;

  async function applyRuntimeNavigation() {
    try {
      const resp = await fetch('/api/v1/app/config', { credentials: 'same-origin' });
      if (!resp.ok) return;

      const config = await resp.json();
      const cupsAdminUrl = typeof config.cupsAdminUrl === 'string' ? config.cupsAdminUrl.trim() : '';
      if (!cupsAdminUrl) return;

      document.querySelectorAll('[data-cups-admin-link]').forEach((el) => {
        el.setAttribute('href', cupsAdminUrl);
      });
    } catch (_e) {
      // Ignore runtime navigation errors and keep existing links untouched.
    }
  }

  try {
    const resp = await fetch('/auth/me', { credentials: 'same-origin' });
    if (resp.status === 401) { window.location.href = '/login.html'; return; }
  } catch (_e) {
    window.location.href = '/login.html';
    return;
  }

  await applyRuntimeNavigation();

  document.querySelectorAll('[data-logout-link]').forEach((el) => {
    el.addEventListener('click', async (event) => {
      event.preventDefault();
      await fetch('/auth/logout', { method: 'POST', credentials: 'same-origin' });
      window.location.href = '/login.html';
    });
  });
})();
