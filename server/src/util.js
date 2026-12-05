import crypto from 'node:crypto';
import { RINGTONE_IDS } from './ringtones.js';

export const now = () => Date.now();
export const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');
export const randomToken = (bytes = 32) => crypto.randomBytes(bytes).toString('base64url');

export function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const hash = crypto.scryptSync(password, salt, 64);
  return `scrypt$${salt.toString('base64')}$${hash.toString('base64')}`;
}

export function verifyPassword(password, stored) {
  const [alg, saltB64, hashB64] = String(stored).split('$');
  if (alg !== 'scrypt') return false;
  const expected = Buffer.from(hashB64, 'base64');
  const actual = crypto.scryptSync(password, Buffer.from(saltB64, 'base64'), expected.length);
  return crypto.timingSafeEqual(expected, actual);
}

export function parseCookies(header) {
  const out = {};
  for (const part of String(header ?? '').split(';')) {
    const i = part.indexOf('=');
    if (i < 0) continue;
    out[part.slice(0, i).trim()] = decodeURIComponent(part.slice(i + 1).trim());
  }
  return out;
}

export function haversineMeters(lat1, lng1, lat2, lng2) {
  const R = 6371000;
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(a));
}

/** Igual que Phone.matchKey en Android: compara por los últimos 9 dígitos (+34 600 11 22 33 == 600112233). */
export function phoneKey(number) {
  const digits = String(number ?? '').replace(/\D/g, '');
  return digits.length < 3 ? null : digits.slice(-9);
}

/** Si la versión de la app ("1.0.3") es esa o más nueva. Sin versión (o rara), false. */
export function versionAtLeast(version, min) {
  const parse = (v) => String(v ?? '').split('.').map((n) => parseInt(n, 10));
  const a = parse(version);
  const b = parse(min);
  if (a.some(Number.isNaN)) return false;
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const x = a[i] ?? 0;
    const y = b[i] ?? 0;
    if (x !== y) return x > y;
  }
  return true;
}

/**
 * La agenda que manda su móvil: [{ name, numbers: [...] }]. Solo nombre y números (máx. 2000 contactos,
 * 5 números cada uno), sin repetidos, ordenada por nombre. null si no es una lista.
 */
export function sanitizePhoneBook(input) {
  if (!Array.isArray(input)) return null;
  const out = [];
  for (const c of input.slice(0, 2000)) {
    const name = String(c?.name ?? '').trim().slice(0, 60);
    const seen = new Set();
    const numbers = (Array.isArray(c?.numbers) ? c.numbers : [])
      .map((n) => String(n ?? '').replace(/[^\d+*#]/g, '').slice(0, 30))
      .filter((n) => {
        const key = phoneKey(n);
        if (!key || seen.has(key)) return false;
        seen.add(key);
        return true;
      })
      .slice(0, 5);
    // key: la clave del contacto en Android (LOOKUP_KEY), para poder borrarlo de su agenda
    const key = typeof c?.key === 'string' ? c.key.trim().slice(0, 300) : '';
    if (!name || !numbers.length) continue;
    const entry = key ? { key, name, numbers } : { name, numbers };
    if (c?.hasPhoto === true) entry.hasPhoto = true; // ya tiene foto en su móvil
    out.push(entry);
  }
  return out.sort((a, b) => a.name.localeCompare(b.name, 'es', { sensitivity: 'base' }));
}

const clamp = (n, min, max, fallback) => {
  const v = Number(n);
  return Number.isFinite(v) ? Math.min(max, Math.max(min, v)) : fallback;
};
// Enteros: la app Android los deserializa como Int
const clampInt = (n, min, max, fallback) => Math.round(clamp(n, min, max, fallback));
const str = (s, max = 200) => String(s ?? '').trim().slice(0, max);
/** Nombre de paquete de Android (com.whatsapp). */
const PKG = /^[\w.]{3,150}$/;

/** Normaliza y valida la configuración que llega del panel. Lanza Error con mensaje legible. */
export function sanitizeConfig(input, defaults) {
  const c = input ?? {};
  const contacts = (Array.isArray(c.contacts) ? c.contacts : []).slice(0, 12).map((x) => {
    const phone = str(x.phone, 30).replace(/[^\d+*#]/g, '');
    if (!phone) throw new Error(`El contacto "${str(x.name, 40)}" no tiene teléfono`);
    return {
      id: str(x.id, 40) || randomToken(6),
      name: str(x.name, 40) || phone,
      phone,
      photo: x.photo && /^\/uploads\/[\w.-]+$/.test(x.photo) ? x.photo : null,
      whatsapp: Boolean(x.whatsapp),
    };
  });

  const zones = (Array.isArray(c.location?.zones) ? c.location.zones : []).slice(0, 10).map((z) => {
    const lat = Number(z.lat), lng = Number(z.lng);
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
      throw new Error('Zona con coordenadas no válidas');
    }
    return {
      id: str(z.id, 40) || randomToken(6),
      name: str(z.name, 40) || 'Zona',
      lat, lng,
      radius: clampInt(z.radius, 100, 20000, 300), // Android recomienda >= 100 m para geovallas fiables
    };
  });

  const mode = ['off', 'continuous', 'interval', 'zone'].includes(c.location?.mode) ? c.location.mode : defaults.location.mode;
  if (mode === 'zone' && zones.length === 0) throw new Error('El modo "salir de zona" necesita al menos una zona');

  const filter = ['all', 'silence_unknown', 'block_unknown'].includes(c.calls?.filter) ? c.calls.filter : defaults.calls.filter;
  // Nunca a la primera llamada: 0 (desactivado) o entre 2 y 10
  const autoAnswerOnCall = clampInt(c.calls?.autoAnswerOnCall, 0, 10, defaults.calls.autoAnswerOnCall);
  const sosContactId = contacts.some((x) => x.id === c.sosContactId) ? c.sosContactId : (contacts[0]?.id ?? null);

  // Carpetas de "Aplicaciones": cada app en una sola carpeta (la primera)
  const inFolder = new Set();
  const folderIds = new Set();
  const appFolders = [];
  for (const f of (Array.isArray(c.appFolders) ? c.appFolders : []).slice(0, 30)) {
    const id = str(f?.id, 16).replace(/[^\w-]/g, '');
    if (!id || folderIds.has(id)) continue;
    folderIds.add(id);
    const apps = [];
    for (const p of (Array.isArray(f?.apps) ? f.apps : []).slice(0, 150)) {
      if (typeof p === 'string' && PKG.test(p) && !inFolder.has(p)) { inFolder.add(p); apps.push(p); }
    }
    appFolders.push({ id, name: str(f?.name, 30) || 'Carpeta', apps });
  }
  const appOrder = [...new Set((Array.isArray(c.appOrder) ? c.appOrder : [])
    .filter((k) => typeof k === 'string' && (PKG.test(k) || (k.startsWith('folder:') && folderIds.has(k.slice(7))))))]
    .slice(0, 400);

  return {
    contacts,
    sosContactId,
    calls: {
      filter,
      allowRepeated: c.calls?.allowRepeated !== false,
      autoAnswerOnCall: autoAnswerOnCall === 1 ? 2 : autoAnswerOnCall,
      ringtone: RINGTONE_IDS.includes(c.calls?.ringtone) ? c.calls.ringtone : defaults.calls.ringtone,
      ringMax: c.calls?.ringMax === true,
    },
    location: {
      mode,
      continuousSeconds: clampInt(c.location?.continuousSeconds, 10, 300, defaults.location.continuousSeconds),
      intervalMinutes: clampInt(c.location?.intervalMinutes, 1, 240, defaults.location.intervalMinutes),
      outsideZoneSeconds: clampInt(c.location?.outsideZoneSeconds, 15, 600, defaults.location.outsideZoneSeconds),
      zones,
      retentionDays: clampInt(c.location?.retentionDays, 1, 90, defaults.location.retentionDays),
    },
    blockedApps: [...new Set((Array.isArray(c.blockedApps) ? c.blockedApps : []).filter((p) => PKG.test(p)))].slice(0, 300),
    appOrder,
    appFolders,
    // Contactos de su agenda ocultos en su móvil (los de la operadora…): como phoneKey, sin repetir
    hiddenContacts: [...new Set((Array.isArray(c.hiddenContacts) ? c.hiddenContacts : [])
      .map((n) => phoneKey(n)).filter(Boolean))].slice(0, 500),
    ui: {
      fontScale: clamp(c.ui?.fontScale, 0.8, 1.6, 1.0),
      highContrast: Boolean(c.ui?.highContrast),
      showDate: c.ui?.showDate !== false,
      showContacts: c.ui?.showContacts !== false,
      showMenuButton: c.ui?.showMenuButton !== false,
      showSms: c.ui?.showSms === true, // desactivado salvo que la familia lo active
    },
    pinHash: typeof c.pinHash === 'string' && /^[a-f0-9]{64}$/.test(c.pinHash) ? c.pinHash : null,
    alerts: {
      lowBatteryPercent: clampInt(c.alerts?.lowBatteryPercent, 5, 50, defaults.alerts.lowBatteryPercent),
      offlineHours: clampInt(c.alerts?.offlineHours, 1, 72, defaults.alerts.offlineHours),
    },
  };
}
