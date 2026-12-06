import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';

test('avisos: borrar uno y borrar todos los ya vistos, solo los de su persona', async (t) => {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-avisos-'));
  const app = await buildServer({ dataDir, logger: false, fcm: { enabled: false, send: async () => 'disabled' } });
  t.after(() => app.close());
  const call = async (method, url, body, headers = {}) => {
    const r = await app.inject({ method, url, payload: body, headers });
    return { status: r.statusCode, json: r.body ? JSON.parse(r.body) : null };
  };
  const register = async (email) => {
    const { json } = await call('POST', '/api/auth/register', { email, name: email, password: 'contraseña-larga', client: 'app' });
    return { authorization: `Bearer ${json.token}` };
  };
  const xavi = await register('avisos@test.com');
  const otro = await register('otro@test.com');
  const { id } = (await call('POST', '/api/seniors', { name: 'Abuela' }, xavi)).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`, undefined, xavi)).json;
  const dev = { authorization: `Bearer ${(await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json.token}` };

  for (const body of [{ type: 'sos', lat: 41.19, lng: 1.57 }, { type: 'zone_enter', zoneName: 'Casa' }, { type: 'sos' }]) {
    assert.equal((await call('POST', '/api/device/alert', body, dev)).status, 200);
  }
  const list = async () => (await call('GET', `/api/seniors/${id}/alerts`, undefined, xavi)).json;
  const pending = async () => (await call('GET', `/api/seniors/${id}`, undefined, xavi)).json.pendingAlerts;
  assert.equal((await list()).length, 3);
  assert.equal(await pending(), 3);

  // Uno, aunque no esté visto
  const [last] = await list();
  assert.equal((await call('DELETE', `/api/seniors/${id}/alerts/${last.id}`, undefined, xavi)).status, 200);
  assert.equal((await list()).length, 2);
  assert.equal(await pending(), 2);
  assert.equal((await call('DELETE', `/api/seniors/${id}/alerts/${last.id}`, undefined, xavi)).status, 404, 'ya no está');

  // Quien no es de su familia no puede borrar los suyos
  const [one] = await list();
  assert.equal((await call('DELETE', `/api/seniors/${id}/alerts/${one.id}`, undefined, otro)).status, 404);
  assert.equal((await call('POST', `/api/seniors/${id}/alerts/clear`, undefined, otro)).status, 404);
  assert.equal((await list()).length, 2);

  // Borrar los vistos: sin ver ninguno no borra nada; tras «Marcar todo como visto», todos
  assert.equal((await call('POST', `/api/seniors/${id}/alerts/clear`, undefined, xavi)).json.deleted, 0);
  await call('POST', `/api/seniors/${id}/alerts/ack`, undefined, xavi);
  assert.equal((await call('POST', `/api/device/alert`, { type: 'sos' }, dev)).status, 200); // llega uno nuevo
  assert.equal((await call('POST', `/api/seniors/${id}/alerts/clear`, undefined, xavi)).json.deleted, 2);
  const rest = await list();
  assert.equal(rest.length, 1, 'el nuevo, sin ver, se queda');
  assert.equal(rest[0].acknowledged, 0);
});
