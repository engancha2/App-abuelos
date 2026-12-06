import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';
import { findTrips, distance } from '../src/trips.js';

const MIN = 60_000;
const HOME = { lat: 41.1900, lng: 1.5700 };
const SHOP = { lat: 41.2030, lng: 1.5700 }; // ~1,45 km al norte
const T0 = Date.UTC(2026, 11, 1, 8, 0);

// Un poco de baile del GPS (±15 m), siempre igual para que el test no cambie de una vez a otra
let seed = 1;
const jitter = () => ((seed = (seed * 16807) % 2147483647) / 2147483647 - 0.5) * 0.0003;

/** Quieto en [at] durante [minutes], una posición por minuto desde [t]. */
const stay = (at, t, minutes) => Array.from({ length: minutes }, (_, i) =>
  ({ lat: at.lat + jitter(), lng: at.lng + jitter(), accuracy: 15, ts: t + i * MIN }));

/** Andando de [a] a [b] en [minutes], una posición por minuto desde [t]. */
const walk = (a, b, t, minutes) => Array.from({ length: minutes }, (_, i) => {
  const f = (i + 1) / minutes;
  return { lat: a.lat + (b.lat - a.lat) * f, lng: a.lng + (b.lng - a.lng) * f, accuracy: 10, ts: t + i * MIN };
});

const zones = [{ name: 'Casa', lat: HOME.lat, lng: HOME.lng, radius: 100 }];

test('ida y vuelta a la tienda: dos trayectos, de Casa y a Casa', () => {
  const pts = [
    ...stay(HOME, T0, 30),
    ...walk(HOME, SHOP, T0 + 30 * MIN, 20),
    ...stay(SHOP, T0 + 50 * MIN, 40),
    ...walk(SHOP, HOME, T0 + 90 * MIN, 20),
    ...stay(HOME, T0 + 110 * MIN, 30),
  ];
  const trips = findTrips(pts, zones, T0 + 200 * MIN);
  assert.equal(trips.length, 2);
  const [ida, vuelta] = trips;
  assert.equal(ida.from, 'Casa');
  assert.equal(ida.to, null);
  assert.equal(vuelta.from, null);
  assert.equal(vuelta.to, 'Casa');
  assert.ok(Math.abs(ida.distance - distance(HOME, SHOP)) < 150, `ida: ${ida.distance} m`);
  assert.ok(ida.start >= T0 + 25 * MIN && ida.start <= T0 + 31 * MIN, 'sale al acabar de estar en casa');
  assert.ok(ida.end >= T0 + 48 * MIN && ida.end <= T0 + 52 * MIN, 'llega al empezar a estar en la tienda');
  assert.equal(ida.ongoing, false);
  assert.ok(ida.path.length >= 15, `${ida.path.length} puntos`);
  assert.deepEqual(ida.path[0].length, 2);
});

test('un salto suelto del GPS o posiciones malas no son un trayecto', () => {
  const pts = stay(HOME, T0, 60);
  pts[30] = { lat: HOME.lat + 0.008, lng: HOME.lng, accuracy: 20, ts: pts[30].ts }; // ~900 m y vuelve
  pts[40] = { lat: HOME.lat - 0.01, lng: HOME.lng, accuracy: 900, ts: pts[40].ts }; // muy poco precisa
  pts[50] = { lat: HOME.lat, lng: HOME.lng + 0.008, accuracy: 30, ts: pts[50].ts };  // dos seguidas lejos y vuelve
  pts[51] = { lat: HOME.lat, lng: HOME.lng + 0.0085, accuracy: 30, ts: pts[51].ts };
  assert.deepEqual(findTrips(pts, zones, T0 + 61 * MIN), []);
});

test('si aún no ha parado, el último está en camino', () => {
  const pts = [...stay(HOME, T0, 30), ...walk(HOME, SHOP, T0 + 30 * MIN, 12)];
  const trips = findTrips(pts, zones, T0 + 42 * MIN);
  assert.equal(trips.length, 1);
  assert.equal(trips[0].ongoing, true);
  assert.equal(trips[0].from, 'Casa');
  assert.equal(trips[0].to, null);
  // Si su móvil deja de mandar posiciones un buen rato, ya no se da por en camino
  assert.equal(findTrips(pts, zones, T0 + 120 * MIN)[0].ongoing, false);
});

test('GET /trips: sus trayectos, el más reciente primero', async () => {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-'));
  const app = await buildServer({ dataDir, logger: false });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const setCookie = res.headers['set-cookie'];
    if (setCookie) cookie = String(setCookie).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };
  try {
    await call('POST', '/api/auth/register', { email: 'trayectos@test.com', name: 'Xavi', password: 'contraseña-larga' });
    const { id } = (await call('POST', '/api/seniors', { name: 'Abuela' })).json;
    const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
    const dev = { authorization: `Bearer ${(await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json.token}` };

    // Un mes de historial por defecto
    assert.equal((await call('GET', `/api/seniors/${id}`)).json.config.location.retentionDays, 30);

    const t = Date.now() - 6 * 3600_000;
    const pts = [
      ...stay(HOME, t, 30), ...walk(HOME, SHOP, t + 30 * MIN, 20),
      ...stay(SHOP, t + 50 * MIN, 40), ...walk(SHOP, HOME, t + 90 * MIN, 20), ...stay(HOME, t + 110 * MIN, 30),
    ];
    for (let i = 0; i < pts.length; i += 100) {
      assert.equal((await call('POST', '/api/device/locations', pts.slice(i, i + 100), dev)).status, 200);
    }
    const trips = (await call('GET', `/api/seniors/${id}/trips`)).json;
    assert.equal(trips.length, 2);
    assert.ok(trips[0].start > trips[1].start, 'el más reciente primero');
    assert.ok(trips.every((x) => x.path.length > 1 && x.distance > 1000));
  } finally {
    await app.close();
  }
});
