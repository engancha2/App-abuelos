import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildServer } from '../src/server.js';
import { COUNTRIES, countryCode, dialCodeOf } from '../src/countries.js';

const here = path.dirname(fileURLToPath(import.meta.url));

test('países: la lista está bien y es la misma que la de Android', () => {
  const codes = Object.keys(COUNTRIES);
  assert.ok(codes.length > 200, 'están casi todos');
  for (const c of Object.values(COUNTRIES)) {
    assert.match(c.code, /^[A-Z]{2}$/);
    assert.match(c.dial, /^\d{1,3}$/);
    assert.match(c.sos, /^\d{3,5}$/);
  }
  assert.deepEqual(COUNTRIES.ES, { code: 'ES', dial: '34', sos: '112' });
  assert.deepEqual(COUNTRIES.MX, { code: 'MX', dial: '52', sos: '911' });
  assert.equal(COUNTRIES.GB.sos, '999');
  assert.equal(countryCode('mx'), 'MX');
  assert.equal(countryCode('ZZ'), '');
  assert.equal(dialCodeOf('AR'), '54');
  assert.equal(dialCodeOf(''), null);

  // La tabla de Android (core/.../Countries.kt) tiene que tener las mismas entradas
  const kt = fs.readFileSync(path.join(here, '../../android/core/src/main/java/com/estudiofenix/cerca/data/Countries.kt'), 'utf8');
  const js = fs.readFileSync(path.join(here, '../src/countries.js'), 'utf8');
  const entries = (s) => [...s.matchAll(/\b[A-Z]{2}:\d{1,3}(?::\d{3,5})?\b/g)].map((m) => m[0]).sort();
  assert.deepEqual(entries(kt), entries(js));
});

test('países: Grandpa pone el suyo y de él sale qué llamadas son del extranjero', async (t) => {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-countries-'));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const sc = res.headers['set-cookie'];
    if (sc && !headers.authorization) cookie = String(sc).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };
  const list = (await call('GET', '/api/countries')).json;
  assert.ok(list.some((c) => c.code === 'ES' && c.dial === '34' && c.sos === '112'));

  await call('POST', '/api/auth/register', { email: 'pais@test.com', name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: 'Lupita' })).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Moto G' } })).json;
  const dev = { authorization: `Bearer ${token}` };
  const config = async () => (await call('GET', `/api/seniors/${id}`)).json.config;

  assert.equal((await config()).country, '', 'al principio, sin país');
  assert.equal((await call('POST', '/api/device/country', { country: 'XX' }, dev)).status, 400);
  // El móvil que ya estaba instalado pone el de su SIM, sin pisar uno elegido
  assert.equal((await call('POST', '/api/device/country', { country: 'mx', ifEmpty: true }, dev)).json.country, 'MX');
  assert.equal((await call('POST', '/api/device/country', { country: 'ES', ifEmpty: true }, dev)).json.country, 'MX');
  assert.equal((await config()).country, 'MX');
  assert.equal((await call('GET', '/api/device/config', null, dev)).json.config.country, 'MX', 'también le llega a su móvil');

  // En México, +52 es de casa y +34 del extranjero
  const t0 = Date.now() - 60_000;
  await call('POST', '/api/device/calls', [
    { number: '+525512345678', direction: 'in', result: 'answered', duration: 30, ts: t0 },
    { number: '+34600112233', direction: 'in', result: 'answered', duration: 30, ts: t0 + 1000 },
  ], dev);
  const log = Object.fromEntries((await call('GET', `/api/seniors/${id}/calls`)).json.map((r) => [r.number, r.hints]));
  assert.deepEqual(log['+525512345678'], []);
  assert.deepEqual(log['+34600112233'], ['Número extranjero']);

  // La familia lo puede cambiar desde el panel
  const cfg = await config();
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ...cfg, country: 'AR' })).status, 200);
  assert.equal((await config()).country, 'AR');
});
