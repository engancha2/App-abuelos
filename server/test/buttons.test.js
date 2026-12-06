import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';
import { sanitizeUi } from '../src/util.js';

async function setup(t) {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-buttons-'));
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
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json;
  return { call, id, dev: { authorization: `Bearer ${token}` } };
}

test('botones: sin elegir salen los de siempre según «Contactos» y «Mensajes»', () => {
  assert.deepEqual(sanitizeUi({}).homeButtons, ['apps', 'contacts', 'phone']);
  assert.deepEqual(sanitizeUi({}).contactButtons, ['call', 'video', 'chat', 'back']);
  const sms = sanitizeUi({ showSms: true, showContacts: false });
  assert.deepEqual(sms.homeButtons, ['sms', 'apps', 'phone']);
  assert.deepEqual(sms.contactButtons, ['call', 'video', 'chat', 'sms', 'back']);
  assert.equal(sanitizeUi({}).videoApp, 'whatsapp');
});

test('botones: se eligen, se validan y llegan a su móvil', async (t) => {
  const { call, id, dev } = await setup(t);
  const ui = {
    homeButtons: ['app:com.whatsapp', 'apps', 'apps', 'phone', 'nada', 'app:no valido', 'contacts', 'sms', 'app:org.telegram.messenger', 'app:com.otra'],
    contactButtons: ['back', 'call', 'raro', 'video'],
    videoApp: 'meet',
    chatApp: 'tiktok',
  };
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui })).status, 200);
  const cfg = (await call('GET', '/api/device/config', null, dev)).json.config.ui;
  // Sin repetir, solo lo que existe y como mucho 6
  assert.deepEqual(cfg.homeButtons, ['app:com.whatsapp', 'apps', 'phone', 'contacts', 'sms', 'app:org.telegram.messenger']);
  // En su orden de siempre
  assert.deepEqual(cfg.contactButtons, ['call', 'video', 'back']);
  assert.equal(cfg.videoApp, 'meet');
  assert.equal(cfg.chatApp, 'whatsapp', 'una app de chat que no existe vuelve a WhatsApp');
  // Los interruptores viejos siguen a los botones (para las versiones de su app de antes)
  assert.equal(cfg.showSms, true);
  assert.equal(cfg.showContacts, true);

  // Una app de la familia de antes de los botones no los manda: se quedan los elegidos
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui: { fontScale: 1.2, showSms: false } })).status, 200);
  const kept = (await call('GET', `/api/seniors/${id}`)).json.config.ui;
  assert.equal(kept.fontScale, 1.2);
  assert.deepEqual(kept.homeButtons, cfg.homeButtons);
  assert.equal(kept.videoApp, 'meet');

  // Otra app de su móvil para las videollamadas
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui: { ...kept, videoApp: 'app:jp.naver.line.android' } })).status, 200);
  assert.equal((await call('GET', `/api/seniors/${id}`)).json.config.ui.videoApp, 'app:jp.naver.line.android');
});

test('inicio y SOS: botones por fila, quitar el SOS y a quién llama', async (t) => {
  const { call, id, dev } = await setup(t);
  // Por defecto: de dos en dos, con SOS y llamando a emergencias (número del país)
  const def = (await call('GET', '/api/device/config', null, dev)).json.config;
  assert.equal(def.ui.homeColumns, 2);
  assert.deepEqual(def.sos, { show: true, call: 'emergency', number: '' });

  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui: { homeColumns: 1 }, sos: { show: false, call: 'raro', number: '1-1-2 ' } })).status, 200);
  const cfg = (await call('GET', '/api/device/config', null, dev)).json.config;
  assert.equal(cfg.ui.homeColumns, 1);
  assert.deepEqual(cfg.sos, { show: false, call: 'emergency', number: '112' });

  // Una app de la familia sin estas opciones no las borra
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui: { fontScale: 1.2 } })).status, 200);
  const kept = (await call('GET', `/api/seniors/${id}`)).json.config;
  assert.equal(kept.ui.homeColumns, 1);
  assert.equal(kept.sos.show, false);

  // El aviso dice a quién está llamando su móvil
  await call('POST', '/api/device/alert', { type: 'sos', call: 'emergency', number: '112' }, dev);
  const alerts = (await call('GET', `/api/seniors/${id}/alerts`)).json;
  assert.match(alerts[0].message, /SOS y su móvil está llamando a emergencias \(112\)/);
});

test('inicio: cada botón ocupa toda la fila o va de dos en dos', async (t) => {
  const { call, id, dev } = await setup(t);
  const ui = { homeButtons: ['sms', 'apps', 'contacts', 'phone'], homeWide: ['phone', 'nada', 'apps'] };
  assert.equal((await call('PUT', `/api/seniors/${id}/config`, { ui })).status, 200);
  const cfg = (await call('GET', '/api/device/config', null, dev)).json.config.ui;
  assert.deepEqual(cfg.homeWide, ['apps', 'phone'], 'solo los que están, en su orden');
  assert.equal(cfg.homeColumns, 2, 'para la 1.0.8: no todos ocupan la fila');
  // Todos anchos: la 1.0.8 los pone uno por fila
  await call('PUT', `/api/seniors/${id}/config`, { ui: { ...ui, homeWide: ui.homeButtons } });
  assert.equal((await call('GET', '/api/device/config', null, dev)).json.config.ui.homeColumns, 1);
  // Lo de antes («uno por fila» para todos) se entiende como todos anchos
  assert.deepEqual(sanitizeUi({ homeButtons: ['apps', 'phone'], homeColumns: 1 }).homeWide, ['apps', 'phone']);
});

test('mensajes y videollamadas: cualquier app de su móvil', () => {
  const ui = sanitizeUi({ videoApp: 'app:com.tencent.mm', chatApp: 'app:jp.naver.line.android' });
  assert.equal(ui.videoApp, 'app:com.tencent.mm');
  assert.equal(ui.chatApp, 'app:jp.naver.line.android');
  assert.equal(sanitizeUi({ chatApp: 'app:no vale' }).chatApp, 'whatsapp');
});
