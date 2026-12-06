import crypto from 'node:crypto';
import { RINGTONE_IDS } from './ringtones.js';
import { countryCode } from './countries.js';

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

/** Prefijos de país de dos cifras; los de una son el 1 y el 7, y el resto tienen tres (ninguno empieza como otro). */
const TWO_DIGIT_CODES = new Set(['20', '27', '30', '31', '32', '33', '34', '36', '39', '40', '41', '43', '44', '45', '46', '47',
  '48', '49', '51', '52', '53', '54', '55', '56', '57', '58', '60', '61', '62', '63', '64', '65', '66', '81', '82', '84', '86',
  '90', '91', '92', '93', '94', '95', '98']);

/**
 * Igual que Phone.matchKey en Android: la clave para saber si dos teléfonos son el mismo, en cualquier país.
 * Sin el prefijo de país (+34, 0052…) ni los ceros de delante, los últimos 9 dígitos: +34 600 11 22 33 == 600112233,
 * +502 5123 4567 == 5123 4567 (Guatemala, 8 cifras), +44 7911 123456 == 07911 123456 (Reino Unido, con su 0).
 */
export function phoneKey(number) {
  const raw = String(number ?? '').trim();
  let digits = raw.replace(/\D/g, '');
  if (digits.length < 3) return null;
  const intl = raw.startsWith('+') ? digits : digits.startsWith('00') ? digits.slice(2) : null;
  if (intl) digits = intl.slice('17'.includes(intl[0]) ? 1 : TWO_DIGIT_CODES.has(intl.slice(0, 2)) ? 2 : 3);
  // El 0 de delante (el de llamar dentro del país) fuera, pero no en los números cortos (091, 016…)
  const national = digits.length >= 7 ? digits.replace(/^0+/, '') : digits;
  return national.length < 3 ? null : national.slice(-9);
}

/** El prefijo de país de un número internacional ("+52 55…" → "52"); null si no lo lleva. */
export function callingCodeOf(number) {
  const raw = String(number ?? '').trim();
  const digits = raw.replace(/\D/g, '');
  const intl = raw.startsWith('+') ? digits : digits.startsWith('00') ? digits.slice(2) : null;
  if (!intl || intl.length < 4) return null;
  return intl.slice(0, '17'.includes(intl[0]) ? 1 : TWO_DIGIT_CODES.has(intl.slice(0, 2)) ? 2 : 3);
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
/** Hora "HH:MM" de 00:00 a 23:59. */
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

/** Lista de números (bloqueados, permitidos): solo dígitos y +, uno por persona (comparando como phoneKey). */
export function sanitizeNumbers(list, max = 200) {
  const seen = new Set();
  const out = [];
  for (const n of Array.isArray(list) ? list : []) {
    const number = str(n, 30).replace(/[^\d+]/g, '');
    const key = phoneKey(number);
    if (!key || seen.has(key)) continue;
    seen.add(key);
    out.push(number);
    if (out.length >= max) break;
  }
  return out;
}

/**
 * Si «No molestar» está puesto ahora mismo. Misma lógica que Quiet.kt en su móvil (que es quien manda: usa su
 * hora). `date` en la hora local de su móvil; el servidor solo lo usa para enseñarlo a la familia.
 */
export function quietActive(quiet, date = new Date(), nowMs = date.getTime()) {
  if (!quiet) return false;
  if (quiet.manual && (quiet.manualUntil == null || quiet.manualUntil > nowMs)) return quiet.manual === 'on';
  if (!quiet.scheduled || quiet.from === quiet.to) return false;
  const mins = (t) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3));
  const from = mins(quiet.from), to = mins(quiet.to), cur = date.getHours() * 60 + date.getMinutes();
  const isoDay = (d) => ((d.getDay() + 6) % 7) + 1; // 1 = lunes
  if (from < to) return cur >= from && cur < to && quiet.days.includes(isoDay(date));
  // Pasa la medianoche (23:00 → 08:00): cuenta el día en que empezó
  if (cur >= from) return quiet.days.includes(isoDay(date));
  if (cur < to) return quiet.days.includes(isoDay(new Date(date.getTime() - 86400_000)));
  return false;
}

// ---- Botones de su móvil
/** Los fijos del inicio (además, cualquier app suya como "app:<paquete>"), en el orden en que salen. */
export const HOME_BUTTONS = ['phone', 'contacts', 'apps', 'sms'];
export const MAX_HOME_BUTTONS = 6;
/** Los de dentro de un contacto, siempre en este orden. */
export const CONTACT_BUTTONS = ['call', 'video', 'chat', 'sms', 'back'];
/** Con qué se hacen las videollamadas (o con otra app suya, "app:<paquete>") y los chats. */
export const VIDEO_APPS = ['whatsapp', 'meet', 'telegram', 'signal', 'viber'];
export const CHAT_APPS = ['whatsapp', 'telegram', 'signal', 'viber'];
const appRef = (v) => typeof v === 'string' && v.startsWith('app:') && PKG.test(v.slice(4));

/**
 * Los botones del inicio y de los contactos. Sin elegir (configuraciones de antes), los de siempre según los
 * interruptores viejos «Contactos» y «Mensajes», que se siguen rellenando para las versiones de su app sin botones.
 */
export function sanitizeUi(ui) {
  const u = ui ?? {};
  const homeButtons = Array.isArray(u.homeButtons)
    ? [...new Set(u.homeButtons.filter((b) => HOME_BUTTONS.includes(b) || appRef(b)))].slice(0, MAX_HOME_BUTTONS)
    : [...(u.showSms === true ? ['sms'] : []), 'apps', ...(u.showContacts !== false ? ['contacts'] : []), 'phone'];
  const contactButtons = Array.isArray(u.contactButtons)
    ? CONTACT_BUTTONS.filter((b) => u.contactButtons.includes(b))
    : ['call', 'video', 'chat', ...(u.showSms === true ? ['sms'] : []), 'back'];
  return {
    fontScale: clamp(u.fontScale, 0.8, 1.6, 1.0),
    highContrast: Boolean(u.highContrast),
    showDate: u.showDate !== false,
    showMenuButton: u.showMenuButton !== false,
    homeButtons,
    contactButtons,
    // Los que ocupan toda la fila (los demás, de dos en dos). Sin elegir: todos, si antes se eligió «uno por fila»
    homeWide: Array.isArray(u.homeWide) ? homeButtons.filter((b) => u.homeWide.includes(b)) : u.homeColumns === 1 ? [...homeButtons] : [],
    videoApp: VIDEO_APPS.includes(u.videoApp) || appRef(u.videoApp) ? u.videoApp : 'whatsapp',
    chatApp: CHAT_APPS.includes(u.chatApp) || appRef(u.chatApp) ? u.chatApp : 'whatsapp',
    // Para Grandpa 1.0.8, que solo sabe «uno por fila» o «dos por fila» para todos: uno, si todos ocupan la fila
    homeColumns: Array.isArray(u.homeWide) ? (homeButtons.length && homeButtons.every((b) => u.homeWide.includes(b)) ? 1 : 2) : u.homeColumns === 1 ? 1 : 2,
    // Para las versiones de su app de antes de los botones (1.0.5 y anteriores)
    showContacts: homeButtons.includes('contacts'),
    showSms: homeButtons.includes('sms'),
  };
}

/**
 * El botón SOS: si se ve y qué hace al mantenerlo pulsado. Siempre avisa a la familia con su ubicación; además
 * llama a emergencias (number, o el de su país si está vacío), a su contacto de emergencia o a nadie.
 */
export const SOS_CALLS = ['emergency', 'contact', 'none'];
export function sanitizeSos(sos) {
  const s = sos ?? {};
  return {
    show: s.show !== false,
    call: SOS_CALLS.includes(s.call) ? s.call : 'emergency',
    number: String(s.number ?? '').replace(/\D/g, '').slice(0, 15),
  };
}

/** Lo de su pantalla que se puede cambiar desde su propio móvil (Grandpa → menú de la familia → «Personalizar»). */
export const DEVICE_UI_FIELDS = ['homeButtons', 'homeWide', 'contactButtons', 'videoApp', 'chatApp', 'fontScale', 'highContrast'];

/**
 * Los cambios hechos en su propio móvil, sobre la configuración guardada (luego pasa por sanitizeConfig). Solo
 * llega lo que se ha cambiado allí: los contactos (y a quién llama el SOS), los campos de `ui` de DEVICE_UI_FIELDS,
 * el SOS y el país. Lo demás (llamadas, ubicación, apps…) solo lo cambia la familia.
 *
 * Con `merge` (lo que se cambió en el móvil antes de vincularlo), sus contactos van primero y después los que ya
 * tuviera la familia que no estén (mismo número = misma persona: si el del móvil no tiene foto, se queda la de la
 * familia). Sin `merge`, su lista sustituye a la guardada (los ha quitado, ordenado o cambiado allí).
 */
export function applyDeviceSections(cfg, sections, { merge = false } = {}) {
  const out = structuredClone(cfg);
  const s = sections && typeof sections === 'object' ? sections : {};
  if (Array.isArray(s.contacts)) {
    const mine = s.contacts.filter((c) => c && typeof c === 'object');
    if (merge) {
      const theirs = new Map(out.contacts.map((c) => [phoneKey(c.phone), c]));
      const sosKey = phoneKey(out.contacts.find((c) => c.id === out.sosContactId)?.phone);
      const keys = new Set();
      out.contacts = [
        ...mine.map((c) => {
          const key = phoneKey(c.phone);
          keys.add(key);
          const same = theirs.get(key);
          return same ? { ...c, photo: c.photo ?? same.photo, whatsapp: Boolean(c.whatsapp || same.whatsapp) } : c;
        }),
        ...out.contacts.filter((c) => !keys.has(phoneKey(c.phone))),
      ];
      // Su contacto de emergencia sigue siendo la misma persona aunque ahora sea la ficha del móvil
      if (!out.contacts.some((c) => c.id === out.sosContactId)) {
        out.sosContactId = out.contacts.find((c) => sosKey && phoneKey(c.phone) === sosKey)?.id ?? null;
      }
    } else out.contacts = mine;
  }
  // Con merge, un móvil sin contacto de emergencia elegido no quita el que eligió la familia
  if (typeof s.sosContactId === 'string' || (s.sosContactId === null && !merge)) out.sosContactId = s.sosContactId;
  if (s.ui && typeof s.ui === 'object') {
    for (const k of DEVICE_UI_FIELDS) if (s.ui[k] !== undefined) out.ui[k] = s.ui[k];
  }
  if (s.sos && typeof s.sos === 'object') out.sos = s.sos;
  if (typeof s.country === 'string') out.country = s.country;
  return out;
}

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

  // Bloqueados y permitidos: si un número está en las dos, gana bloqueado
  const blockedNumbers = sanitizeNumbers(c.calls?.blockedNumbers);
  const blockedKeys = new Set(blockedNumbers.map(phoneKey));
  const allowedNumbers = sanitizeNumbers(c.calls?.allowedNumbers).filter((n) => !blockedKeys.has(phoneKey(n)));

  const brightness = clampInt(c.device?.brightness, 0, 100, defaults.device.brightness);
  const days = [...new Set((Array.isArray(c.quiet?.days) ? c.quiet.days : []).map(Number).filter((d) => Number.isInteger(d) && d >= 1 && d <= 7))]
    .sort((a, b) => a - b);
  const manual = ['on', 'off'].includes(c.quiet?.manual) ? c.quiet.manual : null;
  const manualUntil = Number(c.quiet?.manualUntil);
  // Lo de a mano caducado ya no cuenta: vuelve el horario
  const manualAlive = manual && (c.quiet?.manualUntil == null || (Number.isFinite(manualUntil) && manualUntil > Date.now()));

  return {
    contacts,
    sosContactId,
    calls: {
      filter,
      allowRepeated: c.calls?.allowRepeated !== false,
      autoAnswerOnCall: autoAnswerOnCall === 1 ? 2 : autoAnswerOnCall,
      ringtone: RINGTONE_IDS.includes(c.calls?.ringtone) ? c.calls.ringtone : defaults.calls.ringtone,
      ringMax: c.calls?.ringMax === true,
      blockedNumbers,
      allowedNumbers,
    },
    device: {
      keepLocationOn: c.device?.keepLocationOn !== false,
      warnNoInternet: c.device?.warnNoInternet !== false,
      warnNfc: c.device?.warnNfc === true,
      volumeMax: c.device?.volumeMax === true,
      brightness: brightness === 0 ? 0 : Math.max(20, brightness), // nunca tan oscuro que no se vea
      simpleQuickSettings: c.device?.simpleQuickSettings !== false,
    },
    quiet: {
      scheduled: c.quiet?.scheduled === true,
      from: TIME.test(c.quiet?.from) ? c.quiet.from : defaults.quiet.from,
      to: TIME.test(c.quiet?.to) ? c.quiet.to : defaults.quiet.to,
      days: days.length ? days : [...defaults.quiet.days],
      manual: manualAlive ? manual : null,
      manualUntil: manualAlive && c.quiet?.manualUntil != null ? Math.round(manualUntil) : null,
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
    ui: sanitizeUi(c.ui),
    sos: sanitizeSos(c.sos),
    country: countryCode(c.country),
    pinHash: typeof c.pinHash === 'string' && /^[a-f0-9]{64}$/.test(c.pinHash) ? c.pinHash : null,
    alerts: {
      lowBatteryPercent: clampInt(c.alerts?.lowBatteryPercent, 5, 50, defaults.alerts.lowBatteryPercent),
      offlineHours: clampInt(c.alerts?.offlineHours, 1, 72, defaults.alerts.offlineHours),
    },
  };
}
