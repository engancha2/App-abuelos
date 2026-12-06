// Portada: cada app en su «mundo», con dos pestañas («Su móvil» y «Tu móvil») que se quedan arriba al bajar, para
// que al hacer scroll no se mezcle lo que ve la persona mayor con lo que ves tú. Sin JavaScript se ven las dos
// seguidas. Se carga en el <head> (sin defer): el mundo se elige antes de pintar (#ti / #you abre el tuyo).
(() => {
  const root = document.documentElement;
  const fromHash = () => {
    if (location.hash === '#ti' || location.hash === '#you') return 'familia';
    if (location.hash === '#ellos' || location.hash === '#them') return 'grandpa';
    return null;
  };
  root.dataset.world = fromHash() || 'grandpa';

  // Al cambiar de mundo, al principio de él (si estabas más abajo, o siempre desde un enlace)
  const toStart = (always) => {
    const box = document.getElementById('mundos');
    if (!box) return;
    const head = document.querySelector('.site-head')?.offsetHeight ?? 0;
    const top = box.getBoundingClientRect().top + window.scrollY - head;
    if (always || window.scrollY > top) window.scrollTo({ top, behavior: 'smooth' });
  };
  const select = (world) => {
    root.dataset.world = world;
    document.querySelectorAll('[data-world-tab]').forEach((tab) => {
      tab.setAttribute('aria-selected', String(tab.dataset.worldTab === world));
    });
  };

  document.addEventListener('DOMContentLoaded', () => {
    select(root.dataset.world);
    document.querySelectorAll('[data-world-tab]').forEach((tab) => {
      tab.addEventListener('click', () => { select(tab.dataset.worldTab); toStart(false); });
    });
    document.querySelectorAll('[data-world-go]').forEach((link) => {
      link.addEventListener('click', (e) => {
        e.preventDefault();
        select(link.dataset.worldGo);
        history.replaceState(null, '', link.getAttribute('href'));
        toStart(true);
      });
    });
  });
  window.addEventListener('hashchange', () => {
    const world = fromHash();
    if (world) { select(world); toStart(true); }
  });
})();
