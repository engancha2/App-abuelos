// La zona de administración (/admin): quién es administrador y los ajustes que se cambian desde allí (el precio y las
// claves de Stripe, del inicio de sesión con Google y de Resend). Los ajustes se guardan en la tabla settings de la
// base de datos; las claves, una vez guardadas, no vuelven a salir enteras: solo su principio y sus 4 últimas letras.

/** Los administradores: los correos de ADMIN_EMAILS (separados por comas), sin mayúsculas. */
export function adminEmails(value) {
  return new Set(String(value ?? '').split(/[,;\s]+/).map((s) => s.trim().toLowerCase()).filter((s) => s.includes('@')));
}

// El precio de la suscripción anual de Find My Grandpa, en céntimos: entre 10 y 20 € (lo decidió el usuario)
export const PRICE_MIN_CENTS = 1000;
export const PRICE_MAX_CENTS = 2000;

/**
 * Lo que se puede cambiar desde /admin. secret: la clave no vuelve a salir entera. env: la variable de entorno que
 * vale mientras no se guarde aquí (así lo que ya está en Dokploy sigue funcionando). pattern: cómo tiene que ser.
 */
export const SETTINGS = {
  'stripe.secretKey': { group: 'stripe', label: 'Clave secreta', secret: true, env: 'STRIPE_SECRET_KEY', pattern: /^(sk|rk)_(live|test)_[\w]{10,}$/, hint: 'sk_live_… o sk_test_…' },
  'stripe.publishableKey': { group: 'stripe', label: 'Clave publicable', secret: true, env: 'STRIPE_PUBLISHABLE_KEY', pattern: /^pk_(live|test)_[\w]{10,}$/, hint: 'pk_live_… o pk_test_…' },
  'stripe.webhookSecret': { group: 'stripe', label: 'Secreto del webhook', secret: true, env: 'STRIPE_WEBHOOK_SECRET', pattern: /^whsec_[\w]{10,}$/, hint: 'whsec_…' },
  'google.clientId': { group: 'google', label: 'ID de cliente', secret: true, env: 'GOOGLE_CLIENT_ID', pattern: /^[\w.-]+\.apps\.googleusercontent\.com$/, hint: '….apps.googleusercontent.com' },
  'google.clientSecret': { group: 'google', label: 'Secreto de cliente', secret: true, env: 'GOOGLE_CLIENT_SECRET', pattern: /^[\w-]{10,}$/, hint: 'GOCSPX-…' },
  'resend.apiKey': { group: 'resend', label: 'Clave de la API', secret: true, env: 'RESEND_API_KEY', pattern: /^re_[\w]{10,}$/, hint: 're_…' },
  'resend.from': { group: 'resend', label: 'Remitente de los correos', secret: false, env: 'RESEND_FROM', pattern: /^([^<>@\r\n]{1,60}<[^<>@\s]+@[^<>@\s]+\.[^<>@\s]+>|[^<>@\s]+@[^<>@\s]+\.[^<>@\s]+)$/, hint: 'Find My Grandpa <hola@findmygrandpa.com>' },
};

/** Una clave a la vista: su principio reconocible (sk_live_, pk_test_, re_, GOCSPX-) y sus 4 últimas letras. */
export function maskSecret(value) {
  const v = String(value ?? '');
  if (!v) return '';
  if (v.length <= 12) return `…${v.slice(-2)}`;
  const prefix = v.match(/^(?:(?:sk|rk|pk)_(?:live|test)_|whsec_|re_|GOCSPX-)/)?.[0] ?? '';
  return `${prefix}…${v.slice(-4)}`;
}

/** El precio como lo enseñan las páginas: 15 € / 14,99 € en castellano; €15 / €14.99 en inglés. */
export function formatPrice(cents, lang = 'es') {
  if (!Number.isInteger(cents)) return lang === 'en' ? 'Under €20' : 'Menos de 20 €';
  const whole = cents % 100 === 0;
  const n = whole ? String(cents / 100) : (cents / 100).toFixed(2);
  return lang === 'en' ? `€${n}` : `${n.replace('.', ',')} €`;
}

/** "14,99", "15", 14.99… → céntimos (1499); null si no es un precio. */
export function parsePrice(value) {
  const s = String(value ?? '').trim().replace(/\s*€\s*/g, '').replace(',', '.');
  if (!/^\d{1,4}(\.\d{1,2})?$/.test(s)) return null;
  return Math.round(Number(s) * 100);
}

export function createSettings(db, env = process.env) {
  const cols = db.prepare(`PRAGMA table_info(settings)`).all().map((c) => c.name);
  if (!cols.includes('updated_at')) db.exec(`ALTER TABLE settings ADD COLUMN updated_at INTEGER`);
  if (!cols.includes('updated_by')) db.exec(`ALTER TABLE settings ADD COLUMN updated_by TEXT`);
  const row = db.prepare(`SELECT value, updated_at, updated_by FROM settings WHERE key = ?`);
  const put = db.prepare(`INSERT INTO settings(key, value, updated_at, updated_by) VALUES (?,?,?,?)
    ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at, updated_by = excluded.updated_by`);
  const del = db.prepare(`DELETE FROM settings WHERE key = ?`);

  /** El valor de un ajuste: el guardado en /admin o, si no hay, el de su variable de entorno. */
  function get(key) {
    const def = SETTINGS[key];
    if (!def) throw new Error(`Ajuste desconocido: ${key}`);
    return row.get(key)?.value ?? (env[def.env] || null);
  }

  /** El precio anual en céntimos (null = aún sin decidir: las páginas dicen «Menos de 20 €»). */
  function priceCents() {
    const v = Number(row.get('price.yearCents')?.value);
    return Number.isInteger(v) && v >= PRICE_MIN_CENTS && v <= PRICE_MAX_CENTS ? v : null;
  }

  /** Lo que ve /admin: el precio y cada clave tapada, de dónde sale y quién la cambió. */
  function view() {
    const price = row.get('price.yearCents');
    return {
      price: {
        cents: priceCents(), min: PRICE_MIN_CENTS, max: PRICE_MAX_CENTS,
        es: formatPrice(priceCents(), 'es'), en: formatPrice(priceCents(), 'en'),
        updatedAt: price?.updated_at ?? null, updatedBy: price?.updated_by ?? null,
      },
      keys: Object.entries(SETTINGS).map(([key, def]) => {
        const stored = row.get(key);
        const value = stored?.value ?? (env[def.env] || null);
        return {
          key, group: def.group, label: def.label, hint: def.hint, secret: def.secret, env: def.env,
          source: stored ? 'admin' : value ? 'env' : null,
          value: value == null ? null : def.secret ? maskSecret(value) : value,
          updatedAt: stored?.updated_at ?? null, updatedBy: stored?.updated_by ?? null,
        };
      }),
    };
  }

  /**
   * Cambia lo que venga: { price: '14,99' | 1499 | null, keys: { 'stripe.secretKey': 'sk_…' | null } }.
   * Una clave vacía o que no viene se queda como está; null la borra (y vuelve a valer su variable de entorno).
   * Primero se comprueba todo: si algo está mal, no se cambia nada. Devuelve el error, o null si ha ido bien.
   */
  function update(patch, by) {
    const writes = [];
    if (patch?.price !== undefined) {
      if (patch.price === null || patch.price === '') writes.push(['price.yearCents', null]);
      else {
        const cents = typeof patch.price === 'number' ? Math.round(patch.price * 100) : parsePrice(patch.price);
        if (cents == null || cents < PRICE_MIN_CENTS || cents > PRICE_MAX_CENTS) return 'El precio tiene que estar entre 10 y 20 €';
        writes.push(['price.yearCents', String(cents)]);
      }
    }
    for (const [key, raw] of Object.entries(patch?.keys ?? {})) {
      const def = SETTINGS[key];
      if (!def) return `Ajuste desconocido: ${key}`;
      if (raw === null) { writes.push([key, null]); continue; }
      const value = String(raw ?? '').trim();
      if (!value) continue;
      if (value.length > 500 || !def.pattern.test(value)) return `${groupName(def.group)}: «${def.label}» no tiene el formato de siempre (${def.hint})`;
      writes.push([key, value]);
    }
    const t = Date.now();
    for (const [key, value] of writes) {
      if (value === null) del.run(key);
      else put.run(key, value, t, by ?? null);
    }
    return null;
  }

  return { get, priceCents, view, update };
}

const groupName = (group) => ({ stripe: 'Stripe', google: 'Google', resend: 'Resend' }[group] ?? group);
