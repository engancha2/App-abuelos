import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';

test('el latido trae la temperatura de donde está (sin hacerle esperar, y como mucho una vez cada 30 min)', async (t) => {
  const asked = [];
  const weatherFetch = async (url) => {
    asked.push(url);
    return { ok: true, json: async () => ({ current: { temperature_2m: 13.6, weather_code: 3, is_day: 1 } }) };
  };
  const app = await buildServer({ dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-tiempo-')), logger: false, weatherFetch });
  t.after(() => app.close());
  const call = async (method, url, body, headers = {}) => {
    const r = await app.inject({ method, url, payload: body, headers });
    return { status: r.statusCode, json: r.body ? JSON.parse(r.body) : null };
  };
  const { token } = (await call('POST', '/api/auth/register', { email: 'tiempo@test.com', name: 'X', password: 'contraseña-larga', client: 'app' })).json;
  const fam = { authorization: `Bearer ${token}` };
  const { id } = (await call('POST', '/api/seniors', { name: 'Abuela' }, fam)).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`, undefined, fam)).json;
  const dev = { authorization: `Bearer ${(await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json.token}` };
  const heartbeat = () => call('POST', '/api/device/heartbeat', {
    battery: 80, charging: false, isDefaultHome: true, isDefaultDialer: true, locationPermission: 'always', locationEnabled: true, appVersion: '1.0.10',
  }, dev);

  assert.equal((await heartbeat()).json.weather, null, 'sin posición, sin temperatura');
  await call('POST', '/api/device/locations', [{ lat: 41.19745, lng: 1.56930, accuracy: 10, ts: Date.now() }], dev);
  assert.equal((await heartbeat()).json.weather, null, 'la primera vez se pide por detrás: no hace esperar');
  await new Promise((r) => setTimeout(r, 20));
  const w = (await heartbeat()).json.weather;
  assert.equal(w.temp, 14);
  assert.equal(w.code, 3);
  assert.equal(w.day, true);
  assert.equal(asked.length, 1, 'una sola vez');
  assert.match(asked[0], /latitude=41\.2&longitude=1\.57/, 'redondeada a ~1 km');
});
