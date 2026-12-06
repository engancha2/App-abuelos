// Los textos del servidor en cada idioma: los errores de la API, los avisos y sus notificaciones.
// Se escriben en castellano en el código (como siempre) y aquí está su traducción. Para otro idioma: añadirlo a
// LANGS y a cada diccionario.

export const LANGS = ['es', 'en'];

/**
 * El idioma de una petición: el de su app o su navegador (cabecera Accept-Language). Sin cabecera (las apps de
 * antes de los idiomas no la mandan), castellano, que es lo que veían.
 */
export function langOf(req) {
  const h = String(req?.headers?.['accept-language'] ?? '').trim().toLowerCase();
  // Sin idioma (las apps de antes) o «cualquiera» (*): castellano, como siempre
  if (!h || h.startsWith('*')) return 'es';
  return h.startsWith('es') ? 'es' : 'en';
}

// ---------------------------------------------------------------- Errores de la API
// En castellano tal cual salen en server.js → su traducción. Los que llevan datos van como expresión regular.
const ERRORS_EN = {
  'Demasiados intentos, espera unos minutos': 'Too many attempts, please wait a few minutes',
  'Demasiados intentos': 'Too many attempts',
  'Token no válido': 'Invalid token',
  'Número no válido': 'Invalid number',
  'País no válido': 'Invalid country',
  'Su móvil aún no se ha conectado': 'Their phone has not connected yet',
  'Su móvil tiene Grandpa de Google Play: se actualiza desde Google Play': 'Their phone has Grandpa from Google Play: it updates from Google Play',
  'No encontrado': 'Not found',
  'Solo para administradores': 'Admins only',
  'Ese contacto ya no está en su agenda': 'That contact is no longer in their phone book',
  'Email o contraseña incorrectos': 'Wrong email or password',
  'Ya hay 12 favoritos. Quita alguno antes de añadir otro.': 'There are already 12 favourites. Remove one before adding another.',
  'Ya existe una cuenta con ese email': 'There is already an account with that email',
  'Valor no válido': 'Invalid value',
  'Tipo de alerta no válido': 'Invalid alert type',
  'Suscripción no válida': 'Invalid subscription',
  'Solo quien lo creó puede quitar familiares': 'Only the person who created it can remove family members',
  'Solo quien lo creó puede eliminarlo': 'Only the person who created it can delete it',
  'Sin icono': 'No icon',
  'Pon un nombre': 'Enter a name',
  'No se ha podido comprobar el pago con Google Play. Inténtalo de nuevo en un rato.': 'The payment could not be checked with Google Play. Please try again later.',
  'No has iniciado sesión': 'You are not signed in',
  'No existe ese timbre': 'That ringtone does not exist',
  'Los pagos aún no están activados en el servidor. Inténtalo más tarde.': 'Payments are not enabled on the server yet. Please try again later.',
  'Lista no válida': 'Invalid list',
  'La foto pesa demasiado (máx. 5 MB)': 'The photo is too big (max. 5 MB)',
  'La contraseña no es correcta': 'The password is not correct',
  'La contraseña debe tener al menos 8 caracteres': 'The password must have at least 8 characters',
  'Google Play no reconoce esta compra': 'Google Play does not recognise this purchase',
  'Foto no válida': 'Invalid photo',
  'Formato no admitido (JPG, PNG o WebP)': 'Format not supported (JPG, PNG or WebP)',
  'Falta la foto': 'The photo is missing',
  'Esta suscripción ya se está usando para otra persona': 'This subscription is already being used for another person',
  'Esta suscripción la ha comprado otra cuenta': 'This subscription was bought by another account',
  'Esta compra no es una suscripción de la app': 'This purchase is not a subscription of the app',
  'Ese aviso ya no está': 'That alert no longer exists',
  'Esa persona tiene que crear antes su cuenta en Find My Grandpa': 'That person has to create their Find My Grandpa account first',
  'Esa aplicación ya no está en su móvil': 'That app is no longer on their phone',
  'Es una aplicación de fábrica: no se puede desinstalar, solo bloquear': 'It is a built-in app: it cannot be uninstalled, only hidden',
  'Email no válido': 'Invalid email',
  'El registro está desactivado': 'Sign-up is disabled',
  'El PIN debe tener entre 4 y 8 números': 'The PIN must have 4 to 8 digits',
  'Dispositivo no emparejado': 'Device not paired',
  'Código incorrecto o caducado': 'Wrong or expired code',
  'Compra no válida': 'Invalid purchase',
  // De sanitizeConfig (util.js)
  'Zona con coordenadas no válidas': 'Zone with invalid coordinates',
  'El modo "salir de zona" necesita al menos una zona': 'The "leaves a zone" mode needs at least one zone',
};
const ERRORS_EN_PATTERNS = [
  [/^El contacto "(.*)" no tiene teléfono$/, (m) => `The contact "${m[1]}" has no phone number`],
];

/** El texto de un error en [lang]. Los que aún no están traducidos salen en castellano. */
export function errorText(message, lang) {
  if (lang === 'es' || typeof message !== 'string') return message;
  if (ERRORS_EN[message]) return ERRORS_EN[message];
  for (const [re, fn] of ERRORS_EN_PATTERNS) {
    const m = message.match(re);
    if (m) return fn(m);
  }
  return message;
}

// ---------------------------------------------------------------- Avisos
const ALERT_TITLES = {
  es: {
    sos: '🆘 SOS', zone_exit: '📍 Ha salido de la zona', zone_enter: '🏠 Ha vuelto a la zona',
    low_battery: '🔋 Batería baja', offline: '📵 Sin conexión', setup_problem: '⚠️ Revisa el móvil',
    auto_answer: '📞 Llamada contestada sola',
    trial_ending: '⏳ Se acaba el mes gratis', trial_ended: '⏳ Mes gratis terminado',
    other: 'Aviso',
  },
  en: {
    sos: '🆘 SOS', zone_exit: '📍 Left the zone', zone_enter: '🏠 Back in the zone',
    low_battery: '🔋 Low battery', offline: '📵 Offline', setup_problem: '⚠️ Check the phone',
    auto_answer: '📞 Call answered automatically',
    trial_ending: '⏳ Free month ending', trial_ended: '⏳ Free month over',
    other: 'Alert',
  },
};

/** El título de la notificación de un aviso, en [lang]. */
export function alertTitle(type, lang) {
  const titles = ALERT_TITLES[lang] ?? ALERT_TITLES.es;
  return titles[type] ?? titles.other;
}

// Lo que le pasa a su móvil (aviso setup_problem), para juntarlo en una frase
const PROBLEMS = {
  not_home: { es: 'ya no es la pantalla de inicio', en: 'is no longer the home screen' },
  not_dialer: { es: 'ya no es la app de teléfono', en: 'is no longer the phone app' },
  location_permission: { es: 'le falta el permiso de ubicación "Permitir siempre"', en: 'is missing the "Allow all the time" location permission' },
  location_off: { es: 'tiene la ubicación desactivada', en: 'has location turned off' },
};

const ALERTS = {
  es: {
    sos: ({ name }) => `${name} ha pulsado el botón SOS.`,
    sos_emergency: ({ name, number }) => `${name} ha pulsado el botón SOS y su móvil está llamando a emergencias${number ? ` (${number})` : ''}.`,
    sos_contact: ({ name }) => `${name} ha pulsado el botón SOS y su móvil está llamando a su contacto de emergencia.`,
    zone_exit: ({ name, zone }) => `${name} ha salido de "${zone ?? 'la zona'}".`,
    zone_enter: ({ name, zone }) => `${name} ha vuelto a "${zone ?? 'la zona'}".`,
    auto_answer: ({ name, contact }) => `${name} no contestaba: la llamada de ${contact ?? 'un familiar'} se ha contestado sola en manos libres.`,
    setup_problem: ({ problems }) => `El móvil ${problems.map((p) => PROBLEMS[p].es).join(', ')}.`,
    low_battery: ({ battery }) => `Le queda un ${battery}% de batería.`,
    offline: ({ hours }) => `El móvil lleva más de ${hours} h sin conectar. Puede estar apagado o sin batería.`,
    trial_ending: ({ days }) => `${days === 1 ? 'Queda 1 día' : `Quedan ${days} días`} del mes gratis. Para seguir con las zonas seguras, `
      + 'el historial de recorridos y el resto, suscríbete desde la app de la familia. El SOS y las llamadas siguen siempre.',
    trial_ended: () => 'Se ha acabado el mes gratis. Su móvil sigue funcionando (llamadas, contactos, SOS y '
      + '«¿dónde está ahora?»), pero las zonas seguras, el historial, contestar sola y los timbres fuertes se han desactivado. '
      + 'Suscríbete desde la app de la familia para recuperarlos tal y como estaban.',
  },
  en: {
    sos: ({ name }) => `${name} pressed the SOS button.`,
    sos_emergency: ({ name, number }) => `${name} pressed the SOS button and their phone is calling emergency services${number ? ` (${number})` : ''}.`,
    sos_contact: ({ name }) => `${name} pressed the SOS button and their phone is calling their emergency contact.`,
    zone_exit: ({ name, zone }) => `${name} has left "${zone ?? 'the zone'}".`,
    zone_enter: ({ name, zone }) => `${name} is back in "${zone ?? 'the zone'}".`,
    auto_answer: ({ name, contact }) => `${name} wasn't answering: the call from ${contact ?? 'a family member'} was answered automatically on speaker.`,
    setup_problem: ({ problems }) => `The phone ${problems.map((p) => PROBLEMS[p].en).join(', ')}.`,
    low_battery: ({ battery }) => `Only ${battery}% battery left.`,
    offline: ({ hours }) => `The phone has not connected for more than ${hours} h. It may be off or out of battery.`,
    trial_ending: ({ days }) => `${days} ${days === 1 ? 'day' : 'days'} of the free month left. To keep safe zones, route history and the rest, `
      + 'subscribe from the family app. SOS and calls always keep working.',
    trial_ended: () => 'The free month is over. Their phone keeps working (calls, contacts, SOS and "Where are they now?"), '
      + 'but safe zones, history, auto-answer and loud ringtones have been turned off. Subscribe from the family app to get them back '
      + 'exactly as they were.',
  },
};

/** El texto de un aviso en todos los idiomas: { es: '…', en: '…' } (se guardan los dos y se enseña el de cada uno). */
export function alertTexts(key, vars = {}) {
  return Object.fromEntries(LANGS.map((l) => [l, ALERTS[l][key](vars)]));
}

// ---------------------------------------------------------------- Pistas del registro de llamadas
const CALL_HINTS = {
  es: {
    hidden: () => 'Número oculto',
    foreign: () => 'Número extranjero',
    missed: ({ count }) => `Ha llamado ${count} veces y no lo ha cogido`,
    reported: ({ n }) => `Bloqueado por ${n} ${n === 1 ? 'familia' : 'familias'} más`,
  },
  en: {
    hidden: () => 'Hidden number',
    foreign: () => 'Foreign number',
    missed: ({ count }) => `Called ${count} times without being answered`,
    reported: ({ n }) => `Blocked by ${n} other ${n === 1 ? 'family' : 'families'}`,
  },
};

/** Una pista de spam del registro de llamadas («Número oculto»…) en el idioma de quien lo mira. */
export const callHint = (key, vars, lang) => (CALL_HINTS[lang] ?? CALL_HINTS.es)[key](vars ?? {});

// ---------------------------------------------------------------- Timbres
// Los nombres de ringtones.js están en castellano; aquí, los de los demás idiomas
const RINGTONES_EN = {
  system: ['The phone’s own', 'The ringtone their phone already had.'],
  campana: ['Old telephone', 'The bell of the classic telephones.'],
  grave: ['Deep bell', 'Like the old telephone, but deeper: easier to hear for people who are hard of hearing.'],
  doble: ['Double ring', 'Riiing-riiing, riiing-riiing. Very recognisable.'],
  trino: ['Office phone', 'The trill of 1980s office phones.'],
  estridente: ['Very loud', 'Like an alarm. For people who can barely hear or keep the phone far away.'],
};

/** La lista de timbres con sus nombres en [lang]. */
export function ringtonesIn(list, lang) {
  if (lang !== 'en') return list;
  return list.map((r) => (RINGTONES_EN[r.id] ? { ...r, name: RINGTONES_EN[r.id][0], description: RINGTONES_EN[r.id][1] } : r));
}
