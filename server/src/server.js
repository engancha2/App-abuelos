import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import fastifyMultipart from '@fastify/multipart';
import fastifyWebsocket from '@fastify/websocket';
import webpush from 'web-push';
import fs from 'node:fs';
import path from 'node:path';
import { pipeline } from 'node:stream/promises';
import { fileURLToPath } from 'node:url';
import { openDb, DEFAULT_CONFIG, mergeConfig } from './db.js';
import { createFcm, loadFcmCredentials } from './fcm.js';
import { createPlay, summarizeSubscription } from './play.js';
import {
  TRIAL_DAYS, REMIND_DAYS_BEFORE, PREMIUM_FEATURES, accountRef, deviceRef, planOf, effectiveConfig,
} from './billing.js';
import { RINGTONES, ringtoneWav } from './ringtones.js';
import { createPages, pageVars, missingVars } from './pages.js';
import { findTrips } from './trips.js';
import { latestApks } from './apkinfo.js';
import { createSms } from './sms.js';
import { createWeather } from './weather.js';
import {
  now, sha256, randomToken, hashPassword, verifyPassword, parseCookies, haversineMeters, sanitizeConfig, phoneKey,
  sanitizePhoneBook, versionAtLeast, sanitizeNumbers, sanitizeUi, sanitizeSos, callingCodeOf, applyDeviceSections,
} from './util.js';
import { COUNTRIES, countryCode, dialCodeOf } from './countries.js';

import { createIcons } from './icons.js';
import { adminEmails, createSettings, formatPrice } from './admin.js';
import { createAnalytics } from './analytics.js';
import { robotsTxt, sitemapXml, auditSite } from './seo.js';
import { langOf, errorText, alertTitle, alertTexts, callHint, ringtonesIn } from './i18n.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const env = {
  port: Number(process.env.PORT ?? 3000),
  dataDir: process.env.DATA_DIR ?? path.join(__dirname, '..', 'data'),
  publicUrl: process.env.PUBLIC_URL ?? 'http://localhost:3000',
  allowRegistration: (process.env.ALLOW_REGISTRATION ?? 'true') === 'true',
  cookieSecure: (process.env.COOKIE_SECURE ?? 'auto'),
  vapidSubject: process.env.VAPID_SUBJECT ?? 'mailto:admin@example.com',
  // Mes gratis + suscripción (src/billing.js). "off" = todo gratis para todos, sin avisos de pago.
  billing: (process.env.BILLING ?? 'on') !== 'off',
  // La app de la familia (donde se compra) y los productos de suscripción que se aceptan
  playPackage: process.env.PLAY_PACKAGE_NAME ?? 'com.estudiofenix.cerca.familia',
  playProducts: (process.env.PLAY_PRODUCT_IDS ?? 'premium').split(',').map((s) => s.trim()).filter(Boolean),
  // Quién entra en /admin: sus correos, separados por comas (con su cuenta normal del panel)
  adminEmails: process.env.ADMIN_EMAILS ?? '',
};

const SESSION_COOKIE = 'cerca_s';
const SESSION_DAYS = 30;
const PAIR_CODE_MINUTES = 30;

export async function buildServer({
  dataDir = env.dataDir, logger = true, fcm = null, play = null, billing = env.billing, weatherFetch, admins = env.adminEmails,
} = {}) {
  const db = openDb(dataDir);
  const icons = createIcons(db); // los iconos de sus apps (src/icons.js)
  const settings = createSettings(db); // lo que se cambia en /admin: el precio y las claves (src/admin.js)
  const stats = createAnalytics(db);   // visitas y descargas de la web, sin datos personales (src/analytics.js)
  const adminSet = adminEmails(admins);
  const uploadsDir = path.join(dataDir, 'uploads');
  fs.mkdirSync(uploadsDir, { recursive: true });

  // ---------- Web Push (claves VAPID generadas una vez y guardadas en BD) ----------
  let vapid = db.prepare(`SELECT value FROM settings WHERE key='vapid'`).get();
  if (!vapid) {
    const keys = webpush.generateVAPIDKeys();
    db.prepare(`INSERT INTO settings(key,value) VALUES('vapid',?)`).run(JSON.stringify(keys));
    vapid = { value: JSON.stringify(keys) };
  }
  const vapidKeys = JSON.parse(vapid.value);
  webpush.setVapidDetails(env.vapidSubject, vapidKeys.publicKey, vapidKeys.privateKey);

  const app = Fastify({ logger, trustProxy: true, bodyLimit: 1024 * 1024 });
  // Los errores ({ error: '…' }) salen en el idioma de quien pregunta (su app o su navegador): src/i18n.js
  app.addHook('preSerialization', async (req, reply, payload) =>
    payload && typeof payload === 'object' && typeof payload.error === 'string'
      ? { ...payload, error: errorText(payload.error, langOf(req)) } : payload);
  // Firebase Cloud Messaging: avisos a la app de la familia y "despertar" al móvil del mayor (los tests pasan uno falso)
  const googleCredentials = (fcm && play) ? null : loadFcmCredentials(dataDir);
  const push = fcm ?? createFcm({ credentials: googleCredentials, log: app.log });
  // Google Play: comprobar las suscripciones (la misma clave de cuenta de servicio; los tests pasan uno falso)
  const playApi = play ?? createPlay({ credentials: googleCredentials, packageName: env.playPackage, log: app.log });
  await app.register(fastifyMultipart, { limits: { fileSize: 5 * 1024 * 1024, files: 1 } });
  await app.register(fastifyWebsocket, { options: { maxPayload: 64 * 1024 } });
  await app.register(fastifyStatic, { root: path.join(__dirname, '..', 'public'), prefix: '/', index: false });
  await app.register(fastifyStatic, {
    root: uploadsDir, prefix: '/uploads/', decorateReply: false,
    setHeaders: (res) => res.setHeader('Cache-Control', 'public, max-age=31536000, immutable'),
  });

  // ---------- Helpers ----------
  const q = {
    userByEmail: db.prepare(`SELECT * FROM users WHERE email = ?`),
    userBySession: db.prepare(`SELECT u.id, u.email, u.name, u.lang, s.expires_at FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ? AND s.expires_at > ?`),
    seniorByDevice: db.prepare(`SELECT * FROM seniors WHERE device_token_hash = ?`),
    seniorForUser: db.prepare(`SELECT s.*, m.role FROM seniors s JOIN members m ON m.senior_id = s.id WHERE s.id = ? AND m.user_id = ?`),
    membersOf: db.prepare(`SELECT u.id, u.email, u.name, m.role FROM members m JOIN users u ON u.id = m.user_id WHERE m.senior_id = ?`),
    insertLocation: db.prepare(`INSERT INTO locations(senior_id, lat, lng, accuracy, battery, source, ts) VALUES (?,?,?,?,?,?,?)`),
    insertAlert: db.prepare(`INSERT INTO alerts(senior_id, type, message, message_en, lat, lng, ts) VALUES (?,?,?,?,?,?,?)`),
    touch: db.prepare(`UPDATE seniors SET last_seen = ?, offline_alerted = 0 WHERE id = ?`),
  };

  // Con los botones y el SOS completos aunque se guardaran antes de existir (sanitizeUi y sanitizeSos ponen lo de siempre)
  const cfgOf = (senior) => {
    const cfg = mergeConfig(DEFAULT_CONFIG, JSON.parse(senior.config_json));
    return { ...cfg, ui: sanitizeUi(cfg.ui), sos: sanitizeSos(cfg.sos) };
  };
  const optBool = (v) => (typeof v === 'boolean' ? v : null);

  // ---------- Mes gratis y suscripción (src/billing.js) ----------
  /** La suscripción que más dura de esta persona (si hay varias, p. ej. porque han pagado dos hermanos). */
  const subscriptionOf = (seniorId) => db.prepare(
    `SELECT * FROM subscriptions WHERE senior_id = ? AND entitled = 1 ORDER BY expires_at DESC LIMIT 1`,
  ).get(seniorId);
  const planFor = (senior) => planOf(senior, subscriptionOf(senior.id), { enabled: billing });
  /** Lo que se le manda a su móvil: la configuración guardada, sin lo de pago si no tiene plan. */
  const deviceConfigOf = (senior) => effectiveConfig(cfgOf(senior), planFor(senior).premium);

  function setSessionCookie(req, reply, token, maxAgeSec) {
    const secure = env.cookieSecure === 'auto' ? req.protocol === 'https' : env.cookieSecure === 'true';
    reply.header('Set-Cookie',
      `${SESSION_COOKIE}=${token}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${maxAgeSec}${secure ? '; Secure' : ''}`);
  }

  // La sesión llega por cookie (panel web) o por "Authorization: Bearer" (app Cerca Familia)
  function sessionToken(req) {
    const auth = String(req.headers.authorization ?? '');
    return auth.startsWith('Bearer ') ? auth.slice(7) : parseCookies(req.headers.cookie)[SESSION_COOKIE];
  }

  function requireUser(req, reply) {
    const token = sessionToken(req);
    const row = token && q.userBySession.get(sha256(token), now());
    if (!row) { reply.code(401).send({ error: 'No has iniciado sesión' }); return null; }
    const { expires_at: expiresAt, ...user } = row;
    // Sesión deslizante: quien usa la app a menudo no tiene que volver a entrar nunca
    if (expiresAt - now() < (SESSION_DAYS / 2) * 86400_000) {
      db.prepare(`UPDATE sessions SET expires_at = ? WHERE token_hash = ?`).run(now() + SESSION_DAYS * 86400_000, sha256(token));
    }
    // Su idioma (el de su app o su navegador), para mandarle las notificaciones en él
    if (req.headers['accept-language']) {
      const lang = langOf(req);
      if (lang !== user.lang) { db.prepare(`UPDATE users SET lang = ? WHERE id = ?`).run(lang, user.id); user.lang = lang; }
    }
    return user;
  }

  /** Solo los de ADMIN_EMAILS, con su sesión del panel. */
  const isAdmin = (user) => Boolean(user?.email) && adminSet.has(String(user.email).toLowerCase());
  function requireAdmin(req, reply) {
    const user = requireUser(req, reply);
    if (!user) return null;
    if (!isAdmin(user)) { reply.code(403).send({ error: 'Solo para administradores' }); return null; }
    return user;
  }

  function requireSenior(req, reply) {
    const user = requireUser(req, reply);
    if (!user) return null;
    const senior = q.seniorForUser.get(Number(req.params.id), user.id);
    if (!senior) { reply.code(404).send({ error: 'No encontrado' }); return null; }
    return { user, senior };
  }

  function requireDevice(req, reply) {
    const auth = String(req.headers.authorization ?? '');
    const token = auth.startsWith('Bearer ') ? auth.slice(7) : null;
    const senior = token && q.seniorByDevice.get(sha256(token));
    if (!senior) { reply.code(401).send({ error: 'Dispositivo no emparejado' }); return null; }
    q.touch.run(now(), senior.id);
    return senior;
  }

  // Rate limit muy simple para login/emparejamiento (por IP)
  const attempts = new Map();
  function tooMany(key, max = 10, windowMs = 10 * 60 * 1000) {
    const t = now();
    const rec = attempts.get(key) ?? { n: 0, since: t };
    if (t - rec.since > windowMs) { rec.n = 0; rec.since = t; }
    rec.n++;
    attempts.set(key, rec);
    return rec.n > max;
  }

  // ---------- Conexiones en vivo con dispositivos ----------
  const deviceSockets = new Map(); // seniorId -> socket

  function sendToDevice(seniorId, msg) {
    const ws = deviceSockets.get(seniorId);
    if (ws && ws.readyState === 1) { ws.send(JSON.stringify(msg)); return true; }
    return false;
  }

  /** Despierta al móvil del mayor por FCM (cuando no tiene el WebSocket abierto). true si Firebase lo ha aceptado. */
  async function pushToDevice(seniorId, data) {
    const row = db.prepare(`SELECT fcm_token FROM seniors WHERE id = ?`).get(seniorId);
    if (!row?.fcm_token) return false;
    const result = await push.send({
      token: row.fcm_token,
      data: Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v)])), // FCM solo admite textos
      android: { priority: 'high', ttl: '600s' },
    });
    if (result === 'invalid') db.prepare(`UPDATE seniors SET fcm_token = NULL WHERE id = ?`).run(seniorId);
    return result === 'ok';
  }

  // ownersOnly: solo a quien lo dio de alta (p. ej. sus SMS, con códigos del banco)
  /** [title] y [body]: un texto, o uno por idioma ({ es, en }): a cada familiar le llega en el suyo. */
  async function notifyMembers(seniorId, title, body, data = {}, { ownersOnly = false } = {}) {
    const role = ownersOnly ? ` AND m.role = 'owner'` : '';
    const inLang = (text, lang) => (typeof text === 'string' ? text : text[lang ?? 'es'] ?? text.es);
    const subs = db.prepare(`SELECT p.*, u.lang FROM push_subs p JOIN members m ON m.user_id = p.user_id JOIN users u ON u.id = p.user_id WHERE m.senior_id = ?${role}`).all(seniorId);
    const tokens = db.prepare(`SELECT f.token, u.lang FROM fcm_tokens f JOIN members m ON m.user_id = f.user_id JOIN users u ON u.id = f.user_id WHERE m.senior_id = ?${role}`).all(seniorId);
    await Promise.all([
      ...subs.map(async (s) => {
        try {
          await webpush.sendNotification({ endpoint: s.endpoint, keys: JSON.parse(s.keys_json) },
            JSON.stringify({ title: inLang(title, s.lang), body: inLang(body, s.lang), data: { seniorId, ...data } }), { TTL: 3600, urgency: 'high' });
        } catch (err) {
          if (err.statusCode === 404 || err.statusCode === 410) db.prepare(`DELETE FROM push_subs WHERE endpoint = ?`).run(s.endpoint);
          else app.log.warn({ err: err.message }, 'push fallido');
        }
      }),
      ...tokens.map(async ({ token, lang }) => {
        const result = await push.send({
          token,
          notification: { title: inLang(title, lang), body: inLang(body, lang) },
          data: Object.fromEntries(Object.entries({ seniorId, ...data }).map(([k, v]) => [k, String(v)])),
          // Los canales "sos" y "avisos" los crea la app de la familia; el SOS suena aunque esté en silencio
          android: { priority: 'high', notification: { channel_id: data.type === 'sos' ? 'sos' : 'avisos' } },
        });
        if (result === 'invalid') db.prepare(`DELETE FROM fcm_tokens WHERE token = ?`).run(token);
      }),
    ]);
  }

  /** Un aviso: [texts] es su texto en cada idioma ({ es, en }, de alertTexts en src/i18n.js); se guardan los dos. */
  function createAlert(senior, type, texts, lat = null, lng = null) {
    const info = q.insertAlert.run(senior.id, type, texts.es, texts.en ?? null, lat, lng, now());
    const titles = { es: `${alertTitle(type, 'es')} · ${senior.name}`, en: `${alertTitle(type, 'en')} · ${senior.name}` };
    notifyMembers(senior.id, titles, texts, { alertId: Number(info.lastInsertRowid), type }).catch(() => {});
    return Number(info.lastInsertRowid);
  }

  // ======================================================================
  // PÁGINAS: presentación (/), panel de la familia (/panel), privacidad y borrar la cuenta
  // ======================================================================
  const vars = pageVars(process.env);
  const missing = missingVars(vars);
  if (missing.length) app.log.warn(`Faltan datos para las páginas públicas (privacidad…): ${missing.join(', ')}`);
  const page = createPages({ dir: path.join(__dirname, '..', 'pages'), vars });
  // El precio de la suscripción, el que se pone en /admin (sin poner: «Menos de 20 €»)
  // _LC: en mitad de una frase («luego menos de 20 €/año»)
  const liveVars = () => {
    const es = formatPrice(settings.priceCents(), 'es'), en = formatPrice(settings.priceCents(), 'en');
    const lc = (text) => text.charAt(0).toLowerCase() + text.slice(1);
    return { PRICE_YEAR: es, PRICE_YEAR_LC: lc(es), PRICE_YEAR_EN: en, PRICE_YEAR_EN_LC: lc(en) };
  };
  // [tracked]: la página, para las estadísticas (src/analytics.js)
  const html = (name, tracked) => async (req, reply) => {
    stats.pageView(req, tracked);
    return reply.type('text/html; charset=utf-8').send(page(name, liveVars()));
  };
  // En dos idiomas: la portada, según el dominio (findmygrandpa.com en inglés; dondeestamiabuelo.com y los demás en
  // español). Privacidad y borrar la cuenta, según la dirección: /privacidad y /borrar-cuenta siguen en español en
  // cualquier dominio (ahí enlazan las apps y Google Play) y en inglés están /privacy y /delete-account.
  const englishHost = (req) => /(^|\.)findmygrandpa\.com$/i.test(String(req.hostname ?? ''));
  app.get('/', async (req, reply) => html(englishHost(req) ? 'en/index' : 'index', '/')(req, reply));
  app.get('/es', html('index', '/es'));
  app.get('/en', html('en/index', '/en'));
  app.get('/privacidad', html('privacidad', '/privacidad'));
  app.get('/borrar-cuenta', html('borrar-cuenta', '/borrar-cuenta'));
  app.get('/privacy', html('en/privacy', '/privacy'));
  app.get('/delete-account', html('en/delete-account', '/delete-account'));
  // Para los buscadores (src/seo.js): qué rastrear y la lista de páginas de cada dominio. Sus visitas a estos dos
  // archivos se cuentan (¿nos lee Google?); las de las personas, no.
  app.get('/robots.txt', async (req, reply) => {
    stats.pageView(req, '/robots.txt', { robotsOnly: true });
    return reply.type('text/plain; charset=utf-8').header('Cache-Control', 'public, max-age=3600').send(robotsTxt(req.hostname));
  });
  app.get('/sitemap.xml', async (req, reply) => {
    stats.pageView(req, '/sitemap.xml', { robotsOnly: true });
    const xml = sitemapXml(req.hostname);
    if (!xml) return reply.code(404).send({ error: 'No encontrado' });
    return reply.type('application/xml; charset=utf-8').header('Cache-Control', 'public, max-age=3600').send(xml);
  });
  // El panel pide sus archivos con la versión en la dirección (/app.js?v=…): tras cada despliegue, el
  // navegador no puede quedarse con los viejos. El panel abierto la compara (/api/meta) y se recarga solo.
  const publicDir = path.join(__dirname, '..', 'public');
  const panelVersion = sha256(['app.js', 'i18n.js', 'styles.css']
    .map((f) => fs.readFileSync(path.join(publicDir, f), 'utf8')).join('\n')).slice(0, 12);
  const panelHtml = fs.readFileSync(path.join(publicDir, 'panel.html'), 'utf8')
    .replace('href="/styles.css"', `href="/styles.css?v=${panelVersion}"`)
    .replace('src="/i18n.js"', `src="/i18n.js?v=${panelVersion}"`)
    .replace('src="/app.js"', `src="/app.js?v=${panelVersion}"`);
  // noindex: el panel (y /admin) no tienen que salir en Google
  app.get('/panel', async (req, reply) => reply.header('Cache-Control', 'no-cache').header('X-Robots-Tag', 'noindex')
    .type('text/html; charset=utf-8').send(panelHtml));
  // Las descargas (mientras las apps no están en Google Play): en inglés en findmygrandpa.com y en /downloads
  app.get('/descargas', async (req, reply) => html(englishHost(req) ? 'en/downloads' : 'descargas', '/descargas')(req, reply));
  app.get('/downloads', html('en/downloads', '/downloads'));
  // Las descargas de las APK (las de la web y las de las apps al actualizarse solas), al acabar de mandarlas
  app.addHook('onResponse', async (req, reply) => { if (req.url.startsWith('/descargas/')) stats.download(req, reply.statusCode); });

  // ---------- Administración (/admin): precio, claves y estadísticas. Solo los de ADMIN_EMAILS ----------
  const adminVersion = sha256(['admin.js', 'styles.css'].map((f) => fs.readFileSync(path.join(publicDir, f), 'utf8')).join('\n')).slice(0, 12);
  const adminHtml = fs.readFileSync(path.join(publicDir, 'admin.html'), 'utf8')
    .replace('href="/styles.css"', `href="/styles.css?v=${adminVersion}"`)
    .replace('src="/admin.js"', `src="/admin.js?v=${adminVersion}"`);
  app.get('/admin', async (req, reply) => {
    reply.header('Cache-Control', 'no-store').header('X-Robots-Tag', 'noindex');
    const token = sessionToken(req);
    const user = token && q.userBySession.get(sha256(token), now());
    // Sin sesión: a entrar en el panel, que luego vuelve aquí
    if (!user) return reply.redirect('/panel?next=/admin');
    if (!isAdmin(user)) {
      return reply.code(403).type('text/html; charset=utf-8')
        .send('<!doctype html><meta charset="utf-8"><title>Sin acceso</title><p style="font-family:system-ui;padding:2rem">Esta zona es solo para administradores. <a href="/panel">Volver al panel</a></p>');
    }
    return reply.type('text/html; charset=utf-8').send(adminHtml);
  });
  app.get('/api/admin/settings', async (req, reply) => (requireAdmin(req, reply) ? settings.view() : undefined));
  // { price: '14,99' | null, keys: { 'stripe.secretKey': 'sk_…' | null } }: vacío = se queda como está; null = se borra
  app.put('/api/admin/settings', async (req, reply) => {
    const user = requireAdmin(req, reply);
    if (!user) return;
    const error = settings.update(req.body ?? {}, user.email);
    if (error) return reply.code(400).send({ error });
    return settings.view();
  });
  app.get('/api/admin/stats', async (req, reply) => (requireAdmin(req, reply)
    ? stats.report({ days: req.query.days, host: String(req.query.host ?? '') }) : undefined));
  app.get('/api/admin/seo', async (req, reply) => (requireAdmin(req, reply)
    ? { pages: auditSite((name) => page(name, liveVars())) } : undefined));
  // Autoactualización de las APK de la web (mientras las apps no están en Google Play): cada app pregunta aquí y, si
  // hay una versión más nueva que la suya, la descarga de /descargas y se instala sola. La versión se lee de la propia
  // APK (src/apkinfo.js): para publicar una versión nueva basta con copiarla a descargas. DESCARGAS_DIR, para pruebas.
  const descargasDir = process.env.DESCARGAS_DIR ?? path.join(publicDir, 'descargas');
  app.get('/api/apps/latest', async (req, reply) => reply.header('Cache-Control', 'no-cache').send(latestApks(descargasDir)));
  if (process.env.DESCARGAS_DIR) {
    app.get('/descargas/:file', async (req, reply) => {
      const file = String(req.params.file);
      if (!/^[\w.-]+\.apk$/.test(file)) return reply.code(404).send({ error: 'No encontrado' });
      return reply.sendFile(file, descargasDir);
    });
  }

  // ======================================================================
  // AUTH FAMILIA
  // ======================================================================
  app.get('/api/meta', async () => ({
    allowRegistration: env.allowRegistration,
    panelVersion,
    vapidPublicKey: vapidKeys.publicKey,
    // Para enseñar el mes gratis y lo que es de pago (en el panel no se compra: se compra en la app Android)
    // priceYearCents: el precio de la suscripción anual que se ha puesto en /admin (null = aún sin decidir)
    billing: {
      enabled: billing, trialDays: TRIAL_DAYS, features: PREMIUM_FEATURES, productIds: env.playProducts, packageName: env.playPackage,
      priceYearCents: settings.priceCents(),
    },
  }));

  // Timbres: la lista (para elegir) y cada sonido (para escucharlo y para que el móvil del mayor lo descargue)
  // Los países que se pueden elegir: prefijo y número de emergencias (los nombres los pone el idioma de cada uno)
  app.get('/api/countries', async () => Object.values(COUNTRIES));
  app.get('/api/ringtones', async (req) => ringtonesIn(RINGTONES, langOf(req)));
  app.get('/ringtones/:file', async (req, reply) => {
    const wav = ringtoneWav(String(req.params.file).replace(/\.wav$/, ''));
    if (!wav) return reply.code(404).send({ error: 'No existe ese timbre' });
    return reply.header('Content-Type', 'audio/wav').header('Cache-Control', 'public, max-age=86400').send(wav);
  });

  app.post('/api/auth/register', async (req, reply) => {
    if (!env.allowRegistration) return reply.code(403).send({ error: 'El registro está desactivado' });
    const { email, name, password } = req.body ?? {};
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email ?? '')) return reply.code(400).send({ error: 'Email no válido' });
    if (String(password ?? '').length < 8) return reply.code(400).send({ error: 'La contraseña debe tener al menos 8 caracteres' });
    if (q.userByEmail.get(email)) return reply.code(409).send({ error: 'Ya existe una cuenta con ese email' });
    const info = db.prepare(`INSERT INTO users(email, name, pass_hash, created_at) VALUES (?,?,?,?)`)
      .run(email, String(name || email.split('@')[0]).slice(0, 60), hashPassword(password), now());
    return startSession(req, reply, Number(info.lastInsertRowid));
  });

  app.post('/api/auth/login', async (req, reply) => {
    if (tooMany(`login:${req.ip}`)) return reply.code(429).send({ error: 'Demasiados intentos, espera unos minutos' });
    const { email, password } = req.body ?? {};
    const user = q.userByEmail.get(String(email ?? ''));
    if (!user || !verifyPassword(String(password ?? ''), user.pass_hash)) {
      return reply.code(401).send({ error: 'Email o contraseña incorrectos' });
    }
    return startSession(req, reply, user.id);
  });

  function startSession(req, reply, userId) {
    const token = randomToken();
    db.prepare(`INSERT INTO sessions(token_hash, user_id, expires_at) VALUES (?,?,?)`)
      .run(sha256(token), userId, now() + SESSION_DAYS * 86400_000);
    // La app guarda el token y lo manda como Bearer; el navegador usa la cookie (y nunca ve el token)
    if (req.body?.client === 'app') return { ok: true, token };
    setSessionCookie(req, reply, token, SESSION_DAYS * 86400);
    return { ok: true };
  }

  app.post('/api/auth/logout', async (req, reply) => {
    const token = sessionToken(req);
    if (token) db.prepare(`DELETE FROM sessions WHERE token_hash = ?`).run(sha256(token));
    // Ese móvil deja de recibir avisos
    if (req.body?.fcmToken) db.prepare(`DELETE FROM fcm_tokens WHERE token = ?`).run(String(req.body.fcmToken));
    setSessionCookie(req, reply, '', 0);
    return { ok: true };
  });

  app.get('/api/me', async (req, reply) => {
    const user = requireUser(req, reply);
    // admin: para enseñarle el enlace a /admin en el panel (solo sale si lo es)
    return user ? { ...user, ...(isAdmin(user) ? { admin: true } : {}) } : undefined;
  });

  /** Borra a una persona mayor con todo lo suyo: posiciones, avisos (en cascada) y las fotos de sus contactos. */
  function removeSenior(seniorId) {
    deviceSockets.get(seniorId)?.close();
    db.prepare(`DELETE FROM seniors WHERE id = ?`).run(seniorId);
    for (const file of fs.readdirSync(uploadsDir)) {
      if (file.startsWith(`${seniorId}-`)) fs.rmSync(path.join(uploadsDir, file), { force: true });
    }
  }

  /**
   * Borrar la cuenta (Google Play exige poder hacerlo desde la app y desde la web).
   * Las personas que creó pasan al familiar que lleva más tiempo; si no hay más familia, se borran con todos sus datos.
   * Una suscripción de Google Play no se cancela sola: se avisa para que la cancele allí.
   */
  function deleteAccount(userId) {
    const paying = db.prepare(`SELECT 1 FROM subscriptions WHERE user_id = ? AND entitled = 1 AND auto_renew = 1 AND expires_at > ?`)
      .get(userId, now());
    let removedSeniors = 0;
    for (const { senior_id: seniorId } of db.prepare(`SELECT senior_id FROM members WHERE user_id = ? AND role = 'owner'`).all(userId)) {
      const heir = db.prepare(`SELECT user_id FROM members WHERE senior_id = ? AND user_id != ? ORDER BY rowid LIMIT 1`).get(seniorId, userId);
      if (heir) db.prepare(`UPDATE members SET role = 'owner' WHERE senior_id = ? AND user_id = ?`).run(seniorId, heir.user_id);
      else { removeSenior(seniorId); removedSeniors++; }
    }
    db.prepare(`DELETE FROM users WHERE id = ?`).run(userId); // sesiones, familias y avisos al móvil, en cascada
    return { ok: true, removedSeniors, cancelSubscription: Boolean(paying) };
  }

  // Desde la app y el panel, con la sesión abierta (y la contraseña, por si acaso)
  app.post('/api/me/delete', async (req, reply) => {
    const user = requireUser(req, reply);
    if (!user) return;
    const row = db.prepare(`SELECT pass_hash FROM users WHERE id = ?`).get(user.id);
    // 403 y no 401: la app cierra la sesión con cualquier 401
    if (!verifyPassword(String(req.body?.password ?? ''), row.pass_hash)) return reply.code(403).send({ error: 'La contraseña no es correcta' });
    const result = deleteAccount(user.id);
    setSessionCookie(req, reply, '', 0);
    return result;
  });

  // Desde la página /borrar-cuenta, sin tener la app instalada
  app.post('/api/account/delete', async (req, reply) => {
    if (tooMany(`delete:${req.ip}`)) return reply.code(429).send({ error: 'Demasiados intentos, espera unos minutos' });
    const { email, password } = req.body ?? {};
    const user = q.userByEmail.get(String(email ?? ''));
    if (!user || !verifyPassword(String(password ?? ''), user.pass_hash)) {
      return reply.code(403).send({ error: 'Email o contraseña incorrectos' });
    }
    return deleteAccount(user.id);
  });

  app.post('/api/push/subscribe', async (req, reply) => {
    const user = requireUser(req, reply);
    if (!user) return;
    const { endpoint, keys } = req.body ?? {};
    if (!endpoint || !keys?.p256dh || !keys?.auth) return reply.code(400).send({ error: 'Suscripción no válida' });
    db.prepare(`INSERT INTO push_subs(endpoint, user_id, keys_json) VALUES (?,?,?)
                ON CONFLICT(endpoint) DO UPDATE SET user_id = excluded.user_id, keys_json = excluded.keys_json`)
      .run(endpoint, user.id, JSON.stringify(keys));
    return { ok: true };
  });

  // App Cerca Familia: token de Firebase de este móvil para recibir los avisos
  app.post('/api/push/fcm', async (req, reply) => {
    const user = requireUser(req, reply);
    if (!user) return;
    const token = String(req.body?.token ?? '');
    if (!/^[\w:-]{20,4096}$/.test(token)) return reply.code(400).send({ error: 'Token no válido' });
    db.prepare(`INSERT INTO fcm_tokens(token, user_id, updated_at) VALUES (?,?,?)
                ON CONFLICT(token) DO UPDATE SET user_id = excluded.user_id, updated_at = excluded.updated_at`)
      .run(token, user.id, now());
    return { ok: true };
  });

  // ======================================================================
  // PANEL: PERSONAS MAYORES
  // ======================================================================
  function seniorSummary(s) {
    return {
      id: s.id,
      name: s.name,
      role: s.role,
      paired: Boolean(s.device_token_hash),
      online: deviceSockets.has(s.id),
      pushReady: Boolean(s.fcm_token), // se le puede despertar al instante aunque no esté "online"
      lastSeen: s.last_seen,
      status: s.status_json ? JSON.parse(s.status_json) : null,
      device: s.device_info ? JSON.parse(s.device_info) : null,
      lastLocation: db.prepare(`SELECT lat, lng, accuracy, battery, source, ts FROM locations WHERE senior_id = ? ORDER BY ts DESC LIMIT 1`).get(s.id) ?? null,
      pendingAlerts: db.prepare(`SELECT COUNT(*) AS n FROM alerts WHERE senior_id = ? AND acknowledged = 0`).get(s.id).n,
      plan: planFor(s),
    };
  }

  app.get('/api/seniors', async (req, reply) => {
    const user = requireUser(req, reply);
    if (!user) return;
    const rows = db.prepare(`SELECT s.*, m.role FROM seniors s JOIN members m ON m.senior_id = s.id WHERE m.user_id = ? ORDER BY s.name`).all(user.id);
    return rows.map(seniorSummary);
  });

  app.post('/api/seniors', async (req, reply) => {
    const user = requireUser(req, reply);
    if (!user) return;
    const name = String(req.body?.name ?? '').trim().slice(0, 60);
    if (!name) return reply.code(400).send({ error: 'Pon un nombre' });
    const info = db.prepare(`INSERT INTO seniors(name, config_json, created_at) VALUES (?,?,?)`)
      .run(name, JSON.stringify(DEFAULT_CONFIG), now());
    const id = Number(info.lastInsertRowid);
    db.prepare(`INSERT INTO members(senior_id, user_id, role) VALUES (?,?, 'owner')`).run(id, user.id);
    return { id };
  });

  app.get('/api/seniors/:id', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const { senior } = ctx;
    const cfg = cfgOf(senior);
    const photos = bookPhotosOf(senior);
    return {
      ...seniorSummary(senior),
      config: { ...cfg, pinHash: undefined, hasPin: Boolean(cfg.pinHash) },
      configVersion: senior.config_version,
      // Con el hash de su icono (null si aún no ha llegado), para ordenarlas viéndolas como en su móvil
      apps: icons.withIcons(senior.id, senior.apps_json ? JSON.parse(senior.apps_json) : []),
      // La agenda de su móvil (null = aún no ha llegado) y cuándo llegó, con la foto que le haya puesto
      // la familia a cada contacto
      phoneBook: senior.phonebook_json
        ? JSON.parse(senior.phonebook_json).map((c) => (photos[c.key] ? { ...c, photo: photos[c.key] } : c))
        : null,
      phoneBookAt: senior.phonebook_at ?? null,
      members: q.membersOf.all(senior.id),
      pairCode: senior.pair_expires > now() ? senior.pair_code : null,
      pairExpires: senior.pair_expires > now() ? senior.pair_expires : null,
      // La app Android lo pasa a Google Play al comprar (obfuscatedAccountId) para saber quién ha pagado
      billingRef: accountRef(ctx.user.id),
      // La última Grandpa de descargas: la familia ve si la de su móvil está al día y puede pedir que se actualice
      appLatest: latestApks(descargasDir).grandpa?.versionName ?? null,
    };
  });

  app.patch('/api/seniors/:id', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const name = String(req.body?.name ?? '').trim().slice(0, 60);
    if (name) db.prepare(`UPDATE seniors SET name = ? WHERE id = ?`).run(name, ctx.senior.id);
    return { ok: true };
  });

  app.delete('/api/seniors/:id', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    if (ctx.senior.role !== 'owner') return reply.code(403).send({ error: 'Solo quien lo creó puede eliminarlo' });
    removeSenior(ctx.senior.id);
    return { ok: true };
  });

  /** Guarda y avisa al móvil: por WebSocket si está conectado y, si no, despertándolo por FCM. */
  function saveConfig(senior, cfg, { notifyDevice = true } = {}) {
    const version = senior.config_version + 1;
    db.prepare(`UPDATE seniors SET config_json = ?, config_version = ? WHERE id = ?`).run(JSON.stringify(cfg), version, senior.id);
    if (notifyDevice) notifyConfig(senior.id, version);
    return version;
  }

  function notifyConfig(seniorId, version) {
    if (!sendToDevice(seniorId, { type: 'config', version })) pushToDevice(seniorId, { type: 'config', version }).catch(() => {});
  }

  /**
   * Si ha cambiado el plan (se acaba el mes gratis, se suscriben, caduca…), su móvil tiene que recibir otra vez
   * la configuración: con o sin lo de pago. Se sube la versión aunque la configuración guardada sea la misma.
   */
  function syncPlan(seniorId) {
    const senior = db.prepare(`SELECT * FROM seniors WHERE id = ?`).get(seniorId);
    if (!senior) return;
    const applied = planFor(senior).premium ? 'premium' : 'free';
    if (senior.plan_applied === applied) return;
    const version = senior.config_version + 1;
    db.prepare(`UPDATE seniors SET plan_applied = ?, config_version = ? WHERE id = ?`).run(applied, version, senior.id);
    // La primera vez (personas de antes) no hace falta molestar a su móvil: ya tiene esa configuración
    if (senior.plan_applied != null) notifyConfig(senior.id, version);
  }

  app.put('/api/seniors/:id/config', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    let cfg;
    try {
      // Las apps de la familia de antes de los botones no los mandan: se quedan los que ya estaban elegidos
      const body = req.body && typeof req.body === 'object' ? req.body : {};
      const stored = JSON.parse(ctx.senior.config_json ?? '{}').ui ?? {};
      if (body.ui && typeof body.ui === 'object') {
        for (const k of ['homeButtons', 'contactButtons', 'videoApp', 'chatApp', 'homeColumns', 'homeWide']) {
          if (body.ui[k] === undefined && stored[k] !== undefined) body.ui[k] = stored[k];
        }
      }
      // Ni el SOS: se queda el que había
      if (body.sos === undefined) body.sos = JSON.parse(ctx.senior.config_json ?? '{}').sos;
      cfg = sanitizeConfig(body, DEFAULT_CONFIG);
    } catch (err) {
      return reply.code(400).send({ error: err.message });
    }
    cfg.pinHash = cfgOf(ctx.senior).pinHash; // el PIN solo cambia por su propio endpoint
    syncSpamReports(ctx.senior.id, cfg.calls.blockedNumbers);
    return { ok: true, version: saveConfig(ctx.senior, cfg) };
  });

  /** Los números que ha bloqueado esta familia cuentan como aviso de spam para las demás. */
  function syncSpamReports(seniorId, blockedNumbers) {
    const keys = new Set(blockedNumbers.map(phoneKey).filter(Boolean));
    const current = db.prepare(`SELECT number_key FROM spam_reports WHERE senior_id = ?`).all(seniorId).map((r) => r.number_key);
    for (const k of current) if (!keys.has(k)) db.prepare(`DELETE FROM spam_reports WHERE senior_id = ? AND number_key = ?`).run(seniorId, k);
    for (const k of keys) db.prepare(`INSERT OR IGNORE INTO spam_reports(number_key, senior_id, ts) VALUES (?,?,?)`).run(k, seniorId, now());
  }

  /**
   * Cambios al momento desde el registro de llamadas o el botón de «No molestar»: se guardan sin pasar por el
   * borrador del panel (que, si tiene otros cambios a medias, sigue con ellos).
   */
  function patchConfig(senior, fn) {
    const cfg = sanitizeConfig(fn(cfgOf(senior)), DEFAULT_CONFIG);
    cfg.pinHash = cfgOf(senior).pinHash;
    syncSpamReports(senior.id, cfg.calls.blockedNumbers);
    return { cfg, version: saveConfig(senior, cfg) };
  }

  // Bloquear, permitir o dejar como estaba un número: { number, list: 'blocked' | 'allowed' | null }
  app.post('/api/seniors/:id/numbers', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const [number] = sanitizeNumbers([req.body?.number]);
    if (!number) return reply.code(400).send({ error: 'Número no válido' });
    const list = req.body?.list ?? null;
    if (![null, 'blocked', 'allowed'].includes(list)) return reply.code(400).send({ error: 'Lista no válida' });
    const key = phoneKey(number);
    const { cfg, version } = patchConfig(ctx.senior, (c) => {
      const without = (l) => l.filter((n) => phoneKey(n) !== key);
      c.calls.blockedNumbers = without(c.calls.blockedNumbers);
      c.calls.allowedNumbers = without(c.calls.allowedNumbers);
      if (list === 'blocked') c.calls.blockedNumbers.unshift(number);
      if (list === 'allowed') c.calls.allowedNumbers.unshift(number);
      return c;
    });
    return { ok: true, version, blockedNumbers: cfg.calls.blockedNumbers, allowedNumbers: cfg.calls.allowedNumbers };
  });

  // «No molestar» a mano: { manual: 'on' | 'off' | null, minutes } (sin minutos, hasta que lo quiten)
  app.post('/api/seniors/:id/quiet', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const manual = req.body?.manual ?? null;
    if (![null, 'on', 'off'].includes(manual)) return reply.code(400).send({ error: 'Valor no válido' });
    const minutes = Number(req.body?.minutes);
    const until = manual && Number.isFinite(minutes) && minutes > 0 ? now() + Math.min(minutes, 7 * 24 * 60) * 60_000 : null;
    const { cfg, version } = patchConfig(ctx.senior, (c) => ({ ...c, quiet: { ...c.quiet, manual, manualUntil: until } }));
    return { ok: true, version, quiet: cfg.quiet };
  });

  /**
   * Su registro de llamadas de los últimos días, con quién es (si se sabe) y pistas de spam: número oculto,
   * extranjero, llama mucho sin que lo coja o lo han bloqueado otras familias.
   */
  app.get('/api/seniors/:id/calls', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const { senior } = ctx;
    const days = Math.min(30, Math.max(1, Number(req.query.days) || 7));
    const rows = db.prepare(`SELECT id, number, number_key, direction, result, reason, duration, ts FROM calls
      WHERE senior_id = ? AND ts >= ? ORDER BY ts DESC LIMIT 500`).all(senior.id, now() - days * 86400_000);
    const cfg = cfgOf(senior);
    const names = new Map();
    for (const c of senior.phonebook_json ? JSON.parse(senior.phonebook_json) : []) {
      for (const n of c.numbers) if (phoneKey(n)) names.set(phoneKey(n), { name: c.name, known: 'phonebook' });
    }
    for (const c of cfg.contacts) if (phoneKey(c.phone)) names.set(phoneKey(c.phone), { name: c.name, known: 'family' });
    const blocked = new Set(cfg.calls.blockedNumbers.map(phoneKey));
    const allowed = new Set(cfg.calls.allowedNumbers.map(phoneKey));
    const stats = new Map(); // por número: cuántas veces ha llamado y si alguna se ha contestado
    for (const r of rows) {
      if (!r.number_key || r.direction !== 'in') continue;
      const s = stats.get(r.number_key) ?? { count: 0, answered: false };
      s.count++;
      if (r.result === 'answered') s.answered = true;
      stats.set(r.number_key, s);
    }
    const reportsOf = db.prepare(`SELECT COUNT(*) AS n FROM spam_reports WHERE number_key = ? AND senior_id <> ?`);
    const lang = langOf(req);
    const home = dialCodeOf(cfg.country) ?? '34';
    const reports = new Map();
    return rows.map((r) => {
      const who = r.number_key ? names.get(r.number_key) : null;
      const key = r.number_key;
      if (key && !reports.has(key)) reports.set(key, reportsOf.get(key, senior.id).n);
      const s = key ? stats.get(key) : null;
      const hints = [];
      if (!who) {
        if (!key) hints.push(callHint('hidden', null, lang));
        // Un prefijo de otro país es raro en quien llama a una persona mayor (sin país elegido aún, el de España)
        const cc = callingCodeOf(r.number);
        if (cc && cc !== home) hints.push(callHint('foreign', null, lang));
        if (s && s.count >= 3 && !s.answered) hints.push(callHint('missed', { count: s.count }, lang));
        if (key && reports.get(key) > 0) hints.push(callHint('reported', { n: reports.get(key) }, lang));
      }
      return {
        id: r.id,
        number: r.number,
        name: who?.name ?? null,
        known: who?.known ?? null,         // 'family' (contactos del inicio) | 'phonebook' (su agenda) | null
        direction: r.direction,
        result: r.result,
        reason: r.reason,
        duration: r.duration,
        ts: r.ts,
        list: key && blocked.has(key) ? 'blocked' : key && allowed.has(key) ? 'allowed' : null,
        hints,
        suspect: hints.length > 0,
      };
    });
  });

  app.post('/api/seniors/:id/pin', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const pin = String(req.body?.pin ?? '');
    if (!/^\d{4,8}$/.test(pin)) return reply.code(400).send({ error: 'El PIN debe tener entre 4 y 8 números' });
    const cfg = cfgOf(ctx.senior);
    cfg.pinHash = sha256(`cerca:${ctx.senior.id}:${pin}`);
    return { ok: true, version: saveConfig(ctx.senior, cfg) };
  });

  app.post('/api/seniors/:id/pair-code', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    let code;
    do { code = String(Math.floor(100000 + Math.random() * 900000)); }
    while (db.prepare(`SELECT 1 FROM seniors WHERE pair_code = ? AND pair_expires > ?`).get(code, now()));
    const expires = now() + PAIR_CODE_MINUTES * 60_000;
    db.prepare(`UPDATE seniors SET pair_code = ?, pair_expires = ? WHERE id = ?`).run(code, expires, ctx.senior.id);
    return { code, expires };
  });

  app.post('/api/seniors/:id/unpair', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    deviceSockets.get(ctx.senior.id)?.close();
    // La agenda y las apps eran de ese móvil: se borran (si se vuelve a emparejar, las manda otra vez)
    db.prepare(`UPDATE seniors SET device_token_hash = NULL, device_info = NULL, fcm_token = NULL,
      apps_json = NULL, phonebook_json = NULL, phonebook_at = NULL, book_photos_json = NULL,
      pending_commands = NULL WHERE id = ?`).run(ctx.senior.id);
    icons.clear(ctx.senior.id);
    return { ok: true };
  });

  app.post('/api/seniors/:id/locate', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const live = sendToDevice(ctx.senior.id, { type: 'locate' });
    // Si no está conectado, se le despierta por FCM; y por si acaso, queda pendiente para el siguiente latido
    const pushed = !live && await pushToDevice(ctx.senior.id, { type: 'locate' });
    db.prepare(`UPDATE seniors SET locate_requested = 1 WHERE id = ?`).run(ctx.senior.id);
    return { ok: true, live, pushed };
  });

  // "Hacerlo sonar en su móvil": que la familia compruebe que el timbre elegido se oye (suena unos segundos)
  app.post('/api/seniors/:id/ring-test', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const msg = { type: 'ring', ringtone: cfgOf(ctx.senior).calls.ringtone };
    const live = sendToDevice(ctx.senior.id, msg);
    const pushed = !live && await pushToDevice(ctx.senior.id, msg);
    return { ok: true, live, pushed };
  });

  // ---------- Órdenes para su móvil (desinstalar una app, borrar un contacto de su agenda) ----------
  // Por la conexión en vivo si está conectado; si no, quedan en cola y se le dan en el siguiente latido
  // o al conectarse. Así no se pierden aunque tenga el móvil apagado.

  /**
   * Desde qué versión de Grandpa entiende su móvil cada orden. A las versiones viejas se les guardan hasta que
   * se actualicen (si no, la recibirían, no harían nada y se perdería).
   */
  const COMMAND_SINCE = { uninstall: '1.0.3', deleteContact: '1.0.3', setContactPhoto: '1.0.4', update: '1.0.17' };
  const understands = (appVersion, command) => versionAtLeast(appVersion, COMMAND_SINCE[command.type] ?? '999');
  const deviceAppVersion = (seniorId) => {
    const row = db.prepare(`SELECT status_json FROM seniors WHERE id = ?`).get(seniorId);
    return row?.status_json ? JSON.parse(row.status_json).appVersion : null;
  };

  function sendCommand(seniorId, command) {
    if (understands(deviceAppVersion(seniorId), command) && sendToDevice(seniorId, command)) return true;
    const row = db.prepare(`SELECT pending_commands FROM seniors WHERE id = ?`).get(seniorId);
    // La misma orden otra vez (o otra foto para el mismo contacto) sustituye a la anterior
    const same = (c) => c.type === command.type && c.pkg === command.pkg && c.key === command.key;
    const list = (row?.pending_commands ? JSON.parse(row.pending_commands) : []).filter((c) => !same(c));
    list.push(command);
    db.prepare(`UPDATE seniors SET pending_commands = ? WHERE id = ?`).run(JSON.stringify(list.slice(-30)), seniorId);
    return false;
  }

  /**
   * Manda la orden y dice a la familia cómo ha ido: live = la tiene ya; needsUpdate = su móvil tiene una versión
   * que no la entiende y la hará cuando se actualice; si no, la recibirá en cuanto se conecte.
   */
  function commandReply(seniorId, command) {
    const needsUpdate = !understands(deviceAppVersion(seniorId), command);
    return { ok: true, live: sendCommand(seniorId, command), needsUpdate };
  }

  /** Las órdenes pendientes que entiende su móvil ([appVersion]); salen de la cola: ya se le entregan. */
  function takeCommands(seniorId, appVersion) {
    const row = db.prepare(`SELECT pending_commands FROM seniors WHERE id = ?`).get(seniorId);
    const list = row?.pending_commands ? JSON.parse(row.pending_commands) : [];
    const now = list.filter((c) => understands(appVersion, c));
    if (now.length) {
      const later = list.filter((c) => !understands(appVersion, c));
      db.prepare(`UPDATE seniors SET pending_commands = ? WHERE id = ?`).run(later.length ? JSON.stringify(later) : null, seniorId);
    }
    return now;
  }

  /** Las fotos que la familia ha puesto a contactos de su agenda: { clave: '/uploads/…' }. */
  const bookPhotosOf = (senior) => (senior.book_photos_json ? JSON.parse(senior.book_photos_json) : {});

  /**
   * Desinstalar una app de su móvil. Android no deja hacerlo sin confirmar: en su móvil sale la pregunta de
   * Android y alguien tiene que tocar "Aceptar". Las de fábrica no se pueden desinstalar (se bloquean).
   */
  // El icono de una de sus apps. La familia lo pide con ?v=<hash>: si cambia, cambia la URL, así que se guarda en caché
  app.get('/api/seniors/:id/apps/:pkg/icon', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const icon = icons.get(ctx.senior.id, String(req.params.pkg));
    if (!icon) return reply.code(404).send({ error: 'Sin icono' });
    reply.header('Cache-Control', 'private, max-age=604800').header('ETag', `"${icon.hash}"`);
    if (req.headers['if-none-match'] === `"${icon.hash}"`) return reply.code(304).send();
    return reply.type('image/png').send(icon.png);
  });

  app.post('/api/seniors/:id/uninstall', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const pkg = String(req.body?.pkg ?? '');
    const apps = ctx.senior.apps_json ? JSON.parse(ctx.senior.apps_json) : [];
    const app = apps.find((a) => a.pkg === pkg);
    if (!app) return reply.code(404).send({ error: 'Esa aplicación ya no está en su móvil' });
    if (app.removable === false) return reply.code(400).send({ error: 'Es una aplicación de fábrica: no se puede desinstalar, solo bloquear' });
    return commandReply(ctx.senior.id, { type: 'uninstall', pkg });
  });

  /**
   * «Actualizar ahora»: su móvil busca la última Grandpa de descargas y la instala ya (si no está en una llamada), sin
   * esperar a que no se use. Solo la APK de la web; la de Google Play se actualiza desde Google Play. Las versiones
   * anteriores a la 1.0.17 no lo entienden: no se les guarda (se actualizarán solas) y se avisa a la familia.
   */
  app.post('/api/seniors/:id/update-app', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const status = ctx.senior.status_json ? JSON.parse(ctx.senior.status_json) : null;
    if (!status) return reply.code(409).send({ error: 'Su móvil aún no se ha conectado' });
    if (status.selfUpdate === false) return reply.code(400).send({ error: 'Su móvil tiene Grandpa de Google Play: se actualiza desde Google Play' });
    const command = { type: 'update' };
    if (!understands(status.appVersion, command)) return { ok: true, live: false, needsUpdate: true };
    return commandReply(ctx.senior.id, command);
  });

  /**
   * Borrar un contacto de la agenda de su móvil (no pide confirmación allí). Se quita ya de la lista que ve
   * la familia; su móvil manda la agenda de nuevo después de borrarlo (o de no poder).
   */
  app.post('/api/seniors/:id/phonebook/delete', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const key = String(req.body?.key ?? '');
    const book = ctx.senior.phonebook_json ? JSON.parse(ctx.senior.phonebook_json) : [];
    const index = key ? book.findIndex((c) => c.key === key) : -1;
    if (index < 0) return reply.code(404).send({ error: 'Ese contacto ya no está en su agenda' });
    book.splice(index, 1);
    const photos = bookPhotosOf(ctx.senior);
    delete photos[key];
    db.prepare(`UPDATE seniors SET phonebook_json = ?, book_photos_json = ? WHERE id = ?`)
      .run(JSON.stringify(book), JSON.stringify(photos), ctx.senior.id);
    return commandReply(ctx.senior.id, { type: 'deleteContact', key });
  });

  /**
   * Poner foto a un contacto de su agenda (aunque no esté en el inicio). La foto se sube antes con
   * /api/seniors/:id/photo; su móvil la descarga y la guarda en el contacto de Android: así sale en su
   * agenda y cuando llama.
   */
  app.post('/api/seniors/:id/phonebook/photo', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const key = String(req.body?.key ?? '');
    const photo = String(req.body?.photo ?? '');
    const book = ctx.senior.phonebook_json ? JSON.parse(ctx.senior.phonebook_json) : [];
    if (!key || !book.some((c) => c.key === key)) return reply.code(404).send({ error: 'Ese contacto ya no está en su agenda' });
    // Solo fotos subidas para esta persona
    const file = photo.match(/^\/uploads\/([\w.-]+)$/)?.[1];
    if (!file || !file.startsWith(`${ctx.senior.id}-`) || !fs.existsSync(path.join(uploadsDir, file))) {
      return reply.code(400).send({ error: 'Foto no válida' });
    }
    const photos = bookPhotosOf(ctx.senior);
    photos[key] = photo;
    db.prepare(`UPDATE seniors SET book_photos_json = ? WHERE id = ?`).run(JSON.stringify(photos), ctx.senior.id);
    return commandReply(ctx.senior.id, { type: 'setContactPhoto', key, photo });
  });

  app.get('/api/seniors/:id/locations', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    // El recorrido es de pago: sin plan solo se ve la última posición (la del resumen)
    if (!planFor(ctx.senior).premium) return [];
    const since = Number(req.query.since ?? now() - 24 * 3600_000);
    return db.prepare(`SELECT lat, lng, accuracy, battery, source, ts FROM locations WHERE senior_id = ? AND ts >= ? ORDER BY ts ASC LIMIT 5000`)
      .all(ctx.senior.id, since);
  });

  // Sus trayectos de los últimos días (src/trips.js), el más reciente primero, cada uno con su camino. De pago, como
  // el recorrido.
  app.get('/api/seniors/:id/trips', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    if (!planFor(ctx.senior).premium) return [];
    const days = Math.min(90, Math.max(1, Number(req.query.days) || 30));
    const points = db.prepare(`SELECT lat, lng, accuracy, ts FROM locations WHERE senior_id = ? AND ts >= ? ORDER BY ts ASC`)
      .all(ctx.senior.id, now() - days * 86400_000);
    return findTrips(points, cfgOf(ctx.senior).location.zones, now()).reverse();
  });

  app.get('/api/seniors/:id/alerts', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const en = langOf(req) === 'en';
    return db.prepare(`SELECT * FROM alerts WHERE senior_id = ? ORDER BY ts DESC LIMIT 100`).all(ctx.senior.id)
      .map(({ message_en: messageEn, ...a }) => (en && messageEn ? { ...a, message: messageEn } : a));
  });

  app.post('/api/seniors/:id/alerts/ack', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    db.prepare(`UPDATE alerts SET acknowledged = 1 WHERE senior_id = ?`).run(ctx.senior.id);
    return { ok: true };
  });

  // Borrar avisos (para toda su familia): uno, o todos los ya vistos de una vez (p. ej. los de las pruebas)
  app.delete('/api/seniors/:id/alerts/:alertId', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const r = db.prepare(`DELETE FROM alerts WHERE id = ? AND senior_id = ?`).run(Number(req.params.alertId), ctx.senior.id);
    if (!r.changes) return reply.code(404).send({ error: 'Ese aviso ya no está' });
    return { ok: true };
  });

  app.post('/api/seniors/:id/alerts/clear', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const r = db.prepare(`DELETE FROM alerts WHERE senior_id = ? AND acknowledged = 1`).run(ctx.senior.id);
    return { ok: true, deleted: Number(r.changes) };
  });

  // La temperatura donde está, para su inicio (src/weather.js). En las pruebas no sale a internet
  const weather = createWeather({
    fetchImpl: weatherFetch !== undefined ? weatherFetch : process.env.NODE_TEST_CONTEXT ? null : globalThis.fetch,
    log: app.log,
  });

  // Sus SMS para el titular (src/sms.js): solo en la APK de la web
  const sms = createSms({
    app, db, requireSenior, requireDevice, now,
    notifyOwners: (seniorId, title, body, data) => notifyMembers(seniorId, title, body, data, { ownersOnly: true }),
    // Que su móvil haga un latido ya (y se entere de si tiene que mandar sus SMS)
    nudgeDevice: (seniorId) => { if (!sendToDevice(seniorId, { type: 'sync' })) pushToDevice(seniorId, { type: 'sync' }).catch(() => {}); },
  });

  app.post('/api/seniors/:id/members', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    const other = q.userByEmail.get(String(req.body?.email ?? ''));
    if (!other) return reply.code(404).send({ error: 'Esa persona tiene que crear antes su cuenta en Find My Grandpa' });
    db.prepare(`INSERT OR IGNORE INTO members(senior_id, user_id, role) VALUES (?,?, 'member')`).run(ctx.senior.id, other.id);
    return { ok: true };
  });

  app.delete('/api/seniors/:id/members/:userId', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    if (ctx.senior.role !== 'owner') return reply.code(403).send({ error: 'Solo quien lo creó puede quitar familiares' });
    db.prepare(`DELETE FROM members WHERE senior_id = ? AND user_id = ? AND role != 'owner'`).run(ctx.senior.id, Number(req.params.userId));
    return { ok: true };
  });

  // ======================================================================
  // SUSCRIPCIÓN (Google Play)
  // ======================================================================
  const PENDING = 'SUBSCRIPTION_STATE_PENDING';

  function storeSubscription(token, info, { seniorId = null, userId = null } = {}) {
    const t = now();
    db.prepare(`INSERT INTO subscriptions(purchase_token, senior_id, user_id, product_id, base_plan_id, state, entitled, expires_at, auto_renew, test, created_at, updated_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(purchase_token) DO UPDATE SET
                  senior_id = COALESCE(excluded.senior_id, subscriptions.senior_id),
                  user_id = COALESCE(excluded.user_id, subscriptions.user_id),
                  product_id = excluded.product_id, base_plan_id = excluded.base_plan_id, state = excluded.state,
                  entitled = excluded.entitled, expires_at = excluded.expires_at, auto_renew = excluded.auto_renew,
                  test = excluded.test, updated_at = excluded.updated_at`)
      .run(token, seniorId, userId, info.productId, info.basePlanId, info.state, info.entitled ? 1 : 0,
        info.expiresAt, info.autoRenew ? 1 : 0, info.test ? 1 : 0, t, t);
    // Al volver a suscribirse o cambiar de plan, Google da un token nuevo y el anterior deja de valer
    if (info.linkedToken && info.linkedToken !== token) {
      db.prepare(`UPDATE subscriptions SET entitled = 0, updated_at = ? WHERE purchase_token = ?`).run(t, info.linkedToken);
    }
  }

  /**
   * La app Android manda aquí cada compra (y las que encuentra al abrirse, por si alguna no llegó).
   * Se comprueba con Google, se confirma (si no, Google la devuelve a los 3 días) y la persona pasa a tener plan.
   */
  app.post('/api/seniors/:id/subscription', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    if (!billing) return { ok: true, pending: false, plan: planFor(ctx.senior) };
    const token = String(req.body?.purchaseToken ?? '');
    if (!/^[\w.:-]{20,4096}$/.test(token)) return reply.code(400).send({ error: 'Compra no válida' });
    if (!playApi.enabled) return reply.code(503).send({ error: 'Los pagos aún no están activados en el servidor. Inténtalo más tarde.' });
    if (tooMany(`sub:${ctx.user.id}`, 30)) return reply.code(429).send({ error: 'Demasiados intentos, espera unos minutos' });

    const existing = db.prepare(`SELECT senior_id FROM subscriptions WHERE purchase_token = ?`).get(token);
    if (existing?.senior_id && existing.senior_id !== ctx.senior.id) {
      return reply.code(409).send({ error: 'Esta suscripción ya se está usando para otra persona' });
    }
    let sub;
    try {
      sub = await playApi.getSubscription(token);
    } catch (err) {
      app.log.warn({ err: err.message }, 'Google Play: no se ha podido comprobar la compra');
      return reply.code(502).send({ error: 'No se ha podido comprobar el pago con Google Play. Inténtalo de nuevo en un rato.' });
    }
    if (!sub) return reply.code(400).send({ error: 'Google Play no reconoce esta compra' });
    const info = summarizeSubscription(sub);
    if (!env.playProducts.includes(info.productId)) return reply.code(400).send({ error: 'Esta compra no es una suscripción de la app' });
    if (info.accountRef && info.accountRef !== accountRef(ctx.user.id)) {
      return reply.code(403).send({ error: 'Esta suscripción la ha comprado otra cuenta' });
    }

    storeSubscription(token, info, { seniorId: ctx.senior.id, userId: ctx.user.id });
    if (!info.acknowledged && info.state !== PENDING && info.entitled) await playApi.acknowledge(info.productId, token);
    syncPlan(ctx.senior.id);
    const fresh = db.prepare(`SELECT * FROM seniors WHERE id = ?`).get(ctx.senior.id);
    // pending = pago en efectivo u otro que aún no se ha completado: tendrá plan cuando Google lo confirme
    return { ok: true, pending: info.state === PENDING, plan: planFor(fresh) };
  });

  app.post('/api/seniors/:id/photo', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx) return;
    return savePhoto(req, reply, ctx.senior.id);
  });

  /** La foto de un contacto (de la familia o de su propio móvil): se guarda y se devuelve su ruta (/uploads/…). */
  async function savePhoto(req, reply, seniorId) {
    const file = await req.file();
    if (!file) return reply.code(400).send({ error: 'Falta la foto' });
    const ext = { 'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp' }[file.mimetype];
    if (!ext) return reply.code(400).send({ error: 'Formato no admitido (JPG, PNG o WebP)' });
    const name = `${seniorId}-${randomToken(12)}.${ext}`;
    await pipeline(file.file, fs.createWriteStream(path.join(uploadsDir, name)));
    if (file.file.truncated) {
      fs.rmSync(path.join(uploadsDir, name), { force: true });
      return reply.code(400).send({ error: 'La foto pesa demasiado (máx. 5 MB)' });
    }
    return { photo: `/uploads/${name}` };
  }

  // ======================================================================
  // API DEL DISPOSITIVO
  // ======================================================================
  app.post('/api/device/pair', async (req, reply) => {
    if (tooMany(`pair:${req.ip}`, 20)) return reply.code(429).send({ error: 'Demasiados intentos' });
    const code = String(req.body?.code ?? '').replace(/\D/g, '');
    const senior = db.prepare(`SELECT * FROM seniors WHERE pair_code = ? AND pair_expires > ?`).get(code, now());
    if (!senior) return reply.code(404).send({ error: 'Código incorrecto o caducado' });
    const token = randomToken();
    deviceSockets.get(senior.id)?.close(); // si había otro móvil emparejado, se desconecta
    const { id: deviceId, ...device } = req.body?.device ?? {};
    // Puede ser otro móvil: su lista de apps y su agenda llegan con el primer latido
    db.prepare(`UPDATE seniors SET device_token_hash = ?, device_info = ?, fcm_token = NULL, pair_code = NULL, pair_expires = NULL,
      last_seen = ?, apps_json = NULL, phonebook_json = NULL, phonebook_at = NULL, book_photos_json = NULL,
      pending_commands = NULL WHERE id = ?`)
      .run(sha256(token), JSON.stringify(device), now(), senior.id);
    icons.clear(senior.id);
    startTrial(senior, deviceId);
    return { token, seniorId: senior.id, name: senior.name };
  });

  /**
   * El mes gratis empieza al emparejar su móvil por primera vez. Si ese móvil ya tuvo su mes gratis
   * (con esta persona o con otra que se borró), sigue contando desde entonces.
   */
  function startTrial(senior, deviceId) {
    if (senior.trial_started_at) return syncPlan(senior.id);
    let startedAt = now();
    if (typeof deviceId === 'string' && /^[\w-]{4,64}$/.test(deviceId)) {
      const ref = deviceRef(deviceId);
      db.prepare(`INSERT OR IGNORE INTO trials(device_hash, started_at) VALUES (?, ?)`).run(ref, startedAt);
      startedAt = db.prepare(`SELECT started_at FROM trials WHERE device_hash = ?`).get(ref).started_at;
    }
    db.prepare(`UPDATE seniors SET trial_started_at = ? WHERE id = ?`).run(startedAt, senior.id);
    syncPlan(senior.id);
  }

  // Token de Firebase del móvil del mayor, para despertarlo al instante (cambios, "¿dónde está?")
  app.post('/api/device/fcm', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const token = String(req.body?.token ?? '');
    if (!/^[\w:-]{20,4096}$/.test(token)) return reply.code(400).send({ error: 'Token no válido' });
    db.prepare(`UPDATE seniors SET fcm_token = ? WHERE id = ?`).run(token, senior.id);
    return { ok: true };
  });

  // Su país, desde el asistente de Grandpa (viene marcado el de su SIM). Con ifEmpty, solo si aún no hay ninguno:
  // así los móviles que ya estaban instalados lo ponen solos, sin pisar el que haya elegido la familia.
  app.post('/api/device/country', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const country = countryCode(req.body?.country);
    if (!country) return reply.code(400).send({ error: 'País no válido' });
    const cfg = cfgOf(senior);
    if (cfg.country === country || (req.body?.ifEmpty === true && cfg.country)) return { ok: true, version: senior.config_version, country: cfg.country };
    cfg.country = country;
    return { ok: true, version: saveConfig(senior, sanitizeConfig(cfg, DEFAULT_CONFIG), { notifyDevice: false }), country };
  });

  // El mayor marca o desmarca un favorito desde su agenda. Se guarda en la misma lista que edita la familia.
  app.post('/api/device/favorites', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const phone = String(req.body?.phone ?? '').replace(/[^\d+*#]/g, '').slice(0, 30);
    const key = phoneKey(phone);
    if (!key) return reply.code(400).send({ error: 'Número no válido' });
    const cfg = cfgOf(senior);
    const index = cfg.contacts.findIndex((c) => phoneKey(c.phone) === key);
    if (req.body?.favorite === false) {
      if (index < 0) return { ok: true, version: senior.config_version };
      const [gone] = cfg.contacts.splice(index, 1);
      if (cfg.sosContactId === gone.id) cfg.sosContactId = cfg.contacts[0]?.id ?? null;
    } else {
      if (index >= 0) return { ok: true, version: senior.config_version };
      if (cfg.contacts.length >= 12) return reply.code(400).send({ error: 'Ya hay 12 favoritos. Quita alguno antes de añadir otro.' });
      const name = String(req.body?.name ?? '').trim().slice(0, 40) || phone;
      cfg.contacts.push({ id: randomToken(6), name, phone, photo: null, whatsapp: false });
    }
    // El propio móvil ya va a sincronizar: no hace falta avisarle
    return { ok: true, version: saveConfig(senior, sanitizeConfig(cfg, DEFAULT_CONFIG), { notifyDevice: false }) };
  });

  /**
   * Lo que se ha cambiado en su propio móvil (menú de la familia → «Personalizar»): contactos del inicio, botones,
   * SOS, letra… Solo llega lo que se ha tocado allí (applyDeviceSections). `merge`: lo cambió antes de vincularlo, y
   * sus contactos se juntan con los que ya tuviera la familia. El propio móvil pide la configuración después.
   */
  app.post('/api/device/config', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const sections = req.body?.sections;
    if (!sections || typeof sections !== 'object') return reply.code(400).send({ error: 'Faltan los cambios' });
    const stored = cfgOf(senior);
    let cfg;
    try {
      cfg = sanitizeConfig(applyDeviceSections(stored, sections, { merge: req.body?.merge === true }), DEFAULT_CONFIG);
    } catch (err) {
      return reply.code(400).send({ error: err.message });
    }
    cfg.pinHash = stored.pinHash; // el PIN solo cambia por su propio endpoint
    return { ok: true, version: saveConfig(senior, cfg, { notifyDevice: false }) };
  });

  // La foto que le ponen a un contacto desde su móvil (de su galería)
  app.post('/api/device/photo', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    return savePhoto(req, reply, senior.id);
  });

  app.get('/api/device/config', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    return { version: senior.config_version, seniorId: senior.id, name: senior.name, config: deviceConfigOf(senior) };
  });

  app.post('/api/device/heartbeat', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const b = req.body ?? {};
    const prev = senior.status_json ? JSON.parse(senior.status_json) : {};
    const status = {
      battery: Number.isFinite(b.battery) ? b.battery : null,
      charging: Boolean(b.charging),
      isDefaultHome: b.isDefaultHome !== false,
      isDefaultDialer: b.isDefaultDialer !== false,
      locationPermission: b.locationPermission ?? null,
      locationEnabled: b.locationEnabled !== false,
      appVersion: String(b.appVersion ?? ''),
      // false = la familia ha elegido timbre pero falta el permiso de "Modificar ajustes del sistema"
      ringtoneAllowed: typeof b.ringtoneAllowed === 'boolean' ? b.ringtoneAllowed : null,
      // false = falta el permiso de Contactos: la familia no puede ver su agenda
      contactsAllowed: typeof b.contactsAllowed === 'boolean' ? b.contactsAllowed : null,
      // false = no puede borrar contactos de su agenda (falta el permiso de modificar contactos)
      contactsWritable: typeof b.contactsWritable === 'boolean' ? b.contactsWritable : null,
      // «Su móvil» (null = versión vieja de la app o el móvil no lo tiene, p. ej. sin NFC)
      wifiEnabled: optBool(b.wifiEnabled),
      mobileDataEnabled: optBool(b.mobileDataEnabled),
      airplaneMode: optBool(b.airplaneMode),
      nfcEnabled: optBool(b.nfcEnabled),
      quietActive: optBool(b.quietActive),     // «No molestar» puesto ahora
      dndAccess: optBool(b.dndAccess),         // tiene «Acceso a No molestar» (para silenciar también los avisos)
      fontScale: Number.isFinite(b.fontScale) ? Math.round(b.fontScale * 100) / 100 : null, // letra del sistema (columnas de sus apps)
      secureSettings: optBool(b.secureSettings), // preparado por cable: enciende la ubicación solo y simplifica los accesos rápidos
      smsAllowed: optBool(b.smsAllowed),         // la APK de la web con permiso de SMS (para mandar sus SMS al titular)
      selfUpdate: optBool(b.selfUpdate),         // true = la APK de la web (se actualiza sola y a distancia); false = Google Play
      ts: now(),
    };
    db.prepare(`UPDATE seniors SET status_json = ? WHERE id = ?`).run(JSON.stringify(status), senior.id);
    if (Array.isArray(b.apps)) {
      // removable: false = de fábrica (no se puede desinstalar); sin el dato (móviles con versiones viejas), null
      const apps = b.apps.slice(0, 300).map((a) => ({
        pkg: String(a.pkg).slice(0, 150),
        label: String(a.label).slice(0, 60),
        removable: typeof a.removable === 'boolean' ? a.removable : null,
      }));
      db.prepare(`UPDATE seniors SET apps_json = ? WHERE id = ?`).run(JSON.stringify(apps), senior.id);
      icons.prune(senior.id, apps.map((a) => a.pkg)); // fuera los iconos de las que ya no tiene
    }
    const book = sanitizePhoneBook(b.phoneBook);
    if (book) db.prepare(`UPDATE seniors SET phonebook_json = ?, phonebook_at = ? WHERE id = ?`).run(JSON.stringify(book), now(), senior.id);

    // Avisos de configuración rota (solo cuando cambia de bien a mal, para no spamear)
    const cfg = deviceConfigOf(senior); // la que de verdad tiene su móvil
    const problems = [];
    if (!status.isDefaultHome && prev.isDefaultHome !== false) problems.push('not_home');
    if (!status.isDefaultDialer && prev.isDefaultDialer !== false) problems.push('not_dialer');
    if (cfg.location.mode !== 'off' && status.locationPermission !== 'always' && prev.locationPermission === 'always') {
      problems.push('location_permission');
    }
    if (cfg.location.mode !== 'off' && !status.locationEnabled && prev.locationEnabled !== false) problems.push('location_off');
    if (problems.length) createAlert(senior, 'setup_problem', alertTexts('setup_problem', { problems }));

    if (status.battery != null && !status.charging && status.battery <= cfg.alerts.lowBatteryPercent
        && (prev.battery == null || prev.battery > cfg.alerts.lowBatteryPercent)) {
      createAlert(senior, 'low_battery', alertTexts('low_battery', { battery: status.battery }));
    }

    // Su móvil ha cambiado de versión (se ha actualizado): que pida otra vez la configuración entera. Cada
    // versión guarda solo lo que conoce y, sin esto, lo nuevo (contactos ocultos, carpetas…) que la familia
    // guardó antes de actualizar no le llegaba hasta el siguiente cambio.
    let configVersion = senior.config_version;
    if (status.appVersion && senior.config_app_version !== status.appVersion) {
      configVersion += 1;
      db.prepare(`UPDATE seniors SET config_version = ?, config_app_version = ? WHERE id = ?`)
        .run(configVersion, status.appVersion, senior.id);
    }
    const locate = senior.locate_requested === 1;
    if (locate) db.prepare(`UPDATE seniors SET locate_requested = 0 WHERE id = ?`).run(senior.id);
    return {
      configVersion,
      locate,
      // Si no las tiene (recién emparejado o desemparejado antes), que su móvil las mande otra vez ya
      needApps: !senior.apps_json && !Array.isArray(b.apps),
      needPhoneBook: !senior.phonebook_json && !book && status.contactsAllowed !== false,
      // Órdenes de la familia: desinstalar apps, borrar contactos
      commands: takeCommands(senior.id, status.appVersion),
      // Los iconos de sus apps que faltan (Grandpa 1.0.8+ los manda; las de antes no lo leen)
      missingIcons: icons.missing(senior.id, Array.isArray(b.apps) ? b.apps : JSON.parse(senior.apps_json ?? '[]')),
      // Que mande sus SMS al titular (lo ha activado; solo lo hace la APK de la web)
      shareSms: sms.shareFor(senior),
      // La temperatura donde está (su última posición), para su inicio
      weather: (() => {
        const last = db.prepare(`SELECT lat, lng FROM locations WHERE senior_id = ? ORDER BY ts DESC LIMIT 1`).get(senior.id);
        return weather.current(last?.lat, last?.lng);
      })(),
    };
  });

  app.post('/api/device/locations', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const items = (Array.isArray(req.body) ? req.body : [req.body]).slice(0, 500);
    let n = 0;
    for (const l of items) {
      const lat = Number(l?.lat), lng = Number(l?.lng);
      if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue;
      const ts = Number.isFinite(l.ts) ? Math.min(l.ts, now()) : now();
      q.insertLocation.run(senior.id, lat, lng, Number(l.accuracy) || null, Number.isFinite(l.battery) ? l.battery : null,
        String(l.source ?? 'gps').slice(0, 20), ts);
      n++;
    }
    return { ok: true, stored: n };
  });

  // Registro de llamadas: las manda al acabar cada una (y las que no pudo mandar, después)
  const CALL_RESULTS = ['answered', 'missed', 'rejected', 'silenced', 'blocked'];
  // Los iconos de sus apps, de 20 en 20 (PNG pequeños en base64): pueden pasar del límite normal de 1 MB
  app.post('/api/device/app-icons', { bodyLimit: 3 * 1024 * 1024 }, async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    return { ok: true, stored: icons.save(senior.id, req.body, now()) };
  });

  app.post('/api/device/calls', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const items = (Array.isArray(req.body) ? req.body : [req.body]).slice(0, 500);
    const insert = db.prepare(`INSERT OR IGNORE INTO calls(senior_id, number, number_key, direction, result, reason, duration, ts)
      VALUES (?,?,?,?,?,?,?,?)`);
    let n = 0;
    for (const c of items) {
      if (!c || !CALL_RESULTS.includes(c.result)) continue;
      const number = String(c.number ?? '').replace(/[^\d+*#]/g, '').slice(0, 30);
      const ts = Number.isFinite(c.ts) ? Math.min(c.ts, now()) : now();
      const reason = ['blocked_number', 'unknown', 'quiet'].includes(c.reason) ? c.reason : null;
      const duration = Number.isFinite(c.duration) && c.duration >= 0 ? Math.round(c.duration) : null;
      n += Number(insert.run(senior.id, number, phoneKey(number), c.direction === 'out' ? 'out' : 'in', c.result, reason, duration, ts).changes);
    }
    return { ok: true, stored: n };
  });

  app.post('/api/device/alert', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    const { type, lat, lng, zoneName, contactName } = req.body ?? {};
    const la = Number.isFinite(lat) ? lat : null;
    const ln = Number.isFinite(lng) ? lng : null;
    if (la != null && ln != null) q.insertLocation.run(senior.id, la, ln, null, null, `alert:${type}`, now());

    let message;
    switch (type) {
      case 'sos': {
        // Grandpa 1.0.8+ dice a quién está llamando
        const number = String(req.body?.number ?? '').replace(/\D/g, '').slice(0, 15);
        const key = req.body?.call === 'emergency' ? 'sos_emergency' : req.body?.call === 'contact' ? 'sos_contact' : 'sos';
        message = alertTexts(key, { name: senior.name, number });
        break;
      }
      case 'zone_exit': message = alertTexts('zone_exit', { name: senior.name, zone: zoneName != null ? String(zoneName).slice(0, 40) : undefined }); break;
      case 'zone_enter': message = alertTexts('zone_enter', { name: senior.name, zone: zoneName != null ? String(zoneName).slice(0, 40) : undefined }); break;
      case 'auto_answer':
        message = alertTexts('auto_answer', { name: senior.name, contact: contactName != null ? String(contactName).slice(0, 40) : undefined });
        break;
      default: return reply.code(400).send({ error: 'Tipo de alerta no válido' });
    }
    // Para zone_exit comprobamos en servidor que de verdad está fuera de todas las zonas (evita falsos positivos)
    if (type === 'zone_exit' && la != null) {
      const zones = cfgOf(senior).location.zones;
      const inside = zones.some((z) => haversineMeters(la, ln, z.lat, z.lng) <= z.radius);
      if (inside) return { ok: true, ignored: true };
    }
    return { ok: true, alertId: createAlert(senior, type, message, la, ln) };
  });

  // WebSocket: canal en vivo para "¿dónde está?" y cambios de configuración
  app.get('/api/device/ws', { websocket: true }, (socket, req) => {
    const auth = String(req.headers.authorization ?? '');
    const token = auth.startsWith('Bearer ') ? auth.slice(7) : null;
    const senior = token && q.seniorByDevice.get(sha256(token));
    if (!senior) { socket.close(4001, 'unauthorized'); return; }

    deviceSockets.get(senior.id)?.close(4000, 'replaced');
    deviceSockets.set(senior.id, socket);
    q.touch.run(now(), senior.id);
    socket.send(JSON.stringify({ type: 'hello', configVersion: senior.config_version }));
    // "¿Dónde está?" pedido mientras estaba desconectado: se le pide ya, sin esperar al siguiente latido
    if (senior.locate_requested === 1) {
      db.prepare(`UPDATE seniors SET locate_requested = 0 WHERE id = ?`).run(senior.id);
      socket.send(JSON.stringify({ type: 'locate' }));
    }
    for (const command of takeCommands(senior.id, deviceAppVersion(senior.id))) socket.send(JSON.stringify(command));

    let alive = true;
    const ping = setInterval(() => {
      if (!alive) { socket.terminate(); return; }
      alive = false;
      socket.ping();
    }, 30_000);
    socket.on('pong', () => { alive = true; q.touch.run(now(), senior.id); });
    socket.on('message', () => { alive = true; q.touch.run(now(), senior.id); });
    socket.on('close', () => {
      clearInterval(ping);
      if (deviceSockets.get(senior.id) === socket) deviceSockets.delete(senior.id);
    });
  });

  app.get('/health', async () => ({ ok: true }));

  // ======================================================================
  // TAREAS PERIÓDICAS
  // ======================================================================
  function checkOffline() {
    const rows = db.prepare(`SELECT * FROM seniors WHERE device_token_hash IS NOT NULL AND offline_alerted = 0`).all();
    for (const s of rows) {
      const cfg = cfgOf(s);
      if (s.last_seen && now() - s.last_seen > cfg.alerts.offlineHours * 3600_000 && !deviceSockets.has(s.id)) {
        db.prepare(`UPDATE seniors SET offline_alerted = 1 WHERE id = ?`).run(s.id);
        createAlert(s, 'offline', alertTexts('offline', { hours: cfg.alerts.offlineHours }));
      }
    }
  }

  function purgeOldData() {
    for (const s of db.prepare(`SELECT id, config_json FROM seniors`).all()) {
      const days = mergeConfig(DEFAULT_CONFIG, JSON.parse(s.config_json)).location.retentionDays;
      db.prepare(`DELETE FROM locations WHERE senior_id = ? AND ts < ?`).run(s.id, now() - days * 86400_000);
    }
    db.prepare(`DELETE FROM alerts WHERE ts < ?`).run(now() - 90 * 86400_000);
    db.prepare(`DELETE FROM calls WHERE ts < ?`).run(now() - 30 * 86400_000); // registro de llamadas: un mes
    sms.purge(); // sus SMS: 7 días
    db.prepare(`DELETE FROM sessions WHERE expires_at < ?`).run(now());
    stats.purge(); // estadísticas de la web: dos años
  }

  /** Mes gratis: avisa 5 días antes y al acabar, y manda a su móvil la configuración sin lo de pago. */
  function checkPlans() {
    if (!billing) return;
    for (const s of db.prepare(`SELECT * FROM seniors WHERE trial_started_at IS NOT NULL`).all()) {
      syncPlan(s.id);
      const plan = planFor(s);
      if (plan.status === 'trial' && s.trial_reminded < 1 && plan.trialEndsAt - now() <= REMIND_DAYS_BEFORE * 86400_000) {
        db.prepare(`UPDATE seniors SET trial_reminded = 1 WHERE id = ?`).run(s.id);
        createAlert(s, 'trial_ending', alertTexts('trial_ending', { days: plan.trialDaysLeft }));
      } else if (plan.status === 'free' && s.trial_reminded < 2) {
        db.prepare(`UPDATE seniors SET trial_reminded = 2 WHERE id = ?`).run(s.id);
        // Solo al acabar el mes gratis; si deja de pagar una suscripción, ya avisa Google Play
        const everPaid = db.prepare(`SELECT 1 FROM subscriptions WHERE senior_id = ?`).get(s.id);
        if (!everPaid) {
          createAlert(s, 'trial_ended', alertTexts('trial_ended'));
        }
      }
    }
  }

  /**
   * Las suscripciones a punto de caducar (o caducadas hace poco) se vuelven a preguntar a Google:
   * si se han renovado, sigue el plan; si no, se acaba. Cada una, como mucho una vez por hora.
   */
  async function refreshSubscriptions() {
    if (!billing || !playApi.enabled) return;
    const rows = db.prepare(`SELECT purchase_token, senior_id FROM subscriptions
      WHERE expires_at < ? AND expires_at > ? AND updated_at < ?`).all(now() + 3600_000, now() - 30 * 86400_000, now() - 3600_000);
    for (const row of rows) {
      try {
        const sub = await playApi.getSubscription(row.purchase_token);
        if (sub) storeSubscription(row.purchase_token, summarizeSubscription(sub));
        else db.prepare(`UPDATE subscriptions SET entitled = 0, state = 'GONE', updated_at = ? WHERE purchase_token = ?`).run(now(), row.purchase_token);
        if (row.senior_id) syncPlan(row.senior_id);
      } catch (err) {
        app.log.warn({ err: err.message }, 'Google Play: no se ha podido renovar la comprobación');
      }
    }
  }

  const timers = [
    setInterval(checkOffline, 5 * 60_000),
    setInterval(purgeOldData, 60 * 60_000),
    setInterval(checkPlans, 10 * 60_000),
    setInterval(() => refreshSubscriptions().catch(() => {}), 30 * 60_000),
  ];
  app.addHook('onClose', async () => { timers.forEach(clearInterval); db.close(); });
  app.decorate('jobs', { checkOffline, purgeOldData, checkPlans, refreshSubscriptions });
  // Las claves de Stripe, Google y Resend (las de /admin o, si no hay, las variables de entorno): settings.get('stripe.secretKey')
  app.decorate('settings', settings);

  return app;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const app = await buildServer();
  await app.listen({ port: env.port, host: '0.0.0.0' });
}
