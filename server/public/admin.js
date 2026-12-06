// Administración (/admin): estadísticas de la web, precio y claves, y SEO. Solo en castellano (es para quien la
// administra). Vanilla JS, sin build, con los estilos del panel (styles.css).
const $ = (sel, root = document) => root.querySelector(sel);
const view = $('#view');
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const num = (n) => Number(n ?? 0).toLocaleString('es-ES');
const dayFmt = (day, opts = { day: 'numeric', month: 'short' }) => new Date(`${day}T12:00:00Z`).toLocaleDateString('es-ES', { timeZone: 'UTC', ...opts });
const when = (ts) => (ts ? new Date(ts).toLocaleString('es-ES', { dateStyle: 'medium', timeStyle: 'short' }) : '');

async function api(method, url, body) {
  const opts = { method, headers: { 'Accept-Language': 'es' } };
  if (body !== undefined) { opts.body = JSON.stringify(body); opts.headers['content-type'] = 'application/json'; }
  const res = await fetch(url, opts);
  const data = await res.json().catch(() => null);
  if (res.status === 401) { location.href = '/panel?next=/admin'; throw new Error('Tienes que entrar otra vez'); }
  if (!res.ok) throw new Error(data?.error ?? `Error ${res.status}`);
  return data;
}

function toast(msg, error = false) {
  const box = $('#toast');
  box.textContent = msg;
  box.className = `toast${error ? ' error' : ''}`;
  box.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => (box.hidden = true), error ? 6000 : 2500);
}

// ---------------------------------------------------------------- Pestañas
const TABS = { estadisticas: renderStats, ajustes: renderSettings, seo: renderSeo };
document.querySelectorAll('[data-tab]').forEach((b) => (b.onclick = () => (location.hash = `#${b.dataset.tab}`)));
window.addEventListener('hashchange', route);

async function route() {
  const tab = TABS[location.hash.slice(1)] ? location.hash.slice(1) : 'estadisticas';
  document.querySelectorAll('[data-tab]').forEach((b) => b.setAttribute('aria-selected', String(b.dataset.tab === tab)));
  view.innerHTML = '<p class="muted">Cargando…</p>';
  try { await TABS[tab](); } catch (err) { view.innerHTML = `<div class="card">${esc(err.message)}</div>`; }
}

// ---------------------------------------------------------------- Estadísticas
const MEDIUMS = {
  direct: 'Directo (escriben la dirección, favoritos, apps)', organic: 'Buscadores', ai: 'Asistentes de IA', social: 'Redes sociales',
  email: 'Correo', referral: 'Otras webs', cpc: 'Anuncios', campaign: 'Campaña',
};
const mediumName = (m) => MEDIUMS[m] ?? m;
const APPS = { 'grandpa.apk': 'Grandpa (su móvil)', 'find-my-grandpa.apk': 'Find My Grandpa (familia)' };
const filters = { days: 30, host: '' };

async function renderStats() {
  const r = await api('GET', `/api/admin/stats?days=${filters.days}&host=${encodeURIComponent(filters.host)}`);
  const hosts = [...new Set([...r.hosts, filters.host].filter(Boolean))];
  const dl = new Map();
  for (const d of r.downloads) {
    const row = dl.get(d.file) ?? { web: 0, update: 0 };
    row[d.kind] = (row[d.kind] ?? 0) + d.n;
    dl.set(d.file, row);
  }
  view.innerHTML = `
    <div class="filters">
      <label>Periodo
        <select id="days">${[[7, 'Últimos 7 días'], [30, 'Últimos 30 días'], [90, 'Últimos 90 días'], [365, 'Último año']]
          .map(([v, t]) => `<option value="${v}" ${Number(filters.days) === v ? 'selected' : ''}>${t}</option>`).join('')}</select>
      </label>
      <label>Dominio
        <select id="host"><option value="">Todos</option>${hosts.map((h) => `<option ${h === filters.host ? 'selected' : ''}>${esc(h)}</option>`).join('')}</select>
      </label>
      <span class="muted" style="font-size:.85rem">Del ${dayFmt(r.from, { day: 'numeric', month: 'long' })} al ${dayFmt(r.to, { day: 'numeric', month: 'long', year: 'numeric' })}</span>
    </div>
    <div class="tiles">
      <div class="tile"><b>${num(r.totals.views)}</b><span>Páginas vistas</span></div>
      <div class="tile"><b>${num(r.totals.entries)}</b><span>Visitas (entradas desde fuera)</span></div>
      <div class="tile"><b>${num(r.totals.downloads)}</b><span>Descargas de las apps</span></div>
      <div class="tile"><b>${num(r.totals.updates)}</b><span>Actualizaciones automáticas</span></div>
    </div>
    <div class="card">
      <h2 style="margin-top:0">Páginas vistas por día</h2>
      <div class="chart" id="chart"></div>
      <details style="margin-top:8px"><summary class="muted" style="cursor:pointer">Ver como tabla</summary>
        <div class="scroll"><table class="data"><tr><th>Día</th><th class="n">Vistas</th><th class="n">Visitas</th><th class="n">Descargas</th><th class="n">Actualizaciones</th></tr>
        ${[...r.daily].reverse().map((d) => `<tr><td>${dayFmt(d.day, { weekday: 'short', day: 'numeric', month: 'short' })}</td><td class="n">${num(d.views)}</td><td class="n">${num(d.entries)}</td><td class="n">${num(d.downloads)}</td><td class="n">${num(d.updates)}</td></tr>`).join('')}
        </table></div>
      </details>
    </div>

    <h2>Páginas</h2>
    <div class="card scroll">${r.pages.length ? `<table class="data">
      <tr><th>Dominio</th><th>Página</th><th class="n">Vistas</th><th class="n">Visitas</th></tr>
      ${r.pages.map((p) => `<tr><td>${esc(p.host)}</td><td><code>${esc(p.path)}</code></td><td class="n">${num(p.views)}</td><td class="n">${num(p.entries)}</td></tr>`).join('')}
    </table>` : '<p class="muted" style="margin:0">Aún no hay visitas en este periodo.</p>'}</div>

    <h2>De dónde llegan</h2>
    <p class="hint">Cada visita que entra desde fuera, según la web que la enlaza o las etiquetas <code>utm_</code> del enlace.
      Para saber qué funciona, etiqueta tus enlaces, por ejemplo: <code>https://dondeestamiabuelo.com/?utm_source=facebook&amp;utm_medium=social&amp;utm_campaign=navidad</code></p>
    <div class="card scroll">${r.sources.length ? `
      <p style="margin-top:0">${r.mediums.map((m) => `<span class="pill" style="margin:0 6px 6px 0">${esc(mediumName(m.medium))}: <b>${num(m.entries)}</b></span>`).join('')}</p>
      <table class="data">
        <tr><th>Origen</th><th>Tipo</th><th>Campaña</th><th class="n">Visitas</th></tr>
        ${r.sources.map((s) => `<tr><td>${esc(s.source)}</td><td>${esc(mediumName(s.medium))}</td><td>${esc(s.campaign) || '<span class="muted">—</span>'}</td><td class="n">${num(s.entries)}</td></tr>`).join('')}
      </table>` : '<p class="muted" style="margin:0">Aún no hay visitas en este periodo.</p>'}</div>

    <h2>Descargas de las apps</h2>
    <p class="hint">Desde la web: alguien la descarga en <code>/descargas</code>. Actualizaciones: las apps ya instaladas que se actualizan solas.</p>
    <div class="card scroll">${dl.size ? `<table class="data">
      <tr><th>App</th><th class="n">Desde la web</th><th class="n">Actualizaciones</th></tr>
      ${[...dl].map(([file, n]) => `<tr><td>${esc(APPS[file] ?? file)}</td><td class="n">${num(n.web)}</td><td class="n">${num(n.update)}</td></tr>`).join('')}
    </table>` : '<p class="muted" style="margin:0">Aún no hay descargas en este periodo.</p>'}</div>

    <h2>Buscadores y robots</h2>
    <p class="hint">Las veces que los robots de Google, Bing, las IA o las redes (al compartir un enlace) han leído la web. Si Google no aparece, aún no la ha encontrado: mira la pestaña SEO.</p>
    <div class="card scroll">${r.crawlers.length ? `<table class="data">
      <tr><th>Robot</th><th class="n">Lecturas</th><th class="n">Última</th></tr>
      ${r.crawlers.map((c) => `<tr><td>${c.bot === 'otros' ? 'Otros robots' : esc(c.bot)}</td><td class="n">${num(c.n)}</td><td class="n">${dayFmt(c.lastDay)}</td></tr>`).join('')}
    </table>` : '<p class="muted" style="margin:0">Ningún robot en este periodo.</p>'}</div>

    <p class="hint" style="margin-top:24px">Sin cookies ni datos personales: no se guarda la IP ni nada de cada visita, solo los totales de cada día (RGPD). Se guardan dos años.</p>`;
  $('#days').onchange = (e) => { filters.days = Number(e.target.value); renderStats(); };
  $('#host').onchange = (e) => { filters.host = e.target.value; renderStats(); };
  drawChart($('#chart'), r.daily);
}

/** Barras de las páginas vistas cada día; al pasar por encima, el detalle del día. */
function drawChart(box, daily) {
  const W = Math.max(320, box.clientWidth || 600), H = 220, padL = 36, padB = 22, padT = 8;
  const max = Math.max(1, ...daily.map((d) => d.views));
  const step = niceStep(max / 3);
  const top = Math.max(step, Math.ceil(max / step) * step);
  const y = (v) => padT + (H - padT - padB) * (1 - v / top);
  const slot = (W - padL) / daily.length;
  const gap = Math.min(2, slot / 3);
  const bw = Math.max(1, slot - gap);
  const r = Math.min(4, bw / 2);
  const ticks = [];
  for (let v = 0; v <= top; v += step) ticks.push(v);
  const labelEvery = Math.ceil(daily.length / 6);
  const bars = daily.map((d, i) => {
    const x = padL + i * slot + gap / 2, y0 = y(0), y1 = y(d.views), h = y0 - y1;
    const rr = Math.min(r, h);
    const bar = d.views ? `<path class="bar" data-i="${i}" d="M${x},${y0} V${y1 + rr} Q${x},${y1} ${x + rr},${y1} H${x + bw - rr} Q${x + bw},${y1} ${x + bw},${y1 + rr} V${y0} Z"/>` : '';
    return `<rect class="hit" data-i="${i}" x="${padL + i * slot}" y="${padT}" width="${slot}" height="${H - padT - padB}" fill="transparent"/>${bar}`;
  }).join('');
  const xLabels = daily.map((d, i) => ((daily.length - 1 - i) % labelEvery === 0
    ? `<text class="axis" x="${padL + i * slot + slot / 2}" y="${H - 6}" text-anchor="middle">${dayFmt(d.day)}</text>` : '')).join('');
  box.innerHTML = `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Páginas vistas por día">
    ${ticks.map((v) => `<line class="grid" x1="${padL}" x2="${W}" y1="${y(v)}" y2="${y(v)}"/><text class="axis" x="${padL - 6}" y="${y(v) + 4}" text-anchor="end">${num(v)}</text>`).join('')}
    ${bars}${xLabels}</svg><div class="tip" hidden></div>`;
  const tip = $('.tip', box);
  const svg = $('svg', box);
  box.querySelectorAll('.hit').forEach((hit) => {
    hit.onmouseenter = () => {
      const i = Number(hit.dataset.i), d = daily[i];
      box.querySelectorAll('.bar.on').forEach((b) => b.classList.remove('on'));
      $(`.bar[data-i="${i}"]`, box)?.classList.add('on');
      tip.innerHTML = `<b>${dayFmt(d.day, { weekday: 'long', day: 'numeric', month: 'long' })}</b>${num(d.views)} vistas · ${num(d.entries)} visitas<br>${num(d.downloads)} descargas · ${num(d.updates)} actualizaciones`;
      const scale = svg.getBoundingClientRect().width / W;
      tip.style.left = `${Math.min(Math.max((padL + (i + 0.5) * slot) * scale, 110), box.clientWidth - 110)}px`;
      tip.style.top = `${(y(d.views) - 6) * scale}px`;
      tip.hidden = false;
    };
    hit.onmouseleave = () => { tip.hidden = true; box.querySelectorAll('.bar.on').forEach((b) => b.classList.remove('on')); };
  });
}

function niceStep(raw) {
  const p = 10 ** Math.floor(Math.log10(Math.max(raw, 1)));
  return [1, 2, 5, 10].map((m) => m * p).find((s) => s >= raw) ?? 10 * p;
}

// ---------------------------------------------------------------- Precio y claves
const GROUPS = [
  ['stripe', 'Stripe', 'Para cobrar la suscripción en la versión de la web. Están en el panel de Stripe → Desarrolladores → Claves de API (y el secreto, en Webhooks).'],
  ['google', 'Inicio de sesión con Google', 'De Google Cloud Console → APIs y servicios → Credenciales → ID de cliente de OAuth (aplicación web).'],
  ['resend', 'Resend (correos)', 'Para mandar correos (recuperar la contraseña, avisos). La clave está en resend.com → API Keys; el remitente tiene que ser de un dominio verificado allí.'],
];

async function renderSettings() {
  const s = await api('GET', '/api/admin/settings');
  const keyRow = (k) => `
    <div class="key">
      <label for="k-${esc(k.key)}"><b>${esc(k.label)}</b></label>
      <div class="inputs">
        <input id="k-${esc(k.key)}" data-key="${esc(k.key)}" type="${k.secret ? 'password' : 'text'}" autocomplete="off" spellcheck="false"
          placeholder="${esc(k.value ? 'Escribe otra para cambiarla' : k.hint)}">
        ${k.source === 'admin' ? `<button class="btn small danger" data-clear="${esc(k.key)}" type="button">Borrar</button>` : ''}
      </div>
      <div class="state">${k.source === 'admin' ? `Guardada: <code>${esc(k.value)}</code> · ${esc(when(k.updatedAt))}${k.updatedBy ? ` por ${esc(k.updatedBy)}` : ''}`
        : k.source === 'env' ? `De la configuración del servidor (${esc(k.env)}): <code>${esc(k.value)}</code>. Si guardas una aquí, vale la de aquí.`
          : `Sin poner (${esc(k.hint)})`}</div>
    </div>`;
  view.innerHTML = `
    <h2>Precio de la suscripción anual</h2>
    <form class="card" id="priceform">
      <p style="margin-top:0">Lo que paga la familia al año por Find My Grandpa (Grandpa es gratis siempre). Sale en la web en
        castellano y en inglés.</p>
      <div class="price-row">
        <input name="price" type="text" inputmode="decimal" placeholder="15" value="${s.price.cents != null ? esc(String(s.price.cents / 100).replace('.', ',')) : ''}" aria-label="Precio en euros">
        <span>€ al año</span>
        <button class="btn primary">Guardar</button>
        ${s.price.cents != null ? '<button class="btn ghost" type="button" id="priceclear">Quitar</button>' : ''}
      </div>
      <p class="hint" style="margin-bottom:0">Entre 10 y 20 €. Ahora la web pone <b>${esc(s.price.es)}</b> · <b>${esc(s.price.en)}</b>${s.price.updatedAt ? ` (cambiado el ${esc(when(s.price.updatedAt))})` : ''}.
        En Google Play el precio se pone en Play Console: pon el mismo.</p>
    </form>
    ${GROUPS.map(([group, title, help]) => `
      <h2>${title}</h2>
      <form class="card" data-group="${group}">
        <p class="hint" style="margin-top:0">${help}</p>
        ${s.keys.filter((k) => k.group === group).map(keyRow).join('')}
        <button class="btn primary" style="margin-top:8px">Guardar</button>
      </form>`).join('')}
    <p class="hint">Las claves no vuelven a salir enteras: solo su principio y sus últimas letras, para reconocerlas.</p>`;

  const save = async (body, ok) => {
    try { await api('PUT', '/api/admin/settings', body); toast(ok); renderSettings(); } catch (err) { toast(err.message, true); }
  };
  $('#priceform').onsubmit = (e) => { e.preventDefault(); save({ price: e.target.price.value.trim() }, 'Precio guardado'); };
  const clear = $('#priceclear');
  if (clear) clear.onclick = () => confirm('¿Quitar el precio? La web volverá a poner «Menos de 20 €».') && save({ price: null }, 'Precio quitado');
  view.querySelectorAll('form[data-group]').forEach((form) => {
    form.onsubmit = (e) => {
      e.preventDefault();
      const keys = Object.fromEntries([...form.querySelectorAll('input[data-key]')].filter((i) => i.value.trim()).map((i) => [i.dataset.key, i.value.trim()]));
      if (!Object.keys(keys).length) return toast('Escribe alguna clave para guardarla', true);
      save({ keys }, 'Guardado');
    };
  });
  view.querySelectorAll('[data-clear]').forEach((b) => {
    b.onclick = () => confirm('¿Borrar esta clave? Si está en la configuración del servidor, valdrá esa.') && save({ keys: { [b.dataset.clear]: null } }, 'Borrada');
  });
}

// ---------------------------------------------------------------- SEO
async function renderSeo() {
  const { pages } = await api('GET', '/api/admin/seo');
  view.innerHTML = `
    <h2>Que Google encuentre la web</h2>
    <div class="card">
      <p style="margin-top:0">Da de alta los dos dominios en <a href="https://search.google.com/search-console" target="_blank" rel="noopener">Google Search Console</a>
        y en <a href="https://www.bing.com/webmasters" target="_blank" rel="noopener">Bing Webmaster Tools</a> (Bing también da resultados a otros buscadores, como DuckDuckGo) y envía su mapa del sitio:</p>
      <ul>
        <li><a href="https://dondeestamiabuelo.com/sitemap.xml" target="_blank" rel="noopener">dondeestamiabuelo.com/sitemap.xml</a> (castellano)</li>
        <li><a href="https://findmygrandpa.com/sitemap.xml" target="_blank" rel="noopener">findmygrandpa.com/sitemap.xml</a> (inglés)</li>
      </ul>
      <p class="hint" style="margin-bottom:0">Allí verás qué buscan para llegar a la web (las palabras de búsqueda no llegan a nuestro servidor). Cada página dice cuál es su dirección buena (enlace canónico), porque la misma web sale también en el dominio provisional, y cuál es su versión en el otro idioma.</p>
    </div>
    <h2>Las páginas, como las ve Google</h2>
    <p class="hint">El título y la descripción son lo que sale en los resultados de búsqueda.</p>
    ${pages.map((p) => `
      <div class="card">
        <div class="row"><b class="grow"><a href="${esc(p.url)}" target="_blank" rel="noopener">${esc(p.url)}</a></b>
          ${p.issues.length ? `<span class="pill bad">${p.issues.length} ${p.issues.length === 1 ? 'cosa' : 'cosas'} que mejorar</span>` : '<span class="pill good">Bien</span>'}</div>
        <table class="data" style="margin-top:8px">
          <tr><th style="width:120px">Título</th><td>${esc(p.title) || '—'} <span class="muted">(${p.titleLength ?? 0})</span></td></tr>
          <tr><th>Descripción</th><td>${esc(p.description) || '—'} <span class="muted">(${p.descriptionLength ?? 0})</span></td></tr>
          <tr><th>Idiomas</th><td>${(p.hreflang ?? []).map(esc).join(', ') || '—'}</td></tr>
        </table>
        ${p.issues.length ? `<ul class="issues">${p.issues.map((i) => `<li>${esc(i)}</li>`).join('')}</ul>` : ''}
      </div>`).join('')}`;
}

// Al final: todo lo de arriba ya está definido
route();
