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
  // Con el idioma del panel (i18n.js): el servidor contesta los errores en ese idioma
  const opts = { method, headers: { 'Accept-Language': LANG } };
  if (body instanceof FormData) opts.body = body;
  else if (body !== undefined) { opts.body = JSON.stringify(body); opts.headers['content-type'] = 'application/json'; }
  const res = await fetch(url, opts);
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (res.status === 401 && !url.startsWith('/api/auth') && url !== '/api/me') { state.me = null; location.hash = '#/login'; throw new Error(t('common_session_expired')); }
  if (!res.ok) throw new Error(data?.error ?? t('common_error_status', { status: res.status }));
  return data;
}

function toast(msg, error = false) {
  const box = $('#toast');
  box.textContent = msg;
  box.className = `toast${error ? ' error' : ''}`;
  box.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => (box.hidden = true), error ? 5000 : 2500);
}

const ago = (ts) => {
  if (!ts) return t('common_ago_never');
  const s = Math.round((Date.now() - ts) / 1000);
  if (s < 60) return t('common_ago_now');
  if (s < 3600) return t('common_ago_min', { n: Math.round(s / 60) });
  if (s < 86400) return t('common_ago_h', { n: Math.round(s / 3600) });
  return new Date(ts).toLocaleString(LOCALE, { dateStyle: 'short', timeStyle: 'short' });
};
// ---- Panel nuevo publicado: si este se quedó abierto (o instalado como app), se recarga solo al volver a él
async function checkPanelVersion() {
  try {
    const meta = await api('GET', '/api/meta');
    if (!state.meta?.panelVersion || !meta.panelVersion || meta.panelVersion === state.meta.panelVersion) return;
    if (!state.dirty) location.reload();
    else toast(t('common_new_version'), true);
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
const updatePhoneHint = (v) => t('common_update_phone_hint', { version: esc(v), url: `${esc(location.host)}/descargas` });

const timeFmt = (ts) => new Date(ts).toLocaleString(LOCALE, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
const uid = () => Math.random().toString(36).slice(2, 10);

// ---------------------------------------------------------------- Router
window.addEventListener('hashchange', route);
$('#back').onclick = () => { if (confirmLeave()) location.hash = '#/'; };
$('#logout').onclick = async () => { await api('POST', '/api/auth/logout'); state.me = null; location.hash = '#/login'; };
$('#save').onclick = saveConfig;
$('#discard').onclick = () => { state.draft = structuredClone(state.senior.config); setDirty(false); renderDetail(); };
window.addEventListener('beforeunload', (e) => { if (state.dirty) e.preventDefault(); });

function confirmLeave() {
  return !state.dirty || confirm(t('common_confirm_leave'));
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
      <h2>${reg ? t('login_create_account') : t('login_title')}</h2>
      <p class="hint" style="text-align:center">${t('login_intro')}</p>
      <form id="authform">
        ${reg ? `<label class="field"><span>${t('login_your_name')}</span><input name="name" type="text" required autocomplete="name"></label>` : ''}
        <label class="field"><span>${t('login_email')}</span><input name="email" type="email" required autocomplete="email"></label>
        <label class="field"><span>${t('login_password')}</span><input name="password" type="password" required minlength="${reg ? 8 : 1}" autocomplete="${reg ? 'new-password' : 'current-password'}"></label>
        ${reg ? `<p class="hint">${t('login_accept_privacy', { href: t('common_privacy_path') })}</p>` : ''}
        <button class="btn primary" style="width:100%">${reg ? t('login_create_account') : t('login_sign_in')}</button>
      </form>
      ${state.meta.allowRegistration ? `<p style="text-align:center"><a href="${reg ? '#/login' : '#/register'}">${reg ? t('login_have_account') : t('login_create_link')}</a></p>` : ''}
    </div>
    <p class="hint" style="text-align:center"><a href="${t('common_site_path')}">${t('login_what_is')}</a> · <a href="${t('common_privacy_path')}">${t('common_privacy')}</a></p>
    <p class="hint" style="text-align:center">${langSwitch()}</p>`;
  $('#authform').onsubmit = async (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    try {
      await api('POST', reg ? '/api/auth/register' : '/api/auth/login', body);
      state.me = await api('GET', '/api/me');
      // Venía de /admin sin la sesión abierta: vuelve allí
      if (new URLSearchParams(location.search).get('next') === '/admin' && state.me.admin) { location.href = '/admin'; return; }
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
    ${seniors.length ? '' : `<div class="empty"><p style="font-size:2.5rem;margin:0">👵👴</p><p>${t('home_empty')}</p></div>`}
    ${seniors.some((s) => s.lastLocation) ? `<h2>${seniors.length > 1 ? t('home_where_all') : t('home_where_one')}</h2>
    <div class="card" style="padding:0;overflow:hidden"><div id="familymap" style="height:300px"></div></div>` : ''}
    ${seniors.map((s) => {
      const st = s.status;
      return `
      <div class="card clickable" data-id="${s.id}">
        <div class="row">
          <span class="dot ${s.online ? 'on' : ''}" title="${s.online ? t('common_online') : t('home_offline')}"></span>
          <div class="grow">
            <b>${esc(s.name)}</b>
            <div class="muted" style="font-size:.9rem">
              ${s.paired ? `${t('common_seen', { when: ago(s.lastSeen) })}${st?.battery != null ? ` · 🔋 ${st.battery}%${st.charging ? ' ⚡' : ''}` : ''}` : t('home_not_paired')}
            </div>
          </div>
          ${s.pendingAlerts ? `<span class="badge">${s.pendingAlerts}</span>` : ''}
        </div>
      </div>`;
    }).join('')}
    <form id="addform" class="card row">
      <input name="name" type="text" placeholder="${t('home_add_placeholder')}" class="grow" required>
      <button class="btn primary">${t('home_add')}</button>
    </form>
    <div id="pushbox"></div>
    <p class="hint" style="text-align:center;margin-top:32px"><a href="${t('common_privacy_path')}">${t('common_privacy')}</a> · <a href="${t('common_delete_account_path')}">${t('home_delete_account')}</a>${state.me.admin ? ` · <a href="/admin">${t('home_admin')}</a>` : ''}</p>
    <p class="hint" style="text-align:center">${langSwitch()}</p>`;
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
    const fitAll = () => (points.length === 1 ? map.setView(points[0], 15) : map.fitBounds(points, { padding: [48, 48], maxZoom: 16 }));
    fitAll();
    // Si lo mueves o lo acercas, este botón (debajo del + y el −) vuelve a encuadrarlos a todos
    const FitControl = L.Control.extend({
      options: { position: "topleft" },
      onAdd() {
        const box = L.DomUtil.create("div", "leaflet-bar");
        const a = L.DomUtil.create("a", "map-fit", box);
        a.href = "#"; a.role = "button"; a.title = t("home_map_fit"); a.setAttribute("aria-label", t("home_map_fit")); a.textContent = "⤢";
        L.DomEvent.on(a, "click", (e) => { L.DomEvent.preventDefault(e); L.DomEvent.stopPropagation(e); fitAll(); });
        return box;
      },
    });
    map.addControl(new FitControl());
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
      <div class="grow"><b>${t('push_title')}</b><div class="muted" style="font-size:.9rem">${t('push_subtitle')}</div></div>
      <button class="btn primary" id="pushbtn">${t('push_enable')}</button>
    </div>`;
  box.querySelector('#pushbtn').onclick = () => setupPush(true);
}

async function setupPush(ask) {
  if (!('serviceWorker' in navigator) || !('PushManager' in window)) return;
  if (!ask && Notification.permission !== 'granted') return;
  try {
    if ((await Notification.requestPermission()) !== 'granted') return toast(t('push_denied'), true);
    const reg = await navigator.serviceWorker.register('/sw.js');
    await navigator.serviceWorker.ready;
    const sub = (await reg.pushManager.getSubscription()) ?? await reg.pushManager.subscribe({
      userVisibleOnly: true, applicationServerKey: b64ToBytes(state.meta.vapidPublicKey),
    });
    await sendSub(sub);
    if (ask) { toast(t('push_enabled')); const box = $('#pushbox'); if (box) box.innerHTML = ''; }
  } catch (err) { toast(t('push_failed', { error: err.message }), true); }
}
const sendSub = (sub) => api('POST', '/api/push/subscribe', sub.toJSON());
function b64ToBytes(b64) {
  const s = atob((b64 + '='.repeat((4 - (b64.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(s, (c) => c.charCodeAt(0));
}

// ---------------------------------------------------------------- Detalle
// La clave es la de la dirección (#/s/1/mapa) y no se traduce; el nombre, sí
const TABS = [
  ['mapa', t('tab_map')], ['avisos', t('tab_alerts')], ['contactos', t('tab_contacts')], ['llamadas', t('tab_calls')],
  ['ubicacion', t('tab_location')], ['apps', t('tab_apps')], ['sms', t('tab_sms')], ['ajustes', t('tab_settings')],
];

function renderDetail() {
  cleanup();
  const s = state.senior;
  setTitle(s.name, true);
  view.innerHTML = `
    ${planBanner(s)}
    <nav class="tabs" role="tablist">
      ${TABS.filter(([k]) => k !== 'sms' || s.role === 'owner').map(([k, label]) => `<button role="tab" data-tab="${k}" aria-selected="${state.tab === k}">${label}${k === 'avisos' && s.pendingAlerts ? ` <span class="badge">${s.pendingAlerts}</span>` : ''}</button>`).join('')}
    </nav>
    <section id="tab"></section>`;
  view.querySelectorAll('[data-tab]').forEach((b) => (b.onclick = () => (location.hash = `#/s/${s.id}/${b.dataset.tab}`)));
  const tab = $('#tab');
  ({ mapa: tabMap, avisos: tabAlerts, contactos: tabContacts, llamadas: tabCalls, ubicacion: tabLocation, apps: tabApps, sms: tabSms, ajustes: tabSettings })[state.tab]?.(tab);
}

const change = (fn) => { fn(state.draft); setDirty(true); };

// ---- Mes gratis y suscripción (server/src/billing.js)
// Aquí no se compra: la suscripción se contrata en la app de la familia (Google Play) y vale para toda la familia.
const premium = () => state.senior?.plan?.premium !== false;
const playUrl = () => `https://play.google.com/store/apps/details?id=${encodeURIComponent(state.meta?.billing?.packageName ?? '')}`;
const dayFmt = (ts) => new Date(ts).toLocaleDateString(LOCALE, { day: 'numeric', month: 'long' });
const subscribeHint = t('plan_subscribe_hint');

function planBanner(s) {
  const p = s.plan;
  if (!p?.billingEnabled) return '';
  if (p.status === 'free') {
    return `<div class="card plan urgent">${t('plan_free_ended')}
      <div class="row" style="margin-top:8px"><a class="btn primary small" href="${playUrl()}" target="_blank" rel="noopener">${t('plan_open_play')}</a><span class="muted grow">${subscribeHint}</span></div></div>`;
  }
  if (p.status === 'trial' && p.trialEndsAt && p.trialDaysLeft <= 7) {
    return `<div class="card plan">${t('plan_trial_left', { n: p.trialDaysLeft })} <span class="muted">${subscribeHint}</span></div>`;
  }
  return '';
}

/** En lugar de una opción de pago, cuando no hay plan. Lo que hubiera configurado se guarda y vuelve al suscribirse. */
function lockCard(title, text) {
  return `<div class="card lock"><b>🔒 ${title}</b><p class="hint" style="margin:6px 0 10px">${text}</p>
    <a class="btn small" href="${playUrl()}" target="_blank" rel="noopener">${t('plan_subscribe_android')}</a></div>`;
}

function subscriptionSection(s) {
  const p = s.plan;
  if (!p?.billingEnabled) return '';
  let body;
  if (p.status === 'premium') {
    const until = dayFmt(p.premiumUntil);
    body = `<b>${t('plan_active')}</b><p class="hint" style="margin:4px 0 0">${t('plan_active_text', { status: p.autoRenew ? t('plan_renews', { date: until }) : t('plan_cancelled', { date: until }) })}</p>`;
  } else if (p.status === 'trial') {
    body = p.trialEndsAt
      ? `<b>${t('plan_trial_days', { n: p.trialDaysLeft })}</b><p class="hint" style="margin:4px 0 0">${t('plan_trial_until', { date: dayFmt(p.trialEndsAt) })} ${subscribeHint}</p>`
      : `<b>${t('plan_trial')}</b><p class="hint" style="margin:4px 0 0">${t('plan_trial_starts')}</p>`;
  } else {
    body = `<b>${t('plan_none')}</b><p class="hint" style="margin:4px 0 8px">${t('plan_none_text')} ${subscribeHint}</p>
      <a class="btn primary small" href="${playUrl()}" target="_blank" rel="noopener">${t('plan_open_play')}</a>`;
  }
  return `<h2>${t('plan_title')}</h2><div class="card">${body}</div>`;
}

async function saveConfig() {
  try {
    await api('PUT', `/api/seniors/${state.senior.id}/config`, state.draft);
    await reloadSenior();
    setDirty(false);
    toast(state.senior.online ? t('common_saved_sent') : t('common_saved_later'));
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
  if (st.locationEnabled === false) return t('map_location_off');
  const fix = t('map_fix');
  if (st.locationPermission === 'none') return t('map_no_permission', { fix });
  if (st.locationPermission === 'foreground') {
    return t('map_foreground_only', { fix });
  }
  return null;
}

// ---- Trayectos (los parte el servidor, src/trips.js): en el mapa solo se ve, en rojo, el que se toque
const TRIP_COLOR = '#dc2626';
const TRIPS_PAGE = 15;
const tripClock = (ts) => new Date(ts).toLocaleTimeString(LOCALE, { hour: '2-digit', minute: '2-digit' });
const tripDay = (ts) => {
  const d = new Date(ts);
  const yesterday = new Date();
  yesterday.setDate(yesterday.getDate() - 1);
  if (d.toDateString() === new Date().toDateString()) return t('map_today');
  if (d.toDateString() === yesterday.toDateString()) return t('map_yesterday');
  const text = d.toLocaleDateString(LOCALE, { weekday: 'long', day: 'numeric', month: 'long' });
  return text[0].toUpperCase() + text.slice(1);
};
const tripKm = (m) => (m < 1000 ? t('common_m', { n: Math.round(m / 10) * 10 })
  : t('common_km', { n: (m / 1000).toLocaleString(LOCALE, { maximumFractionDigits: 1 }) }));
const tripDuration = (ms) => {
  const min = Math.max(1, Math.round(ms / 60_000));
  if (min < 60) return t('common_min', { n: min });
  return min % 60 ? t('common_h_min', { h: Math.floor(min / 60), m: min % 60 }) : t('common_h', { h: Math.floor(min / 60) });
};
/** "Sale de Casa", "Llega a Casa", "Casa → Parque"…; vacío si no sale ni llega a ninguna zona. */
const tripPlaces = (trip) => {
  if (trip.ongoing) return trip.from ? t('map_trip_ongoing_from', { place: esc(trip.from) }) : t('map_trip_ongoing');
  if (trip.from && trip.to) return `${esc(trip.from)} → ${esc(trip.to)}`;
  if (trip.from) return t('map_trip_leaves', { place: esc(trip.from) });
  if (trip.to) return t('map_trip_arrives', { place: esc(trip.to) });
  return '';
};

async function tabMap(el) {
  const s = state.senior;
  if (!s.paired) {
    el.innerHTML = `<div class="card empty">${t('map_pair_first', { href: `#/s/${s.id}/ajustes` })}</div>`;
    return;
  }
  const problem = locationProblem(s.status);
  el.innerHTML = `
    <div class="card row">
      <div class="grow" id="mapstatus"></div>
      <button class="btn primary" id="locate">${t('map_locate')}</button>
      <!-- Ir hasta donde está: la ruta en Google Maps desde donde estés (en el móvil abre la app de Maps) -->
      <a class="btn" id="directions" target="_blank" rel="noopener" hidden>${t('map_directions')}</a>
    </div>
    ${problem ? `<div class="card"><b class="warn">${esc(problem)}</b></div>` : ''}
    <div id="map" class="map"></div>
    ${premium() ? `<div class="card" id="trips"><b>${t('map_trips')}</b><p class="hint" style="margin:6px 0 0">${t('map_trips_loading')}</p></div>`
      : lockCard(t('map_trips'), t('map_trips_locked'))}
    <p class="hint">${t('map_mode_now', { mode: modeLabel(s.config.location), href: `#/s/${s.id}/ubicacion` })}</p>`;

  const map = newMap($('#map'));
  drawZones(map, s.config.location.zones);
  let marker = null, accuracy = null, first = true;
  let trips = [], shown = TRIPS_PAGE, picked = null, route = null; // picked = la hora de salida del que se ve

  // El trayecto elegido: la línea roja, un círculo blanco donde sale y uno rojo donde llega
  const drawRoute = (fit) => {
    route?.remove();
    route = null;
    const trip = trips.find((x) => x.start === picked);
    if (!trip) { picked = null; return; }
    const line = L.polyline(trip.path, { color: TRIP_COLOR, weight: 5, opacity: 0.85 });
    const ends = [L.circleMarker(trip.path[0], { radius: 7, color: TRIP_COLOR, weight: 3, fillColor: '#fff', fillOpacity: 1 })
      .bindTooltip(t('map_trip_leaves_at', { time: tripClock(trip.start) }))];
    if (!trip.ongoing) {
      ends.push(L.circleMarker(trip.path.at(-1), { radius: 7, color: TRIP_COLOR, weight: 3, fillColor: TRIP_COLOR, fillOpacity: 1 })
        .bindTooltip(t('map_trip_arrives_at', { time: tripClock(trip.end) })));
    }
    route = L.layerGroup([line, ...ends]).addTo(map);
    if (fit) map.fitBounds(line.getBounds(), { padding: [30, 30], maxZoom: 17 });
  };

  const renderTrips = () => {
    const box = $('#trips');
    if (!box) return;
    if (!trips.length) {
      box.innerHTML = `<b>${t('map_trips')}</b><p class="hint" style="margin:6px 0 0">${t('map_trips_empty', { days: s.config.location.retentionDays })}</p>`;
      return;
    }
    let day = null;
    const rows = trips.slice(0, shown).map((trip) => {
      const d = tripDay(trip.start);
      const head = d === day ? '' : `<div class="tripday">${d}</div>`;
      day = d;
      const when = trip.ongoing ? t('map_trip_since', { time: tripClock(trip.start) }) : `${tripClock(trip.start)} – ${tripClock(trip.end)}`;
      const places = tripPlaces(trip);
      return `${head}<button class="trip ${trip.start === picked ? 'on' : ''}" data-start="${trip.start}">
          <span class="grow"><b>${when}</b>${places ? `<br><span class="muted">${places}</span>` : ''}</span>
          <span class="muted">${tripDuration((trip.ongoing ? Date.now() : trip.end) - trip.start)} · ${tripKm(trip.distance)}</span>
        </button>`;
    }).join('');
    box.innerHTML = `<b>${t('map_trips')}</b>
      <p class="hint" style="margin:4px 0 8px">${t('map_trips_hint')}</p>
      ${rows}
      ${trips.length > shown ? `<button class="btn small" id="moretrips" style="margin-top:8px">${t('map_trips_more', { n: trips.length - shown })}</button>` : ''}`;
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
        <b>${state.senior.online ? t('common_online') : t('common_seen', { when: ago(state.senior.lastSeen) })}</b>
        ${st?.battery != null ? `<span class="pill">🔋 ${st.battery}%${st.charging ? ' ⚡' : ''}</span>` : ''}
      </div>
      <div class="muted" style="font-size:.9rem">${last ? `${t('map_last_position', { when: ago(last.ts) })}${last.accuracy ? ` · ±${t('common_m', { n: Math.round(last.accuracy) })}` : ''}` : t('map_no_positions')}</div>`;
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
      toast(r.live || r.pushed ? t('map_locating') : t('map_locate_later'));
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
    off: t('location_mode_off'),
    continuous: t('location_mode_continuous_label', { n: loc.continuousSeconds }),
    interval: t('location_mode_interval_label', { n: loc.intervalMinutes }),
    zone: t('location_mode_zone'),
  }[loc.mode];
}

// ---- Sus SMS (solo el titular: src/sms.js). Mientras se ve, se actualiza cada 10 s
// Puede acabar la frase («es 482913.»), pero no ser parte de un número más largo («1.234,56», «10:30», «28/11»)
const SMS_CODE = /(?<![\d.,/:])\d{4,8}(?!\d|[.,/:]\d)/;

async function tabSms(el) {
  const s = state.senior;
  if (s.role !== 'owner') {
    el.innerHTML = `<div class="card empty">${t('sms_owner_only')}</div>`;
    return;
  }
  const render = (info) => {
    if (!info.share) {
      el.innerHTML = `
        <div class="card stack">
          <b>${t('sms_intro_title')}</b>
          <p style="margin:0">${t('sms_intro')}</p>
          <p class="hint" style="margin:0">${t('sms_intro_hint')}</p>
          <div><button class="btn primary" id="smson">${t('sms_enable')}</button></div>
        </div>`;
      $('#smson').onclick = async () => {
        if (!confirm(t('sms_confirm_enable', { name: s.name }))) return;
        try { await api('POST', `/api/seniors/${s.id}/sms/share`, { on: true }); await load(); } catch (err) { toast(err.message, true); }
      };
      return;
    }
    const problem = info.allowed === false ? t('sms_no_permission')
      : info.allowed == null ? t('sms_old_phone') : '';
    el.innerHTML = `
      ${problem ? `<div class="card"><b class="warn">${esc(problem)}</b></div>` : ''}
      <p class="hint">${t('sms_hint')}</p>
      ${info.messages.length ? '' : `<div class="card empty">${t('sms_empty')}</div>`}
      ${info.messages.map((m) => {
        const code = m.body.match(SMS_CODE)?.[0];
        return `
        <div class="card">
          <div class="row" style="gap:8px"><b class="grow">${esc(m.sender)}</b><span class="muted" style="font-size:.88rem">${timeFmt(m.ts)}</span></div>
          <div style="margin:6px 0;white-space:pre-wrap">${esc(m.body)}</div>
          <div class="row" style="gap:8px">
            ${code ? `<button class="btn small primary" data-copy="${code}">${t('sms_copy', { code })}</button>` : ''}
            <button class="btn small" data-delsms="${m.id}" style="margin-left:auto">${t('common_delete')}</button>
          </div>
        </div>`;
      }).join('')}
      <button class="btn danger" id="smsoff" style="margin-top:8px">${t('sms_disable')}</button>`;
    el.querySelectorAll('[data-copy]').forEach((b) => {
      b.onclick = async () => {
        try { await navigator.clipboard.writeText(b.dataset.copy); toast(t('sms_copied', { code: b.dataset.copy })); } catch { toast(t('sms_copy_failed'), true); }
      };
    });
    el.querySelectorAll('[data-delsms]').forEach((b) => {
      b.onclick = async () => { await api('DELETE', `/api/seniors/${s.id}/sms/${b.dataset.delsms}`).catch(() => {}); await load(); };
    });
    $('#smsoff').onclick = async () => {
      if (!confirm(t('sms_confirm_disable'))) return;
      try { await api('POST', `/api/seniors/${s.id}/sms/share`, { on: false }); await load(); } catch (err) { toast(err.message, true); }
    };
  };
  const load = async () => render(await api('GET', `/api/seniors/${s.id}/sms`));
  await load();
  state.poll = setInterval(() => load().catch(() => {}), 10_000);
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
      ${alerts.some((a) => !a.acknowledged) ? `<button class="btn" id="ack">${t('alerts_ack_all')}</button>` : ''}
      ${seen ? `<button class="btn danger" id="clear">${t('alerts_clear_seen', { n: seen })}</button>` : ''}
    </div>
    ${alerts.length ? '' : `<div class="card empty">${t('alerts_empty')}</div>`}
    ${alerts.map((a) => `
      <div class="card alert ${a.acknowledged ? '' : 'unread'}">
        <span class="ico">${icons[a.type] ?? '🔔'}</span>
        <div class="grow">
          <div>${esc(a.message)}</div>
          <div class="muted" style="font-size:.88rem">${timeFmt(a.ts)}
            ${a.lat != null ? ` · <a href="https://www.google.com/maps?q=${a.lat},${a.lng}" target="_blank" rel="noopener">${t('alerts_view_maps')}</a>` : ''}</div>
        </div>
        <button class="btn small" data-del="${a.id}" title="${t('alerts_delete_title')}" style="margin-left:auto;flex:none">${t('common_delete')}</button>
      </div>`).join('')}`;
  // Tras cambiar algo: el contador de la pestaña (avisos sin ver) y la lista
  const done = async () => { await reloadSenior(); renderDetail(); };
  const ack = $('#ack');
  if (ack) ack.onclick = async () => { await api('POST', `/api/seniors/${s.id}/alerts/ack`); await done(); };
  const clear = $('#clear');
  if (clear) {
    clear.onclick = async () => {
      if (!confirm(t('alerts_confirm_clear', { n: seen }))) return;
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
    <p class="hint">${t('contacts_hint')}</p>
    ${c.contacts.length ? '' : `<div class="card empty">${t('contacts_empty')}</div>`}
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
          <label class="btn small">${t('common_photo')}<input type="file" accept="image/*" data-act="photo" data-i="${i}" hidden></label>
          <button class="btn small" data-act="edit" data-i="${i}">${t('contacts_edit')}</button>
          ${c.sosContactId === x.id ? '' : `<button class="btn small" data-act="sos" data-i="${i}">${t('contacts_use_sos')}</button>`}
          <button class="btn small danger" data-act="del" data-i="${i}">${t('common_remove')}</button>
        </div>
      </div>`).join('')}
    <form id="cform" class="card">
      <h2 id="cformtitle">${t('contacts_add_title')}</h2>
      <input type="hidden" name="index" value="-1">
      <label class="field"><span>${t('contacts_name_label')}</span><input name="name" type="text" maxlength="40" required></label>
      <label class="field"><span>${t('contacts_phone')}</span><input name="phone" type="tel" required placeholder="${esc(phonePlaceholder())}"></label>
      <label class="check"><input type="checkbox" name="whatsapp"><span>${t('contacts_whatsapp')}<small>${t('contacts_whatsapp_hint')}</small></span></label>
      <div class="row"><button class="btn primary">${t('contacts_save')}</button><button type="button" class="btn ghost" id="ccancel" hidden>${t('common_cancel')}</button></div>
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
          if (!confirm(t('contacts_confirm_remove', { name: list[i].name }))) return;
          change((d) => { const [gone] = d.contacts.splice(i, 1); if (d.sosContactId === gone.id) d.sosContactId = d.contacts[0]?.id ?? null; });
          break;
        case 'edit': {
          const f = $('#cform');
          f.index.value = i; f.name.value = list[i].name; f.phone.value = list[i].phone; f.whatsapp.checked = list[i].whatsapp;
          $('#cformtitle').textContent = t('contacts_edit_title', { name: list[i].name });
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
    if (i < 0 && state.draft.contacts.length >= 12) return toast(t('contacts_max'), true);
    change((d) => {
      if (i >= 0) Object.assign(d.contacts[i], data);
      else d.contacts.push({ id: uid(), photo: null, ...data });
      if (!d.sosContactId) d.sosContactId = d.contacts[0].id;
    });
    tabContacts(el);
  };
}

// «Su agenda»: los contactos guardados en su móvil que aún no están en el inicio, para pasarlos con un clic
const BOOK_SHOWN = 100; // los de su agenda que se pintan de una vez; «Ver más» pinta otros tantos
const fold = (s) => String(s ?? '').normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase().trim();
// ---- Países (src/countries.js): para elegir el suyo, con los nombres en el idioma del panel
let COUNTRY_LIST = null;
const loadCountries = async () => (COUNTRY_LIST ??= await api('GET', '/api/countries').catch(() => null));
loadCountries();
const regionNames = (() => { try { return new Intl.DisplayNames([LOCALE, 'en'], { type: 'region' }); } catch { return null; } })();
const countryName = (code) => regionNames?.of(code) ?? code;
const countryOf = (code) => COUNTRY_LIST?.find((c) => c.code === code) ?? null;
/** Un teléfono de ejemplo con su prefijo, para los campos de número. */
const phonePlaceholder = () => { const c = countryOf(state.draft?.country); return c ? `+${c.dial} …` : '+34 600 000 000'; };

// Igual que phoneKey de src/util.js (y Phone.matchKey en Android): el mismo teléfono con o sin prefijo, en cualquier país
const TWO_DIGIT_CODES = new Set(['20', '27', '30', '31', '32', '33', '34', '36', '39', '40', '41', '43', '44', '45', '46', '47',
  '48', '49', '51', '52', '53', '54', '55', '56', '57', '58', '60', '61', '62', '63', '64', '65', '66', '81', '82', '84', '86',
  '90', '91', '92', '93', '94', '95', '98']);
const phoneKey = (n) => {
  const raw = String(n ?? '').trim();
  let d = raw.replace(/\D/g, '');
  if (d.length < 3) return null;
  const intl = raw.startsWith('+') ? d : d.startsWith('00') ? d.slice(2) : null;
  if (intl) d = intl.slice('17'.includes(intl[0]) ? 1 : TWO_DIGIT_CODES.has(intl.slice(0, 2)) ? 2 : 3);
  const national = d.length >= 7 ? d.replace(/^0+/, '') : d;
  return national.length < 3 ? null : national.slice(-9);
};

function renderBook(el, query = '', limit = BOOK_SHOWN) {
  const box = $('#book', el);
  if (!box) return;
  const s = state.senior;
  const book = s.phoneBook;
  let body;
  if (!book && s.status?.contactsAllowed === false) {
    body = `<p class="hint">${t('contacts_book_no_permission')}</p>`;
  } else if (!book && outdatedPhone('1.0.2')) {
    body = `<p class="hint warn">${t('contacts_book_old', { update: updatePhoneHint(outdatedPhone('1.0.2')) })}</p>`;
  } else if (!book) {
    body = `<p class="hint">${t('contacts_book_waiting')}</p>`;
  } else if (!book.length) {
    body = `<p class="hint">${t('contacts_book_none')}</p>`;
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
      <p class="hint">${t('contacts_book_intro', { n: book.length, when: esc(ago(s.phoneBookAt)) })}</p>
      ${pending.length > 8 ? `<label class="field"><span>${t('contacts_book_search')}</span><input id="bookq" type="search" maxlength="40" value="${esc(query)}"></label>` : ''}
      ${!pending.length ? `<p class="hint">${t('contacts_book_all_done')}</p>` : !shown.length ? `<p class="hint">${t('contacts_book_no_match')}</p>` : ''}
      <div id="booklist">
        ${shown.slice(0, limit).map((e, i) => `
          <div class="contact" style="margin-top:10px;flex-wrap:wrap">
            ${avatar(e)}
            <div class="grow"><b>${esc(e.name)}</b><div class="muted">${e.numbers.map(esc).join(' · ')}${!e.photo && e.hasPhoto ? ` · ${t('contacts_book_with_photo')}` : ''}</div></div>
            ${e.numbers.map((n, j) => `<button class="btn small" data-book="${i}" data-num="${j}" ${full ? 'disabled' : ''}>${e.numbers.length > 1 ? `＋ ${esc(n)}` : t('contacts_book_to_home')}</button>`).join('')}
            ${e.key && writable ? `<label class="btn small">${t('common_photo')}<input type="file" accept="image/*" data-bookphoto="${i}" hidden></label>` : ''}
            <button class="btn small" data-hide="${i}">${t('contacts_book_hide')}</button>
            ${e.key && writable ? `<button class="btn small danger" data-delbook="${i}">${t('common_delete')}</button>` : ''}
          </div>`).join('')}
      </div>
      ${shown.length > limit ? `<button class="btn" id="bookmore" style="margin-top:12px;width:100%">${t('contacts_book_more', { n: shown.length - limit })}</button>` : ''}
      ${hiddenEntries.length ? `
        <h3 style="margin:18px 0 4px">${t('contacts_book_hidden_title', { n: hiddenEntries.length })}</h3>
        <p class="hint" style="margin-top:0">${t('contacts_book_hidden_hint')}</p>
        ${hiddenEntries.map((e, i) => `
          <div class="contact" style="margin-top:8px">
            ${avatar(e)}
            <div class="grow"><b>${esc(e.name)}</b><div class="muted">${e.numbers.map(esc).join(' · ')}</div></div>
            <button class="btn small" data-show="${i}">${t('contacts_book_show')}</button>
          </div>`).join('')}` : ''}`;

    // Mensaje después de una orden a su móvil
    const sent = (r, live, later) => toast(r.needsUpdate ? t('contacts_book_needs_update') : r.live ? live : later);

    box.onclick = async (ev) => {
      if (ev.target.closest('#bookmore')) { renderBook(el, query, limit + BOOK_SHOWN); return; }
      const hide = ev.target.closest('[data-hide]');
      if (hide) {
        const e = shown[Number(hide.dataset.hide)];
        change((d) => { d.hiddenContacts = [...new Set([...(d.hiddenContacts ?? []), ...e.numbers.map(phoneKey).filter(Boolean)])]; });
        toast(t('contacts_book_hidden_toast', { name: e.name }));
        renderBook(el, query, limit);
        return;
      }
      const show = ev.target.closest('[data-show]');
      if (show) {
        const keys = new Set(hiddenEntries[Number(show.dataset.show)].numbers.map(phoneKey));
        change((d) => { d.hiddenContacts = (d.hiddenContacts ?? []).filter((k) => !keys.has(k)); });
        renderBook(el, query, limit);
        return;
      }
      const del = ev.target.closest('[data-delbook]');
      if (del) {
        // Borrar de la agenda de su móvil (no de los contactos del inicio)
        const e = shown[Number(del.dataset.delbook)];
        if (!confirm(t('contacts_book_confirm_delete', { name: e.name }))) return;
        try {
          const r = await api('POST', `/api/seniors/${s.id}/phonebook/delete`, { key: e.key });
          sent(r, t('contacts_book_deleted', { name: e.name }), t('contacts_book_delete_later'));
          await reloadSenior();
          renderBook(el, query, limit);
        } catch (err) { toast(err.message, true); }
        return;
      }
      const b = ev.target.closest('[data-book]');
      if (!b) return;
      const e = shown[Number(b.dataset.book)];
      // Rellena el formulario de arriba: se revisa el nombre (corto) y se guarda; luego, la foto
      const f = $('#cform');
      f.index.value = -1; f.name.value = e.name.slice(0, 40); f.phone.value = e.numbers[Number(b.dataset.num)]; f.whatsapp.checked = false;
      $('#cformtitle').textContent = t('contacts_add_named', { name: e.name });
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
        sent(r, t('contacts_book_photo_set', { name: e.name }), t('contacts_book_photo_later'));
        await reloadSenior();
        renderBook(el, query, limit);
      } catch (err) { toast(err.message, true); }
    };
  }
  box.innerHTML = `<h2>${t('contacts_book_title')}</h2>${body}`;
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
      canvas.toBlob((b) => (b ? resolve(b) : reject(new Error(t('common_photo_process_error')))), 'image/jpeg', 0.85);
      URL.revokeObjectURL(img.src);
    };
    img.onerror = () => reject(new Error(t('common_photo_read_error')));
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
const clock = (ms) => new Date(ms).toLocaleTimeString(LOCALE, { hour: '2-digit', minute: '2-digit' });
function quietLine(q) {
  const manualAlive = q.manual && (q.manualUntil == null || q.manualUntil > Date.now());
  if (quietActive(q)) {
    if (manualAlive) return q.manualUntil ? t('calls_quiet_on_until', { time: clock(q.manualUntil) }) : t('calls_quiet_on_manual');
    return t('calls_quiet_on_schedule', { time: q.to });
  }
  if (manualAlive && q.manual === 'off') return q.manualUntil ? t('calls_quiet_skipped_until', { time: clock(q.manualUntil) }) : t('calls_quiet_skipped');
  return q.scheduled ? t('calls_quiet_off_schedule', { from: q.from, to: q.to }) : t('calls_quiet_off');
}

// ---- Registro de llamadas (lo manda su móvil al acabar cada una)
const CALL_RESULTS = {
  answered: ['📞', t('calls_result_answered')], missed: ['❗', t('calls_result_missed')], rejected: ['↩️', t('calls_result_rejected')],
  silenced: ['🔕', t('calls_result_silenced')], blocked: ['🚫', t('calls_result_blocked')],
};
const CALL_REASONS = { blocked_number: t('calls_reason_blocked_number'), unknown: t('calls_reason_unknown'), quiet: t('calls_quiet_title') };
const durFmt = (s) => (s < 60 ? t('common_s', { n: s })
  : s % 60 ? t('common_min_s', { m: Math.floor(s / 60), s: s % 60 }) : t('common_min', { n: Math.floor(s / 60) }));

function callRow(r) {
  const [icon, label] = r.direction === 'out' ? ['↗️', r.result === 'answered' ? t('calls_out_answered') : t('calls_out_unanswered')] : (CALL_RESULTS[r.result] ?? ['📞', r.result]);
  const who = r.name ? `<b>${esc(r.name)}</b> <span class="muted">${esc(r.number)}</span>` : `<b>${r.number ? esc(r.number) : t('calls_hidden_number')}</b>`;
  const detail = [label + (r.reason ? ` (${CALL_REASONS[r.reason] ?? r.reason})` : ''), r.duration ? durFmt(r.duration) : null, timeFmt(r.ts)].filter(Boolean).join(' · ');
  const btn = (list, text) => `<button class="btn small" data-num="${esc(r.number)}" data-list="${list}">${text}</button>`;
  const actions = !r.number || r.known === 'family' ? '' : [
    r.list === 'blocked' ? btn('', t('calls_unblock')) : btn('blocked', t('calls_block_btn')),
    r.list === 'allowed' ? btn('', t('calls_unallow')) : r.list !== 'blocked' && !r.known ? btn('allowed', t('calls_allow_always')) : '',
    !r.known ? `<a class="btn small" href="https://www.google.com/search?q=${encodeURIComponent(r.number)}" target="_blank" rel="noopener noreferrer">${t('calls_who_is')}</a>` : '',
  ].join('');
  return `<div class="stack" style="gap:4px;padding:8px 0;border-bottom:1px solid var(--line, #e5e5e5)">
    <div class="row"><span>${icon}</span><span class="grow">${who}</span>${r.list === 'blocked' ? `<span class="pill bad">${t('calls_blocked_pill')}</span>` : r.list === 'allowed' ? `<span class="pill good">${t('calls_allowed_pill')}</span>` : ''}</div>
    <div class="muted">${esc(detail)}</div>
    ${r.hints.length ? `<div class="row" style="gap:6px;flex-wrap:wrap">${r.hints.map((h) => `<span class="pill bad">⚠️ ${esc(h)}</span>`).join('')}</div>` : ''}
    ${actions ? `<div class="row" style="gap:6px;flex-wrap:wrap">${actions}</div>` : ''}
  </div>`;
}

async function renderCallLog(el) {
  const box = $('#calllog', el);
  if (!box) return;
  const old = outdatedPhone('1.0.5');
  if (old) { box.innerHTML = `<p class="hint">${t('calls_log_old', { update: updatePhoneHint(old) })}</p>`; return; }
  let rows;
  try { rows = await api('GET', `/api/seniors/${state.senior.id}/calls?days=7`); }
  catch (err) { box.innerHTML = `<p class="hint">${esc(err.message)}</p>`; return; }
  if (!box.isConnected) return;
  // Por número: el mismo pesado llamando tres veces es uno
  const suspects = new Set(rows.filter((r) => r.suspect && r.list !== 'blocked').map((r) => r.number || 'oculto')).size;
  box.innerHTML = !rows.length
    ? `<p class="hint">${t('calls_log_empty')}</p>`
    : `${suspects ? `<p class="hint">⚠️ ${t('calls_suspects', { n: suspects })}</p>` : ''}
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
    toast(list === 'blocked' ? t('calls_blocked_toast') : list === 'allowed' ? t('calls_allowed_toast') : t('calls_removed_toast'));
    tabCalls(el);
  } catch (err) { toast(err.message, true); }
}

/** «No molestar» a mano: también al momento. */
async function setQuiet(manual, minutes, el) {
  try {
    const r = await api('POST', `/api/seniors/${state.senior.id}/quiet`, { manual, minutes });
    for (const cfg of [state.senior.config, state.draft]) Object.assign(cfg.quiet, { manual: r.quiet.manual, manualUntil: r.quiet.manualUntil });
    toast(state.senior.online ? t('calls_quiet_done') : t('calls_quiet_done_later'));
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
    ${list.length ? list.map((n) => `<span class="pill">${esc(n)} <button class="btn small" data-num="${esc(n)}" data-list="" title="${t('common_remove')}">✕</button></span>`).join('') : `<span class="muted">${t('calls_none')}</span>`}</div>`;
  const DAYS = t('calls_days').split(' ');
  el.innerHTML = `
    <h2>${t('calls_log_title')}</h2>
    <p class="hint">${t('calls_log_hint')}</p>
    <div id="calllog"><p class="hint">${t('common_loading')}</p></div>

    <h2>${t('calls_quiet_title')}</h2>
    <p class="hint">${t('calls_quiet_hint')}</p>
    <div class="card stack">
      <b>${quietLine(q)}</b>
      <div class="row" style="gap:6px;flex-wrap:wrap">
        <select id="quietfor"><option value="60">${t('calls_for_1h')}</option><option value="120">${t('calls_for_2h')}</option><option value="240">${t('calls_for_4h')}</option><option value="0">${t('calls_for_until')}</option></select>
        <button class="btn primary small" id="quieton">${t('calls_quiet_on_now')}</button>
        ${quietActive(q) ? `<button class="btn small" id="quietoff">${t('calls_quiet_off_now')}</button>` : ''}
      </div>
      <label class="check"><input type="checkbox" id="qsch" ${q.scheduled ? 'checked' : ''}><span>${t('calls_quiet_schedule')}<small>${t('calls_quiet_schedule_hint')}</small></span></label>
      <div class="row" style="gap:12px;flex-wrap:wrap">
        <label class="field"><span>${t('calls_from')}</span><input type="time" id="qfrom" value="${esc(q.from)}"></label>
        <label class="field"><span>${t('calls_to')}</span><input type="time" id="qto" value="${esc(q.to)}"></label>
      </div>
      <div class="row" style="gap:10px;flex-wrap:wrap">${DAYS.map((d, i) => `<label class="row" style="gap:4px"><input type="checkbox" data-day="${i + 1}" ${q.days.includes(i + 1) ? 'checked' : ''}>${d}</label>`).join('')}</div>
      ${st?.dndAccess === false ? `<p class="hint" style="margin:0">${t('calls_dnd_missing')}</p>` : ''}
      ${outdatedPhone('1.0.5') ? `<p class="hint" style="margin:0">${updatePhoneHint(outdatedPhone('1.0.5'))}</p>` : ''}
    </div>

    <h2>${t('calls_who_title')}</h2>
    <p class="hint">${t('calls_who_hint')}</p>
    ${opt('all', t('calls_filter_all'), t('calls_filter_all_desc'))}
    ${opt('silence_unknown', t('calls_filter_silence'), t('calls_filter_silence_desc'))}
    ${opt('block_unknown', t('calls_filter_block'), t('calls_filter_block_desc'))}
    <div class="card">
      <label class="check"><input type="checkbox" id="rep" ${c.allowRepeated ? 'checked' : ''}>
        <span>${t('calls_repeat')}<small>${t('calls_repeat_hint')}</small></span></label>
    </div>

    <h2>${t('calls_numbers_title')}</h2>
    <p class="hint">${t('calls_numbers_hint')}</p>
    <div class="card stack" id="numbers">
      ${numList(t('calls_blocked_list'), c.blockedNumbers)}
      ${numList(t('calls_allowed_list'), c.allowedNumbers)}
      <form id="numform" class="row" style="gap:6px;flex-wrap:wrap">
        <input name="num" type="tel" placeholder="${t('calls_number_placeholder')}" class="grow" required maxlength="30">
        <button class="btn" value="blocked">${t('calls_block')}</button><button class="btn" value="allowed">${t('calls_allow')}</button>
      </form>
    </div>

    <h2>${t('calls_autoanswer_title')}</h2>
    ${premium() ? `<p class="hint">${t('calls_autoanswer_hint')}</p>
    <div class="card">
      <label class="field"><span>${t('calls_autoanswer_label')}</span>
        <select id="autoans">
          <option value="0" ${!c.autoAnswerOnCall ? 'selected' : ''}>${t('calls_autoanswer_never')}</option>
          ${[2, 3, 4, 5].map((n) => `<option value="${n}" ${c.autoAnswerOnCall === n ? 'selected' : ''}>${t('calls_autoanswer_option', { n, prev: n - 1, ordinal: true })}</option>`).join('')}
        </select>
      </label>
    </div>` : `${lockCard(t('calls_autoanswer_locked_title'), t('calls_autoanswer_locked_text'))}
    <h2>${t('calls_ring_title')}</h2>
    ${lockCard(t('calls_ring_locked_title'), t('calls_ring_locked_text'))}`}`;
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
    <h2>${t('calls_ring_title')}</h2>
    <p class="hint">${t('calls_ring_hint')}</p>
    ${st?.ringtoneAllowed === false && c.ringtone !== 'system' ? `<div class="card" style="border:2px solid #c62828">${t('calls_ring_permission')}</div>` : ''}
    ${tones.map((tone) => `
      <label class="option"><input type="radio" name="ring" value="${tone.id}" ${c.ringtone === tone.id ? 'checked' : ''}>
        <span style="flex:1"><b>${esc(tone.name)}</b><small>${esc(tone.description)}</small></span>
        ${tone.id === 'system' ? '' : `<button type="button" class="btn small" data-play="${tone.id}">${t('calls_ring_listen')}</button>`}</label>`).join('')}
    <div class="card">
      <label class="check"><input type="checkbox" id="ringmax" ${c.ringMax ? 'checked' : ''}><span>${t('calls_ring_max')}<small>${t('calls_ring_max_hint')}</small></span></label>
      <button type="button" class="btn" id="ringtest">${t('calls_ring_test')}</button>
      <p class="hint" style="margin:6px 0 0">${t('calls_ring_test_hint')}</p>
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
    if (state.dirty) return toast(t('calls_ring_save_first'), true);
    try {
      const r = await api('POST', `/api/seniors/${state.senior.id}/ring-test`);
      toast(r.live || r.pushed ? t('calls_ring_ringing') : t('calls_ring_offline'), !(r.live || r.pushed));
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
    <h2>${t('location_when_title')}</h2>
    ${opt('zone', t('location_mode_zone'), t('location_zone_desc'),
      paid ? `<label class="field" style="margin-top:10px"><span>${t('location_outside_seconds')}</span><input type="number" id="outside" min="15" max="600" value="${l.outsideZoneSeconds}"></label>`
        : `<p class="hint" style="margin:8px 0 0">${t('location_zone_locked')}</p>`,
      !paid)}
    ${opt('interval', t('location_mode_interval'), t('location_interval_desc'),
      `<label class="field" style="margin-top:10px"><span>${t('location_every_minutes')}</span><input type="number" id="interval" min="1" max="240" value="${l.intervalMinutes}"></label>`)}
    ${opt('continuous', t('location_mode_continuous'), t('location_continuous_desc'),
      `<label class="field" style="margin-top:10px"><span>${t('location_every_seconds')}</span><input type="number" id="cont" min="10" max="300" value="${l.continuousSeconds}"></label>`)}
    ${opt('off', t('location_mode_off'), t('location_off_desc'))}

    <h2>${t('location_zones_title')}</h2>
    ${paid ? `<p class="hint">${t('location_zones_hint')}</p>
    <div id="zmap" class="map small"></div>
    <div id="zlist"></div>` : lockCard(t('location_zones_title'), `${t('location_zones_locked')}${l.zones.length ? ` ${t('location_zones_saved', { n: l.zones.length })}` : ''}`)}

    <h2>${t('common_privacy')}</h2>
    <label class="field"><span>${t('location_retention')}</span>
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
        <div class="grow"><b>${esc(z.name)}</b><div class="muted" style="font-size:.9rem">${t('location_zone_radius', { n: z.radius })}</div></div>
        <input type="number" min="100" max="20000" step="50" value="${z.radius}" data-r="${i}" style="width:110px" aria-label="${t('location_radius_aria')}">
        <button class="btn small danger" data-z="${i}">${t('common_remove')}</button>
      </div>`).join('') || `<div class="card empty">${t('location_zones_empty')}</div>`;
    el.querySelectorAll('[data-z]').forEach((b) => (b.onclick = () => { change((d) => d.location.zones.splice(Number(b.dataset.z), 1)); renderZones(); }));
    el.querySelectorAll('[data-r]').forEach((inp) => (inp.onchange = () => {
      change((d) => (d.location.zones[Number(inp.dataset.r)].radius = Math.max(100, Number(inp.value)))); renderZones();
    }));
  };
  map.on('click', (e) => {
    const name = prompt(t('location_zone_prompt'), l.zones.length ? '' : t('location_zone_default'));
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
    const name = prompt(t('apps_folder_prompt'))?.trim().slice(0, 30);
    if (!name) return null;
    const id = uid();
    const order = [...now().map((x) => x.key), FOLDER + id];
    change((d) => { ensure(d); d.appFolders.push({ id, name, apps: [] }); d.appOrder = order; });
    if (thenPut) putInFolder(thenPut, id);
    else toast(t('apps_folder_created'));
    return id;
  };
  const renameFolder = (id) => {
    const f = state.draft.appFolders.find((x) => x.id === id);
    const name = prompt(t('apps_folder_rename_prompt'), f.name)?.trim().slice(0, 30);
    if (name) change(() => { f.name = name; });
  };
  const deleteFolder = (id) => {
    const f = folders.find((x) => x.folder.id === id);
    if (!confirm(t('apps_folder_confirm_delete', { name: f.folder.name }))) return false;
    const order = now().flatMap((x) => (x.folder?.id === id ? x.apps : [x.key]));
    change((d) => { d.appFolders = d.appFolders.filter((x) => x.id !== id); d.appOrder = order; });
    return true;
  };
  const uninstall = async (pkg) => {
    if (!confirm(t('apps_confirm_uninstall', { name: label(pkg) }))) return;
    try {
      const r = await api('POST', `/api/seniors/${s.id}/uninstall`, { pkg });
      toast(r.needsUpdate ? t('apps_uninstall_needs_update')
        : r.live ? t('apps_uninstall_live') : t('apps_uninstall_later'));
    } catch (err) { toast(err.message, true); }
  };

  const appTile = (pkg) => `<button type="button" class="apptile" data-key="${esc(pkg)}" data-pkg="${esc(pkg)}" title="${esc(label(pkg))}">
      ${appIconHtml(s, byPkg.get(pkg), label(pkg))}<span class="applabel">${esc(label(pkg))}</span></button>`;
  const folderTile = (x) => `<button type="button" class="apptile folder${x.folder.id === openFolderId ? ' open' : ''}" data-key="${esc(x.key)}" data-folder="${esc(x.folder.id)}" title="${t('apps_folder_title', { name: esc(x.folder.name) })}">
      <span class="appicon foldericon">${x.apps.slice(0, 4).map((p) => appIconHtml(s, byPkg.get(p), label(p))).join('')}</span>
      <span class="applabel">${esc(x.folder.name)}</span></button>`;
  const withoutIcons = apps.length && apps.every((a) => !a.icon);

  // Hasta la 1.0.3 su móvil no conoce el orden ni las carpetas (ni desinstalar), y la 1.0.1 a veces no mandaba la lista
  const old = outdatedPhone('1.0.3');
  el.innerHTML = `
    <p class="hint">${t('apps_hint')}</p>
    ${old ? `<div class="card"><p class="warn" style="margin:0">${apps.length
      ? t('apps_old_with_apps')
      : t('apps_old_no_apps')} ${updatePhoneHint(old)}</p></div>` : ''}
    ${apps.length ? `
    <div class="row" style="margin-bottom:12px">
      <button class="btn small" id="newfolder">${t('apps_new_folder')}</button>
      <button class="btn small" id="appsall" ${blocked.size ? '' : 'disabled'}>${t('apps_show_all')}</button>
      <span class="muted grow" style="text-align:right">${t('apps_visible_count', { shown: visible.length, total: apps.length })}${folders.length ? ` · ${t('apps_folders_count', { n: folders.length })}` : ''}</span>
    </div>
    ${withoutIcons ? `<p class="hint">${t('apps_icons_hint')} ${outdatedPhone('1.0.8') ? updatePhoneHint(outdatedPhone('1.0.8')) : t('apps_icons_soon')}</p>` : ''}
    <div class="card">
      ${slots.length ? `<div class="${phoneGrid(slots.filter((x) => !x.folder || x.apps.length).length)}" id="appgrid">${slots.map((x) => (x.pkg ? appTile(x.pkg) : folderTile(x))).join('')}</div>`
        : `<p class="hint">${t('apps_all_hidden')}</p>`}
    </div>
    ${open ? `
    <div class="card" id="folderbox">
      <div class="row" style="gap:6px;margin-bottom:8px">
        <b class="grow">📁 ${esc(open.folder.name)} <small class="muted">${open.apps.length ? t('apps_count', { n: open.apps.length }) : t('apps_folder_empty')}</small></b>
        <button class="btn small" id="renamefolder">${t('apps_folder_rename')}</button>
        <button class="btn small danger" id="delfolder">${t('apps_folder_delete')}</button>
        <button class="btn small" id="closefolder">${t('common_close')}</button>
      </div>
      ${open.apps.length ? `<div class="${phoneGrid(open.apps.length)}" id="foldergrid">${open.apps.map(appTile).join('')}</div>`
        : `<p class="hint">${t('apps_folder_drag_hint')}</p>`}
    </div>` : ''}
    ${hidden.length ? `
    <div class="card">
      <h2>${t('apps_hidden_title', { n: hidden.length })}</h2>
      <p class="hint">${t('apps_hidden_hint')}</p>
      <div class="appgrid hiddenapps">${hidden.map((a) => `<button type="button" class="apptile" data-show="${esc(a.pkg)}" title="${t('apps_show_again')}">
        ${appIconHtml(s, a, a.label)}<span class="applabel">${esc(a.label)}</span></button>`).join('')}</div>
    </div>` : ''}
    <dialog class="appsheet" id="appsheet"></dialog>` : old ? '' : `<div class="card empty">${t('apps_none_yet')}</div>`}`;

  // Lo que se puede hacer con una app: ocultarla, cambiarla de carpeta, desinstalarla
  const sheet = (pkg) => {
    const d = $('#appsheet', el);
    const a = byPkg.get(pkg);
    const inFolder = folders.find((x) => x.apps.includes(pkg))?.folder.id ?? '';
    d.innerHTML = `
      <div class="row" style="gap:12px;margin-bottom:12px">${appIconHtml(s, a, label(pkg))}<b class="grow">${esc(label(pkg))}</b></div>
      <label class="field"><span>${t('apps_folder_label')}</span><select id="sheetfolder">
        <option value="" ${inFolder ? '' : 'selected'}>${t('apps_no_folder')}</option>
        ${folders.map((x) => `<option value="${esc(x.folder.id)}" ${x.folder.id === inFolder ? 'selected' : ''}>📁 ${esc(x.folder.name)}</option>`).join('')}
        <option value="__new">${t('apps_new_folder_option')}</option>
      </select></label>
      <button type="button" class="btn" id="sheethide">${t('apps_hide')}</button>
      ${a?.removable === true ? `<button type="button" class="btn danger" id="sheetuninstall">${t('apps_uninstall')}</button>` : ''}
      <button type="button" class="btn" id="sheetclose">${t('common_close')}</button>`;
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
  phone: [t('buttons_phone'), t('buttons_phone_desc')],
  contacts: [t('buttons_contacts'), t('buttons_contacts_desc')],
  apps: [t('buttons_apps'), t('buttons_apps_desc')],
  sms: [t('buttons_sms'), t('buttons_sms_desc')],
};
const MAX_HOME_BUTTONS = 6;
// Las de videollamada y mensajes que conocemos (como KNOWN_MESSENGERS en la app de la familia). Las de siempre con
// su clave; las demás, «app:<paquete>», como cualquier otra app suya (su móvil busca lo que apunten en la agenda)
const KNOWN_MESSENGERS = [
  ['whatsapp', 'WhatsApp', ['com.whatsapp', 'com.whatsapp.w4b']], ['meet', t('buttons_meet_name'), ['com.google.android.apps.tachyon']],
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
  ['call', t('buttons_call'), t('buttons_call_hint')],
  ['video', t('buttons_video'), null],
  ['chat', t('buttons_chat'), null],
  ['sms', t('buttons_sms_label'), t('buttons_sms_hint')],
  ['back', t('buttons_back'), t('buttons_back_hint')],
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
  const sortedApps = [...apps].sort((a, b) => a.label.localeCompare(b.label, LOCALE));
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
      ${other && apps.length ? `<optgroup label="${t('buttons_other_app_group')}">${sortedApps
        // Sin repetir las que ya salen arriba (ni WhatsApp, Telegram… con otro nombre)
        .filter((a) => !options.includes(`app:${a.pkg}`) && !KNOWN_MESSENGERS.some(([k, , p]) => !k.startsWith('app:') && p.includes(a.pkg)))
        .map((a) => `<option value="app:${esc(a.pkg)}" ${value === `app:${a.pkg}` ? 'selected' : ''}>${esc(a.label)}</option>`).join('')}</optgroup>` : ''}
      ${other && value.startsWith('app:') && !byPkg[value.slice(4)] ? `<option value="${esc(value)}" selected>${esc(value.slice(4))}</option>` : ''}
    </select>`;
  box.innerHTML = `
    ${old ? `<p class="hint warn">${t('buttons_old', { update: updatePhoneHint(old) })}</p>` : ''}
    <b>${t('buttons_home_title')}</b>
    <p class="hint" style="margin:4px 0">${t('buttons_home_hint')}</p>
    ${sos.show ? `<div class="btnpreview" style="margin-bottom:0;border-bottom-left-radius:0;border-bottom-right-radius:0"><div><span class="sospreview">${t('buttons_sos_preview')}</span></div></div>` : ''}
    ${home.length ? `<div class="btnpreview" ${sos.show ? 'style="margin-top:0;border-top-left-radius:0;border-top-right-radius:0"' : ''}>${rows.map((r) => `<div>${r.map((k) => `<span>${esc(label(k))}</span>`).join('')}</div>`).join('')}</div>`
      : `<p class="hint">${t('buttons_none')}</p>`}
    ${home.map((k, i) => `<div class="row" style="justify-content:space-between;gap:8px;margin:6px 0">
        <span><b>${esc(label(k))}</b> <small class="muted">${k.startsWith('app:') && missing(k) ? t('buttons_app_missing') : esc(HOME_FIXED[k]?.[1] ?? t('buttons_opens_app'))}</small></span>
        <span class="row" style="gap:4px">
          <span class="seg" role="group" aria-label="${t('buttons_size')}">
            <button type="button" class="btn small ${wide.has(k) ? '' : 'primary'}" data-size="${esc(k)}" data-w="0" title="${t('buttons_size_normal_hint')}">▦ ${t('buttons_size_normal')}</button>
            <button type="button" class="btn small ${wide.has(k) ? 'primary' : ''}" data-size="${esc(k)}" data-w="1" title="${t('buttons_size_wide_hint')}">▬ ${t('buttons_size_wide')}</button>
          </span>
          <button type="button" class="btn small" data-move="${i}" data-d="-1" ${i === 0 ? 'disabled' : ''} title="${t('buttons_up')}">↑</button>
          <button type="button" class="btn small" data-move="${i}" data-d="1" ${i === home.length - 1 ? 'disabled' : ''} title="${t('buttons_down')}">↓</button>
          <button type="button" class="btn small danger" data-del="${i}" title="${t('common_remove')}">✕</button>
        </span></div>`).join('')}
    ${home.length < MAX_HOME_BUTTONS ? `<select id="addbtn" style="margin-top:6px">
        <option value="">${t('buttons_add')}</option>
        ${Object.keys(HOME_FIXED).filter((k) => !home.includes(k)).map((k) => `<option value="${k}">${HOME_FIXED[k][0]}</option>`).join('')}
        ${apps.length ? `<optgroup label="${t('buttons_app_group')}">${appOptions(home)}</optgroup>` : ''}
      </select>` : `<p class="hint">${t('buttons_max', { n: MAX_HOME_BUTTONS })}</p>`}
    ${home.includes('apps') ? '' : `<p class="hint">${t('buttons_no_apps_warning')}</p>`}

    <b style="display:block;margin-top:16px">${t('sos_title')}</b>
    <p class="hint" style="margin:4px 0">${t('sos_hint')}${oldSos ? ` ${t('sos_old', { update: updatePhoneHint(oldSos) })}` : ''}</p>
    <label class="check"><input type="checkbox" id="sosshow" ${sos.show ? 'checked' : ''}><span>${t('sos_show')}<small>${t('sos_show_hint')}</small></span></label>
    ${sos.show ? `
      <label class="check"><input type="radio" name="soscall" value="emergency" ${sos.call === 'emergency' ? 'checked' : ''}><span>${t('sos_call_emergency')}<small>${t('sos_call_emergency_hint')}</small></span></label>
      <label class="check"><input type="radio" name="soscall" value="contact" ${sos.call === 'contact' ? 'checked' : ''}><span>${sosName ? t('sos_call_named', { name: esc(sosName) }) : t('sos_call_contact')}<small>${t('sos_contact_hint')}</small></span></label>
      <label class="check"><input type="radio" name="soscall" value="none" ${sos.call === 'none' ? 'checked' : ''}><span>${t('sos_call_none')}<small>${t('sos_call_none_hint')}</small></span></label>
      ${sos.call === 'emergency' ? `<label class="field"><span>${t('sos_number')}</span>
        <input id="sosnumber" inputmode="tel" value="${esc(sos.number)}" placeholder="${esc(countryOf(state.draft.country)?.sos ?? '112')}"></label>
        <p class="hint" style="margin:4px 0">${countryOf(state.draft.country) ? t('sos_number_hint', { country: esc(countryName(state.draft.country)), number: countryOf(state.draft.country).sos }) : t('sos_number_hint_none')}</p>` : ''}` : ''}

    <b style="display:block;margin-top:16px">${t('buttons_contact_title')}</b>
    <p class="hint" style="margin:4px 0">${t('buttons_contact_hint')}</p>
    ${CONTACT_BUTTONS.map(([k, name, hint]) => `<label class="check"><input type="checkbox" data-cb="${k}" ${contact.includes(k) ? 'checked' : ''}><span>${name}<small>${
      k === 'video' ? t('buttons_video_with', { app: esc(appName(ui.videoApp ?? 'whatsapp')) }) : k === 'chat' ? t('buttons_chat_with', { app: esc(appName(ui.chatApp ?? 'whatsapp')) }) : hint}</small></span></label>`).join('')}
    ${contact.includes('video') ? `<label class="field"><span>${t('buttons_video_app')}</span>${messengerSelect('videoapp', messengerOptions(true, ui.videoApp ?? 'whatsapp'), ui.videoApp ?? 'whatsapp', true)}</label>
      ${missing(ui.videoApp ?? 'whatsapp') ? `<p class="hint warn">${t('buttons_not_installed')}</p>` : ''}` : ''}
    ${contact.includes('chat') ? `<label class="field"><span>${t('buttons_chat_app')}</span>${messengerSelect('chatapp', messengerOptions(false, ui.chatApp ?? 'whatsapp'), ui.chatApp ?? 'whatsapp', true)}</label>
      ${missing(ui.chatApp ?? 'whatsapp') ? `<p class="hint warn">${t('buttons_not_installed')}</p>` : ''}` : ''}
    <p class="hint">${t('buttons_whatsapp_hint')}</p>`;

  const setHome = (list) => { change((x) => (x.ui.homeButtons = list)); renderButtons(); };
  const setSos = (patch) => { change((x) => (x.sos = { ...sos, ...patch })); renderButtons(); };
  // Tamaño de cada botón en su inicio: «Normal» (de dos en dos) o «Grande» (toda la fila)
  box.querySelectorAll('[data-size]').forEach((b) => (b.onclick = () => {
    const k = b.dataset.size;
    const on = b.dataset.w === '1';
    change((x) => (x.ui.homeWide = home.filter((h) => (h === k ? on : wide.has(h)))));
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

/** «País»: de él salen el número de emergencias, el prefijo y qué llamadas son del extranjero (src/countries.js). */
function countryField(d) {
  const list = (COUNTRY_LIST ?? []).map((c) => [c.code, countryName(c.code)]).sort((a, b) => a[1].localeCompare(b[1], LOCALE));
  return `<label class="field"><span>${t('settings_country')}</span>
      <select id="country">
        ${d.country ? '' : `<option value="">${t('settings_country_none')}</option>`}
        ${list.map(([code, name]) => `<option value="${code}" ${code === d.country ? 'selected' : ''}>${esc(name)}</option>`).join('')}
      </select></label>
    <p class="hint" style="margin:0">${t('settings_country_hint')}</p>`;
}

/** La Grandpa de su móvil frente a la última de descargas, con «Actualizar ahora» (la de Google Play, nada: se actualiza allí). */
function appUpdateRow(s, st) {
  const v = st?.appVersion;
  if (!v || !s.appLatest || st.selfUpdate === false) return '';
  if (versionAtLeast(v, s.appLatest)) return `<p class="hint" style="margin:0">${t('settings_app_uptodate', { version: esc(v) })}</p>`;
  return `<div class="row" style="gap:10px;flex-wrap:wrap"><span class="grow">${t('settings_app_outdated', { version: esc(v), latest: esc(s.appLatest) })}</span>
      <button class="btn primary" id="appupdate">${t('settings_app_update')}</button></div>`;
}

function tabSettings(el) {
  const s = state.senior;
  const d = state.draft;
  const st = s.status;
  const pill = (ok, good, bad) => `<span class="pill ${ok ? 'good' : 'bad'}">${ok ? good : bad}</span>`;
  el.innerHTML = `
    <h2>${t('settings_phone_title')}</h2>
    <div class="card stack">
      ${s.paired ? `
        <div class="row"><span class="dot ${s.online ? 'on' : ''}"></span><b class="grow">${esc(s.device?.model ?? t('settings_paired_phone'))}</b><span class="muted">${t('common_seen', { when: ago(s.lastSeen) })}</span></div>
        ${st ? `<div class="row" style="gap:6px">
          ${pill(st.isDefaultHome, t('settings_home_ok'), t('settings_home_bad'))}
          ${pill(st.isDefaultDialer, t('settings_dialer_ok'), t('settings_dialer_bad'))}
          ${d.location.mode === 'off' ? '' : pill(st.locationPermission === 'always' && st.locationEnabled, t('settings_location_ok'), t('settings_location_bad'))}
          ${st.appVersion ? `<span class="pill">v${esc(st.appVersion)}</span>` : ''}
        </div>` : ''}
        ${appUpdateRow(s, st)}
        <div class="row"><button class="btn" id="newcode">${t('settings_pair_other')}</button><button class="btn danger" id="unpair">${t('settings_unpair')}</button></div>
        ${countryField(d)}
      ` : `
        <p style="margin:0">${t('settings_install')}</p>
        <div id="codebox">${s.pairCode ? `<div class="paircode">${s.pairCode}</div><p class="hint" style="text-align:center">${t('settings_code_expires', { n: Math.max(1, Math.round((s.pairExpires - Date.now()) / 60000)) })}</p>` : ''}</div>
        <button class="btn primary" id="newcode">${s.pairCode ? t('settings_new_code') : t('settings_gen_code')}</button>
      `}
    </div>

    ${subscriptionSection(s)}

    <h2>${t('settings_screen_title')}</h2>
    <div class="card">
      <label class="field"><span>${t('settings_text_size')} <b id="fsv">${Math.round(d.ui.fontScale * 100)}%</b></span>
        <input type="range" id="fs" min="0.8" max="1.6" step="0.1" value="${d.ui.fontScale}" style="width:100%"></label>
      <label class="check"><input type="checkbox" id="hc" ${d.ui.highContrast ? 'checked' : ''}><span>${t('settings_high_contrast')}<small>${t('settings_high_contrast_hint')}</small></span></label>
      <label class="check"><input type="checkbox" id="sd" ${d.ui.showDate ? 'checked' : ''}><span>${t('settings_show_date')}</span></label>
      <label class="check"><input type="checkbox" id="sm" ${d.ui.showMenuButton !== false ? 'checked' : ''}><span>${t('settings_menu_wheel')}<small>${t('settings_menu_wheel_hint')}</small></span></label>
    </div>

    <h2>${t('settings_buttons_title')}</h2>
    <p class="hint">${t('settings_buttons_hint')}</p>
    <div class="card" id="btns"></div>

    <h2>${t('settings_device_title')}</h2>
    <p class="hint">${t('settings_device_hint')}</p>
    <div class="card">
      ${st && st.wifiEnabled != null ? `<div class="row" style="gap:6px;flex-wrap:wrap;margin-bottom:8px">
        ${st.airplaneMode ? `<span class="pill bad">${t('settings_airplane')}</span>` : ''}
        ${pill(st.wifiEnabled, t('settings_wifi_ok'), t('settings_wifi_off'))}
        ${pill(st.mobileDataEnabled, t('settings_data_ok'), t('settings_data_off'))}
        ${st.nfcEnabled == null ? '' : pill(st.nfcEnabled, t('settings_nfc_ok'), t('settings_nfc_off'))}
        ${st.quietActive ? `<span class="pill">🌙 ${t('calls_quiet_title')}</span>` : ''}
      </div>` : ''}
      ${outdatedPhone('1.0.5') ? `<p class="hint">${updatePhoneHint(outdatedPhone('1.0.5'))}</p>` : ''}
      <label class="check"><input type="checkbox" id="dloc" ${d.device.keepLocationOn ? 'checked' : ''}><span>${t('settings_keep_location')}<small>${st?.secureSettings ? t('settings_keep_location_auto') : t('settings_keep_location_notice')}</small></span></label>
      <label class="check"><input type="checkbox" id="dnet" ${d.device.warnNoInternet ? 'checked' : ''}><span>${t('settings_warn_internet')}<small>${t('settings_warn_internet_hint')}</small></span></label>
      <label class="check"><input type="checkbox" id="dnfc" ${d.device.warnNfc ? 'checked' : ''}><span>${t('settings_nfc')}<small>${t('settings_nfc_hint')}</small></span></label>
      <label class="check"><input type="checkbox" id="dvol" ${d.device.volumeMax ? 'checked' : ''}><span>${t('settings_volume_max')}<small>${t('settings_volume_max_hint')}</small></span></label>
      <label class="field"><span>${t('settings_brightness')}</span>
        <select id="dbri">
          <option value="0" ${!d.device.brightness ? 'selected' : ''}>${t('settings_brightness_own')}</option>
          ${[...new Set([40, 60, 80, 100, d.device.brightness].filter(Boolean))].sort((a, b) => a - b).map((v) => `<option value="${v}" ${d.device.brightness === v ? 'selected' : ''}>${t('settings_brightness_value', { n: v })}${v === 100 ? ` ${t('settings_brightness_battery')}` : ''}</option>`).join('')}
        </select></label>
      <label class="check"><input type="checkbox" id="dqs" ${d.device.simpleQuickSettings ? 'checked' : ''}><span>${t('settings_quick')}<small>${t('settings_quick_hint', { note: st?.secureSettings === false ? ` ${t('settings_quick_not_ready')}` : '' })}</small></span></label>
    </div>

    <h2>${t('settings_pin_title')}</h2>
    <p class="hint">${t('settings_pin_hint')} ${s.config.hasPin ? t('settings_pin_set') : t('settings_pin_none')}</p>
    <form id="pinform" class="card row">
      <input type="password" inputmode="numeric" pattern="\\d{4,8}" name="pin" placeholder="${t('settings_pin_placeholder')}" class="grow" required autocomplete="new-password">
      <button class="btn primary">${s.config.hasPin ? t('settings_pin_change') : t('settings_pin_put')}</button>
    </form>

    <h2>${t('tab_alerts')}</h2>
    <div class="card">
      <label class="field"><span>${t('settings_low_battery')}</span><input type="number" id="lb" min="5" max="50" value="${d.alerts.lowBatteryPercent}"></label>
      <label class="field"><span>${t('settings_offline_hours')}</span><input type="number" id="oh" min="1" max="72" value="${d.alerts.offlineHours}"></label>
    </div>

    <h2>${t('settings_members_title')}</h2>
    <div class="card stack">
      ${s.members.map((m) => `<div class="row"><span class="grow">${esc(m.name)} <span class="muted">${esc(m.email)}</span></span>
        ${m.role === 'owner' ? `<span class="pill">${t('settings_owner')}</span>` : s.role === 'owner' ? `<button class="btn small danger" data-rm="${m.id}">${t('common_remove')}</button>` : ''}</div>`).join('')}
      <form id="memform" class="row"><input type="email" name="email" placeholder="${t('settings_member_placeholder')}" class="grow" required><button class="btn">${t('settings_invite')}</button></form>
      <p class="hint" style="margin:0">${t('settings_member_hint')}</p>
    </div>

    <h2>${t('settings_name_title')}</h2>
    <form id="nameform" class="card row"><input type="text" name="name" value="${esc(s.name)}" class="grow" required maxlength="60"><button class="btn">${t('settings_rename')}</button></form>

    ${s.role === 'owner' ? `<h2>${t('settings_danger')}</h2><div class="card"><button class="btn danger" id="del">${t('settings_delete_senior', { name: esc(s.name) })}</button></div>` : ''}`;

  $('#newcode').onclick = async () => {
    if (s.paired && !confirm(t('settings_confirm_new_code'))) return;
    try {
      const { code, expires } = await api('POST', `/api/seniors/${s.id}/pair-code`);
      Object.assign(state.senior, { pairCode: code, pairExpires: expires, paired: false });
      tabSettings(el);
      pollPairing();
    } catch (err) { toast(err.message, true); }
  };
  const country = $('#country');
  if (country) country.onchange = () => { change((x) => (x.country = country.value)); renderButtons(); };
  // La lista de países llega aparte: si aún no estaba, se vuelve a pintar al llegar (si sigue abierta esta pestaña)
  if (!COUNTRY_LIST) loadCountries().then((list) => { if (list && state.tab === 'ajustes' && el.isConnected) tabSettings(el); });
  const appUpdate = $('#appupdate');
  if (appUpdate) appUpdate.onclick = async () => {
    appUpdate.disabled = true;
    try {
      const r = await api('POST', `/api/seniors/${s.id}/update-app`);
      // La versión vieja no lo entiende: se explica ahí mismo (es largo para un aviso que se va solo)
      if (r.needsUpdate) appUpdate.closest('.row').outerHTML = `<p class="hint" style="margin:0">${t('settings_app_update_old', { url: `<b>${esc(location.host)}/descargas</b>` })}</p>`;
      else toast(r.live ? t('settings_app_update_live') : t('settings_app_update_later'));
    } catch (err) { toast(err.message, true); appUpdate.disabled = false; }
  };
  const unpair = $('#unpair');
  if (unpair) unpair.onclick = async () => {
    if (!confirm(t('settings_confirm_unpair'))) return;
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
    try { await api('POST', `/api/seniors/${s.id}/pin`, { pin: e.target.pin.value }); e.target.reset(); await reloadSenior(); toast(t('settings_pin_saved')); tabSettings(el); }
    catch (err) { toast(err.message, true); }
  };
  $('#memform').onsubmit = async (e) => {
    e.preventDefault();
    try { await api('POST', `/api/seniors/${s.id}/members`, { email: e.target.email.value }); await reloadSenior(); toast(t('settings_member_added')); tabSettings(el); }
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
    const word = t('settings_delete_word');
    if (prompt(t('settings_delete_prompt', { word, name: s.name })) !== word) return;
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
      toast(t('settings_paired_toast'));
      renderDetail();
    }
  }, 3000);
}

route();
