(function () {
  const storageKey = 'printamos-theme';

  const ICONS = {
    dark: `
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" focusable="false">
        <path fill="currentColor" d="M21 12.79A9 9 0 0 1 11.21 3c0-.34.02-.67.05-1A1 1 0 0 0 9.9.96 10 10 0 1 0 23.04 14.1a1 1 0 0 0-1.25-1.31c-.33.03-.66.05-.99.05Z"/>
      </svg>`,
    light: `
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" focusable="false">
        <circle cx="12" cy="12" r="4.25" fill="currentColor"></circle>
        <g stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
          <path d="M12 2.5v2.25"/>
          <path d="M12 19.25v2.25"/>
          <path d="M4.93 4.93l1.59 1.59"/>
          <path d="M17.48 17.48l1.59 1.59"/>
          <path d="M2.5 12h2.25"/>
          <path d="M19.25 12h2.25"/>
          <path d="M4.93 19.07l1.59-1.59"/>
          <path d="M17.48 6.52l1.59-1.59"/>
        </g>
      </svg>`
  };

  function getPreferredTheme() {
    const saved = localStorage.getItem(storageKey);
    if (saved === 'light' || saved === 'dark') return saved;
    return 'dark';
  }

  function applyTheme(theme) {
    const root = document.documentElement;
    root.setAttribute('data-theme', theme);

    const isLight = theme === 'light';
    const labelText = isLight ? 'Light' : 'Dark';
    const nextLabel = isLight ? 'Switch to dark mode' : 'Switch to light mode';

    document.querySelectorAll('[data-theme-toggle]').forEach((toggle) => {
      toggle.checked = isLight;
      toggle.setAttribute('aria-label', nextLabel);
      toggle.setAttribute('title', nextLabel);
    });

    document.querySelectorAll('[data-theme-label]').forEach((label) => {
      label.textContent = labelText;
    });

    document.querySelectorAll('[data-theme-icon]').forEach((icon) => {
      icon.innerHTML = isLight ? ICONS.light : ICONS.dark;
    });

    localStorage.setItem(storageKey, theme);
    window.dispatchEvent(new CustomEvent('printamos:theme-changed', { detail: { theme } }));
  }

  function init() {
    applyTheme(getPreferredTheme());
    document.addEventListener('change', (event) => {
      const target = event.target;
      if (target && target.matches('[data-theme-toggle]')) {
        applyTheme(target.checked ? 'light' : 'dark');
      }
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }

  window.applyPrintamosTheme = applyTheme;
})();
