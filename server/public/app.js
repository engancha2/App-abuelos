// Cerca · Panel familiar (vanilla JS, sin build)
const $ = (sel, root = document) => root.querySelector(sel);
const view = $('#view');
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

const state = {
  me: null,
  meta: null,
  senior: null,     // detalle de la persona abierta
  draft: null,      // copia editable de la config
  dirty: false,
  tab: 'mapa',
  maps: [],
  poll: null,
};

// ---------------------------------------------------------------- API
async function api(method, url, body) {
  const opts = { method, headers: {} };
  if (body instanceof FormData) opts.body = body;
  else if (body !== undefined) { opts.body = JSON.stringify(body); opts.headers['content-type'] = 'application/json'; }
  const res = await fetch(url, opts);
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (res.status === 401 && !url.startsWith('/api/auth') && url !== '/api/me') { state.me = null; location.hash = '#/login'; throw new Error('Sesión caducada'); }
  if (!res.ok) throw new Error(data?.error ?? `Error ${res.status}`);
  return data;
}

function toast(msg, error = false) {
  const t = $('#toast');
  t.textContent = msg;
  t.className = `toast${error ? ' error' : ''}`;
  t.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => (t.hidden = true), error ? 5000 : 2500);
}

const ago = (ts) => {
  if (!ts) return 'nunca';
  const s = Math.round((Date.now() - ts) / 1000);
  if (s < 60) return 'hace un momento';
  if (s < 3600) return `hace ${Math.round(s / 60)} min`;
  if (s < 86400) return `hace ${Math.round(s / 3600)} h`;
  return new Date(ts).toLocaleString('es-ES', { dateStyle: 'short', timeStyle: 'short' });
};
// ---- Panel nuevo publicado: si este se quedó abierto (o instalado como app), se recarga solo al volver a él
async function checkPanelVersion() {
  try {
    const meta = await api('GET', '/api/meta');
    if (!state.meta?.panelVersion || !meta.panelVersion || meta.panelVersion === state.meta.panelVersion) return;
    if (!state.dirty) location.reload();
    else toast('Hay una versión nueva del panel: guarda los cambios y recarga la página', true);
  } catch { /* sin conexión: ya se mirará la próxima vez */ }
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') checkPanelVersion(); });
setInterval(checkPanelVersion, 10 * 60_000);

// ---- Qué versión de Grandpa tiene su móvil: lo nuevo no le llega hasta que se la actualicen
function versionAtLeast(version, min) {
  const a = String(version ?? '').split('.').map((n) => parseInt(n, 10));
  const b = min.split('.').map(Number);
  if (a.some(Number.isNaN)) return false;
  for (let i = 0; i < Math.max(a.length, b.length); i++) if ((a[i] ?? 0) !== (b[i] ?? 0)) return (a[i] ?? 0) > (b[i] ?? 0);
  return true;
}
/** La versión de su móvil si es más vieja que [min] (para avisar); null si está al día o aún no se sabe. */
const outdatedPhone = (min) => {
  const v = state.senior?.status?.appVersion;
  return v && !versionAtLeast(v, min) ? v : null;
};
const updatePhoneHint = (v) => `Su móvil tiene Grandpa ${esc(v)}. Instálale la versión nueva: en su móvil, abre <b>${esc(location.host)}/descargas</b> y descarga «Grandpa» (se instala encima, sin perder nada).`;

const timeFmt = (ts) => new Date(ts).toLocaleString('es-ES', { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
const uid = () => Math.random().toString(36).slice(2, 10);

// ---------------------------------------------------------------- Router
window.addEventListener('hashchange', route);
$('#back').onclick = () => { if (confirmLeave()) location.hash = '#/'; };
$('#logout').onclick = async () => { await api('POST', '/api/auth/logout'); state.me = null; location.hash = '#/login'; };
$('#save').onclick = saveConfig;
$('#discard').onclick = () => { state.draft = structuredClone(state.senior.config); setDirty(false); renderDetail(); };
window.addEventListener('beforeunload', (e) => { if (state.dirty) e.preventDefault(); });

function confirmLeave() {
  return !state.dirty || confirm('Tienes cambios sin guardar. ¿Salir sin guardar?');
}

function cleanup() {
  state.maps.forEach((m) => m.remove());
  state.maps = [];
  clearInterval(state.poll);
  state.poll = null;
}

async function route() {
  cleanup();
  if (!state.meta) state.meta = await api('GET', '/api/meta');
  if (!state.me) {
    try { state.me = await api('GET', '/api/me'); } catch { state.me = null; }
  }
  const hash = location.hash || '#/';
  if (!state.me) return renderAuth(hash === '#/register' ? 'register' : 'login');

  $('#logout').hidden = false;
  const m = hash.match(/^#\/s\/(\d+)(?:\/(\w+))?/);
  if (m) {
    const id = Number(m[1]);
    if (!state.senior || state.senior.id !== id) {
      setDirty(false);
      state.senior = await api('GET', `/api/seniors/${id}`);
      state.draft = structuredClone(state.senior.config);
    }
    state.tab = m[2] ?? 'mapa';
    return renderDetail();
  }
  state.senior = null;
  setDirty(false);
  return renderHome();
}

function setTitle(text, back) {
  $('#title').textContent = text;
  $('#back').hidden = !back;
}

function setDirty(d) {
  state.dirty = d;
  $('#savebar').hidden = !d;
}

// ---------------------------------------------------------------- Auth
function renderAuth(mode) {
  setTitle('Find My Grandpa', false);
  $('#logout').hidden = true;
  const reg = mode === 'register';
  view.innerHTML = `
    <div class="auth card">
      <h2>${reg ? 'Crear cuenta' : 'Panel familiar'}</h2>
      <p class="hint" style="text-align:center">Configura el móvil de tu familiar y recibe avisos.</p>
      <form id="authform">
        ${reg ? `<label class="field"><span>Tu nombre</span><input name="name" type="text" required autocomplete="name"></label>` : ''}
        <label class="field"><span>Email</span><input name="email" type="email" required autocomplete="email"></label>
        <label class="field"><span>Contraseña</span><input name="password" type="password" required minlength="${reg ? 8 : 1}" autocomplete="${reg ? 'new-password' : 'current-password'}"></label>
        ${reg ? '<p class="hint">Al crear la cuenta aceptas la <a href="/privacidad" target="_blank">política de privacidad</a>.</p>' : ''}
        <button class="btn primary" style="width:100%">${reg ? 'Crear cuenta' : 'Entrar'}</button>
      </form>
      ${state.meta.allowRegistration ? `<p style="text-align:center"><a href="${reg ? '#/login' : '#/register'}">${reg ? 'Ya tengo cuenta' : 'Crear una cuenta'}</a></p>` : ''}
    </div>
    <p class="hint" style="text-align:center"><a href="/">Qué es Grandpa</a> · <a href="/privacidad">Privacidad</a></p>`;
  $('#authform').onsubmit = async (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    try {
      await api('POST', reg ? '/api/auth/register' : '/api/auth/login', body);
      state.me = await api('GET', '/api/me');
      location.hash = '#/';
      route();
      setupPush(false);
    } catch (err) { toast(err.message, true); }
  };
}

// ---------------------------------------------------------------- Inicio
async function renderHome() {
  setTitle('Find My Grandpa', false);
  const seniors = await api('GET', '/api/seniors');
  view.innerHTML = `
    ${seniors.length ? '' : `<div class="empty"><p style="font-size:2.5rem;margin:0">👵👴</p><p>Añade a tu familiar para empezar.</p></div>`}
    ${seniors.some((s) => s.lastLocation) ? `<h2>${seniors.length > 1 ? 'Dónde está cada uno' : 'Dónde está'}</h2>
    <div class="card" style="padding:0;overflow:hidden"><div id="familymap" style="height:300px"></div></div>` : ''}
    ${seniors.map((s) => {
      const st = s.status;
      return `
      <div class="card clickable" data-id="${s.id}">
        <div class="row">
          <span class="dot ${s.online ? 'on' : ''}" title="${s.online ? 'Conectado' : 'Sin conexión en vivo'}"></span>
          <div class="grow">
            <b>${esc(s.name)}</b>
            <div class="muted" style="font-size:.9rem">
              ${s.paired ? `Visto ${ago(s.lastSeen)}${st?.battery != null ? ` · 🔋 ${st.battery}%${st.charging ? ' ⚡' : ''}` : ''}` : 'Móvil sin emparejar'}
            </div>
          </div>
          ${s.pendingAlerts ? `<span class="badge">${s.pendingAlerts}</span>` : ''}
        </div>
      </div>`;
    }).join('')}
    <form id="addform" class="card row">
      <input name="name" type="text" placeholder="Nombre (p. ej. Abuela Rosa)" class="grow" required>
      <button class="btn primary">Añadir</button>
    </form>
    <div id="pushbox"></div>
    <p class="hint" style="text-align:center;margin-top:32px"><a href="/privacidad">Privacidad</a> · <a href="/borrar-cuenta">Borrar mi cuenta</a></p>`;
  view.querySelectorAll('[data-id]').forEach((el) => (el.onclick = () => (location.hash = `#/s/${el.dataset.id}`)));
  // Vista general: cada uno con su inicial y su nombre (verde si está conectado); tocar a uno abre su ficha
  const placed = seniors.filter((s) => s.lastLocation);
  if (placed.length && $('#familymap')) {
    const map = newMap($('#familymap'));
    const points = placed.map((s) => {
      const p = [s.lastLocation.lat, s.lastLocation.lng];
      L.marker(p, {
        icon: L.divIcon({
          className: 'familypin',
          html: `<span class="familypin-dot ${s.online ? 'on' : ''}">${esc(s.name.trim().charAt(0).toUpperCase())}</span><span class="familypin-name">${esc(s.name)}</span>`,
          iconSize: [120, 64], iconAnchor: [60, 20],
        }),
        title: s.name,
      }).on('click', () => (location.hash = `#/s/${s.id}`))
        .bindTooltip(`${esc(s.name)} · ${ago(s.lastLocation.ts)}`, { direction: 'top', offset: [0, -20] })
        .addTo(map);
      return p;
    });
    if (points.length === 1) map.setView(points[0], 15);
    else map.fitBounds(points, { padding: [48, 48], maxZoom: 16 });
  }
  $('#addform').onsubmit = async (e) => {
    e.preventDefault();
    try {
      const { id } = await api('POST', '/api/seniors', { name: new FormData(e.target).get('name') });
      location.hash = `#/s/${id}/ajustes`;
    } catch (err) { toast(err.message, true); }
  };
  renderPushBox();
}

// ---------------------------------------------------------------- Notificaciones push
async function renderPushBox() {
  const box = $('#pushbox');
  if (!box || !('serviceWorker' in navigator) || !('PushManager' in window)) return;
  const reg = await navigator.serviceWorker.register('/sw.js');
  const sub = await reg.pushManager.getSubscription();
  if (sub && Notification.permission === 'granted') { await sendSub(sub); return; }
  box.innerHTML = `
    <div class="card row">
      <div class="grow"><b>Activa los avisos en este dispositivo</b><div class="muted" style="font-size:.9rem">SOS, salidas de zona, batería baja…</div></div>
      <button class="btn primary" id="pushbtn">Activar</button>
    </div>`;
  box.querySelector('#pushbtn').onclick = () => setupPush(true);
}

async function setupPush(ask) {
  if (!('serviceWorker' in navigator) || !('PushManager' in window)) return;
  if (!ask && Notification.permission !== 'granted') return;
  try {
    if ((await Notification.requestPermission()) !== 'granted') return toast('No has dado permiso de notificaciones', true);
    const reg = await navigator.serviceWorker.register('/sw.js');
    await navigator.serviceWorker.ready;
    const sub = (await reg.pushManager.getSubscription()) ?? await reg.pushManager.subscribe({
      userVisibleOnly: true, applicationServerKey: b64ToBytes(state.meta.vapidPublicKey),
    });
    await sendSub(sub);
    if (ask) { toast('Avisos activados'); const box = $('#pushbox'); if (box) box.innerHTML = ''; }
  } catch (err) { toast(`No se pudieron activar los avisos: ${err.message}`, true); }
}
const sendSub = (sub) => api('POST', '/api/push/subscribe', sub.toJSON());
function b64ToBytes(b64) {
  const s = atob((b64 + '='.repeat((4 - (b64.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(s, (c) => c.charCodeAt(0));
}

// ---------------------------------------------------------------- Detalle
const TABS = [
  ['mapa', 'Mapa'], ['avisos', 'Avisos'], ['contactos', 'Contactos'], ['llamadas', 'Llamadas'],
  ['ubicacion', 'Ubicación'], ['apps', 'Apps'], ['ajustes', 'Ajustes'],
];

function renderDetail() {
  cleanup();
  const s = state.senior;
  setTitle(s.name, true);
  view.innerHTML = `
    ${planBanner(s)}
    <nav class="tabs" role="tablist">
      ${TABS.map(([k, label]) => `<button role="tab" data-tab="${k}" aria-selected="${state.tab === k}">${label}${k === 'avisos' && s.pendingAlerts ? ` <span class="badge">${s.pendingAlerts}</span>` : ''}</button>`).join('')}
    </nav>
    <section id="tab"></section>`;
  view.querySelectorAll('[data-tab]').forEach((b) => (b.onclick = () => (location.hash = `#/s/${s.id}/${b.dataset.tab}`)));
  const tab = $('#tab');
  ({ mapa: tabMap, avisos: tabAlerts, contactos: tabContacts, llamadas: tabCalls, ubicacion: tabLocation, apps: tabApps, ajustes: tabSettings })[state.tab]?.(tab);
}

const change = (fn) => { fn(state.draft); setDirty(true); };

// ---- Mes gratis y suscripción (server/src/billing.js)
// Aquí no se compra: la suscripción se contrata en la app de la familia (Google Play) y vale para toda la familia.
const premium = () => state.senior?.plan?.premium !== false;
const playUrl = () => `https://play.google.com/store/apps/details?id=${encodeURIComponent(state.meta?.billing?.packageName ?? '')}`;
const dayFmt = (ts) => new Date(ts).toLocaleDateString('es-ES', { day: 'numeric', month: 'long' });
const subscribeHint = 'Suscríbete desde la app de la familia en Android: vale para toda la familia, también aquí.';

function planBanner(s) {
  const p = s.plan;
  if (!p?.billingEnabled) return '';
  if (p.status === 'free') {
    return `<div class="card plan urgent"><b>Se ha acabado el mes gratis.</b> Su móvil sigue funcionando (llamadas, contactos, SOS y «¿dónde está ahora?»), pero las zonas seguras, el historial, contestar sola y los timbres fuertes están desactivados.
      <div class="row" style="margin-top:8px"><a class="btn primary small" href="${playUrl()}" target="_blank" rel="noopener">Abrir la app en Google Play</a><span class="muted grow">${subscribeHint}</span></div></div>`;
  }
  if (p.status === 'trial' && p.trialEndsAt && p.trialDaysLeft <= 7) {
    return `<div class="card plan">⏳ Quedan <b>${p.trialDaysLeft} ${p.trialDaysLeft === 1 ? 'día' : 'días'}</b> del mes gratis. <span class="muted">${subscribeHint}</span></div>`;
  }
  return '';
}

/** En lugar de una opción de pago, cuando no hay plan. Lo que hubiera configurado se guarda y vuelve al suscribirse. */
function lockCard(title, text) {
  return `<div class="card lock"><b>🔒 ${title}</b><p class="hint" style="margin:6px 0 10px">${text}</p>
    <a class="btn small" href="${playUrl()}" target="_blank" rel="noopener">Suscribirse en la app Android</a></div>`;
}

function subscriptionSection(s) {
  const p = s.plan;
  if (!p?.billingEnabled) return '';
  let body;
  if (p.status === 'premium') {
    body = `<b>✅ Suscripción activa</b><p class="hint" style="margin:4px 0 0">${p.autoRenew ? `Se renueva sola el ${dayFmt(p.premiumUntil)}` : `Cancelada: sigue activa hasta el ${dayFmt(p.premiumUntil)}`}. La paga una persona y vale para toda la familia. Se gestiona en Google Play.</p>`;
  } else if (p.status === 'trial') {
    body = p.trialEndsAt
      ? `<b>🎁 Mes gratis: quedan ${p.trialDaysLeft} días</b><p class="hint" style="margin:4px 0 0">Hasta el ${dayFmt(p.trialEndsAt)}. Sin tarjeta: al acabar decides si te suscribes. ${subscribeHint}</p>`
      : '<b>🎁 Mes gratis</b><p class="hint" style="margin:4px 0 0">Empieza al conectar su móvil. Sin tarjeta: al acabar decides si te suscribes.</p>';
  } else {
    body = `<b>Sin suscripción</b><p class="hint" style="margin:4px 0 8px">Su móvil sigue funcionando: llamadas, contactos, SOS y «¿dónde está ahora?». ${subscribeHint}</p>
      <a class="btn primary small" href="${playUrl()}" target="_blank" rel="noopener">Abrir la app en Google Play</a>`;
  }
  return `<h2>Suscripción</h2><div class="card">${body}</div>`;
}

async function saveConfig() {
  try {
    await api('PUT', `/api/seniors/${state.senior.id}/config`, state.draft);
    await reloadSenior();
    setDirty(false);
    toast(state.senior.online ? 'Guardado y enviado al móvil' : 'Guardado. Le llegará al móvil cuando se conecte');
    renderDetail();
  } catch (err) { toast(err.message, true); }
}

async function reloadSenior() {
  state.senior = await api('GET', `/api/seniors/${state.senior.id}`);
  if (!state.dirty) state.draft = structuredClone(state.senior.config);
}

function newMap(el, center = [40.4168, -3.7038], zoom = 6) {
  const map = L.map(el).setView(center, zoom);
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19, attribution: '&copy; OpenStreetMap',
  }).addTo(map);
  state.maps.push(map);
  return map;
}

function drawZones(map, zones, opts = {}) {
  return zones.map((z) => L.circle([z.lat, z.lng], { radius: z.radius, color: '#1f6f5c', weight: 2, fillOpacity: 0.12, ...opts })
    .bindTooltip(esc(z.name)).addTo(map));
}

// ---- Mapa
// Lo que impide que su móvil mande la ubicación, según su último latido (igual que en la app de la familia)
function locationProblem(st) {
  if (!st) return null;
  if (st.locationEnabled === false) return 'La ubicación de su móvil está apagada: actívala en su móvil (deslizando desde arriba, «Ubicación»).';
  const fix = 'Menú de la familia (la rueda ⚙) → «Asistente de configuración» → paso 5.';
  if (st.locationPermission === 'none') return `Grandpa no tiene permiso de ubicación en su móvil. En su móvil: ${fix}`;
  if (st.locationPermission === 'foreground') {
    return `En su móvil, el permiso de ubicación de Grandpa está en «Solo mientras se usa»: tiene que ser «Permitir siempre» para que llegue con la pantalla apagada. ${fix}`;
  }
  return null;
}

// ---- Trayectos (los parte el servidor, src/trips.js): en el mapa solo se ve, en rojo, el que se toque
const TRIP_COLOR = '#dc2626';
const TRIPS_PAGE = 15;
const tripClock = (ts) => new Date(ts).toLocaleTimeString('es-ES', { hour: '2-digit', minute: '2-digit' });
const tripDay = (ts) => {
  const d = new Date(ts);
  const yesterday = new Date();
  yesterday.setDate(yesterday.getDate() - 1);
  if (d.toDateString() === new Date().toDateString()) return 'Hoy';
  if (d.toDateString() === yesterday.toDateString()) return 'Ayer';
  const text = d.toLocaleDateString('es-ES', { weekday: 'long', day: 'numeric', month: 'long' });
  return text[0].toUpperCase() + text.slice(1);
};
const tripKm = (m) => (m < 1000 ? `${Math.round(m / 10) * 10} m` : `${(m / 1000).toLocaleString('es-ES', { maximumFractionDigits: 1 })} km`);
const tripDuration = (ms) => {
  const min = Math.max(1, Math.round(ms / 60_000));
  return min < 60 ? `${min} min` : `${Math.floor(min / 60)} h${min % 60 ? ` ${min % 60} min` : ''}`;
};
/** "Sale de Casa", "Llega a Casa", "Casa → Parque"…; vacío si no sale ni llega a ninguna zona. */
const tripPlaces = (t) => {
  if (t.ongoing) return t.from ? `En camino desde ${esc(t.from)}` : 'En camino';
  if (t.from && t.to) return `${esc(t.from)} → ${esc(t.to)}`;
  if (t.from) return `Sale de ${esc(t.from)}`;
  if (t.to) return `Llega a ${esc(t.to)}`;
  return '';
};

async function tabMap(el) {
  const s = state.senior;
  if (!s.paired) {
    el.innerHTML = `<div class="card empty">Primero empareja el móvil desde <a href="#/s/${s.id}/ajustes">Ajustes</a>.</div>`;
    return;
  }
  const problem = locationProblem(s.status);
  el.innerHTML = `
    <div class="card row">
      <div class="grow" id="mapstatus"></div>
      <button class="btn primary" id="locate">¿Dónde está ahora?</button>
      <!-- Ir hasta donde está: la ruta en Google Maps desde donde estés (en el móvil abre la app de Maps) -->
      <a class="btn" id="directions" target="_blank" rel="noopener" hidden>🧭 Llévame hasta allí</a>
    </div>
    ${problem ? `<div class="card"><b class="warn">${esc(problem)}</b></div>` : ''}
    <div id="map" class="map"></div>
    ${premium() ? `<div class="card" id="trips"><b>Trayectos</b><p class="hint" style="margin:6px 0 0">Cargando sus trayectos…</p></div>`
      : lockCard('Trayectos', 'Por dónde ha ido en el último mes, trayecto a trayecto. Ahora solo se ve su última posición.')}
    <p class="hint">Modo actual: <b>${modeLabel(s.config.location)}</b>. Lo cambias en <a href="#/s/${s.id}/ubicacion">Ubicación</a>.</p>`;

  const map = newMap($('#map'));
  drawZones(map, s.config.location.zones);
  let marker = null, accuracy = null, first = true;
  let trips = [], shown = TRIPS_PAGE, picked = null, route = null; // picked = la hora de salida del que se ve

  // El trayecto elegido: la línea roja, un círculo blanco donde sale y uno rojo donde llega
  const drawRoute = (fit) => {
    route?.remove();
    route = null;
    const t = trips.find((x) => x.start === picked);
    if (!t) { picked = null; return; }
    const line = L.polyline(t.path, { color: TRIP_COLOR, weight: 5, opacity: 0.85 });
    const ends = [L.circleMarker(t.path[0], { radius: 7, color: TRIP_COLOR, weight: 3, fillColor: '#fff', fillOpacity: 1 })
      .bindTooltip(`Sale a las ${tripClock(t.start)}`)];
    if (!t.ongoing) {
      ends.push(L.circleMarker(t.path.at(-1), { radius: 7, color: TRIP_COLOR, weight: 3, fillColor: TRIP_COLOR, fillOpacity: 1 })
        .bindTooltip(`Llega a las ${tripClock(t.end)}`));
    }
    route = L.layerGroup([line, ...ends]).addTo(map);
    if (fit) map.fitBounds(line.getBounds(), { padding: [30, 30], maxZoom: 17 });
  };

  const renderTrips = () => {
    const box = $('#trips');
    if (!box) return;
    if (!trips.length) {
      box.innerHTML = `<b>Trayectos</b><p class="hint" style="margin:6px 0 0">Aún no hay trayectos. Cada vez que vaya de un sitio a otro, saldrá aquí (se guardan ${s.config.location.retentionDays} días).</p>`;
      return;
    }
    let day = null;
    const rows = trips.slice(0, shown).map((t) => {
      const d = tripDay(t.start);
      const head = d === day ? '' : `<div class="tripday">${d}</div>`;
      day = d;
      const when = t.ongoing ? `Desde las ${tripClock(t.start)}` : `${tripClock(t.start)} – ${tripClock(t.end)}`;
      const places = tripPlaces(t);
      return `${head}<button class="trip ${t.start === picked ? 'on' : ''}" data-start="${t.start}">
          <span class="grow"><b>${when}</b>${places ? `<br><span class="muted">${places}</span>` : ''}</span>
          <span class="muted">${tripDuration((t.ongoing ? Date.now() : t.end) - t.start)} · ${tripKm(t.distance)}</span>
        </button>`;
    }).join('');
    box.innerHTML = `<b>Trayectos</b>
      <p class="hint" style="margin:4px 0 8px">Toca uno para verlo en el mapa (en rojo); tócalo otra vez para quitarlo.</p>
      ${rows}
      ${trips.length > shown ? `<button class="btn small" id="moretrips" style="margin-top:8px">Ver más (${trips.length - shown})</button>` : ''}`;
    box.querySelectorAll('.trip').forEach((b) => {
      b.onclick = () => {
        const start = Number(b.dataset.start);
        picked = picked === start ? null : start;
        drawRoute(true);
        renderTrips();
        // Si la lista queda por debajo (en el móvil), sube hasta el mapa para verlo
        if (picked) $('#map').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
      };
    });
    const more = $('#moretrips');
    if (more) more.onclick = () => { shown += TRIPS_PAGE; renderTrips(); };
  };

  const loadTrips = async () => {
    if (!premium()) return;
    try {
      trips = await api('GET', `/api/seniors/${s.id}/trips?days=${s.config.location.retentionDays}`);
    } catch { return; }
    drawRoute(false);
    renderTrips();
  };

  const refresh = async () => {
    await reloadSenior();
    const last = state.senior.lastLocation;
    const st = state.senior.status;
    $('#mapstatus').innerHTML = `
      <div class="row" style="gap:8px">
        <span class="dot ${state.senior.online ? 'on' : ''}"></span>
        <b>${state.senior.online ? 'Conectado' : `Visto ${ago(state.senior.lastSeen)}`}</b>
        ${st?.battery != null ? `<span class="pill">🔋 ${st.battery}%${st.charging ? ' ⚡' : ''}</span>` : ''}
      </div>
      <div class="muted" style="font-size:.9rem">${last ? `Última posición ${ago(last.ts)}${last.accuracy ? ` · ±${Math.round(last.accuracy)} m` : ''}` : 'Aún no hay posiciones'}</div>`;
    const go = $('#directions');
    go.hidden = !last;
    if (last) go.href = `https://www.google.com/maps/dir/?api=1&destination=${last.lat.toFixed(6)},${last.lng.toFixed(6)}`;
    if (last) {
      const ll = [last.lat, last.lng];
      if (!marker) marker = L.marker(ll).addTo(map); else marker.setLatLng(ll);
      marker.bindPopup(`<b>${esc(s.name)}</b><br>${timeFmt(last.ts)}`);
      accuracy?.remove();
      if (last.accuracy) accuracy = L.circle(ll, { radius: last.accuracy, color: '#3b82f6', weight: 1, fillOpacity: 0.1 }).addTo(map);
      if (first) { map.setView(ll, 16); first = false; }
    } else if (first && s.config.location.zones[0]) {
      map.setView([s.config.location.zones[0].lat, s.config.location.zones[0].lng], 15); first = false;
    }
  };
  $('#locate').onclick = async () => {
    try {
      const r = await api('POST', `/api/seniors/${s.id}/locate`);
      toast(r.live || r.pushed ? 'Pidiendo la ubicación… aparecerá en unos segundos' : 'El móvil no está conectado ahora; se la pediremos en cuanto se conecte');
    } catch (err) { toast(err.message, true); }
  };
  await refresh();
  await loadTrips();
  // Su posición cada 10 s; los trayectos cada minuto (o a la vez, si se está viendo uno en camino)
  let tick = 0;
  state.poll = setInterval(() => {
    refresh().catch(() => {});
    if (++tick % 6 === 0 || trips.find((t) => t.start === picked)?.ongoing) loadTrips();
  }, 10_000);
}

function modeLabel(loc) {
  return {
    off: 'Desactivada',
    continuous: `Continua (cada ${loc.continuousSeconds} s)`,
    interval: `Cada ${loc.intervalMinutes} min`,
    zone: 'Solo si sale de una zona',
  }[loc.mode];
}

// ---- Avisos
async function tabAlerts(el) {
  const s = state.senior;
  const alerts = await api('GET', `/api/seniors/${s.id}/alerts`);
  const icons = {
    sos: '🆘', zone_exit: '📍', zone_enter: '🏠', low_battery: '🔋', offline: '📵', setup_problem: '⚠️', auto_answer: '📞',
    trial_ending: '⏳', trial_ended: '⏳',
  };
  const seen = alerts.filter((a) => a.acknowledged).length;
  el.innerHTML = `
    <div class="row" style="gap:8px;flex-wrap:wrap;margin-bottom:12px">
      ${alerts.some((a) => !a.acknowledged) ? `<button class="btn" id="ack">Marcar todo como visto</button>` : ''}
      ${seen ? `<button class="btn danger" id="clear">Borrar los vistos (${seen})</button>` : ''}
    </div>
    ${alerts.length ? '' : '<div class="card empty">Sin avisos. ¡Todo tranquilo!</div>'}
    ${alerts.map((a) => `
      <div class="card alert ${a.acknowledged ? '' : 'unread'}">
        <span class="ico">${icons[a.type] ?? '🔔'}</span>
        <div class="grow">
          <div>${esc(a.message)}</div>
          <div class="muted" style="font-size:.88rem">${timeFmt(a.ts)}
            ${a.lat != null ? ` · <a href="https://www.google.com/maps?q=${a.lat},${a.lng}" target="_blank" rel="noopener">Ver en Google Maps</a>` : ''}</div>
        </div>
        <button class="btn small" data-del="${a.id}" title="Borrar este aviso" style="margin-left:auto;flex:none">Borrar</button>
      </div>`).join('')}`;
  // Tras cambiar algo: el contador de la pestaña (avisos sin ver) y la lista
  const done = async () => { await reloadSenior(); renderDetail(); };
  const ack = $('#ack');
  if (ack) ack.onclick = async () => { await api('POST', `/api/seniors/${s.id}/alerts/ack`); await done(); };
  const clear = $('#clear');
  if (clear) {
    clear.onclick = async () => {
      if (!confirm(`¿Borrar los ${seen} avisos ya vistos? Se borran para toda la familia.`)) return;
      try { await api('POST', `/api/seniors/${s.id}/alerts/clear`); await done(); } catch (err) { toast(err.message, true); }
    };
  }
  el.querySelectorAll('[data-del]').forEach((b) => {
    b.onclick = async () => {
      try { await api('DELETE', `/api/seniors/${s.id}/alerts/${b.dataset.del}`); } catch (err) { toast(err.message, true); }
      await done();
    };
  });
}

// ---- Contactos
function tabContacts(el) {
  const c = state.draft;
  el.innerHTML = `
    <p class="hint">Aparecen como botones grandes en la pantalla de inicio, en este orden. Máximo 12; lo ideal son 4–6.</p>
    ${c.contacts.length ? '' : '<div class="card empty">Aún no hay contactos.</div>'}
    ${c.contacts.map((x, i) => `
      <div class="card">
        <div class="contact">
          ${x.photo ? `<img class="avatar" src="${esc(x.photo)}" alt="">` : `<span class="avatar">${esc(x.name[0] ?? '?')}</span>`}
          <div class="grow">
            <b>${esc(x.name)}</b> ${c.sosContactId === x.id ? '<span class="pill bad">SOS</span>' : ''}
            <div class="muted">${esc(x.phone)}${x.whatsapp ? ' · WhatsApp' : ''}</div>
          </div>
        </div>
        <div class="contact actions" style="margin-top:10px">
          <button class="btn small" data-act="up" data-i="${i}" ${i === 0 ? 'disabled' : ''}>↑</button>
          <button class="btn small" data-act="down" data-i="${i}" ${i === c.contacts.length - 1 ? 'disabled' : ''}>↓</button>
          <label class="btn small">Foto<input type="file" accept="image/*" data-act="photo" data-i="${i}" hidden></label>
          <button class="btn small" data-act="edit" data-i="${i}">Editar</button>
          ${c.sosContactId === x.id ? '' : `<button class="btn small" data-act="sos" data-i="${i}">Usar para SOS</button>`}
          <button class="btn small danger" data-act="del" data-i="${i}">Quitar</button>
        </div>
      </div>`).join('')}
    <form id="cform" class="card">
      <h2 id="cformtitle">Añadir contacto</h2>
      <input type="hidden" name="index" value="-1">
      <label class="field"><span>Nombre que verá (corto: “Xavi”, “Marta hija”)</span><input name="name" type="text" maxlength="40" required></label>
      <label class="field"><span>Teléfono</span><input name="phone" type="tel" required placeholder="+34 600 000 000"></label>
      <label class="check"><input type="checkbox" name="whatsapp"><span>Tiene WhatsApp<small>Muestra también un botón para abrir su chat.</small></span></label>
      <div class="row"><button class="btn primary">Guardar contacto</button><button type="button" class="btn ghost" id="ccancel" hidden>Cancelar</button></div>
    </form>
    ${state.senior.paired ? `<div class="card" id="book"></div>` : ''}`;
  renderBook(el);

  el.querySelectorAll('[data-act]').forEach((b) => {
    const i = Number(b.dataset.i);
    if (b.dataset.act === 'photo') {
      b.onchange = async () => {
        if (!b.files[0]) return;
        try {
          const fd = new FormData();
          fd.append('photo', await resizeImage(b.files[0], 512), 'photo.jpg');
          const { photo } = await api('POST', `/api/seniors/${state.senior.id}/photo`, fd);
          change((d) => (d.contacts[i].photo = photo));
          tabContacts(el);
        } catch (err) { toast(err.message, true); }
      };
      return;
    }
    b.onclick = () => {
      const list = state.draft.contacts;
      switch (b.dataset.act) {
        case 'up': change(() => ([list[i - 1], list[i]] = [list[i], list[i - 1]])); break;
        case 'down': change(() => ([list[i + 1], list[i]] = [list[i], list[i + 1]])); break;
        case 'sos': change((d) => (d.sosContactId = list[i].id)); break;
        case 'del':
          if (!confirm(`¿Quitar a ${list[i].name}?`)) return;
          change((d) => { const [gone] = d.contacts.splice(i, 1); if (d.sosContactId === gone.id) d.sosContactId = d.contacts[0]?.id ?? null; });
          break;
        case 'edit': {
          const f = $('#cform');
          f.index.value = i; f.name.value = list[i].name; f.phone.value = list[i].phone; f.whatsapp.checked = list[i].whatsapp;
          $('#cformtitle').textContent = `Editar a ${list[i].name}`;
          $('#ccancel').hidden = false;
          f.scrollIntoView({ behavior: 'smooth' });
          return;
        }
      }
      tabContacts(el);
    };
  });
  $('#ccancel').onclick = () => tabContacts(el);
  $('#cform').onsubmit = (e) => {
    e.preventDefault();
    const f = e.target;
    const i = Number(f.index.value);
    const data = { name: f.name.value.trim(), phone: f.phone.value.trim(), whatsapp: f.whatsapp.checked };
    if (i < 0 && state.draft.contacts.length >= 12) return toast('Máximo 12 contactos', true);
    change((d) => {
      if (i >= 0) Object.assign(d.contacts[i], data);
      else d.contacts.push({ id: uid(), photo: null, ...data });
      if (!d.sosContactId) d.sosContactId = d.contacts[0].id;
    });
    tabContacts(el);
  };
}

// «Su agenda»: los contactos guardados en su móvil que aún no están en el inicio, para pasarlos con un clic
const BOOK_SHOWN = 40;
const fold = (s) => String(s ?? '').normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase().trim();
const phoneKey = (n) => { const d = String(n ?? '').replace(/\D/g, ''); return d.length < 3 ? null : d.slice(-9); };

function renderBook(el, query = '') {
  const box = $('#book', el);
  if (!box) return;
  const s = state.senior;
  const book = s.phoneBook;
  let body;
  if (!book && s.status?.contactsAllowed === false) {
    body = '<p class="hint">Su móvil no deja ver su agenda: falta el permiso de Contactos. En su móvil, toca «Contactos» en el inicio y pulsa «Permitir».</p>';
  } else if (!book && outdatedPhone('1.0.2')) {
    body = `<p class="hint warn">Su agenda aún no puede llegar: las versiones anteriores a la 1.0.2 no la envían. ${updatePhoneHint(outdatedPhone('1.0.2'))}</p>`;
  } else if (!book) {
    body = '<p class="hint">Aún no ha llegado. Llega sola en cuanto su móvil se conecte (en unos minutos si está encendido y con internet). Si tarda, en su móvil abre la pantalla de inicio.</p>';
  } else if (!book.length) {
    body = '<p class="hint">En su móvil no hay ningún contacto guardado.</p>';
  } else {
    // Ocultos: no le salen en «Contactos» (los de la operadora, por ejemplo, que a veces no se pueden borrar)
    const hidden = new Set(state.draft.hiddenContacts ?? []);
    const isHidden = (e) => e.numbers.some((n) => hidden.has(phoneKey(n)));
    const favs = new Set(state.draft.contacts.map((c) => phoneKey(c.phone)).filter(Boolean));
    const pending = book.filter((e) => !isHidden(e) && !e.numbers.some((n) => favs.has(phoneKey(n))));
    const hiddenEntries = book.filter(isHidden);
    const q = fold(query);
    const qDigits = q.replace(/\D/g, '');
    const shown = q ? pending.filter((e) => fold(e.name).includes(q) || (qDigits && e.numbers.some((n) => n.replace(/\D/g, '').includes(qDigits)))) : pending;
    const full = state.draft.contacts.length >= 12;
    const writable = s.status?.contactsWritable !== false;
    const avatar = (e) => (e.photo ? `<img class="avatar" src="${esc(e.photo)}" alt="">` : `<span class="avatar">${esc(e.name[0] ?? '?')}</span>`);
    body = `
      <p class="hint">Los ${book.length} contactos de su móvil (actualizada ${esc(ago(s.phoneBookAt))}). Pasa al inicio a quien más llama, ponle una foto (se guarda en su móvil) u oculta los que sobran.</p>
      ${pending.length > 8 ? `<label class="field"><span>Buscar en su agenda</span><input id="bookq" type="search" maxlength="40" value="${esc(query)}"></label>` : ''}
      ${!pending.length ? '<p class="hint">Todos sus contactos ya están en el inicio u ocultos.</p>' : !shown.length ? '<p class="hint">No hay nadie así en su agenda.</p>' : ''}
      <div id="booklist">
        ${shown.slice(0, BOOK_SHOWN).map((e, i) => `
          <div class="contact" style="margin-top:10px;flex-wrap:wrap">
            ${avatar(e)}
            <div class="grow"><b>${esc(e.name)}</b><div class="muted">${e.numbers.map(esc).join(' · ')}${!e.photo && e.hasPhoto ? ' · con foto' : ''}</div></div>
            ${e.numbers.map((n, j) => `<button class="btn small" data-book="${i}" data-num="${j}" ${full ? 'disabled' : ''}>${e.numbers.length > 1 ? `＋ ${esc(n)}` : 'Al inicio'}</button>`).join('')}
            ${e.key && writable ? `<label class="btn small">Foto<input type="file" accept="image/*" data-bookphoto="${i}" hidden></label>` : ''}
            <button class="btn small" data-hide="${i}">Ocultar</button>
            ${e.key && writable ? `<button class="btn small danger" data-delbook="${i}">Borrar</button>` : ''}
          </div>`).join('')}
      </div>
      ${shown.length > BOOK_SHOWN ? `<p class="hint">Y ${shown.length - BOOK_SHOWN} más: búscalos por el nombre.</p>` : ''}
      ${hiddenEntries.length ? `
        <h3 style="margin:18px 0 4px">Ocultos en su móvil (${hiddenEntries.length})</h3>
        <p class="hint" style="margin-top:0">No le salen en «Contactos». Siguen en su móvil: puedes volver a mostrarlos.</p>
        ${hiddenEntries.map((e, i) => `
          <div class="contact" style="margin-top:8px">
            ${avatar(e)}
            <div class="grow"><b>${esc(e.name)}</b><div class="muted">${e.numbers.map(esc).join(' · ')}</div></div>
            <button class="btn small" data-show="${i}">Mostrar</button>
          </div>`).join('')}` : ''}`;

    // Mensaje después de una orden a su móvil
    const sent = (r, live, later) => toast(r.needsUpdate ? 'Se hará cuando su móvil tenga la versión nueva de Grandpa' : r.live ? live : later);

    box.onclick = async (ev) => {
      const hide = ev.target.closest('[data-hide]');
      if (hide) {
        const e = shown[Number(hide.dataset.hide)];
        change((d) => { d.hiddenContacts = [...new Set([...(d.hiddenContacts ?? []), ...e.numbers.map(phoneKey).filter(Boolean)])]; });
        toast(`${e.name} oculto. Guarda los cambios para que deje de salirle.`);
        renderBook(el, query);
        return;
      }
      const show = ev.target.closest('[data-show]');
      if (show) {
        const keys = new Set(hiddenEntries[Number(show.dataset.show)].numbers.map(phoneKey));
        change((d) => { d.hiddenContacts = (d.hiddenContacts ?? []).filter((k) => !keys.has(k)); });
        renderBook(el, query);
        return;
      }
      const del = ev.target.closest('[data-delbook]');
      if (del) {
        // Borrar de la agenda de su móvil (no de los contactos del inicio)
        const e = shown[Number(del.dataset.delbook)];
        if (!confirm(`¿Borrar a ${e.name} de la agenda de su móvil?\n\nTambién de su cuenta de Google, si la tiene sincronizada. No se puede deshacer.\nSi es de la operadora y no se deja borrar, usa «Ocultar».`)) return;
        try {
          const r = await api('POST', `/api/seniors/${s.id}/phonebook/delete`, { key: e.key });
          sent(r, `${e.name} borrado de su agenda`, 'Se borrará de su agenda en cuanto su móvil se conecte');
          await reloadSenior();
          renderBook(el, query);
        } catch (err) { toast(err.message, true); }
        return;
      }
      const b = ev.target.closest('[data-book]');
      if (!b) return;
      const e = shown[Number(b.dataset.book)];
      // Rellena el formulario de arriba: se revisa el nombre (corto) y se guarda; luego, la foto
      const f = $('#cform');
      f.index.value = -1; f.name.value = e.name.slice(0, 40); f.phone.value = e.numbers[Number(b.dataset.num)]; f.whatsapp.checked = false;
      $('#cformtitle').textContent = `Añadir a ${e.name}`;
      $('#ccancel').hidden = false;
      f.scrollIntoView({ behavior: 'smooth' });
      f.name.focus();
    };
    // Foto para un contacto de su agenda: se sube recortada y su móvil la guarda en el contacto
    box.onchange = async (ev) => {
      const input = ev.target.closest('[data-bookphoto]');
      if (!input?.files?.[0]) return;
      const e = shown[Number(input.dataset.bookphoto)];
      try {
        const fd = new FormData();
        fd.append('photo', await resizeImage(input.files[0], 512), 'photo.jpg');
        const { photo } = await api('POST', `/api/seniors/${s.id}/photo`, fd);
        const r = await api('POST', `/api/seniors/${s.id}/phonebook/photo`, { key: e.key, photo });
        sent(r, `Foto puesta a ${e.name} en su agenda`, 'Foto guardada: se le pondrá en cuanto su móvil se conecte');
        await reloadSenior();
        renderBook(el, query);
      } catch (err) { toast(err.message, true); }
    };
  }
  box.innerHTML = `<h2>Su agenda</h2>${body}`;
  const input = $('#bookq', box);
  if (input) {
    input.oninput = () => {
      const pos = input.selectionStart;
      renderBook(el, input.value);
      const again = $('#bookq', box);
      again.focus();
      again.setSelectionRange(pos, pos);
    };
  }
}

function resizeImage(file, size) {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => {
      const side = Math.min(img.width, img.height);  // recorte cuadrado centrado
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = size;
      canvas.getContext('2d').drawImage(img, (img.width - side) / 2, (img.height - side) / 2, side, side, 0, 0, size, size);
      canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('No se pudo procesar la foto'))), 'image/jpeg', 0.85);
      URL.revokeObjectURL(img.src);
    };
    img.onerror = () => reject(new Error('No se pudo leer la imagen'));
    img.src = URL.createObjectURL(file);
  });
}

// ---- Llamadas
// ---- «No molestar»: igual que quietActive() en el servidor y QuietConfig.activeAt() en su móvil
const isoDay = (d) => ((d.getDay() + 6) % 7) + 1; // 1 = lunes
const mins = (t) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3));
function quietActive(q, date = new Date()) {
  if (!q) return false;
  if (q.manual && (q.manualUntil == null || q.manualUntil > date.getTime())) return q.manual === 'on';
  if (!q.scheduled || q.from === q.to) return false;
  const from = mins(q.from), to = mins(q.to), cur = date.getHours() * 60 + date.getMinutes();
  if (from < to) return cur >= from && cur < to && q.days.includes(isoDay(date));
  if (cur >= from) return q.days.includes(isoDay(date));
  if (cur < to) return q.days.includes(isoDay(new Date(date.getTime() - 86400_000)));
  return false;
}
/** Minutos que faltan para la próxima vez que el reloj marque [t] ("08:00"). */
function minutesUntil(t, date = new Date()) {
  const diff = mins(t) - (date.getHours() * 60 + date.getMinutes());
  return diff > 0 ? diff : diff + 24 * 60;
}
const clock = (ms) => new Date(ms).toLocaleTimeString('es-ES', { hour: '2-digit', minute: '2-digit' });
function quietLine(q) {
  const manualAlive = q.manual && (q.manualUntil == null || q.manualUntil > Date.now());
  if (quietActive(q)) {
    if (manualAlive) return `🌙 Puesto ahora ${q.manualUntil ? `hasta las ${clock(q.manualUntil)}` : 'hasta que lo quites'}`;
    return `🌙 Puesto ahora, hasta las ${q.to} (horario)`;
  }
  if (manualAlive && q.manual === 'off') return `Quitado esta vez${q.manualUntil ? ` hasta las ${clock(q.manualUntil)}` : ''}: vuelve con el horario`;
  return q.scheduled ? `Ahora no. Con horario: de ${q.from} a ${q.to}` : 'Ahora no está puesto';
}

// ---- Registro de llamadas (lo manda su móvil al acabar cada una)
const CALL_RESULTS = {
  answered: ['📞', 'Contestada'], missed: ['❗', 'Perdida'], rejected: ['↩️', 'Rechazada'],
  silenced: ['🔕', 'Silenciada'], blocked: ['🚫', 'Bloqueada'],
};
const CALL_REASONS = { blocked_number: 'número bloqueado', unknown: 'desconocido', quiet: 'No molestar' };
const durFmt = (s) => (s < 60 ? `${s} s` : `${Math.floor(s / 60)} min${s % 60 ? ` ${s % 60} s` : ''}`);

function callRow(r) {
  const [icon, label] = r.direction === 'out' ? ['↗️', r.result === 'answered' ? 'Llamada suya' : 'Llamada suya sin respuesta'] : (CALL_RESULTS[r.result] ?? ['📞', r.result]);
  const who = r.name ? `<b>${esc(r.name)}</b> <span class="muted">${esc(r.number)}</span>` : `<b>${r.number ? esc(r.number) : 'Número oculto'}</b>`;
  const detail = [label + (r.reason ? ` (${CALL_REASONS[r.reason] ?? r.reason})` : ''), r.duration ? durFmt(r.duration) : null, timeFmt(r.ts)].filter(Boolean).join(' · ');
  const btn = (list, text) => `<button class="btn small" data-num="${esc(r.number)}" data-list="${list}">${text}</button>`;
  const actions = !r.number || r.known === 'family' ? '' : [
    r.list === 'blocked' ? btn('', 'Desbloquear') : btn('blocked', '🚫 Bloquear'),
    r.list === 'allowed' ? btn('', 'Quitar de permitidos') : r.list !== 'blocked' && !r.known ? btn('allowed', '✅ Permitir siempre') : '',
    !r.known ? `<a class="btn small" href="https://www.google.com/search?q=${encodeURIComponent(r.number)}" target="_blank" rel="noopener noreferrer">¿Quién es?</a>` : '',
  ].join('');
  return `<div class="stack" style="gap:4px;padding:8px 0;border-bottom:1px solid var(--line, #e5e5e5)">
    <div class="row"><span>${icon}</span><span class="grow">${who}</span>${r.list === 'blocked' ? '<span class="pill bad">Bloqueado</span>' : r.list === 'allowed' ? '<span class="pill good">Permitido</span>' : ''}</div>
    <div class="muted">${esc(detail)}</div>
    ${r.hints.length ? `<div class="row" style="gap:6px;flex-wrap:wrap">${r.hints.map((h) => `<span class="pill bad">⚠️ ${esc(h)}</span>`).join('')}</div>` : ''}
    ${actions ? `<div class="row" style="gap:6px;flex-wrap:wrap">${actions}</div>` : ''}
  </div>`;
}

async function renderCallLog(el) {
  const box = $('#calllog', el);
  if (!box) return;
  const old = outdatedPhone('1.0.5');
  if (old) { box.innerHTML = `<p class="hint">El registro llega desde la versión 1.0.5. ${updatePhoneHint(old)}</p>`; return; }
  let rows;
  try { rows = await api('GET', `/api/seniors/${state.senior.id}/calls?days=7`); }
  catch (err) { box.innerHTML = `<p class="hint">${esc(err.message)}</p>`; return; }
  if (!box.isConnected) return;
  // Por número: el mismo pesado llamando tres veces es uno
  const suspects = new Set(rows.filter((r) => r.suspect && r.list !== 'blocked').map((r) => r.number || 'oculto')).size;
  box.innerHTML = !rows.length
    ? '<p class="hint">Aún no hay llamadas. Salen aquí al acabar cada una, también las que su móvil silencia o bloquea.</p>'
    : `${suspects ? `<p class="hint">⚠️ ${suspects === 1 ? 'Un número parece' : `${suspects} números parecen`} spam o sospechoso${suspects === 1 ? '' : 's'}: míralos y bloquéalos si no los conoces.</p>` : ''}
      <div class="card">${rows.slice(0, 100).map(callRow).join('')}</div>`;
  wireNumberButtons(box, el);
}

function wireNumberButtons(scope, el) {
  scope.querySelectorAll('[data-num]').forEach((b) => (b.onclick = () => setNumberList(b.dataset.num, b.dataset.list || null, el)));
}

/** Bloquear / permitir / quitar: se aplica al momento (sin pasar por «Guardar») y llega ya a su móvil. */
async function setNumberList(number, list, el) {
  try {
    const r = await api('POST', `/api/seniors/${state.senior.id}/numbers`, { number, list });
    for (const cfg of [state.senior.config, state.draft]) Object.assign(cfg.calls, { blockedNumbers: r.blockedNumbers, allowedNumbers: r.allowedNumbers });
    toast(list === 'blocked' ? 'Bloqueado: ya no le sonará' : list === 'allowed' ? 'Permitido: le sonará siempre' : 'Quitado de la lista');
    tabCalls(el);
  } catch (err) { toast(err.message, true); }
}

/** «No molestar» a mano: también al momento. */
async function setQuiet(manual, minutes, el) {
  try {
    const r = await api('POST', `/api/seniors/${state.senior.id}/quiet`, { manual, minutes });
    for (const cfg of [state.senior.config, state.draft]) Object.assign(cfg.quiet, { manual: r.quiet.manual, manualUntil: r.quiet.manualUntil });
    toast(state.senior.online ? 'Hecho: ya está en su móvil' : 'Hecho. Le llegará al móvil cuando se conecte');
    tabCalls(el);
  } catch (err) { toast(err.message, true); }
}

function tabCalls(el) {
  const c = state.draft.calls;
  const q = state.draft.quiet;
  const st = state.senior.status;
  const opt = (v, title, desc) => `
    <label class="option"><input type="radio" name="filter" value="${v}" ${c.filter === v ? 'checked' : ''}>
      <span><b>${title}</b><small>${desc}</small></span></label>`;
  const numList = (title, list) => `<div class="row" style="gap:6px;flex-wrap:wrap"><b>${title}</b>
    ${list.length ? list.map((n) => `<span class="pill">${esc(n)} <button class="btn small" data-num="${esc(n)}" data-list="" title="Quitar">✕</button></span>`).join('') : '<span class="muted">Ninguno</span>'}</div>`;
  const DAYS = ['L', 'M', 'X', 'J', 'V', 'S', 'D'];
  el.innerHTML = `
    <h2>Registro de llamadas</h2>
    <p class="hint">Las de los últimos 7 días. Las que parecen spam salen marcadas: bloquéalas y no le volverán a sonar.</p>
    <div id="calllog"><p class="hint">Cargando…</p></div>

    <h2>No molestar</h2>
    <p class="hint">Solo suenan los contactos del inicio y los números permitidos (y quien insiste, si está activado más abajo). Las demás llamadas entran en silencio y salen en el registro.</p>
    <div class="card stack">
      <b>${quietLine(q)}</b>
      <div class="row" style="gap:6px;flex-wrap:wrap">
        <select id="quietfor"><option value="60">1 hora</option><option value="120">2 horas</option><option value="240">4 horas</option><option value="0">Hasta que lo quite</option></select>
        <button class="btn primary small" id="quieton">Activar ahora</button>
        ${quietActive(q) ? '<button class="btn small" id="quietoff">Quitar ahora</button>' : ''}
      </div>
      <label class="check"><input type="checkbox" id="qsch" ${q.scheduled ? 'checked' : ''}><span>Con horario<small>Los días marcados, a la misma hora. Si pasa de medianoche, cuenta el día en que empieza.</small></span></label>
      <div class="row" style="gap:12px;flex-wrap:wrap">
        <label class="field"><span>Desde</span><input type="time" id="qfrom" value="${esc(q.from)}"></label>
        <label class="field"><span>Hasta</span><input type="time" id="qto" value="${esc(q.to)}"></label>
      </div>
      <div class="row" style="gap:10px;flex-wrap:wrap">${DAYS.map((d, i) => `<label class="row" style="gap:4px"><input type="checkbox" data-day="${i + 1}" ${q.days.includes(i + 1) ? 'checked' : ''}>${d}</label>`).join('')}</div>
      ${st?.dndAccess === false ? '<p class="hint" style="margin:0">Las llamadas se silencian, pero los avisos (WhatsApp…) seguirán sonando: en su móvil falta el «Acceso a No molestar» de Grandpa.</p>' : ''}
      ${outdatedPhone('1.0.5') ? `<p class="hint" style="margin:0">${updatePhoneHint(outdatedPhone('1.0.5'))}</p>` : ''}
    </div>

    <h2>¿Quién puede llamar?</h2>
    <p class="hint">Se aplica a las llamadas entrantes. Los contactos del inicio siempre suenan.</p>
    ${opt('all', 'Todo el mundo', 'Suenan todas las llamadas, como en un móvil normal.')}
    ${opt('silence_unknown', 'Desconocidos en silencio', 'Las llamadas de números que no están en Contactos entran sin sonar. Quedan en el registro.')}
    ${opt('block_unknown', 'Solo contactos', 'Se rechazan las llamadas de números desconocidos. La mejor protección contra estafas telefónicas.')}
    <div class="card">
      <label class="check"><input type="checkbox" id="rep" ${c.allowRepeated ? 'checked' : ''}>
        <span>Dejar pasar si insiste<small>Si un número desconocido llama 2 veces en 5 minutos, la segunda suena (por si es una urgencia: médico, hospital, vecino…).</small></span></label>
    </div>

    <h2>Números bloqueados y permitidos</h2>
    <p class="hint">Los bloqueados no suenan nunca: se rechazan. Los permitidos suenan siempre, también con «No molestar» y aunque no estén en Contactos (el médico, la farmacia…). Se aplican al momento.</p>
    <div class="card stack" id="numbers">
      ${numList('🚫 Bloqueados:', c.blockedNumbers)}
      ${numList('✅ Permitidos:', c.allowedNumbers)}
      <form id="numform" class="row" style="gap:6px;flex-wrap:wrap">
        <input name="num" type="tel" placeholder="Número de teléfono" class="grow" required maxlength="30">
        <button class="btn" value="blocked">Bloquear</button><button class="btn" value="allowed">Permitir</button>
      </form>
    </div>

    <h2>Si no contesta</h2>
    ${premium() ? `<p class="hint">Por si se cae y no llega al móvil: si alguien de Contactos le llama varias veces seguidas (en 15 minutos) y no contesta, la última se contesta sola con manos libres y el volumen al máximo. Antes suena unos segundos, pita al abrir el micrófono y os llega un aviso. Actívalo solo con su permiso.</p>
    <div class="card">
      <label class="field"><span>Contestar sola en manos libres</span>
        <select id="autoans">
          <option value="0" ${!c.autoAnswerOnCall ? 'selected' : ''}>Nunca (desactivado)</option>
          ${[2, 3, 4, 5].map((n) => `<option value="${n}" ${c.autoAnswerOnCall === n ? 'selected' : ''}>A la ${n}ª llamada seguida (tras ${n - 1} sin respuesta)</option>`).join('')}
        </select>
      </label>
    </div>` : `${lockCard('Contestar sola', 'Si alguien de Contactos insiste y no contesta, la llamada se contesta sola en manos libres.')}
    <h2>Timbre</h2>
    ${lockCard('Timbres fuertes', 'Timbres que se oyen bien y siempre a todo volumen. Ahora suena el timbre normal de su móvil.')}`}`;
  el.querySelectorAll('[name=filter]').forEach((r) => (r.onchange = () => change((d) => (d.calls.filter = r.value))));
  $('#rep').onchange = (e) => change((d) => (d.calls.allowRepeated = e.target.checked));
  // No molestar: lo de ahora va al momento; el horario, con «Guardar»
  $('#quieton').onclick = () => { const m = Number($('#quietfor').value); setQuiet('on', m || undefined, el); };
  const qoff = $('#quietoff');
  if (qoff) qoff.onclick = () => {
    const saved = state.senior.config.quiet;
    // Si es por el horario, se salta solo esta vez (hasta la hora de fin); si era a mano, se quita
    const bySchedule = quietActive({ ...saved, manual: null });
    setQuiet(bySchedule ? 'off' : null, bySchedule ? minutesUntil(saved.to) : undefined, el);
  };
  $('#qsch').onchange = (e) => change((d) => (d.quiet.scheduled = e.target.checked));
  $('#qfrom').onchange = (e) => e.target.value && change((d) => (d.quiet.from = e.target.value));
  $('#qto').onchange = (e) => e.target.value && change((d) => (d.quiet.to = e.target.value));
  el.querySelectorAll('[data-day]').forEach((b) => (b.onchange = () => change((d) => {
    const day = Number(b.dataset.day);
    d.quiet.days = b.checked ? [...new Set([...d.quiet.days, day])].sort() : d.quiet.days.filter((x) => x !== day);
  })));
  wireNumberButtons($('#numbers', el), el);
  $('#numform').onsubmit = (e) => {
    e.preventDefault();
    setNumberList(e.target.num.value, e.submitter?.value === 'allowed' ? 'allowed' : 'blocked', el);
  };
  renderCallLog(el);
  if (!premium()) return;
  $('#autoans').onchange = (e) => change((d) => (d.calls.autoAnswerOnCall = Number(e.target.value)));
  renderRingtones(el);
}

// Timbre: los sonidos los fabrica el servidor (src/ringtones.js); su móvil lo pone como tono de llamada
async function renderRingtones(el) {
  const box = document.createElement('div');
  el.append(box);
  const tones = state.ringtones ??= await api('GET', '/api/ringtones');
  const c = state.draft.calls;
  const st = state.senior.status;
  box.innerHTML = `
    <h2>Timbre</h2>
    <p class="hint">Timbres fuertes y fáciles de oír. Su móvil lo pone como tono de llamada al recibir el cambio.</p>
    ${st?.ringtoneAllowed === false && c.ringtone !== 'system' ? `<div class="card" style="border:2px solid #c62828"><b>Falta un permiso en su móvil.</b> En su móvil: menú de la familia → Asistente → «Timbre» → permitir «Modificar ajustes del sistema».</div>` : ''}
    ${tones.map((t) => `
      <label class="option"><input type="radio" name="ring" value="${t.id}" ${c.ringtone === t.id ? 'checked' : ''}>
        <span style="flex:1"><b>${esc(t.name)}</b><small>${esc(t.description)}</small></span>
        ${t.id === 'system' ? '' : `<button type="button" class="btn small" data-play="${t.id}">▶ Escuchar</button>`}</label>`).join('')}
    <div class="card">
      <label class="check"><input type="checkbox" id="ringmax" ${c.ringMax ? 'checked' : ''}><span>Siempre a todo volumen<small>Su móvil sube el volumen del timbre al máximo cada vez que se sincroniza, aunque lo hayan bajado.</small></span></label>
      <button type="button" class="btn" id="ringtest">🔔 Hacerlo sonar en su móvil</button>
      <p class="hint" style="margin:6px 0 0">Suena unos segundos el timbre ya guardado, para comprobar que lo oye.</p>
    </div>`;
  let audio = null;
  box.querySelectorAll('[data-play]').forEach((b) => (b.onclick = (e) => {
    e.preventDefault();
    audio?.pause();
    audio = new Audio(`/ringtones/${b.dataset.play}.wav`);
    audio.loop = false;
    audio.play();
  }));
  box.querySelectorAll('[name=ring]').forEach((r) => (r.onchange = () => change((d) => (d.calls.ringtone = r.value))));
  $('#ringmax').onchange = (e) => change((d) => (d.calls.ringMax = e.target.checked));
  $('#ringtest').onclick = async () => {
    if (state.dirty) return toast('Guarda antes los cambios: suena el timbre guardado', true);
    try {
      const r = await api('POST', `/api/seniors/${state.senior.id}/ring-test`);
      toast(r.live || r.pushed ? 'Sonando en su móvil…' : 'Su móvil no está conectado ahora mismo', !(r.live || r.pushed));
    } catch (err) { toast(err.message, true); }
  };
}

// ---- Ubicación
function tabLocation(el) {
  state.maps.forEach((m) => m.remove());
  state.maps = [];
  const l = state.draft.location;
  const paid = premium();
  const opt = (v, title, desc, extra = '', locked = false) => `
    <label class="option"><input type="radio" name="mode" value="${v}" ${l.mode === v ? 'checked' : ''} ${locked && l.mode !== v ? 'disabled' : ''}>
      <span style="flex:1"><b>${locked ? '🔒 ' : ''}${title}</b><small>${desc}</small>${l.mode === v ? extra : ''}</span></label>`;
  el.innerHTML = `
    <h2>¿Cuándo envía su ubicación?</h2>
    ${opt('zone', 'Solo si sale de una zona', 'Avisa cuando sale de casa, del barrio… y mientras esté fuera envía su posición con frecuencia. Lo que menos batería gasta.',
      paid ? `<label class="field" style="margin-top:10px"><span>Mientras está fuera, cada (segundos)</span><input type="number" id="outside" min="15" max="600" value="${l.outsideZoneSeconds}"></label>`
        : '<p class="hint" style="margin:8px 0 0"><b>Sin suscripción este modo está desactivado y su móvil no envía la ubicación solo.</b> Elige otro modo o suscríbete para que vuelva tal y como estaba.</p>',
      !paid)}
    ${opt('interval', 'Cada cierto tiempo', 'Envía su posición periódicamente, esté donde esté.',
      `<label class="field" style="margin-top:10px"><span>Cada (minutos)</span><input type="number" id="interval" min="1" max="240" value="${l.intervalMinutes}"></label>`)}
    ${opt('continuous', 'Continuamente', 'Seguimiento casi en tiempo real. Gasta bastante batería: útil en momentos concretos (si se ha perdido).',
      `<label class="field" style="margin-top:10px"><span>Cada (segundos)</span><input type="number" id="cont" min="10" max="300" value="${l.continuousSeconds}"></label>`)}
    ${opt('off', 'Desactivada', 'No se envía ninguna ubicación. El SOS sí incluye la posición si la hay.')}

    <h2>Zonas seguras</h2>
    ${paid ? `<p class="hint">Toca el mapa para añadir una zona. En los modos "cada cierto tiempo" y "continuo" también te avisa si sale de ellas.</p>
    <div id="zmap" class="map small"></div>
    <div id="zlist"></div>` : lockCard('Zonas seguras', `Aviso al momento si sale de casa, del barrio o del centro de día.${l.zones.length ? ` Tus ${l.zones.length} zonas están guardadas y vuelven al suscribirte.` : ''}`)}

    <h2>Privacidad</h2>
    <label class="field"><span>Borrar el historial de posiciones pasados (días)</span>
      <input type="number" id="retention" min="1" max="90" value="${l.retentionDays}"></label>`;

  el.querySelectorAll('[name=mode]').forEach((r) => (r.onchange = () => { change((d) => (d.location.mode = r.value)); tabLocation(el); }));
  const num = (id, key) => { const i = $(`#${id}`); if (i) i.onchange = () => change((d) => (d.location[key] = Number(i.value))); };
  num('outside', 'outsideZoneSeconds'); num('interval', 'intervalMinutes'); num('cont', 'continuousSeconds'); num('retention', 'retentionDays');
  if (!paid) return;

  const last = state.senior.lastLocation;
  const center = l.zones[0] ? [l.zones[0].lat, l.zones[0].lng] : last ? [last.lat, last.lng] : undefined;
  const map = newMap($('#zmap'), center, center ? 15 : 6);
  let circles = [];
  const renderZones = () => {
    circles.forEach((c) => c.remove());
    circles = drawZones(map, l.zones);
    $('#zlist').innerHTML = l.zones.map((z, i) => `
      <div class="card row">
        <div class="grow"><b>${esc(z.name)}</b><div class="muted" style="font-size:.9rem">Radio ${z.radius} m</div></div>
        <input type="number" min="100" max="20000" step="50" value="${z.radius}" data-r="${i}" style="width:110px" aria-label="Radio en metros">
        <button class="btn small danger" data-z="${i}">Quitar</button>
      </div>`).join('') || '<div class="card empty">Sin zonas todavía.</div>';
    el.querySelectorAll('[data-z]').forEach((b) => (b.onclick = () => { change((d) => d.location.zones.splice(Number(b.dataset.z), 1)); renderZones(); }));
    el.querySelectorAll('[data-r]').forEach((inp) => (inp.onchange = () => {
      change((d) => (d.location.zones[Number(inp.dataset.r)].radius = Math.max(100, Number(inp.value)))); renderZones();
    }));
  };
  map.on('click', (e) => {
    const name = prompt('Nombre de la zona (p. ej. Casa, Barrio, Centro de día):', l.zones.length ? '' : 'Casa');
    if (!name) return;
    change((d) => d.location.zones.push({ id: uid(), name: name.slice(0, 40), lat: e.latlng.lat, lng: e.latlng.lng, radius: 300 }));
    renderZones();
  });
  renderZones();
}

// ---- Apps: qué se ve en «Aplicaciones», en qué orden y en qué carpetas (igual que AppLayout.kt en Android)
const FOLDER = 'folder:';

/**
 * Cómo salen las apps en su móvil: primero en el orden de la familia (appOrder: paquetes y "folder:<id>"),
 * después las carpetas que falten y las apps nuevas, por nombre. Cada app en una sola carpeta (la primera).
 * [keepEmpty]: la familia ve también las carpetas vacías (en su móvil no salen).
 */
function appLayout(cfg, visible, keepEmpty = false) {
  const shown = new Set(visible);
  const seen = new Set();
  const folders = (cfg.appFolders ?? []).filter((f) => !seen.has(f.id) && seen.add(f.id));
  const folderOf = new Map();
  for (const f of folders) for (const p of f.apps ?? []) if (shown.has(p) && !folderOf.has(p)) folderOf.set(p, f.id);
  const byId = new Map(folders.map((f) => [f.id, f]));
  const slotOf = (f) => ({ key: FOLDER + f.id, folder: f, apps: [...new Set((f.apps ?? []).filter((p) => folderOf.get(p) === f.id))] });
  const out = [];
  const used = new Set();
  const add = (slot) => { if (!used.has(slot.key)) { used.add(slot.key); out.push(slot); } };
  for (const k of cfg.appOrder ?? []) {
    if (k.startsWith(FOLDER)) { const f = byId.get(k.slice(FOLDER.length)); if (f) add(slotOf(f)); }
    else if (shown.has(k) && !folderOf.has(k)) add({ key: k, pkg: k });
  }
  for (const f of folders) add(slotOf(f));
  for (const p of visible) if (!folderOf.has(p)) add({ key: p, pkg: p });
  return keepEmpty ? out : out.filter((s) => !s.folder || s.apps.length);
}

// ---- Apps como en su móvil: cuadrícula con sus iconos que se ordena arrastrando (ratón) o manteniendo pulsado (dedo)
let openFolderId = null; // la carpeta abierta debajo de la cuadrícula

const appIconUrl = (s, a) => (a?.icon ? `/api/seniors/${s.id}/apps/${encodeURIComponent(a.pkg)}/icon?v=${a.icon}` : null);

/** Su icono (lo manda su móvil desde Grandpa 1.0.8) o, mientras no llega, la inicial en un cuadrado. */
function appIconHtml(s, a, name) {
  const url = appIconUrl(s, a);
  return url ? `<img class="appicon" src="${url}" alt="" loading="lazy" draggable="false">`
    : `<span class="appicon letter">${esc((name || '?').trim().charAt(0).toUpperCase() || '?')}</span>`;
}

// Mientras se arrastra con el dedo, que la página no se desplace
let draggingApp = false;
document.addEventListener('touchmove', (e) => { if (draggingApp) e.preventDefault(); }, { passive: false });

/**
 * Ordenar una cuadrícula arrastrando, como en su móvil: con ratón, al mover; con el dedo, tras mantener pulsado
 * medio segundo (si se mueve antes, es que quiere desplazar la página). [onTap] con un toque; [onDrop] al soltar,
 * con las claves en el nuevo orden y, si se ha soltado una app encima de una carpeta, esa carpeta.
 */
let gridListeners = new AbortController();

function sortableGrid(grid, { onTap, onDrop, intoFolders = false }) {
  const { signal } = gridListeners;
  let start = null;   // { tile, x, y, type }
  let drag = null;    // { tile, ghost, dx, dy, into }
  let timer = null;

  const begin = (x, y) => {
    clearTimeout(timer);
    const tile = start.tile;
    const r = tile.getBoundingClientRect();
    const ghost = tile.cloneNode(true);
    ghost.classList.add('ghost');
    Object.assign(ghost.style, { width: `${r.width}px`, left: `${r.left}px`, top: `${r.top}px` });
    document.body.appendChild(ghost);
    tile.classList.add('placeholder');
    document.body.classList.add('dragging-app');
    drag = { tile, ghost, dx: x - r.left, dy: y - r.top, into: null };
    draggingApp = true;
    navigator.vibrate?.(15);
  };

  const move = (e) => {
    if (!start) return;
    const { clientX: x, clientY: y } = e;
    if (!drag) {
      const far = Math.hypot(x - start.x, y - start.y);
      if (start.type === 'mouse' && far > 6) begin(x, y);
      else if (start.type !== 'mouse' && far > 10) { clearTimeout(timer); start = null; } // desplaza la página
      if (!drag) return;
    }
    e.preventDefault();
    drag.ghost.style.left = `${x - drag.dx}px`;
    drag.ghost.style.top = `${y - drag.dy}px`;
    const target = document.elementFromPoint(x, y)?.closest('.apptile');
    drag.into?.classList.remove('droptarget');
    drag.into = null;
    if (!target || target === drag.tile || !grid.contains(target)) return;
    const r = target.getBoundingClientRect();
    // Una app soltada en el centro de una carpeta, entra en ella
    const center = Math.abs(x - (r.left + r.width / 2)) < r.width / 4 && Math.abs(y - (r.top + r.height / 2)) < r.height / 4;
    if (intoFolders && target.dataset.folder && drag.tile.dataset.pkg && center) {
      target.classList.add('droptarget');
      drag.into = target;
      return;
    }
    grid.insertBefore(drag.tile, x < r.left + r.width / 2 ? target : target.nextSibling);
  };

  const end = (cancelled) => {
    clearTimeout(timer);
    if (drag) {
      drag.ghost.remove();
      drag.tile.classList.remove('placeholder');
      drag.into?.classList.remove('droptarget');
      document.body.classList.remove('dragging-app');
      draggingApp = false;
      const keys = [...grid.querySelectorAll('.apptile')].map((t) => t.dataset.key);
      const { tile, into } = drag;
      drag = null;
      start = null;
      if (!cancelled) onDrop(keys, tile.dataset.key, into?.dataset.folder ?? null);
      return;
    }
    if (start && !cancelled) onTap(start.tile);
    start = null;
  };

  grid.addEventListener('pointerdown', (e) => {
    const tile = e.target.closest('.apptile');
    if (!tile || e.button > 0) return;
    start = { tile, x: e.clientX, y: e.clientY, type: e.pointerType };
    if (e.pointerType !== 'mouse') timer = setTimeout(() => start && begin(start.x, start.y), 450);
  });
  window.addEventListener('pointermove', move, { passive: false, signal });
  window.addEventListener('pointerup', () => end(false), { signal });
  window.addEventListener('pointercancel', () => end(true), { signal });
  grid.addEventListener('contextmenu', (e) => { if (e.target.closest('.apptile')) e.preventDefault(); });
  // Con el teclado (Intro sobre una app) también se abre
  grid.addEventListener('click', (e) => { const t = e.target.closest('.apptile'); if (t && e.detail === 0) onTap(t); });
}

function tabApps(el) {
  gridListeners.abort();
  gridListeners = new AbortController();
  const s = state.senior;
  const apps = s.apps;
  const byPkg = new Map(apps.map((a) => [a.pkg, a]));
  const label = (p) => byPkg.get(p)?.label ?? p;
  const blocked = new Set(state.draft.blockedApps ?? []);
  const visible = apps.map((a) => a.pkg).filter((p) => !blocked.has(p));
  const slots = appLayout(state.draft, visible, true);
  const folders = slots.filter((x) => x.folder);
  const hidden = apps.filter((a) => blocked.has(a.pkg));
  if (openFolderId && !folders.some((x) => x.folder.id === openFolderId)) openFolderId = null;
  const open = folders.find((x) => x.folder.id === openFolderId);
  // Las mismas columnas que en su móvil (AppColumns en Android): pocas o con letra grande, de dos en dos; si no, de tres
  const scale = (s.status?.fontScale ?? 1) * (state.draft.ui?.fontScale ?? 1);
  const columnsFor = (count) => (count <= 12 || Math.min(scale, 2) >= 1.3 ? 2 : 3);
  const phoneGrid = (count) => { const n = columnsFor(count); return `appgrid phone${n === 2 ? ' two' : ''}" style="--cols:${n}`; };

  // Todos los cambios parten de lo que se ve ahora y guardan el orden completo: así las apps nuevas van al final
  const now = () => appLayout(state.draft, visible, true);
  const ensure = (d) => { d.appFolders ??= []; d.appOrder ??= []; };
  // Mete la app al final de la carpeta [id], o la saca de la suya (id vacío): queda justo detrás de la carpeta
  const putInFolder = (pkg, id) => {
    const layout = now();
    const current = layout.find((x) => x.folder && x.apps.includes(pkg));
    const order = layout.map((x) => x.key).filter((k) => k !== pkg);
    if (!id) order.splice(current ? order.indexOf(current.key) + 1 : order.length, 0, pkg);
    change((d) => {
      ensure(d);
      d.appFolders = d.appFolders.map((f) => ({ ...f, apps: f.apps.filter((p) => p !== pkg) }));
      if (id) d.appFolders.find((f) => f.id === id)?.apps.push(pkg);
      d.appOrder = order;
    });
  };
  const addFolder = (thenPut) => {
    const name = prompt('Nombre de la carpeta («Juegos», «Fotos», «Bancos»…)')?.trim().slice(0, 30);
    if (!name) return null;
    const id = uid();
    const order = [...now().map((x) => x.key), FOLDER + id];
    change((d) => { ensure(d); d.appFolders.push({ id, name, apps: [] }); d.appOrder = order; });
    if (thenPut) putInFolder(thenPut, id);
    else toast('Carpeta creada: arrastra aplicaciones encima para meterlas y guarda los cambios');
    return id;
  };
  const renameFolder = (id) => {
    const f = state.draft.appFolders.find((x) => x.id === id);
    const name = prompt('Nombre de la carpeta', f.name)?.trim().slice(0, 30);
    if (name) change(() => { f.name = name; });
  };
  const deleteFolder = (id) => {
    const f = folders.find((x) => x.folder.id === id);
    if (!confirm(`¿Borrar la carpeta «${f.folder.name}»? Las aplicaciones de dentro no se borran: vuelven a la lista.`)) return false;
    const order = now().flatMap((x) => (x.folder?.id === id ? x.apps : [x.key]));
    change((d) => { d.appFolders = d.appFolders.filter((x) => x.id !== id); d.appOrder = order; });
    return true;
  };
  const uninstall = async (pkg) => {
    if (!confirm(`¿Desinstalar «${label(pkg)}» de su móvil?\n\nAndroid no deja hacerlo sin preguntar: en su móvil saldrá «¿Quieres desinstalar esta aplicación?» y alguien tiene que tocar «Aceptar» (puedes llamarla y decírselo).`)) return;
    try {
      const r = await api('POST', `/api/seniors/${s.id}/uninstall`, { pkg });
      toast(r.needsUpdate ? 'Le saldrá la pregunta cuando su móvil tenga la versión nueva de Grandpa'
        : r.live ? 'En su móvil ha salido la pregunta: alguien tiene que tocar «Aceptar»' : 'Su móvil no está conectado: le saldrá la pregunta en cuanto se conecte');
    } catch (err) { toast(err.message, true); }
  };

  const appTile = (pkg) => `<button type="button" class="apptile" data-key="${esc(pkg)}" data-pkg="${esc(pkg)}" title="${esc(label(pkg))}">
      ${appIconHtml(s, byPkg.get(pkg), label(pkg))}<span class="applabel">${esc(label(pkg))}</span></button>`;
  const folderTile = (x) => `<button type="button" class="apptile folder${x.folder.id === openFolderId ? ' open' : ''}" data-key="${esc(x.key)}" data-folder="${esc(x.folder.id)}" title="Carpeta ${esc(x.folder.name)}">
      <span class="appicon foldericon">${x.apps.slice(0, 4).map((p) => appIconHtml(s, byPkg.get(p), label(p))).join('')}</span>
      <span class="applabel">${esc(x.folder.name)}</span></button>`;
  const withoutIcons = apps.length && apps.every((a) => !a.icon);

  // Hasta la 1.0.3 su móvil no conoce el orden ni las carpetas (ni desinstalar), y la 1.0.1 a veces no mandaba la lista
  const old = outdatedPhone('1.0.3');
  el.innerHTML = `
    <p class="hint">Así salen en «Aplicaciones» de su móvil. <b>Arrastra</b> una para cambiarla de sitio (desde el móvil, mantenla pulsada)
      o suéltala encima de una carpeta para meterla. <b>Tócala</b> para ocultarla, sacarla de una carpeta o desinstalarla. Las que instale más adelante saldrán al final.</p>
    ${old ? `<div class="card"><p class="warn" style="margin:0">${apps.length
      ? 'Lo que ordenes y las carpetas se guardan, pero su móvil no los enseñará (ni podrá desinstalar) hasta que tenga la versión 1.0.3.'
      : 'Su móvil aún no ha mandado su lista de aplicaciones: la versión que tiene a veces no la manda.'} ${updatePhoneHint(old)}</p></div>` : ''}
    ${apps.length ? `
    <div class="row" style="margin-bottom:12px">
      <button class="btn small" id="newfolder">＋ Carpeta</button>
      <button class="btn small" id="appsall" ${blocked.size ? '' : 'disabled'}>Mostrar todas</button>
      <span class="muted grow" style="text-align:right">${visible.length} de ${apps.length} visibles${folders.length ? ` · ${folders.length} carpetas` : ''}</span>
    </div>
    ${withoutIcons ? `<p class="hint">Los iconos de sus apps llegan con la versión 1.0.8 de Grandpa. ${outdatedPhone('1.0.8') ? updatePhoneHint(outdatedPhone('1.0.8')) : 'Saldrán en cuanto su móvil se conecte.'}</p>` : ''}
    <div class="card">
      ${slots.length ? `<div class="${phoneGrid(slots.filter((x) => !x.folder || x.apps.length).length)}" id="appgrid">${slots.map((x) => (x.pkg ? appTile(x.pkg) : folderTile(x))).join('')}</div>`
        : '<p class="hint">Todas están ocultas: en su móvil, «Aplicaciones» sale vacía.</p>'}
    </div>
    ${open ? `
    <div class="card" id="folderbox">
      <div class="row" style="gap:6px;margin-bottom:8px">
        <b class="grow">📁 ${esc(open.folder.name)} <small class="muted">${open.apps.length ? `${open.apps.length} apps` : 'vacía: en su móvil no sale'}</small></b>
        <button class="btn small" id="renamefolder">Nombre</button>
        <button class="btn small danger" id="delfolder">Borrar carpeta</button>
        <button class="btn small" id="closefolder">Cerrar</button>
      </div>
      ${open.apps.length ? `<div class="${phoneGrid(open.apps.length)}" id="foldergrid">${open.apps.map(appTile).join('')}</div>`
        : '<p class="hint">Arrastra aplicaciones encima de la carpeta para meterlas.</p>'}
    </div>` : ''}
    ${hidden.length ? `
    <div class="card">
      <h2>Ocultas (${hidden.length})</h2>
      <p class="hint">No salen en su móvil. Toca una para que vuelva a salir.</p>
      <div class="appgrid hiddenapps">${hidden.map((a) => `<button type="button" class="apptile" data-show="${esc(a.pkg)}" title="Volver a mostrar">
        ${appIconHtml(s, a, a.label)}<span class="applabel">${esc(a.label)}</span></button>`).join('')}</div>
    </div>` : ''}
    <dialog class="appsheet" id="appsheet"></dialog>` : old ? '' : '<div class="card empty">El móvil aún no ha enviado su lista de aplicaciones. Aparecerá cuando se conecte.</div>'}`;

  // Lo que se puede hacer con una app: ocultarla, cambiarla de carpeta, desinstalarla
  const sheet = (pkg) => {
    const d = $('#appsheet', el);
    const a = byPkg.get(pkg);
    const inFolder = folders.find((x) => x.apps.includes(pkg))?.folder.id ?? '';
    d.innerHTML = `
      <div class="row" style="gap:12px;margin-bottom:12px">${appIconHtml(s, a, label(pkg))}<b class="grow">${esc(label(pkg))}</b></div>
      <label class="field"><span>Carpeta</span><select id="sheetfolder">
        <option value="" ${inFolder ? '' : 'selected'}>Sin carpeta</option>
        ${folders.map((x) => `<option value="${esc(x.folder.id)}" ${x.folder.id === inFolder ? 'selected' : ''}>📁 ${esc(x.folder.name)}</option>`).join('')}
        <option value="__new">＋ Carpeta nueva…</option>
      </select></label>
      <button type="button" class="btn" id="sheethide">Ocultar en su móvil</button>
      ${a?.removable === true ? '<button type="button" class="btn danger" id="sheetuninstall">Desinstalar…</button>' : ''}
      <button type="button" class="btn" id="sheetclose">Cerrar</button>`;
    d.showModal();
    const done = () => { d.close(); tabApps(el); };
    $('#sheetfolder', d).onchange = (e) => {
      if (e.target.value === '__new') addFolder(pkg); else putInFolder(pkg, e.target.value);
      done();
    };
    $('#sheethide', d).onclick = () => { change((x) => { x.blockedApps = [...new Set([...(x.blockedApps ?? []), pkg])]; }); done(); };
    const un = $('#sheetuninstall', d);
    if (un) un.onclick = () => { d.close(); uninstall(pkg); };
    $('#sheetclose', d).onclick = () => d.close();
    d.onclick = (e) => { if (e.target === d) d.close(); }; // tocar fuera la cierra
  };

  const grid = $('#appgrid', el);
  if (grid) sortableGrid(grid, {
    intoFolders: true,
    onTap: (t) => {
      if (t.dataset.folder) { openFolderId = openFolderId === t.dataset.folder ? null : t.dataset.folder; tabApps(el); }
      else sheet(t.dataset.pkg);
    },
    onDrop: (keys, key, folderId) => {
      if (folderId) putInFolder(key, folderId);
      else change((d) => { ensure(d); d.appOrder = keys; });
      tabApps(el);
    },
  });
  const fgrid = $('#foldergrid', el);
  if (fgrid) sortableGrid(fgrid, {
    onTap: (t) => sheet(t.dataset.pkg),
    onDrop: (keys) => {
      change((d) => { ensure(d); const f = d.appFolders.find((x) => x.id === openFolderId); f.apps = [...keys, ...f.apps.filter((p) => !keys.includes(p))]; });
      tabApps(el);
    },
  });
  el.querySelectorAll('[data-show]').forEach((b) => (b.onclick = () => {
    change((d) => { d.blockedApps = (d.blockedApps ?? []).filter((p) => p !== b.dataset.show); });
    tabApps(el);
  }));
  const all = $('#appsall', el);
  if (all) all.onclick = () => { change((d) => (d.blockedApps = [])); tabApps(el); };
  const nf = $('#newfolder', el);
  if (nf) nf.onclick = () => { if (addFolder()) tabApps(el); };
  const rn = $('#renamefolder', el);
  if (rn) rn.onclick = () => { renameFolder(openFolderId); tabApps(el); };
  const df = $('#delfolder', el);
  if (df) df.onclick = () => { if (deleteFolder(openFolderId)) { openFolderId = null; tabApps(el); } };
  const cf = $('#closefolder', el);
  if (cf) cf.onclick = () => { openFolderId = null; tabApps(el); };
}

// ---- Botones de su móvil: los del inicio (cuáles y en qué orden, también cualquier app suya) y los de dentro de un
// contacto, con qué app se hacen las videollamadas y los chats. Como ButtonsPage.kt de la app de la familia.
const HOME_FIXED = {
  phone: ['Teléfono', 'El teclado para marcar un número'],
  contacts: ['Contactos', 'La agenda completa de su móvil'],
  apps: ['Aplicaciones', 'Todas sus aplicaciones (las que no hayáis ocultado)'],
  sms: ['Mensajes', 'Los SMS, con la app de mensajes de su móvil'],
};
const MAX_HOME_BUTTONS = 6;
// Las de videollamada y mensajes que conocemos (como KNOWN_MESSENGERS en la app de la familia). Las de siempre con
// su clave; las demás, «app:<paquete>», como cualquier otra app suya (su móvil busca lo que apunten en la agenda)
const KNOWN_MESSENGERS = [
  ['whatsapp', 'WhatsApp', ['com.whatsapp', 'com.whatsapp.w4b']], ['meet', 'Google Meet (la de Android)', ['com.google.android.apps.tachyon']],
  ['telegram', 'Telegram', ['org.telegram.messenger', 'org.telegram.messenger.web']], ['signal', 'Signal', ['org.thoughtcrime.securesms']],
  ['viber', 'Viber', ['com.viber.voip']], ['app:com.facebook.orca', 'Messenger', ['com.facebook.orca']],
  ['app:com.tencent.mm', 'WeChat', ['com.tencent.mm']], ['app:com.tencent.mobileqq', 'QQ', ['com.tencent.mobileqq']],
  ['app:jp.naver.line.android', 'LINE', ['jp.naver.line.android']], ['app:com.imo.android.imoim', 'imo', ['com.imo.android.imoim']],
  ['app:im.thebot.messenger', 'Botim', ['im.thebot.messenger']], ['app:com.kakao.talk', 'KakaoTalk', ['com.kakao.talk']],
  ['app:com.zing.zalo', 'Zalo', ['com.zing.zalo']], ['app:ch.threema.app', 'Threema', ['ch.threema.app']],
  ['app:im.vector.app', 'Element', ['im.vector.app']], ['app:org.thunderdog.challegram', 'Telegram X', ['org.thunderdog.challegram']],
  ['app:com.google.android.apps.dynamite', 'Google Chat', ['com.google.android.apps.dynamite']], ['app:com.discord', 'Discord', ['com.discord']],
  ['app:com.instagram.android', 'Instagram', ['com.instagram.android']], ['app:com.snapchat.android', 'Snapchat', ['com.snapchat.android']],
  ['app:us.zoom.videomeetings', 'Zoom', ['us.zoom.videomeetings']], ['app:com.microsoft.teams', 'Teams', ['com.microsoft.teams']],
];
const VIDEO_ONLY = ['meet', 'app:us.zoom.videomeetings', 'app:com.microsoft.teams'];
const MESSENGER_NAMES = Object.fromEntries(KNOWN_MESSENGERS.map(([k, n]) => [k, n]));
const MESSENGER_PACKAGES = Object.fromEntries(KNOWN_MESSENGERS.map(([k, , p]) => [k, p]));
const VIDEO_APPS = ['whatsapp', 'meet', 'telegram', 'signal', 'viber'];
const CHAT_APPS = ['whatsapp', 'telegram', 'signal', 'viber'];
const CONTACT_BUTTONS = [
  ['call', 'Llamar', 'El botón grande y verde.'],
  ['video', 'Videollamada', null],
  ['chat', 'Enviar mensaje', null],
  ['sms', 'SMS', 'Con la app de mensajes de su móvil.'],
  ['back', 'Volver', 'Sin él, para salir tiene que usar el botón o el gesto de «atrás» de su móvil.'],
];
// Sin elegir (configuraciones de antes): los de siempre, según «Contactos» y «Mensajes» (igual que sanitizeUi del servidor)
const homeButtonsOf = (ui) => ui.homeButtons ?? [...(ui.showSms ? ['sms'] : []), 'apps', ...(ui.showContacts !== false ? ['contacts'] : []), 'phone'];
const contactButtonsOf = (ui) => CONTACT_BUTTONS.map(([k]) => k)
  .filter((k) => (ui.contactButtons ?? ['call', 'video', 'chat', ...(ui.showSms ? ['sms'] : []), 'back']).includes(k));

function renderButtons() {
  const box = $('#btns');
  if (!box) return;
  const ui = state.draft.ui;
  const apps = state.senior.apps ?? [];
  const byPkg = Object.fromEntries(apps.map((a) => [a.pkg, a]));
  const label = (k) => HOME_FIXED[k]?.[0] ?? byPkg[k.slice(4)]?.label ?? k.slice(4);
  const appName = (k) => MESSENGER_NAMES[k] ?? label(k);
  const home = homeButtonsOf(ui);
  const contact = contactButtonsOf(ui);
  const missing = (k) => apps.length && !(MESSENGER_PACKAGES[k] ?? [k.slice(4)]).some((p) => byPkg[p]);
  const old = outdatedPhone('1.0.6');
  // Así se ven en su móvil: cada uno a toda la fila o de dos en dos (homeRows, igual que UiConfig.homeRows en Android)
  const wide = new Set(ui.homeWide ?? (ui.homeColumns === 1 ? home : []));
  const rows = homeRows(home, (k) => wide.has(k));
  const sos = { show: true, call: 'emergency', number: '', ...(state.draft.sos ?? {}) };
  const sosName = (state.draft.contacts ?? []).find((c) => c.id === state.draft.sosContactId)?.name ?? state.draft.contacts?.[0]?.name;
  const oldSos = outdatedPhone('1.0.8');
  const sortedApps = [...apps].sort((a, b) => a.label.localeCompare(b.label, 'es'));
  const appOptions = (taken) => sortedApps.filter((a) => !taken.includes(`app:${a.pkg}`))
    .map((a) => `<option value="app:${esc(a.pkg)}">${esc(a.label)}</option>`).join('');
  // Las conocidas que tiene en su móvil (y la elegida); si su móvil aún no ha mandado sus apps, las de siempre
  const messengerOptions = (video, value) => {
    const known = KNOWN_MESSENGERS.map(([k]) => k).filter((k) => video || !VIDEO_ONLY.includes(k));
    const installed = known.filter((k) => MESSENGER_PACKAGES[k].some((p) => byPkg[p]));
    return [...new Set([...(apps.length ? installed : video ? VIDEO_APPS : CHAT_APPS), ...(known.includes(value) ? [value] : [])])];
  };
  const messengerSelect = (id, options, value, other) => `<select id="${id}">
      ${options.map((k) => `<option value="${k}" ${value === k ? 'selected' : ''}>${esc(MESSENGER_NAMES[k])}</option>`).join('')}
      ${other && apps.length ? `<optgroup label="Otra app de su móvil">${sortedApps
        // Sin repetir las que ya salen arriba (ni WhatsApp, Telegram… con otro nombre)
        .filter((a) => !options.includes(`app:${a.pkg}`) && !KNOWN_MESSENGERS.some(([k, , p]) => !k.startsWith('app:') && p.includes(a.pkg)))
        .map((a) => `<option value="app:${esc(a.pkg)}" ${value === `app:${a.pkg}` ? 'selected' : ''}>${esc(a.label)}</option>`).join('')}</optgroup>` : ''}
      ${other && value.startsWith('app:') && !byPkg[value.slice(4)] ? `<option value="${esc(value)}" selected>${esc(value.slice(4))}</option>` : ''}
    </select>`;
  box.innerHTML = `
    ${old ? `<p class="hint warn">Estos botones le llegan desde la versión 1.0.6. ${updatePhoneHint(old)} Hasta entonces, «Mensajes» y «Contactos» sí le cambian.</p>` : ''}
    <b>Pantalla de inicio</b>
    <p class="hint" style="margin:4px 0">Cada uno puede ocupar toda la fila (más grande, más fácil de leer) o ir de dos en dos.</p>
    ${sos.show ? '<div class="btnpreview" style="margin-bottom:0;border-bottom-left-radius:0;border-bottom-right-radius:0"><div><span class="sospreview">SOS · mantén pulsado</span></div></div>' : ''}
    ${home.length ? `<div class="btnpreview" ${sos.show ? 'style="margin-top:0;border-top-left-radius:0;border-top-right-radius:0"' : ''}>${rows.map((r) => `<div>${r.map((k) => `<span>${esc(label(k))}</span>`).join('')}</div>`).join('')}</div>`
      : '<p class="hint">Ningún botón: solo sus contactos y el SOS.</p>'}
    ${home.map((k, i) => `<div class="row" style="justify-content:space-between;gap:8px;margin:6px 0">
        <span><b>${esc(label(k))}</b> <small class="muted">${k.startsWith('app:') && missing(k) ? 'Ya no está en su móvil: no sale' : esc(HOME_FIXED[k]?.[1] ?? 'Abre la app')}</small></span>
        <span class="row" style="gap:4px">
          <button type="button" class="btn small ${wide.has(k) ? 'primary' : ''}" data-wide="${esc(k)}" title="Que ocupe toda la fila">Fila entera</button>
          <button type="button" class="btn small" data-move="${i}" data-d="-1" ${i === 0 ? 'disabled' : ''} title="Subir">↑</button>
          <button type="button" class="btn small" data-move="${i}" data-d="1" ${i === home.length - 1 ? 'disabled' : ''} title="Bajar">↓</button>
          <button type="button" class="btn small danger" data-del="${i}" title="Quitar">✕</button>
        </span></div>`).join('')}
    ${home.length < MAX_HOME_BUTTONS ? `<select id="addbtn" style="margin-top:6px">
        <option value="">＋ Añadir un botón…</option>
        ${Object.keys(HOME_FIXED).filter((k) => !home.includes(k)).map((k) => `<option value="${k}">${HOME_FIXED[k][0]}</option>`).join('')}
        ${apps.length ? `<optgroup label="Una app de su móvil">${appOptions(home)}</optgroup>` : ''}
      </select>` : `<p class="hint">Como mucho ${MAX_HOME_BUTTONS} botones, para que quepan grandes.</p>`}
    ${home.includes('apps') ? '' : '<p class="hint">Sin «Aplicaciones» no podrá abrir sus apps desde el inicio (salvo las que pongas como botón). El menú de la familia sigue: mantener pulsada la hora.</p>'}

    <b style="display:block;margin-top:16px">Botón SOS</b>
    <p class="hint" style="margin:4px 0">Se mantiene pulsado 2 segundos. Siempre os llega un aviso con su ubicación.${oldSos ? ` Su móvil tiene una versión anterior a la 1.0.8: hasta entonces el SOS siempre llama a su contacto de emergencia y no se puede quitar. ${updatePhoneHint(oldSos)}` : ''}</p>
    <label class="check"><input type="checkbox" id="sosshow" ${sos.show ? 'checked' : ''}><span>Mostrar el botón SOS<small>Debajo de sus contactos, en rojo.</small></span></label>
    ${sos.show ? `
      <label class="check"><input type="radio" name="soscall" value="emergency" ${sos.call === 'emergency' ? 'checked' : ''}><span>Llamar a emergencias<small>Antes cuenta 5 segundos con un botón grande de «Cancelar», por si lo ha pulsado sin querer.</small></span></label>
      <label class="check"><input type="radio" name="soscall" value="contact" ${sos.call === 'contact' ? 'checked' : ''}><span>${sosName ? `Llamar a ${esc(sosName)}` : 'Llamar a su contacto de emergencia'}<small>Su contacto de emergencia se elige en Contactos (el del SOS).</small></span></label>
      <label class="check"><input type="radio" name="soscall" value="none" ${sos.call === 'none' ? 'checked' : ''}><span>No llamar a nadie<small>Solo os llega el aviso.</small></span></label>
      ${sos.call === 'emergency' ? `<label class="field"><span>Número de emergencias (vacío = el de su país: 112 en Europa, 911 en América)</span>
        <input id="sosnumber" inputmode="tel" value="${esc(sos.number)}" placeholder="112"></label>` : ''}` : ''}

    <b style="display:block;margin-top:16px">Dentro de un contacto</b>
    <p class="hint" style="margin:4px 0">Lo que sale al tocar a alguien del inicio o de su agenda.</p>
    ${CONTACT_BUTTONS.map(([k, name, hint]) => `<label class="check"><input type="checkbox" data-cb="${k}" ${contact.includes(k) ? 'checked' : ''}><span>${name}<small>${
      k === 'video' ? `Con ${esc(appName(ui.videoApp ?? 'whatsapp'))}.` : k === 'chat' ? `Abre su chat de ${esc(appName(ui.chatApp ?? 'whatsapp'))} para escribirle.` : hint}</small></span></label>`).join('')}
    ${contact.includes('video') ? `<label class="field"><span>App para las videollamadas</span>${messengerSelect('videoapp', messengerOptions(true, ui.videoApp ?? 'whatsapp'), ui.videoApp ?? 'whatsapp', true)}</label>
      ${missing(ui.videoApp ?? 'whatsapp') ? '<p class="hint warn">No está instalada en su móvil: hasta que la instales, este botón no sale.</p>' : ''}` : ''}
    ${contact.includes('chat') ? `<label class="field"><span>App para enviar mensajes</span>${messengerSelect('chatapp', messengerOptions(false, ui.chatApp ?? 'whatsapp'), ui.chatApp ?? 'whatsapp', true)}</label>
      ${missing(ui.chatApp ?? 'whatsapp') ? '<p class="hint warn">No está instalada en su móvil: hasta que la instales, este botón no sale.</p>' : ''}` : ''}
    <p class="hint">Con WhatsApp, los botones solo salen en quien lo tenga (lo dice su agenda o lo marcas en Contactos). Para que la videollamada empiece directamente, la persona tiene que estar guardada en la agenda de su móvil; si no, se abre su chat y se pulsa la cámara.</p>`;

  const setHome = (list) => { change((x) => (x.ui.homeButtons = list)); renderButtons(); };
  const setSos = (patch) => { change((x) => (x.sos = { ...sos, ...patch })); renderButtons(); };
  box.querySelectorAll('[data-wide]').forEach((b) => (b.onclick = () => {
    const k = b.dataset.wide;
    change((x) => (x.ui.homeWide = home.filter((h) => (h === k ? !wide.has(h) : wide.has(h)))));
    renderButtons();
  }));
  $('#sosshow').onchange = (e) => setSos({ show: e.target.checked });
  box.querySelectorAll('[name=soscall]').forEach((r) => (r.onchange = () => setSos({ call: r.value })));
  const sn = $('#sosnumber');
  if (sn) sn.onchange = () => setSos({ number: sn.value.replace(/\D/g, '').slice(0, 15) });
  box.querySelectorAll('[data-move]').forEach((b) => (b.onclick = () => {
    const i = Number(b.dataset.move), j = i + Number(b.dataset.d), list = [...home];
    [list[i], list[j]] = [list[j], list[i]];
    setHome(list);
  }));
  box.querySelectorAll('[data-del]').forEach((b) => (b.onclick = () => setHome(home.filter((_, i) => i !== Number(b.dataset.del)))));
  const add = $('#addbtn');
  if (add) add.onchange = () => { if (add.value) setHome([...home, add.value]); };
  box.querySelectorAll('[data-cb]').forEach((c) => (c.onchange = () => {
    const k = c.dataset.cb;
    change((x) => (x.ui.contactButtons = c.checked ? [...contact, k] : contact.filter((v) => v !== k)));
    renderButtons();
  }));
  const video = $('#videoapp');
  if (video) video.onchange = () => { change((x) => (x.ui.videoApp = video.value)); renderButtons(); };
  const chat = $('#chatapp');
  if (chat) chat.onchange = () => { change((x) => (x.ui.chatApp = chat.value)); renderButtons(); };
}

const chunk = (list, n) => Array.from({ length: Math.ceil(list.length / n) }, (_, i) => list.slice(i * n, i * n + n));

/** Filas del inicio: los anchos, solos; los demás, de dos en dos, y si en un tramo sobra uno, va arriba del tramo. */
function homeRows(keys, isWide) {
  const rows = [];
  let run = [];
  const flush = () => {
    if (run.length % 2) { rows.push([run[0]]); run = run.slice(1); }
    rows.push(...chunk(run, 2));
    run = [];
  };
  for (const k of keys) if (isWide(k)) { flush(); rows.push([k]); } else run.push(k);
  flush();
  return rows;
}

function tabSettings(el) {
  const s = state.senior;
  const d = state.draft;
  const st = s.status;
  const pill = (ok, good, bad) => `<span class="pill ${ok ? 'good' : 'bad'}">${ok ? good : bad}</span>`;
  el.innerHTML = `
    <h2>Móvil</h2>
    <div class="card stack">
      ${s.paired ? `
        <div class="row"><span class="dot ${s.online ? 'on' : ''}"></span><b class="grow">${esc(s.device?.model ?? 'Móvil emparejado')}</b><span class="muted">Visto ${ago(s.lastSeen)}</span></div>
        ${st ? `<div class="row" style="gap:6px">
          ${pill(st.isDefaultHome, 'Pantalla de inicio ✓', 'No es la pantalla de inicio')}
          ${pill(st.isDefaultDialer, 'App de teléfono ✓', 'No es la app de teléfono')}
          ${d.location.mode === 'off' ? '' : pill(st.locationPermission === 'always' && st.locationEnabled, 'Ubicación ✓', 'Problema con la ubicación')}
          ${st.appVersion ? `<span class="pill">v${esc(st.appVersion)}</span>` : ''}
        </div>` : ''}
        <div class="row"><button class="btn" id="newcode">Emparejar otro móvil</button><button class="btn danger" id="unpair">Desemparejar</button></div>
      ` : `
        <p style="margin:0">Instala la app <b>Grandpa</b> en su móvil y, en el asistente, introduce este código:</p>
        <div id="codebox">${s.pairCode ? `<div class="paircode">${s.pairCode}</div><p class="hint" style="text-align:center">Caduca en ${Math.max(1, Math.round((s.pairExpires - Date.now()) / 60000))} min</p>` : ''}</div>
        <button class="btn primary" id="newcode">${s.pairCode ? 'Generar otro código' : 'Generar código'}</button>
      `}
    </div>

    ${subscriptionSection(s)}

    <h2>Pantalla</h2>
    <div class="card">
      <label class="field"><span>Tamaño del texto: <b id="fsv">${Math.round(d.ui.fontScale * 100)}%</b></span>
        <input type="range" id="fs" min="0.8" max="1.6" step="0.1" value="${d.ui.fontScale}" style="width:100%"></label>
      <label class="check"><input type="checkbox" id="hc" ${d.ui.highContrast ? 'checked' : ''}><span>Alto contraste<small>Fondo negro y letras blancas, para quien ve poco.</small></span></label>
      <label class="check"><input type="checkbox" id="sd" ${d.ui.showDate ? 'checked' : ''}><span>Mostrar la fecha completa bajo la hora</span></label>
      <label class="check"><input type="checkbox" id="sm" ${d.ui.showMenuButton !== false ? 'checked' : ''}><span>Rueda ⚙ del «Menú de la familia» en Aplicaciones<small>Quítala cuando ya esté todo configurado. El menú se sigue abriendo manteniendo pulsada la hora 3 segundos (con el PIN, si lo hay).</small></span></label>
    </div>

    <h2>Botones</h2>
    <p class="hint">Los de abajo del inicio, de dos en dos y en este orden (abajo del todo, donde mejor llega el dedo, lo que más usa), y los de dentro de un contacto.</p>
    <div class="card" id="btns"></div>

    <h2>Su móvil</h2>
    <p class="hint">Lo que Grandpa mantiene bien en su móvil. Android no deja que ninguna app encienda el Wi-Fi, los datos o el NFC: si los apaga, le sale en el inicio un aviso grande con un botón para volver a encenderlos.</p>
    <div class="card">
      ${st && st.wifiEnabled != null ? `<div class="row" style="gap:6px;flex-wrap:wrap;margin-bottom:8px">
        ${st.airplaneMode ? '<span class="pill bad">✈️ Modo avión</span>' : ''}
        ${pill(st.wifiEnabled, 'Wi-Fi ✓', 'Wi-Fi apagado')}
        ${pill(st.mobileDataEnabled, 'Datos ✓', 'Datos apagados')}
        ${st.nfcEnabled == null ? '' : pill(st.nfcEnabled, 'NFC ✓', 'NFC apagado')}
        ${st.quietActive ? '<span class="pill">🌙 No molestar</span>' : ''}
      </div>` : ''}
      ${outdatedPhone('1.0.5') ? `<p class="hint">${updatePhoneHint(outdatedPhone('1.0.5'))}</p>` : ''}
      <label class="check"><input type="checkbox" id="dloc" ${d.device.keepLocationOn ? 'checked' : ''}><span>Ubicación siempre encendida<small>${st?.secureSettings ? 'Si la apaga, se vuelve a encender sola.' : 'Si la apaga, le sale un aviso para encenderla con un toque.'}</small></span></label>
      <label class="check"><input type="checkbox" id="dnet" ${d.device.warnNoInternet ? 'checked' : ''}><span>Avisarle si se queda sin internet<small>Si apaga el Wi-Fi y los datos, o pone el modo avión: así no os quedáis sin saber de su móvil.</small></span></label>
      <label class="check"><input type="checkbox" id="dnfc" ${d.device.warnNfc ? 'checked' : ''}><span>Paga con el móvil (NFC)<small>Aviso si apaga el NFC, que es lo que hace falta para pagar acercando el móvil.</small></span></label>
      <label class="check"><input type="checkbox" id="dvol" ${d.device.volumeMax ? 'checked' : ''}><span>Volumen siempre al máximo<small>Timbre, llamadas, vídeos y alarmas, y sin modo silencio (salvo con «No molestar»).</small></span></label>
      <label class="field"><span>Brillo de la pantalla</span>
        <select id="dbri">
          <option value="0" ${!d.device.brightness ? 'selected' : ''}>El suyo (no se toca)</option>
          ${[...new Set([40, 60, 80, 100, d.device.brightness].filter(Boolean))].sort((a, b) => a - b).map((v) => `<option value="${v}" ${d.device.brightness === v ? 'selected' : ''}>Siempre al ${v}%${v === 100 ? ' (gasta más batería)' : ''}</option>`).join('')}
        </select></label>
      <label class="check"><input type="checkbox" id="dqs" ${d.device.simpleQuickSettings ? 'checked' : ''}><span>Accesos rápidos sencillos<small>Al deslizar desde arriba solo queda la linterna, para que no apague sin querer la ubicación ni ponga el modo avión. Solo en móviles preparados con el ordenador${st?.secureSettings === false ? ' (el suyo no lo está)' : ''}.</small></span></label>
    </div>

    <h2>PIN de ajustes</h2>
    <p class="hint">Protege la salida del launcher y los ajustes del móvil. ${s.config.hasPin ? 'Ya hay un PIN puesto.' : '<b>Aún no hay PIN: cualquiera puede salir del launcher.</b>'}</p>
    <form id="pinform" class="card row">
      <input type="password" inputmode="numeric" pattern="\\d{4,8}" name="pin" placeholder="4 a 8 números" class="grow" required autocomplete="new-password">
      <button class="btn primary">${s.config.hasPin ? 'Cambiar PIN' : 'Poner PIN'}</button>
    </form>

    <h2>Avisos</h2>
    <div class="card">
      <label class="field"><span>Avisar con la batería por debajo de (%)</span><input type="number" id="lb" min="5" max="50" value="${d.alerts.lowBatteryPercent}"></label>
      <label class="field"><span>Avisar si el móvil no conecta en (horas)</span><input type="number" id="oh" min="1" max="72" value="${d.alerts.offlineHours}"></label>
    </div>

    <h2>Familiares con acceso</h2>
    <div class="card stack">
      ${s.members.map((m) => `<div class="row"><span class="grow">${esc(m.name)} <span class="muted">${esc(m.email)}</span></span>
        ${m.role === 'owner' ? '<span class="pill">Responsable</span>' : s.role === 'owner' ? `<button class="btn small danger" data-rm="${m.id}">Quitar</button>` : ''}</div>`).join('')}
      <form id="memform" class="row"><input type="email" name="email" placeholder="Email de otro familiar" class="grow" required><button class="btn">Invitar</button></form>
      <p class="hint" style="margin:0">La otra persona debe crear antes su cuenta en este panel.</p>
    </div>

    <h2>Nombre</h2>
    <form id="nameform" class="card row"><input type="text" name="name" value="${esc(s.name)}" class="grow" required maxlength="60"><button class="btn">Cambiar</button></form>

    ${s.role === 'owner' ? `<h2>Zona peligrosa</h2><div class="card"><button class="btn danger" id="del">Eliminar a ${esc(s.name)} y todos sus datos</button></div>` : ''}`;

  $('#newcode').onclick = async () => {
    if (s.paired && !confirm('El móvil actual dejará de funcionar con el panel en cuanto se empareje el nuevo. ¿Seguir?')) return;
    try {
      const { code, expires } = await api('POST', `/api/seniors/${s.id}/pair-code`);
      Object.assign(state.senior, { pairCode: code, pairExpires: expires, paired: false });
      tabSettings(el);
      pollPairing();
    } catch (err) { toast(err.message, true); }
  };
  const unpair = $('#unpair');
  if (unpair) unpair.onclick = async () => {
    if (!confirm('El móvil dejará de recibir cambios y de enviar ubicación. ¿Desemparejar?')) return;
    await api('POST', `/api/seniors/${s.id}/unpair`); await reloadSenior(); renderDetail();
  };
  if (!s.paired && s.pairCode) pollPairing();

  $('#fs').oninput = (e) => { $('#fsv').textContent = `${Math.round(e.target.value * 100)}%`; change((x) => (x.ui.fontScale = Number(e.target.value))); };
  $('#hc').onchange = (e) => change((x) => (x.ui.highContrast = e.target.checked));
  $('#sd').onchange = (e) => change((x) => (x.ui.showDate = e.target.checked));
  $('#sm').onchange = (e) => change((x) => (x.ui.showMenuButton = e.target.checked));
  renderButtons();
  $('#dloc').onchange = (e) => change((x) => (x.device.keepLocationOn = e.target.checked));
  $('#dnet').onchange = (e) => change((x) => (x.device.warnNoInternet = e.target.checked));
  $('#dnfc').onchange = (e) => change((x) => (x.device.warnNfc = e.target.checked));
  $('#dvol').onchange = (e) => change((x) => (x.device.volumeMax = e.target.checked));
  $('#dbri').onchange = (e) => change((x) => (x.device.brightness = Number(e.target.value)));
  $('#dqs').onchange = (e) => change((x) => (x.device.simpleQuickSettings = e.target.checked));
  $('#lb').onchange = (e) => change((x) => (x.alerts.lowBatteryPercent = Number(e.target.value)));
  $('#oh').onchange = (e) => change((x) => (x.alerts.offlineHours = Number(e.target.value)));

  $('#pinform').onsubmit = async (e) => {
    e.preventDefault();
    try { await api('POST', `/api/seniors/${s.id}/pin`, { pin: e.target.pin.value }); e.target.reset(); await reloadSenior(); toast('PIN guardado'); tabSettings(el); }
    catch (err) { toast(err.message, true); }
  };
  $('#memform').onsubmit = async (e) => {
    e.preventDefault();
    try { await api('POST', `/api/seniors/${s.id}/members`, { email: e.target.email.value }); await reloadSenior(); toast('Familiar añadido'); tabSettings(el); }
    catch (err) { toast(err.message, true); }
  };
  el.querySelectorAll('[data-rm]').forEach((b) => (b.onclick = async () => {
    await api('DELETE', `/api/seniors/${s.id}/members/${b.dataset.rm}`); await reloadSenior(); tabSettings(el);
  }));
  $('#nameform').onsubmit = async (e) => {
    e.preventDefault();
    await api('PATCH', `/api/seniors/${s.id}`, { name: e.target.name.value }); await reloadSenior(); renderDetail();
  };
  const del = $('#del');
  if (del) del.onclick = async () => {
    if (prompt(`Escribe ELIMINAR para borrar a ${s.name} y todo su historial:`) !== 'ELIMINAR') return;
    await api('DELETE', `/api/seniors/${s.id}`); setDirty(false); state.senior = null; location.hash = '#/';
  };
}

function pollPairing() {
  clearInterval(state.poll);
  const expires = state.senior.pairExpires;
  state.poll = setInterval(async () => {
    if (Date.now() > expires) { clearInterval(state.poll); return; } // caducado sin usar
    const fresh = await api('GET', `/api/seniors/${state.senior.id}`).catch(() => null);
    // El servidor borra el código al usarlo. Mirar solo "paired" no vale: con otro móvil ya emparejado
    // (al "Emparejar otro móvil") saldría "emparejado" a los 3 s sin serlo
    if (fresh?.paired && !fresh.pairCode) {
      clearInterval(state.poll);
      state.senior = fresh;
      if (!state.dirty) state.draft = structuredClone(fresh.config);
      toast('¡Móvil emparejado!');
      renderDetail();
    }
  }, 3000);
}

route();
