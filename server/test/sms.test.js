import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';

test('sus SMS: solo si el titular lo activa, solo los ve él y se borran al desactivarlo', async (t) => {
  const app = await buildServer({
    dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-sms-')), logger: false,
    fcm: { enabled: false, send: async () => 'disabled' },
  });
  t.after(() => app.close());
  const call = async (method, url, body, headers = {}) => {
    const r = await app.inject({ method, url, payload: body, headers });
    return { status: r.statusCode, json: r.body ? JSON.parse(r.body) : null };
  };
  const register = async (email) => {
    const { json } = await call('POST', '/api/auth/register', { email, name: email, password: 'contraseña-larga', client: 'app' });
    return { authorization: `Bearer ${json.token}` };
  };
  const xavi = await register('titular@test.com');
  const hermana = await register('hermana@test.com');
  const { id } = (await call('POST', '/api/seniors', { name: 'Papá' }, xavi)).json;
  await call('POST', `/api/seniors/${id}/members`, { email: 'hermana@test.com' }, xavi);
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`, undefined, xavi)).json;
  const dev = { authorization: `Bearer ${(await call('POST', '/api/device/pair', { code, device: { model: 'Redmi Note 14' } })).json.token}` };
  const heartbeat = (extra = {}) => call('POST', '/api/device/heartbeat', {
    battery: 80, charging: false, isDefaultHome: true, isDefaultDialer: true, locationPermission: 'always',
    locationEnabled: true, appVersion: '1.0.10', ...extra,
  }, dev);
  const sms = (list) => call('POST', '/api/device/sms', list, dev);
  const now = Date.now();

  // Apagado: su móvil no los manda (y si los manda, no se guardan)
  assert.equal((await heartbeat()).json.shareSms, false);
  assert.deepEqual((await call('GET', `/api/seniors/${id}/sms`, undefined, xavi)).json, { share: false, allowed: null, messages: [] });
  assert.equal((await sms([{ from: 'BBVA', body: 'Código 111111', ts: now }])).json.stored, 0);

  // Solo el titular: ni ver ni activar para el resto de la familia
  assert.equal((await call('GET', `/api/seniors/${id}/sms`, undefined, hermana)).status, 403);
  assert.equal((await call('POST', `/api/seniors/${id}/sms/share`, { on: true }, hermana)).status, 403);

  // El titular lo activa: su móvil se entera en el latido
  assert.equal((await call('POST', `/api/seniors/${id}/sms/share`, { on: true }, xavi)).json.share, true);
  assert.equal((await heartbeat({ smsAllowed: true })).json.shareSms, true);

  const r = await sms([
    { from: 'BBVA', body: 'Tu código de verificación es 482913', ts: now - 60_000 },
    { from: 'BBVA', body: 'Tu código de verificación es 482913', ts: now - 60_000 }, // repetido
    { from: 'CENTRO SALUD', body: 'Cita el 9/12 a las 10:30 con su médico', ts: now - 2 * 86400_000 },
    { from: 'Movistar', body: 'Muy viejo', ts: now - 8 * 86400_000 }, // más de 7 días: no
    { from: '', body: 'sin remitente', ts: now },
  ]);
  assert.equal(r.json.stored, 2);
  assert.equal((await sms([{ from: 'BBVA', body: 'Tu código de verificación es 482913', ts: now - 60_000 }])).json.stored, 0, 'ya estaba');

  const seen = (await call('GET', `/api/seniors/${id}/sms`, undefined, xavi)).json;
  assert.equal(seen.share, true);
  assert.equal(seen.allowed, true);
  assert.deepEqual(seen.messages.map((m) => m.sender), ['BBVA', 'CENTRO SALUD'], 'el más reciente primero');

  // Borrar uno; y al desactivarlo, todos
  assert.equal((await call('DELETE', `/api/seniors/${id}/sms/${seen.messages[1].id}`, undefined, xavi)).status, 200);
  assert.equal((await call('GET', `/api/seniors/${id}/sms`, undefined, xavi)).json.messages.length, 1);
  await call('POST', `/api/seniors/${id}/sms/share`, { on: false }, xavi);
  assert.equal((await call('GET', `/api/seniors/${id}/sms`, undefined, xavi)).json.messages.length, 0);
  assert.equal((await heartbeat()).json.shareSms, false);
});
