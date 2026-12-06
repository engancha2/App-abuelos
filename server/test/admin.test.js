import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { buildServer } from '../src/server.js';
import { adminEmails, createSettings, formatPrice, maskSecret, parsePrice } from '../src/admin.js';
import { addDays, createAnalytics, crawlerOf, dayOf, sourceOf } from '../src/analytics.js';
import { auditHtml, robotsTxt, sitemapXml } from '../src/seo.js';

const silentFcm = { enabled: false, send: async () => 'disabled' };
const CHROME = 'Mozilla/5.0 (Linux; Android 11; Redmi 9A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36';
const GOOGLEBOT = 'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)';

async function setup() {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-admin-'));
  const app = await buildServer({ dataDir, logger: false, fcm: silentFcm, admins: 'Admin@Test.com, otra-admin@test.com' });
  const inject = async (method, url, body, headers = {}) => {
    const r = await app.inject({ method, url, payload: body, headers });
    let json = null;
    try { json = JSON.parse(r.body); } catch { /* html o xml */ }
    return { status: r.statusCode, json, body: r.body, headers: r.headers };
  };
  const session = async (email) => {
    const { json } = await inject('POST', '/api/auth/register', { email, name: email, password: 'contraseña-larga', client: 'app' });
    const auth = { authorization: `Bearer ${json.token}` };
    return (method, url, body) => inject(method, url, body, auth);
  };
  const visit = (url, headers = {}) => inject('GET', url, null, { 'user-agent': CHROME, ...headers });
  return { app, dataDir, inject, session, visit };
}

test('administradores: los de ADMIN_EMAILS, sin mayúsculas', () => {
  assert.deepEqual([...adminEmails(' Xavi@Gmail.com ,otra@test.com; nada')], ['xavi@gmail.com', 'otra@test.com']);
  assert.equal(adminEmails('').size, 0);
  assert.equal(adminEmails(undefined).size, 0);
});

test('precio y claves: formato, máscara y validación', () => {
  assert.equal(formatPrice(1500, 'es'), '15 €');
  assert.equal(formatPrice(1499, 'es'), '14,99 €');
  assert.equal(formatPrice(1500, 'en'), '€15');
  assert.equal(formatPrice(1490, 'en'), '€14.90');
  assert.equal(formatPrice(null, 'es'), 'Menos de 20 €', 'sin precio, lo de antes');
  assert.equal(formatPrice(null, 'en'), 'Under €20');
  assert.equal(parsePrice('14,99'), 1499);
  assert.equal(parsePrice('15 €'), 1500);
  assert.equal(parsePrice('quince'), null);
  assert.equal(maskSecret('sk_' + 'live_51Habcdefghijklmnopqrstuvwxyz1234'), 'sk_' + 'live_…1234');
  assert.equal(maskSecret('GOCSPX' + '-abcdefghijklmnopqrstu9876'), 'GOCSPX' + '-…9876');
  assert.equal(maskSecret('cortita'), '…ta');

  // Sin guardar nada, valen las variables de entorno (lo que ya esté en Dokploy sigue funcionando)
  const db = new DatabaseSync(':memory:');
  db.exec(`CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)`);
  const settings = createSettings(db, { RESEND_API_KEY: 're' + '_desdeEntorno1234567890' });
  assert.equal(settings.get('resend.apiKey'), 're' + '_desdeEntorno1234567890');
  assert.equal(settings.view().keys.find((k) => k.key === 'resend.apiKey').source, 'env');
  assert.equal(settings.get('stripe.secretKey'), null);
  assert.match(settings.update({ keys: { 'stripe.secretKey': 'pk_' + 'test_estaNoEsLaSecreta123' } }), /Stripe: «Clave secreta» no tiene el formato/);
  assert.match(settings.update({ keys: { 'inventada.clave': 'x' } }), /Ajuste desconocido/);
  assert.match(settings.update({ price: 9.99 }), /entre 10 y 20/);
  assert.match(settings.update({ price: '20,01' }), /entre 10 y 20/);
  // Si una cosa está mal, no se cambia ninguna
  assert.ok(settings.update({ price: 15, keys: { 'resend.apiKey': 'mal' } }));
  assert.equal(settings.priceCents(), null);
  assert.equal(settings.update({ price: 15, keys: { 'resend.apiKey': 're' + '_guardadaEnAdmin0987654321' } }, 'admin@test.com'), null);
  assert.equal(settings.priceCents(), 1500);
  assert.equal(settings.get('resend.apiKey'), 're' + '_guardadaEnAdmin0987654321', 'la de /admin manda sobre la del entorno');
  // Borrarla: vuelve a valer la del entorno
  assert.equal(settings.update({ keys: { 'resend.apiKey': null } }), null);
  assert.equal(settings.get('resend.apiKey'), 're' + '_desdeEntorno1234567890');
});

test('/admin: solo para administradores, con la sesión del panel', async (t) => {
  const { app, inject, session } = await setup();
  t.after(() => app.close());

  // Sin sesión: la página manda a entrar en el panel (y luego vuelve) y la API dice que falta la sesión
  const anon = await inject('GET', '/admin');
  assert.equal(anon.status, 302);
  assert.equal(anon.headers.location, '/panel?next=/admin');
  assert.equal((await inject('GET', '/api/admin/settings')).status, 401);

  const family = await session('familia@test.com');
  assert.equal((await family('GET', '/api/me')).json.admin, undefined, 'a quien no lo es, ni se le dice');
  assert.equal((await family('GET', '/admin')).status, 403);
  for (const [method, url] of [['GET', '/api/admin/settings'], ['PUT', '/api/admin/settings'], ['GET', '/api/admin/stats'], ['GET', '/api/admin/seo']]) {
    assert.equal((await family(method, url, method === 'PUT' ? { price: 15 } : undefined)).status, 403, `${method} ${url}`);
  }

  const admin = await session('admin@test.com'); // en ADMIN_EMAILS como Admin@Test.com
  assert.equal((await admin('GET', '/api/me')).json.admin, true);
  const page = await admin('GET', '/admin');
  assert.equal(page.status, 200);
  assert.match(page.headers['x-robots-tag'], /noindex/);
  const version = page.body.match(/src="\/admin\.js\?v=([a-f0-9]{12})"/)?.[1];
  assert.ok(version, 'con la versión en la dirección, como el panel');
  assert.equal((await inject('GET', `/admin.js?v=${version}`)).status, 200);
  assert.equal((await admin('GET', '/api/admin/settings')).status, 200);
});

test('precio: se cambia en /admin y lo enseñan la web en los dos idiomas y /api/meta', async (t) => {
  const { app, inject, session } = await setup();
  t.after(() => app.close());
  const admin = await session('admin@test.com');
  const home = async (host) => (await inject('GET', '/', null, { host })).body;

  assert.match(await home('dondeestamiabuelo.com'), /<div class="big">Menos de 20 € <small>al año<\/small><\/div>/, 'sin precio, lo de siempre');
  assert.match(await home('dondeestamiabuelo.com'), /luego menos de 20 €\/año/);
  assert.match(await home('findmygrandpa.com'), /<div class="big">Under €20 <small>a year<\/small><\/div>/);
  assert.match(await home('findmygrandpa.com'), /then under €20\/year/);
  assert.equal((await inject('GET', '/api/meta')).json.billing.priceYearCents, null);

  assert.equal((await admin('PUT', '/api/admin/settings', { price: '25' })).status, 400);
  assert.equal((await admin('PUT', '/api/admin/settings', { price: '9,50' })).status, 400);
  const saved = await admin('PUT', '/api/admin/settings', { price: '14,99' });
  assert.equal(saved.status, 200);
  assert.equal(saved.json.price.cents, 1499);
  assert.equal(saved.json.price.updatedBy, 'admin@test.com');

  // Al momento, sin reiniciar
  assert.match(await home('dondeestamiabuelo.com'), /<div class="big">14,99 € <small>al año<\/small><\/div>/);
  assert.match(await home('dondeestamiabuelo.com'), /luego 14,99 €\/año/, 'también en la tarjeta de arriba');
  assert.match(await home('findmygrandpa.com'), /<div class="big">€14\.99 <small>a year<\/small><\/div>/);
  assert.match(await home('findmygrandpa.com'), /then €14\.99\/year/);
  assert.equal((await inject('GET', '/api/meta')).json.billing.priceYearCents, 1499);

  await admin('PUT', '/api/admin/settings', { price: null });
  assert.match(await home('dondeestamiabuelo.com'), /Menos de 20 €/);
});

test('claves de Stripe, Google y Resend: se guardan y no vuelven a salir enteras', async (t) => {
  const { app, inject, session } = await setup();
  t.after(() => app.close());
  const admin = await session('admin@test.com');
  const secret = 'sk_' + 'test_51QwErTyUiOpAsDfGhJkLzXcVbNm9876';
  const clientSecret = 'GOCSPX' + '-sEcReToDeGoOgLe_1234';

  const bad = await admin('PUT', '/api/admin/settings', { keys: { 'stripe.secretKey': 'hola' } });
  assert.equal(bad.status, 400);
  assert.match(bad.json.error, /Stripe/);

  const ok = await admin('PUT', '/api/admin/settings', {
    keys: { 'stripe.secretKey': secret, 'google.clientSecret': clientSecret, 'resend.from': 'Find My Grandpa <hola@findmygrandpa.com>', 'resend.apiKey': '' },
  });
  assert.equal(ok.status, 200);
  const view = (await admin('GET', '/api/admin/settings')).body;
  assert.ok(!view.includes(secret) && !view.includes(clientSecret), 'ni en la respuesta de guardar ni después');
  assert.ok(!ok.body.includes(secret));
  const keys = Object.fromEntries(JSON.parse(view).keys.map((k) => [k.key, k]));
  assert.equal(keys['stripe.secretKey'].value, 'sk_' + 'test_…9876');
  assert.equal(keys['stripe.secretKey'].source, 'admin');
  assert.equal(keys['google.clientSecret'].value, 'GOCSPX' + '-…1234');
  assert.equal(keys['resend.apiKey'].source, null, 'vacía = se queda como estaba (sin poner)');
  assert.equal(keys['resend.from'].value, 'Find My Grandpa <hola@findmygrandpa.com>', 'el remitente no es secreto');
  // El resto del servidor (Stripe, Google, Resend) las lee enteras
  assert.equal(app.settings.get('stripe.secretKey'), secret);

  // Mandar otra vez el formulario sin tocar una clave no la borra; null sí
  await admin('PUT', '/api/admin/settings', { keys: { 'stripe.secretKey': '' } });
  assert.equal(app.settings.get('stripe.secretKey'), secret);
  await admin('PUT', '/api/admin/settings', { keys: { 'stripe.secretKey': null } });
  assert.equal(app.settings.get('stripe.secretKey'), null);
  assert.equal((await inject('GET', '/api/admin/settings')).status, 401);
});

test('de dónde llegan: utm, buscadores, redes, apps, directo y la propia web', () => {
  const s = (referer, query = {}) => sourceOf({ referer, query, host: 'dondeestamiabuelo.com' });
  assert.deepEqual(s('https://www.google.es/'), { source: 'google', medium: 'organic', campaign: '' });
  assert.deepEqual(s('https://www.bing.com/search?q=abuelo'), { source: 'bing', medium: 'organic', campaign: '' });
  assert.deepEqual(s('https://l.facebook.com/'), { source: 'facebook', medium: 'social', campaign: '' });
  assert.deepEqual(s('android-app://com.google.android.gm/'), { source: 'gmail', medium: 'email', campaign: '' });
  assert.deepEqual(s('https://chatgpt.com/'), { source: 'chatgpt', medium: 'ai', campaign: '' });
  assert.deepEqual(s('https://foro.ejemplo.org/hilo/12'), { source: 'foro.ejemplo.org', medium: 'referral', campaign: '' });
  assert.deepEqual(s(undefined), { source: '(directo)', medium: 'direct', campaign: '' });
  assert.deepEqual(s(undefined, { gclid: 'abc' }), { source: 'google', medium: 'cpc', campaign: '' });
  assert.deepEqual(s('https://l.facebook.com/', { utm_source: 'Facebook', utm_medium: 'Social', utm_campaign: 'Navidad 2026' }),
    { source: 'facebook', medium: 'social', campaign: 'navidad-2026' }, 'mandan las utm, limpias');
  assert.equal(s('https://dondeestamiabuelo.com/privacidad'), null, 'pasar de una página a otra no es una entrada');
  assert.equal(s('https://www.findmygrandpa.com/'), null, 'ni venir del otro dominio');
  assert.equal(crawlerOf(GOOGLEBOT), 'Google');
  assert.equal(crawlerOf('curl/8.4.0'), 'otros');
  assert.equal(crawlerOf('WhatsApp/2.23.20.0'), 'WhatsApp');
  assert.equal(crawlerOf(CHROME), null);
});

test('estadísticas: visitas por página, día y dominio, de dónde llegan y robots, sin datos personales', async (t) => {
  const { app, dataDir, session, visit, inject } = await setup();
  t.after(() => app.close());
  const admin = await session('admin@test.com');

  await visit('/', { host: 'dondeestamiabuelo.com', referer: 'https://www.google.com/' });
  await visit('/privacidad', { host: 'dondeestamiabuelo.com', referer: 'https://dondeestamiabuelo.com/' }); // de una página a otra
  await visit('/?utm_source=newsletter&utm_medium=email&utm_campaign=lanzamiento', { host: 'findmygrandpa.com', 'x-forwarded-for': '203.0.113.7' });
  await visit('/', { host: 'findmygrandpa.com' }); // directo
  await visit('/descargas', { host: 'findmygrandpa.com', referer: 'https://findmygrandpa.com/' });
  await visit('/', { host: 'findmygrandpa.com', 'sec-purpose': 'prefetch' }); // precarga: no cuenta
  await inject('HEAD', '/', null, { host: 'findmygrandpa.com', 'user-agent': CHROME }); // no cuenta
  await inject('GET', '/', null, { host: 'findmygrandpa.com', 'user-agent': GOOGLEBOT }); // robot: aparte
  await inject('GET', '/sitemap.xml', null, { host: 'findmygrandpa.com', 'user-agent': GOOGLEBOT });
  await visit('/robots.txt', { host: 'findmygrandpa.com' }); // personas en robots.txt: no cuentan

  const all = (await admin('GET', '/api/admin/stats?days=7')).json;
  assert.deepEqual(all.totals, { views: 5, entries: 3, downloads: 0, updates: 0 });
  assert.deepEqual(all.hosts, ['dondeestamiabuelo.com', 'findmygrandpa.com']);
  assert.equal(all.daily.length, 7);
  assert.equal(all.daily.at(-1).day, dayOf());
  assert.equal(all.daily.at(-1).views, 5);
  const page = (host, p) => all.pages.find((r) => r.host === host && r.path === p);
  assert.deepEqual({ ...page('findmygrandpa.com', '/') }, { host: 'findmygrandpa.com', path: '/', views: 2, entries: 2 });
  assert.deepEqual({ ...page('dondeestamiabuelo.com', '/privacidad') }, { host: 'dondeestamiabuelo.com', path: '/privacidad', views: 1, entries: 0 });
  assert.ok(page('findmygrandpa.com', '/descargas'));
  const sources = all.sources.map((r) => `${r.source}/${r.medium}/${r.campaign}:${r.entries}`).sort();
  assert.deepEqual(sources, ['(directo)/direct/:1', 'google/organic/:1', 'newsletter/email/lanzamiento:1']);
  assert.deepEqual(all.crawlers.map((c) => [c.bot, c.n]), [['Google', 2]]);

  const es = (await admin('GET', '/api/admin/stats?days=30&host=dondeestamiabuelo.com')).json;
  assert.equal(es.totals.views, 2);
  assert.equal(es.daily.length, 30);
  assert.deepEqual(es.sources.map((r) => r.source), ['google']);

  // Nada de cada visita: ni la IP, ni el navegador, ni la hora exacta
  const db = new DatabaseSync(path.join(dataDir, 'cerca.db'));
  t.after(() => db.close());
  const dump = ['stats_pages', 'stats_sources', 'stats_downloads', 'stats_crawlers']
    .map((table) => JSON.stringify(db.prepare(`SELECT * FROM ${table}`).all())).join('\n');
  assert.ok(!dump.includes('203.0.113') && !dump.includes('Android 11') && !dump.includes('Chrome'), dump);
  const columns = db.prepare(`PRAGMA table_info(stats_pages)`).all().map((c) => c.name);
  assert.deepEqual(columns, ['day', 'host', 'path', 'views', 'entries']);
});

test('estadísticas: descargas de las APK desde la web y de las apps al actualizarse solas', async (t) => {
  const { app, session, inject } = await setup();
  t.after(() => app.close());
  const admin = await session('admin@test.com');
  const get = (file, ua, headers = {}) => inject('GET', `/descargas/${file}`, null, { host: 'findmygrandpa.com', 'user-agent': ua, ...headers });

  assert.equal((await get('grandpa.apk', CHROME)).status, 200);
  await get('grandpa.apk', CHROME, { range: 'bytes=0-' });
  assert.equal((await get('grandpa.apk', CHROME, { range: 'bytes=1000-' })).status, 206, 'el resto de una descarga a trozos');
  await get('find-my-grandpa.apk', 'Dalvik/2.1.0 (Linux; U; Android 11; Redmi 9A Build/RP1A)'); // se actualiza sola
  await get('grandpa.apk', 'curl/8.4.0'); // robots y scripts: no
  await get('no-existe.apk', CHROME);
  await inject('HEAD', '/descargas/grandpa.apk', null, { 'user-agent': CHROME });

  const r = (await admin('GET', '/api/admin/stats?days=1')).json;
  assert.deepEqual(r.totals, { views: 0, entries: 0, downloads: 2, updates: 1 });
  assert.deepEqual(r.downloads.map((d) => `${d.file}/${d.kind}:${d.n}`).sort(), ['find-my-grandpa.apk/update:1', 'grandpa.apk/web:2']);
});

test('estadísticas: se guardan dos años y los días son los de España', () => {
  let now = Date.parse('2026-12-31T23:30:00Z'); // en España ya es 1 de enero
  const db = new DatabaseSync(':memory:');
  const stats = createAnalytics(db, { now: () => now });
  assert.equal(dayOf(now), '2027-01-01');
  assert.equal(addDays('2027-01-01', -1), '2026-12-31');
  stats.pageView({ method: 'GET', headers: { 'user-agent': CHROME }, hostname: 'dondeestamiabuelo.com', query: {} }, '/');
  assert.deepEqual(db.prepare(`SELECT day, views, entries FROM stats_pages`).all().map((r) => ({ ...r })), [{ day: '2027-01-01', views: 1, entries: 1 }]);
  now += 731 * 86400_000;
  stats.purge();
  assert.equal(db.prepare(`SELECT COUNT(*) AS n FROM stats_pages`).get().n, 0);
});

test('SEO: robots.txt, sitemap.xml de cada dominio y revisión de las páginas', async (t) => {
  const { app, session, inject } = await setup();
  t.after(() => app.close());

  const robots = await inject('GET', '/robots.txt', null, { host: 'www.findmygrandpa.com' });
  assert.match(robots.headers['content-type'], /text\/plain/);
  assert.match(robots.body, /Disallow: \/api\//);
  assert.match(robots.body, /Disallow: \/admin/);
  assert.match(robots.body, /Sitemap: https:\/\/findmygrandpa\.com\/sitemap\.xml/);
  assert.doesNotMatch(robotsTxt('cerca.estudiofenixsoftware.com'), /Sitemap/, 'el dominio provisional no tiene mapa propio');

  const map = await inject('GET', '/sitemap.xml', null, { host: 'dondeestamiabuelo.com' });
  assert.equal(map.status, 200);
  assert.match(map.headers['content-type'], /application\/xml/);
  assert.match(map.body, /<loc>https:\/\/dondeestamiabuelo\.com\/privacidad<\/loc>/);
  assert.match(map.body, /hreflang="en" href="https:\/\/findmygrandpa\.com\/privacy"/);
  assert.doesNotMatch(map.body, /lastmod/, 'sin fechas que no dicen nada');
  assert.doesNotMatch(map.body, /findmygrandpa\.com\/<\/loc>/, 'solo las de su dominio');
  assert.equal(sitemapXml('localhost'), null);
  assert.equal((await inject('GET', '/sitemap.xml')).status, 404);
  assert.match((await inject('GET', '/panel')).headers['x-robots-tag'], /noindex/);

  // Cada página dice cuál es su dirección buena (la web sale también en el dominio provisional)
  const es = (await inject('GET', '/privacidad', null, { host: 'cerca.estudiofenixsoftware.com' })).body;
  assert.match(es, /<link rel="canonical" href="https:\/\/dondeestamiabuelo\.com\/privacidad">/);
  assert.match(es, /Estadísticas de la web/, 'la política de privacidad cuenta lo de las estadísticas');

  const audit = auditHtml(`<html><head><title>Hola</title><link rel="canonical" href="https://a.com/x"></head><body><h1>a</h1><h1>b</h1>[falta LEGAL_NAME]</body></html>`, 'https://a.com/');
  assert.ok(audit.issues.some((i) => /Sin descripción/.test(i)));
  assert.ok(audit.issues.some((i) => /canónico apunta a otra/.test(i)));
  assert.ok(audit.issues.some((i) => /2 títulos h1/.test(i)));
  assert.ok(audit.issues.some((i) => /Faltan datos: LEGAL_NAME/.test(i)));

  const admin = await session('admin@test.com');
  const { pages } = (await admin('GET', '/api/admin/seo')).json;
  assert.deepEqual(pages.map((p) => p.url), [
    'https://dondeestamiabuelo.com/', 'https://dondeestamiabuelo.com/descargas', 'https://dondeestamiabuelo.com/privacidad',
    'https://dondeestamiabuelo.com/borrar-cuenta', 'https://findmygrandpa.com/', 'https://findmygrandpa.com/downloads',
    'https://findmygrandpa.com/privacy', 'https://findmygrandpa.com/delete-account',
  ]);
  for (const p of pages) {
    assert.equal(p.canonical, p.url, `${p.url}: canónico`);
    assert.equal(p.hreflang.length, 2, `${p.url}: los dos idiomas`);
    assert.ok(p.description, `${p.url}: descripción`);
  }
});
