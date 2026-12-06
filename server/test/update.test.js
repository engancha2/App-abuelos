import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';

test('actualizar ahora: la familia ve la última versión y se lo pide a su móvil', async (t) => {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-update-'));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const sc = res.headers['set-cookie'];
    if (sc && !headers.authorization) cookie = String(sc).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };

  await call('POST', '/api/auth/register', { email: 'version@test.com', name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: 'Paco' })).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi' } })).json;
  const dev = { authorization: `Bearer ${token}` };
  const beat = (body) => call('POST', '/api/device/heartbeat', { battery: 80, ...body }, dev);

  // La de descargas (la que hay en el repositorio)
  const latest = (await call('GET', '/api/apps/latest')).json.grandpa?.versionName ?? null;
  assert.equal((await call('GET', `/api/seniors/${id}`)).json.appLatest, latest);

  // Sin conectarse nunca, no se puede
  assert.equal((await call('POST', `/api/seniors/${id}/update-app`)).status, 409);

  // Una versión anterior a la 1.0.17 no lo entiende: se avisa y no se le guarda
  await beat({ appVersion: '1.0.9' });
  assert.deepEqual((await call('POST', `/api/seniors/${id}/update-app`)).json, { ok: true, live: false, needsUpdate: true });
  assert.deepEqual((await beat({ appVersion: '1.0.17', selfUpdate: true })).json.commands, []);

  // La 1.0.17 de la web: sin conexión en vivo, se le da en el siguiente latido (una sola vez)
  const r = (await call('POST', `/api/seniors/${id}/update-app`)).json;
  assert.equal(r.needsUpdate, false);
  assert.equal(r.live, false);
  assert.deepEqual((await beat({ appVersion: '1.0.17', selfUpdate: true })).json.commands, [{ type: 'update' }]);
  assert.deepEqual((await beat({ appVersion: '1.0.17', selfUpdate: true })).json.commands, []);
  assert.equal((await call('GET', `/api/seniors/${id}`)).json.status.selfUpdate, true);

  // La de Google Play se actualiza desde Google Play
  await beat({ appVersion: '1.0.17', selfUpdate: false });
  const play = await call('POST', `/api/seniors/${id}/update-app`, undefined, { 'accept-language': 'en' });
  assert.equal(play.status, 400);
  assert.match(play.json.error, /Google Play/);
});
