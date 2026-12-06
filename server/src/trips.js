// Trayectos: los tramos en que se ha movido, entre dos sitios donde se ha quedado un rato. Salen de sus posiciones
// guardadas (no se guardan aparte), así que duran lo mismo que su historial de posiciones.
import { haversineMeters } from './util.js';

const STAY_RADIUS_M = 120;          // dentro de este radio sigue en el mismo sitio (el GPS baila unas decenas de metros)
const STAY_MIN_MS = 8 * 60_000;     // quedarse así de tiempo en un sitio es haber parado
const STAY_GAP_MS = 20 * 60_000;    // tanto rato sin posiciones también cuenta como parada (móvil quieto o dormido)
const MIN_TRIP_M = 300;             // menos no es un trayecto: andar por casa, saltos del GPS
const MAX_ACCURACY_M = 250;         // las posiciones peores no cuentan
const MAX_SPEED_MS = 70;            // unos 250 km/h: un salto así de ida y vuelta es un error del GPS
const BLIP_MS = 5 * 60_000;         // irse lejos y volver al mismo sitio en menos de esto también es un error del GPS
const MAX_PATH = 400;               // puntos por trayecto, como mucho (si hay más, se adelgaza)
const ZONE_MARGIN_M = 50;           // un poco de holgura para decir que sale de (o llega a) una zona

/** Distancia en metros entre dos puntos {lat, lng}. */
export const distance = (a, b) => haversineMeters(a.lat, a.lng, b.lat, b.lng);

const speed = (a, b) => distance(a, b) / Math.max(1, (b.ts - a.ts) / 1000);

/**
 * Sin posiciones poco precisas ni saltos del GPS: hasta tres posiciones seguidas que se van lejos y vuelve enseguida
 * al mismo sitio, o un punto suelto al que habría que ir a más de 250 km/h.
 */
function clean(points) {
  const pts = points.filter((p) => Number.isFinite(p.lat) && Number.isFinite(p.lng) && Number.isFinite(p.ts)
    && !(p.accuracy > MAX_ACCURACY_M));
  const keep = pts.map(() => true);
  const away = 2 * STAY_RADIUS_M;
  for (let i = 1; i < pts.length - 1; i++) {
    const prev = pts[i - 1];
    if (speed(prev, pts[i]) > MAX_SPEED_MS && speed(pts[i], pts[i + 1]) > MAX_SPEED_MS) { keep[i] = false; continue; }
    for (let len = 1; len <= 3 && i + len < pts.length; len++) {
      const next = pts[i + len];
      if (next.ts - prev.ts > BLIP_MS || distance(prev, next) > STAY_RADIUS_M) continue;
      const run = pts.slice(i, i + len);
      if (run.every((p) => distance(prev, p) > away && distance(p, next) > away)) {
        for (let k = i; k < i + len; k++) keep[k] = false;
        i += len - 1;
        break;
      }
    }
  }
  return pts.filter((_, i) => keep[i]);
}

function pathLength(pts, from, to) {
  let m = 0;
  for (let i = from + 1; i <= to; i++) m += distance(pts[i - 1], pts[i]);
  return m;
}

function zoneAt(p, zones) {
  return zones.find((z) => distance(p, z) <= (Number(z.radius) || 0) + ZONE_MARGIN_M)?.name ?? null;
}

/** Como mucho [max] puntos, repartidos por todo el trayecto (siempre con el primero y el último). */
function thin(path, max) {
  if (path.length <= max) return path;
  const step = (path.length - 1) / (max - 1);
  return Array.from({ length: max }, (_, i) => path[Math.round(i * step)]);
}

/**
 * Sus trayectos a partir de sus posiciones (en orden de tiempo, {lat, lng, accuracy?, ts}), del más antiguo al más
 * reciente: cuándo sale y llega, cuánto ha recorrido, de qué zona sale y a cuál llega (si alguna), y su camino.
 * El último puede estar «en camino» (aún no ha parado en ningún sitio).
 */
export function findTrips(points, zones = [], now = Date.now()) {
  const pts = clean(points);
  if (pts.length < 2) return [];

  // 1. Paradas: un grupo seguido de posiciones cerca de la primera que dura un rato, o tras el que no hay más en mucho
  const stays = [];
  for (let i = 0; i < pts.length;) {
    let j = i + 1;
    while (j < pts.length && distance(pts[i], pts[j]) <= STAY_RADIUS_M) j++;
    const last = j - 1;
    const gapAfter = (j < pts.length ? pts[j].ts : now) - pts[last].ts;
    if (pts[last].ts - pts[i].ts >= STAY_MIN_MS || gapAfter >= STAY_GAP_MS) {
      stays.push({ first: i, last });
      i = j;
    } else {
      i++;
    }
  }

  // 2. Dos paradas seguidas son la misma si entre ellas apenas se ha movido, o si se fue y volvió al mismo sitio
  // enseguida (el GPS se ha ido un momento y ha vuelto)
  const merged = [];
  for (const s of stays) {
    const prev = merged.at(-1);
    const blip = prev && pts[s.first].ts - pts[prev.last].ts <= BLIP_MS && distance(pts[prev.last], pts[s.first]) <= STAY_RADIUS_M;
    if (prev && (blip || pathLength(pts, prev.last, s.first) < MIN_TRIP_M)) prev.last = s.last;
    else merged.push({ ...s });
  }

  // 3. Los trayectos son lo que hay entre parada y parada; y antes de la primera, y después de la última si aún va
  const legs = [];
  let from = 0;
  for (const s of merged) {
    if (s.first > from) legs.push({ from, to: s.first, ongoing: false });
    from = s.last;
  }
  if (from < pts.length - 1) legs.push({ from, to: pts.length - 1, ongoing: true });

  return legs
    .map(({ from: a, to: b, ongoing }) => ({ a, b, ongoing, meters: pathLength(pts, a, b) }))
    .filter((t) => t.meters >= MIN_TRIP_M)
    .map(({ a, b, ongoing, meters }) => ({
      start: pts[a].ts,
      end: pts[b].ts,
      distance: Math.round(meters),
      from: zoneAt(pts[a], zones),
      to: ongoing ? null : zoneAt(pts[b], zones),
      ongoing,
      path: thin(pts.slice(a, b + 1), MAX_PATH).map((p) => [Math.round(p.lat * 1e5) / 1e5, Math.round(p.lng * 1e5) / 1e5]),
    }));
}
