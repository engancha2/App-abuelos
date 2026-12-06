// La temperatura donde está su móvil, para su pantalla de inicio (junto a la fecha). La pide el servidor, no su
// móvil: a Open-Meteo (gratis, sin clave), con su última posición redondeada a ~1 km y como mucho cada 30 min por zona.
// Nunca hace esperar al latido: se contesta con lo último que se sabe y, si es viejo, se pide otra vez por detrás.

const TTL_MS = 30 * 60_000;
const API = 'https://api.open-meteo.com/v1/forecast';

/** [fetchImpl] null = sin temperatura (en las pruebas, para no salir a internet). */
export function createWeather({ fetchImpl, log }) {
  const cache = new Map(); // "41.19,1.57" → { at, data, pending }

  async function refresh(key, lat, lng) {
    const entry = cache.get(key) ?? { at: 0, data: null };
    entry.pending = true;
    cache.set(key, entry);
    try {
      const url = `${API}?latitude=${lat}&longitude=${lng}&current=temperature_2m,weather_code,is_day&timezone=auto`;
      const res = await fetchImpl(url, { signal: AbortSignal.timeout(8000) });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const c = (await res.json())?.current;
      if (!Number.isFinite(c?.temperature_2m)) throw new Error('sin temperatura');
      entry.data = { temp: Math.round(c.temperature_2m), code: Number(c.weather_code) || 0, day: c.is_day !== 0, ts: Date.now() };
    } catch (err) {
      log?.warn?.({ err: err.message }, 'temperatura no disponible');
    } finally {
      entry.at = Date.now(); // también si falla: no insistir en cada latido
      entry.pending = false;
    }
  }

  return {
    /** Lo último que se sabe de esa posición (null si aún nada); si es viejo, lo pide otra vez sin esperar. */
    current(lat, lng) {
      if (!fetchImpl || !Number.isFinite(lat) || !Number.isFinite(lng)) return null;
      const la = Math.round(lat * 100) / 100;
      const ln = Math.round(lng * 100) / 100;
      const key = `${la},${ln}`;
      const entry = cache.get(key);
      if (!entry || (!entry.pending && Date.now() - entry.at > TTL_MS)) refresh(key, la, ln);
      return entry?.data ?? null;
    },
  };
}
