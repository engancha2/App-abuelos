import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';
import { alertTexts, errorText, langOf } from '../src/i18n.js';

test('idiomas: el de cada petición, castellano si no dice nada', () => {
  assert.equal(langOf({ headers: {} }), 'es', 'las apps de antes no mandan idioma: castellano, como siempre');
  assert.equal(langOf({ headers: { 'accept-language': 'es-ES,es;q=0.9' } }), 'es');
  assert.equal(langOf({ headers: { 'accept-language': '*' } }), 'es', '«cualquiera» (node fetch, scripts): castellano');
  assert.equal(langOf({ headers: { 'accept-language': 'en-GB' } }), 'en');
  assert.equal(langOf({ headers: { 'accept-language': 'fr-FR' } }), 'en', 'los que no hay, en inglés');
  assert.equal(errorText('No encontrado', 'en'), 'Not found');
  assert.equal(errorText('El contacto "Ana" no tiene teléfono', 'en'), 'The contact "Ana" has no phone number');
  assert.equal(errorText('Un error nuevo sin traducir', 'en'), 'Un error nuevo sin traducir');
  const sos = alertTexts('sos_emergency', { name: 'Rosa', number: '112' });
  assert.match(sos.es, /Rosa ha pulsado el botón SOS y su móvil está llamando a emergencias \(112\)/);
  assert.match(sos.en, /Rosa pressed the SOS button and their phone is calling emergency services \(112\)/);
});

test('idiomas: errores y avisos en el idioma de quien pregunta', async (t) => {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-i18n-'));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const sc = res.headers['set-cookie'];
    if (sc && !headers.authorization) cookie = String(sc).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };
  const en = { 'accept-language': 'en-US' };

  // Errores
  assert.equal((await call('POST', '/api/auth/login', { email: 'x@test.com', password: 'mala-contraseña' }, en)).json.error, 'Wrong email or password');
  assert.equal((await call('POST', '/api/auth/login', { email: 'x@test.com', password: 'mala-contraseña' })).json.error, 'Email o contraseña incorrectos');

  // Un aviso se guarda en los dos idiomas: cada uno lo ve en el suyo
  await call('POST', '/api/auth/register', { email: 'a@test.com', name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: 'Rosa' })).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json;
  await call('POST', '/api/device/alert', { type: 'zone_exit', zoneName: 'Casa' }, { authorization: `Bearer ${token}` });
  const es = (await call('GET', `/api/seniors/${id}/alerts`)).json;
  const enList = (await call('GET', `/api/seniors/${id}/alerts`, null, en)).json;
  assert.equal(es[0].message, 'Rosa ha salido de "Casa".');
  assert.equal(enList[0].message, 'Rosa has left "Casa".');
  assert.equal(enList[0].message_en, undefined, 'no sale el campo interno');
});
