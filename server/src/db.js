import { DatabaseSync } from 'node:sqlite';
import fs from 'node:fs';
import path from 'node:path';

export function openDb(dataDir) {
  fs.mkdirSync(dataDir, { recursive: true });
  const db = new DatabaseSync(path.join(dataDir, 'cerca.db'));
  db.exec(`
    PRAGMA journal_mode = WAL;
    PRAGMA foreign_keys = ON;

    CREATE TABLE IF NOT EXISTS users (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      email TEXT NOT NULL UNIQUE COLLATE NOCASE,
      name TEXT NOT NULL,
      pass_hash TEXT NOT NULL,
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS sessions (
      token_hash TEXT PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      expires_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS seniors (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL,
      config_json TEXT NOT NULL,
      config_version INTEGER NOT NULL DEFAULT 1,
      pair_code TEXT,
      pair_expires INTEGER,
      device_token_hash TEXT UNIQUE,
      device_info TEXT,
      status_json TEXT,
      apps_json TEXT,
      last_seen INTEGER,
      locate_requested INTEGER NOT NULL DEFAULT 0,
      offline_alerted INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS members (
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      role TEXT NOT NULL DEFAULT 'member',
      PRIMARY KEY (senior_id, user_id)
    );

    CREATE TABLE IF NOT EXISTS locations (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      lat REAL NOT NULL,
      lng REAL NOT NULL,
      accuracy REAL,
      battery INTEGER,
      source TEXT,
      ts INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_loc_senior_ts ON locations(senior_id, ts);

    CREATE TABLE IF NOT EXISTS alerts (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      type TEXT NOT NULL,
      message TEXT NOT NULL,
      lat REAL,
      lng REAL,
      ts INTEGER NOT NULL,
      acknowledged INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX IF NOT EXISTS idx_alert_senior_ts ON alerts(senior_id, ts);

    CREATE TABLE IF NOT EXISTS push_subs (
      endpoint TEXT PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      keys_json TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS settings (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL
    );

    -- Móviles de la familia (app Cerca Familia) que reciben los avisos por Firebase
    CREATE TABLE IF NOT EXISTS fcm_tokens (
      token TEXT PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      updated_at INTEGER NOT NULL
    );

    -- Mes gratis por móvil del mayor (src/billing.js): sobrevive a borrar a la persona y volver a crearla
    CREATE TABLE IF NOT EXISTS trials (
      device_hash TEXT PRIMARY KEY,
      started_at INTEGER NOT NULL
    );

    -- Suscripciones de Google Play. Una suscripción es para una persona mayor (la paga cualquiera de su familia).
    -- Si se borra a la persona, la suscripción queda suelta y se puede pasar a otra ("Recuperar compra").
    CREATE TABLE IF NOT EXISTS subscriptions (
      purchase_token TEXT PRIMARY KEY,
      senior_id INTEGER REFERENCES seniors(id) ON DELETE SET NULL,
      user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,
      product_id TEXT,
      base_plan_id TEXT,
      state TEXT NOT NULL,
      entitled INTEGER NOT NULL DEFAULT 0,
      expires_at INTEGER,
      auto_renew INTEGER NOT NULL DEFAULT 0,
      test INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_subs_senior ON subscriptions(senior_id, expires_at);

    -- Registro de llamadas de su móvil (lo manda Grandpa al acabar cada llamada), para que la familia vea
    -- quién le llama y pueda bloquear o permitir números
    CREATE TABLE IF NOT EXISTS calls (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      number TEXT NOT NULL,          -- como lo da Android ('' = número oculto)
      number_key TEXT,               -- phoneKey (9 últimos dígitos); null = oculto
      direction TEXT NOT NULL,       -- in | out
      result TEXT NOT NULL,          -- answered | missed | rejected | silenced | blocked
      reason TEXT,                   -- por qué se silenció o bloqueó: blocked_number | unknown | quiet
      duration INTEGER,              -- segundos, si se contestó
      ts INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_calls_senior_ts ON calls(senior_id, ts);
    -- Su móvil reintenta los envíos: la misma llamada no se guarda dos veces
    CREATE UNIQUE INDEX IF NOT EXISTS idx_calls_unique ON calls(senior_id, ts, number, direction);

    -- Números que ha bloqueado alguna familia: si lo han bloqueado otras, a las demás les sale como posible spam
    CREATE TABLE IF NOT EXISTS spam_reports (
      number_key TEXT NOT NULL,
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      ts INTEGER NOT NULL,
      PRIMARY KEY (number_key, senior_id)
    );
  `);

  // Migraciones de columnas en bases de datos ya creadas
  // Idiomas: el de cada familiar (para sus notificaciones) y los avisos también en inglés (src/i18n.js)
  const userCols = db.prepare(`PRAGMA table_info(users)`).all().map((c) => c.name);
  if (!userCols.includes('lang')) db.exec(`ALTER TABLE users ADD COLUMN lang TEXT`);
  const alertCols = db.prepare(`PRAGMA table_info(alerts)`).all().map((c) => c.name);
  if (!alertCols.includes('message_en')) db.exec(`ALTER TABLE alerts ADD COLUMN message_en TEXT`);
  const seniorCols = db.prepare(`PRAGMA table_info(seniors)`).all().map((c) => c.name);
  if (!seniorCols.includes('fcm_token')) db.exec(`ALTER TABLE seniors ADD COLUMN fcm_token TEXT`); // para despertar al móvil del mayor
  // Mes gratis: cuándo empezó (al emparejar), si ya se ha avisado de que se acaba (1) o de que se ha acabado (2)
  if (!seniorCols.includes('trial_started_at')) db.exec(`ALTER TABLE seniors ADD COLUMN trial_started_at INTEGER`);
  if (!seniorCols.includes('trial_reminded')) db.exec(`ALTER TABLE seniors ADD COLUMN trial_reminded INTEGER NOT NULL DEFAULT 0`);
  // Con qué plan se le mandó la configuración a su móvil ('premium' | 'free'): si cambia, hay que volver a mandársela
  if (!seniorCols.includes('plan_applied')) db.exec(`ALTER TABLE seniors ADD COLUMN plan_applied TEXT`);
  // La agenda de su móvil (nombre y números) para que la familia vea a quién tiene y lo pase al inicio con foto
  if (!seniorCols.includes('phonebook_json')) db.exec(`ALTER TABLE seniors ADD COLUMN phonebook_json TEXT`);
  if (!seniorCols.includes('phonebook_at')) db.exec(`ALTER TABLE seniors ADD COLUMN phonebook_at INTEGER`);
  // Órdenes de la familia que su móvil aún no ha recibido (JSON: [{ type: 'uninstall', pkg } | { type: 'deleteContact', key }])
  // Fotos que la familia ha puesto a contactos de su agenda (JSON: { [clave del contacto]: '/uploads/…' })
  if (!seniorCols.includes('book_photos_json')) db.exec(`ALTER TABLE seniors ADD COLUMN book_photos_json TEXT`);
  // Con qué versión de la app se le mandó la configuración: si cambia (se actualiza), la vuelve a pedir entera
  if (!seniorCols.includes('config_app_version')) db.exec(`ALTER TABLE seniors ADD COLUMN config_app_version TEXT`);
  if (!seniorCols.includes('pending_commands')) db.exec(`ALTER TABLE seniors ADD COLUMN pending_commands TEXT`);
  // Versión 1: sus posiciones (y sus trayectos) se guardan un mes por defecto, antes 7 días. A quien lo tenía en
  // 7 (lo de antes) se le pasa a 30; solo una vez, para no deshacer luego lo que elija la familia.
  if (db.prepare('PRAGMA user_version').get().user_version < 1) {
    for (const s of db.prepare(`SELECT id, config_json FROM seniors`).all()) {
      const cfg = JSON.parse(s.config_json ?? '{}');
      if (cfg.location?.retentionDays !== 7) continue;
      cfg.location.retentionDays = 30;
      db.prepare(`UPDATE seniors SET config_json = ? WHERE id = ?`).run(JSON.stringify(cfg), s.id);
    }
    db.exec('PRAGMA user_version = 1');
  }
  // Personas ya emparejadas antes de que existiera el mes gratis: empieza ahora
  db.prepare(`UPDATE seniors SET trial_started_at = ? WHERE trial_started_at IS NULL AND device_token_hash IS NOT NULL`).run(Date.now());
  return db;
}

export const DEFAULT_CONFIG = Object.freeze({
  country: '',                  // "ES": lo elige el asistente de Grandpa (o la familia); de él salen el SOS y el prefijo
  contacts: [],                 // [{ id, name, phone, photo, whatsapp }]
  sosContactId: null,
  calls: {
    filter: 'silence_unknown',  // all | silence_unknown | block_unknown
    allowRepeated: true,        // un desconocido que insiste 2 veces en 5 min pasa (urgencias)
    autoAnswerOnCall: 0,        // si un favorito llama N veces seguidas sin respuesta, la N-ésima se contesta sola en manos libres (0 = no)
    ringtone: 'system',         // timbre (src/ringtones.js); "system" = el que ya tenga el móvil
    ringMax: false,             // timbre siempre a todo volumen
    blockedNumbers: [],         // números que no suenan nunca: se rechazan (la familia los bloquea desde el registro)
    allowedNumbers: [],         // números que suenan siempre, aunque no estén en Contactos (médico, farmacia…)
  },
  // Su móvil: lo que Grandpa mantiene encendido o avisa para encender
  device: {
    keepLocationOn: true,       // si apaga la ubicación: se vuelve a encender sola (móvil preparado por cable) o aviso de un toque
    warnNoInternet: true,       // aviso en su inicio si apaga el Wi-Fi y los datos, o pone el modo avión
    warnNfc: false,             // aviso si apaga el NFC (paga con el móvil)
    volumeMax: false,           // timbre, llamadas, avisos y alarmas siempre al máximo y sin modo silencio (los vídeos, a su gusto)
    brightness: 0,              // 0 = el suyo (automático); 20–100 = brillo fijo en %
    simpleQuickSettings: true,  // accesos rápidos: solo la linterna (solo en móviles preparados por cable)
  },
  // No molestar: solo suena la familia (los contactos del inicio). Con horario y/o activado a mano
  quiet: {
    scheduled: false,           // con horario
    from: '23:00',
    to: '08:00',
    days: [1, 2, 3, 4, 5, 6, 7], // 1 = lunes … 7 = domingo (el día en que empieza)
    manual: null,               // 'on' | 'off' = activado o quitado a mano desde la familia; null = según el horario
    manualUntil: null,          // hasta cuándo dura lo de a mano (ms); null = hasta que lo quiten
  },
  location: {
    mode: 'off',                // off | continuous | interval | zone
    continuousSeconds: 30,
    intervalMinutes: 15,
    outsideZoneSeconds: 60,     // en modo zona: frecuencia mientras está fuera
    zones: [],                  // [{ id, name, lat, lng, radius }]
    retentionDays: 30,          // días que se guardan sus posiciones (y con ellas, sus trayectos)
  },
  blockedApps: [],              // paquetes ocultos en "Aplicaciones" (por defecto se ven todas)
  appOrder: [],                 // orden de "Aplicaciones": paquetes y "folder:<id>"; lo demás, al final por nombre
  appFolders: [],               // [{ id, name, apps: [paquete] }]
  hiddenContacts: [],           // números (los 9 últimos dígitos) de su agenda que no salen en «Contactos»
  ui: {
    fontScale: 1.0,
    highContrast: false,
    showDate: true,
    showContacts: true,         // botón "Contactos" (agenda del móvil) en el inicio (versiones de antes de los botones)
    showMenuButton: true,       // rueda ⚙ del "Menú de la familia" junto al título de "Aplicaciones"
    showSms: false,             // botón "Mensajes" (SMS) en el inicio y "Mensaje" en cada contacto (ídem)
    // homeButtons y contactButtons no tienen valor por defecto: sin elegir, salen de showContacts y showSms
    // (sanitizeUi en util.js, y lo mismo en su móvil). homeButtons: phone | contacts | apps | sms | app:<paquete>;
    // contactButtons: call | video | chat | sms | back
    videoApp: 'whatsapp',       // whatsapp | meet | telegram | signal | viber | app:<paquete>
    chatApp: 'whatsapp',        // whatsapp | telegram | signal | viber
  },
  pinHash: null,                // sha256(`cerca:${seniorId}:${pin}`)
  alerts: {
    lowBatteryPercent: 15,
    offlineHours: 6,
  },
});

export function mergeConfig(base, patch) {
  const out = structuredClone(base);
  for (const [k, v] of Object.entries(patch ?? {})) {
    if (v && typeof v === 'object' && !Array.isArray(v) && out[k] && typeof out[k] === 'object' && !Array.isArray(out[k])) {
      out[k] = mergeConfig(out[k], v);
    } else {
      out[k] = v;
    }
  }
  return out;
}
