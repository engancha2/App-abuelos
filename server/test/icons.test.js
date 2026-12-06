import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import { createIcons } from '../src/icons.js';

// Un PNG de 1×1 de verdad, para no depender de nada
const PNG_1PX = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==';

test('iconos: guarda los PNG que manda su móvil, dice cuáles faltan y limpia los de apps que ya no tiene', () => {
  const db = new DatabaseSync(':memory:');
  db.exec('CREATE TABLE seniors (id INTEGER PRIMARY KEY)');
  db.exec('INSERT INTO seniors (id) VALUES (1), (2)');
  const icons = createIcons(db);
  const apps = [{ pkg: 'com.whatsapp', label: 'WhatsApp' }, { pkg: 'com.android.camera', label: 'Cámara' }];

  assert.deepEqual(icons.missing(1, apps), ['com.whatsapp', 'com.android.camera']);

  const n = icons.save(1, [
    { pkg: 'com.whatsapp', png: PNG_1PX },
    { pkg: 'mal paquete', png: PNG_1PX },                       // paquete no válido
    { pkg: 'com.android.camera', png: Buffer.from('hola').toString('base64') }, // no es un PNG
  ], Date.now());
  assert.equal(n, 1);
  assert.deepEqual(icons.missing(1, apps), ['com.android.camera']);
  assert.deepEqual(icons.missing(2, apps), apps.map((a) => a.pkg), 'cada persona tiene los suyos');

  const listed = icons.withIcons(1, apps);
  assert.match(listed[0].icon, /^[a-f0-9]{12}$/);
  assert.equal(listed[1].icon, null);
  const got = icons.get(1, 'com.whatsapp');
  assert.equal(got.png.toString('base64'), PNG_1PX);
  assert.equal(got.hash, listed[0].icon);

  // Al llegar una lista sin WhatsApp, su icono se borra
  icons.prune(1, ['com.android.camera']);
  assert.equal(icons.get(1, 'com.whatsapp'), null);
  icons.save(1, [{ pkg: 'com.android.camera', png: PNG_1PX }], Date.now());
  icons.clear(1);
  assert.equal(icons.hashes(1).size, 0);
});

test('iconos: el latido pide los que faltan, su móvil los sube y la familia los ve con caché', async (t) => {
  const { buildServer } = await import('../src/server.js');
  const fs = await import('node:fs');
  const os = await import('node:os');
  const path = await import('node:path');
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-icons-'));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const sc = res.headers['set-cookie'];
    if (sc && !headers.authorization) cookie = String(sc).split(';')[0];
    return res;
  };
  await call('POST', '/api/auth/register', { email: 'a@test.com', name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: 'Abuela' })).json();
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json();
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json();
  const dev = { authorization: `Bearer ${token}` };

  const apps = [{ pkg: 'com.whatsapp', label: 'WhatsApp', removable: true }, { pkg: 'com.android.camera', label: 'Cámara', removable: false }];
  const hb = (await call('POST', '/api/device/heartbeat', { battery: 80, appVersion: '1.0.8', apps }, dev)).json();
  assert.deepEqual(hb.missingIcons, ['com.whatsapp', 'com.android.camera']);

  const up = (await call('POST', '/api/device/app-icons', [{ pkg: 'com.whatsapp', png: PNG_1PX }], dev)).json();
  assert.equal(up.stored, 1);
  const hb2 = (await call('POST', '/api/device/heartbeat', { battery: 80, appVersion: '1.0.8' }, dev)).json();
  assert.deepEqual(hb2.missingIcons, ['com.android.camera'], 'el siguiente latido solo pide el que falta');

  const listed = (await call('GET', `/api/seniors/${id}`)).json().apps;
  const wa = listed.find((a) => a.pkg === 'com.whatsapp');
  assert.match(wa.icon, /^[a-f0-9]{12}$/);
  assert.equal(listed.find((a) => a.pkg === 'com.android.camera').icon, null);

  const img = await call('GET', `/api/seniors/${id}/apps/com.whatsapp/icon?v=${wa.icon}`);
  assert.equal(img.statusCode, 200);
  assert.equal(img.headers['content-type'], 'image/png');
  assert.equal(img.rawPayload.toString('base64'), PNG_1PX);
  const cached = await call('GET', `/api/seniors/${id}/apps/com.whatsapp/icon`, null, { 'if-none-match': `"${wa.icon}"` });
  assert.equal(cached.statusCode, 304);
  assert.equal((await call('GET', `/api/seniors/${id}/apps/com.android.camera/icon`)).statusCode, 404);
  assert.equal((await call('POST', '/api/device/app-icons', [{ pkg: 'x.y', png: PNG_1PX }])).statusCode, 401, 'solo su móvil');

  // Al desemparejar se borran (eran los de ese móvil)
  await call('POST', `/api/seniors/${id}/unpair`);
  assert.equal((await call('GET', `/api/seniors/${id}/apps/com.whatsapp/icon`)).statusCode, 404);
});
