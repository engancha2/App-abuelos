// Modo claro u oscuro de la web pública: claro por defecto; el botón ☀️/🌙 de la cabecera lo cambia y se recuerda.
// Se carga en el <head> (sin defer) para que la página no parpadee al abrirse en oscuro.
(() => {
  const root = document.documentElement;
  const en = root.lang === 'en';
  const apply = (theme) => {
    root.dataset.theme = theme;
    const button = document.querySelector('.theme-toggle');
    if (!button) return;
    button.textContent = theme === 'dark' ? '☀️' : '🌙';
    const label = theme === 'dark' ? (en ? 'Light mode' : 'Modo claro') : (en ? 'Dark mode' : 'Modo oscuro');
    button.title = label;
    button.setAttribute('aria-label', label);
  };
  let saved = null;
  try { saved = localStorage.getItem('tema'); } catch { /* sin almacenamiento: claro */ }
  apply(saved === 'dark' ? 'dark' : 'light');
  document.addEventListener('DOMContentLoaded', () => {
    apply(root.dataset.theme);
    document.querySelector('.theme-toggle')?.addEventListener('click', () => {
      const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
      try { localStorage.setItem('tema', next); } catch { /* da igual */ }
      apply(next);
    });
  });
})();
