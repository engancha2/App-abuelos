import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';
import { applyDeviceSections } from '../src/util.js';

async function setup(t, { pairNow = true } = {}) {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-devcfg-'));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const setCookie = res.headers['set-cookie'];
    if (setCookie && !headers.authorization) cookie = String(setCookie).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };
  await call('POST', '/api/auth/register', { email: 'a@test.com', name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: 'Abuela' })).json;
  const pair = async () => {
    const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
    const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json;
    return { authorization: `Bearer ${token}` };
  };
  return { app, call, id, dataDir, pair, dev: pairNow ? await pair() : null };
}

const ana = { id: 'ana1', name: 'Ana', phone: '600111222', whatsapp: false };
const luis = { id: 'luis1', name: 'Luis', phone: '+34 600 333 444', whatsapp: true };

test('su móvil: lo que cambia allí se guarda y la familia lo ve', async (t) => {
  const { call, id, dev } = await setup(t);
  // La familia ya había puesto cosas que el móvil no toca
  await call('PUT', `/api/seniors/${id}/config`, { calls: { filter: 'silence_unknown' }, ui: { showMenuButton: false, fontScale: 1.1 } });
  const before = (await call('GET', '/api/device/config', null, dev)).json.version;

  const sections = {
    contacts: [ana, luis],
    sosContactId: 'luis1',
    ui: { homeButtons: ['phone', 'apps'], homeWide: ['phone'], fontScale: 1.4, highContrast: true, showMenuButton: true },
    sos: { show: false, call: 'contact', number: '' },
    country: 'MX',
  };
  const res = await call('POST', '/api/device/config', { sections }, dev);
  assert.equal(res.status, 200);
  assert.ok(res.json.version > before);

  const cfg = (await call('GET', `/api/seniors/${id}`)).json.config;
  assert.deepEqual(cfg.contacts.map((c) => c.name), ['Ana', 'Luis']);
  assert.equal(cfg.sosContactId, 'luis1');
  assert.deepEqual(cfg.ui.homeButtons, ['phone', 'apps']);
  assert.deepEqual(cfg.ui.homeWide, ['phone']);
  assert.equal(cfg.ui.fontScale, 1.4);
  assert.equal(cfg.ui.highContrast, true);
  assert.equal(cfg.ui.showMenuButton, false, 'lo que no se puede cambiar en su móvil se queda como lo dejó la familia');
  assert.equal(cfg.calls.filter, 'silence_unknown');
  assert.deepEqual(cfg.sos, { show: false, call: 'contact', number: '' });
  assert.equal(cfg.country, 'MX');
});

test('su móvil: solo cambia lo que manda', async (t) => {
  const { call, id, dev } = await setup(t);
  await call('PUT', `/api/seniors/${id}/config`, { contacts: [ana], ui: { homeButtons: ['sms', 'phone'], videoApp: 'meet' }, sos: { show: false } });
  // Solo la letra: los botones, los contactos y el SOS de la familia se quedan
  assert.equal((await call('POST', '/api/device/config', { sections: { ui: { fontScale: 1.2 } } }, dev)).status, 200);
  const cfg = (await call('GET', `/api/seniors/${id}`)).json.config;
  assert.equal(cfg.ui.fontScale, 1.2);
  assert.deepEqual(cfg.ui.homeButtons, ['sms', 'phone']);
  assert.equal(cfg.ui.videoApp, 'meet');
  assert.deepEqual(cfg.contacts.map((c) => c.name), ['Ana']);
  assert.equal(cfg.sos.show, false);

  // Sin «merge», su lista de contactos sustituye a la guardada (los ha quitado allí)
  await call('POST', '/api/device/config', { sections: { contacts: [luis] } }, dev);
  assert.deepEqual((await call('GET', `/api/seniors/${id}`)).json.config.contacts.map((c) => c.name), ['Luis']);
});

test('al vincular: los contactos del móvil se juntan con los de la familia', async (t) => {
  const { call, id, pair } = await setup(t, { pairNow: false });
  // La familia lo prepara antes de vincular: Ana (con foto) y Pepe, Pepe el del SOS
  const pepe = { id: 'pepe1', name: 'Pepe', phone: '611000000' };
  await call('PUT', `/api/seniors/${id}/config`, {
    contacts: [{ ...ana, photo: '/uploads/1-ana.jpg' }, pepe], sosContactId: 'pepe1', ui: { fontScale: 1.0 },
  });
  const dev = await pair();
  // En el móvil tenía a Ana (otra ficha, mismo número y sin foto) y a Luis, y la letra grande
  const sections = {
    contacts: [{ id: 'local-ana', name: 'Ana hija', phone: '+34600111222' }, luis],
    sosContactId: null,
    ui: { fontScale: 1.4 },
  };
  assert.equal((await call('POST', '/api/device/config', { merge: true, sections }, dev)).status, 200);
  const cfg = (await call('GET', '/api/device/config', null, dev)).json.config;
  assert.deepEqual(cfg.contacts.map((c) => c.name), ['Ana hija', 'Luis', 'Pepe'], 'los del móvil primero, sin repetir números');
  assert.equal(cfg.contacts[0].photo, '/uploads/1-ana.jpg', 'si en el móvil no tenía foto, se queda la de la familia');
  assert.equal(cfg.sosContactId, 'pepe1', 'el móvil no había elegido contacto de emergencia: sigue el de la familia');
  assert.equal(cfg.ui.fontScale, 1.4);
});

test('applyDeviceSections: el contacto de emergencia de la familia sigue siendo la misma persona', () => {
  const stored = { contacts: [{ id: 'f1', name: 'Ana', phone: '600111222' }], sosContactId: 'f1', ui: {}, sos: {} };
  const out = applyDeviceSections(stored, { contacts: [{ id: 'm1', name: 'Ana', phone: '600111222' }] }, { merge: true });
  assert.deepEqual(out.contacts.map((c) => c.id), ['m1']);
  assert.equal(out.sosContactId, 'm1');
  // Sin merge, lo que diga el móvil
  assert.equal(applyDeviceSections(stored, { contacts: [], sosContactId: null }).sosContactId, null);
});

test('su móvil: datos que no valen', async (t) => {
  const { call, dev } = await setup(t);
  assert.equal((await call('POST', '/api/device/config', { sections: { contacts: [{ name: 'Sin número' }] } }, dev)).status, 400);
  assert.equal((await call('POST', '/api/device/config', {}, dev)).status, 400);
  assert.equal((await call('POST', '/api/device/config', { sections: { ui: { fontScale: 1.2 } } })).status, 401);
  // Una foto que no es del servidor no se guarda
  await call('POST', '/api/device/config', { sections: { contacts: [{ ...ana, photo: '/local/ana.jpg' }] } }, dev);
  assert.equal((await call('GET', '/api/device/config', null, dev)).json.config.contacts[0].photo, null);
});

test('su móvil: sube la foto de un contacto', async (t) => {
  const { app, call, id, dev, dataDir } = await setup(t);
  const boundary = '----grandpa';
  const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 0xff, 0xd9]);
  const payload = Buffer.concat([
    Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="photo"; filename="ana.jpg"\r\nContent-Type: image/jpeg\r\n\r\n`),
    jpeg,
    Buffer.from(`\r\n--${boundary}--\r\n`),
  ]);
  const res = await app.inject({
    method: 'POST', url: '/api/device/photo', payload,
    headers: { ...dev, 'content-type': `multipart/form-data; boundary=${boundary}` },
  });
  assert.equal(res.statusCode, 200);
  const { photo } = JSON.parse(res.body);
  assert.match(photo, new RegExp(`^/uploads/${id}-[\\w-]+\\.jpg$`));
  assert.ok(fs.existsSync(path.join(dataDir, 'uploads', photo.slice('/uploads/'.length))));
  // Y ya se puede usar en un contacto
  await call('POST', '/api/device/config', { sections: { contacts: [{ ...ana, photo }] } }, dev);
  assert.equal((await call('GET', `/api/seniors/${id}`)).json.config.contacts[0].photo, photo);

  const anon = await app.inject({ method: 'POST', url: '/api/device/photo', payload, headers: { 'content-type': `multipart/form-data; boundary=${boundary}` } });
  assert.equal(anon.statusCode, 401);
});
