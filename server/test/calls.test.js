import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { buildServer } from '../src/server.js';
import { quietActive, sanitizeConfig } from '../src/util.js';
import { DEFAULT_CONFIG } from '../src/db.js';

/** Una familia con su propia sesión y una persona mayor con el móvil ya emparejado. */
async function family(app, email, seniorName) {
  let cookie = '';
  const call = async (method, url, body, headers = {}) => {
    const res = await app.inject({ method, url, payload: body, headers: { cookie, ...headers } });
    const setCookie = res.headers['set-cookie'];
    if (setCookie && !headers.authorization) cookie = String(setCookie).split(';')[0];
    return { status: res.statusCode, json: res.body ? JSON.parse(res.body) : null };
  };
  await call('POST', '/api/auth/register', { email, name: 'Familia', password: 'contraseña-larga' });
  const { id } = (await call('POST', '/api/seniors', { name: seniorName })).json;
  const { code } = (await call('POST', `/api/seniors/${id}/pair-code`)).json;
  const { token } = (await call('POST', '/api/device/pair', { code, device: { model: 'Redmi 9A' } })).json;
  return { call, id, dev: { authorization: `Bearer ${token}` } };
}

async function server(t, name) {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), `cerca-${name}-`));
  const app = await buildServer({ dataDir, logger: false });
  t.after(async () => { await app.close(); fs.rmSync(dataDir, { recursive: true, force: true }); });
  return app;
}

test('registro de llamadas: el móvil lo manda, la familia lo ve con pistas de spam y bloquea o permite números', async (t) => {
  const app = await server(t, 'calls');
  const a = await family(app, 'a@test.com', 'Abuela Rosa');
  const b = await family(app, 'b@test.com', 'Abuelo Juan');

  await a.call('PUT', `/api/seniors/${a.id}/config`, { contacts: [{ id: 'c1', name: 'Xavi', phone: '+34 600 11 22 33' }] });

  // La otra familia ya ha bloqueado al pesado
  assert.equal((await b.call('POST', `/api/seniors/${b.id}/numbers`, { number: '+34 911 22 33 44', list: 'blocked' })).status, 200);

  const t0 = Date.now() - 60_000;
  const calls = [
    { number: '+34600112233', direction: 'in', result: 'answered', duration: 95, ts: t0 },
    { number: '911223344', direction: 'in', result: 'missed', ts: t0 + 1000 },
    { number: '', direction: 'in', result: 'silenced', reason: 'unknown', ts: t0 + 2000 },
    { number: '+44 20 7946 0000', direction: 'in', result: 'missed', ts: t0 + 3000 },
    { number: '611000000', direction: 'out', result: 'answered', duration: 30, ts: t0 + 4000 },
    { number: '123', direction: 'in', result: 'nonsense', ts: t0 + 5000 }, // resultado no válido: no se guarda
  ];
  const up = (await a.call('POST', '/api/device/calls', calls, a.dev)).json;
  assert.equal(up.stored, 5);
  // Reintento del móvil: no se duplica
  assert.equal((await a.call('POST', '/api/device/calls', calls, a.dev)).json.stored, 0);
  assert.equal((await a.call('POST', '/api/device/calls', calls, { authorization: 'Bearer nada' })).status, 401);

  const log = (await a.call('GET', `/api/seniors/${a.id}/calls`)).json;
  assert.equal(log.length, 5);
  assert.equal(log[0].direction, 'out', 'la más reciente primero');
  const byNumber = Object.fromEntries(log.map((r) => [r.number, r]));
  assert.equal(byNumber['+34600112233'].name, 'Xavi');
  assert.equal(byNumber['+34600112233'].known, 'family');
  assert.equal(byNumber['+34600112233'].suspect, false);
  assert.deepEqual(byNumber['911223344'].hints, ['Bloqueado por 1 familia más']);
  assert.deepEqual(byNumber[''].hints, ['Número oculto']);
  assert.deepEqual(byNumber['+442079460000'].hints, ['Número extranjero']);
  // La otra familia no ve este registro
  assert.equal((await b.call('GET', `/api/seniors/${a.id}/calls`)).status, 404);

  // Bloquear desde el registro: va a su configuración y a su móvil
  const blk = (await a.call('POST', `/api/seniors/${a.id}/numbers`, { number: '911223344', list: 'blocked' })).json;
  assert.deepEqual(blk.blockedNumbers, ['911223344']);
  let devCfg = (await a.call('GET', '/api/device/config', null, a.dev)).json.config;
  assert.deepEqual(devCfg.calls.blockedNumbers, ['911223344']);
  assert.equal((await a.call('GET', `/api/seniors/${a.id}/calls`)).json.find((r) => r.number === '911223344').list, 'blocked');

  // Pasarlo a permitidos lo quita de bloqueados (y de los avisos de spam de las demás familias)
  const alw = (await a.call('POST', `/api/seniors/${a.id}/numbers`, { number: '+34911223344', list: 'allowed' })).json;
  assert.deepEqual(alw.blockedNumbers, []);
  assert.deepEqual(alw.allowedNumbers, ['+34911223344']);
  const bLog = await b.call('POST', '/api/device/calls', [{ number: '911223344', direction: 'in', result: 'blocked', reason: 'blocked_number', ts: t0 }], b.dev);
  assert.equal(bLog.json.stored, 1);
  const bRow = (await b.call('GET', `/api/seniors/${b.id}/calls`)).json[0];
  assert.deepEqual(bRow.hints, [], 'la familia A ya no lo cuenta como spam');
  assert.equal(bRow.list, 'blocked');
  assert.equal(bRow.reason, 'blocked_number');

  // Quitarlo de las dos listas
  const none = (await a.call('POST', `/api/seniors/${a.id}/numbers`, { number: '911223344', list: null })).json;
  assert.deepEqual([none.blockedNumbers, none.allowedNumbers], [[], []]);
  assert.equal((await a.call('POST', `/api/seniors/${a.id}/numbers`, { number: 'abc', list: 'blocked' })).status, 400);

  // Guardar la config entera respeta las listas (un número en las dos: gana bloqueado)
  const full = (await a.call('GET', `/api/seniors/${a.id}`)).json.config;
  full.calls.blockedNumbers = ['600 99 88 77', '+34600998877', 'xx'];
  full.calls.allowedNumbers = ['600998877', '+34 699 00 00 00'];
  assert.equal((await a.call('PUT', `/api/seniors/${a.id}/config`, full)).status, 200);
  devCfg = (await a.call('GET', '/api/device/config', null, a.dev)).json.config;
  assert.deepEqual(devCfg.calls.blockedNumbers, ['600998877']);
  assert.deepEqual(devCfg.calls.allowedNumbers, ['+34699000000']);
});

test('«No molestar» y «Su móvil»: horario, a mano desde la familia y estado que manda su móvil', async (t) => {
  const app = await server(t, 'quiet');
  const a = await family(app, 'q@test.com', 'Abuela Rosa');

  // Por defecto: sin horario, ubicación siempre encendida, accesos rápidos simplificados
  let cfg = (await a.call('GET', '/api/device/config', null, a.dev)).json.config;
  assert.equal(cfg.quiet.scheduled, false);
  assert.equal(cfg.quiet.manual, null);
  assert.equal(cfg.device.keepLocationOn, true);
  assert.equal(cfg.device.simpleQuickSettings, true);
  assert.equal(cfg.device.brightness, 0);

  const full = (await a.call('GET', `/api/seniors/${a.id}`)).json.config;
  full.quiet = { scheduled: true, from: '22:30', to: '7:00', days: [7, 1, 1, 9] };
  full.device = { volumeMax: true, brightness: 5, warnNfc: true, keepLocationOn: false };
  assert.equal((await a.call('PUT', `/api/seniors/${a.id}/config`, full)).status, 200);
  cfg = (await a.call('GET', '/api/device/config', null, a.dev)).json.config;
  assert.deepEqual(cfg.quiet, { scheduled: true, from: '22:30', to: '08:00', days: [1, 7], manual: null, manualUntil: null });
  assert.equal(cfg.device.brightness, 20, 'nunca tan oscuro que no se vea');
  assert.equal(cfg.device.volumeMax, true);
  assert.equal(cfg.device.keepLocationOn, false);

  // Activar ahora durante 2 horas, y quitarlo
  const on = (await a.call('POST', `/api/seniors/${a.id}/quiet`, { manual: 'on', minutes: 120 })).json;
  assert.equal(on.quiet.manual, 'on');
  assert.ok(on.quiet.manualUntil > Date.now() + 119 * 60_000);
  assert.equal(on.quiet.scheduled, true, 'el horario sigue');
  const forever = (await a.call('POST', `/api/seniors/${a.id}/quiet`, { manual: 'on' })).json;
  assert.equal(forever.quiet.manualUntil, null, 'sin minutos: hasta que lo quiten');
  const off = (await a.call('POST', `/api/seniors/${a.id}/quiet`, { manual: null })).json;
  assert.equal(off.quiet.manual, null);
  assert.equal((await a.call('POST', `/api/seniors/${a.id}/quiet`, { manual: 'maybe' })).status, 400);

  // Lo de a mano caducado ya no se guarda
  const stale = sanitizeConfig({ quiet: { manual: 'on', manualUntil: Date.now() - 1000 } }, DEFAULT_CONFIG);
  assert.equal(stale.quiet.manual, null);

  // Estado de su móvil
  await a.call('POST', '/api/device/heartbeat', {
    battery: 80, isDefaultHome: true, isDefaultDialer: true, locationPermission: 'always',
    wifiEnabled: false, mobileDataEnabled: true, airplaneMode: false, nfcEnabled: true, quietActive: true, dndAccess: false, secureSettings: true,
  }, a.dev);
  const st = (await a.call('GET', `/api/seniors/${a.id}`)).json.status;
  assert.deepEqual([st.wifiEnabled, st.mobileDataEnabled, st.airplaneMode, st.nfcEnabled, st.quietActive, st.dndAccess, st.secureSettings],
    [false, true, false, true, true, false, true]);
});

test('«No molestar»: cuándo está puesto', () => {
  const at = (day, hh, mm = 0) => new Date(2026, 11, day, hh, mm); // diciembre de 2026: el 7 es lunes
  const q = { scheduled: true, from: '23:00', to: '08:00', days: [1, 2, 3, 4, 5], manual: null, manualUntil: null };
  assert.equal(quietActive(q, at(7, 23, 30)), true, 'lunes por la noche');
  assert.equal(quietActive(q, at(8, 7, 59)), true, 'madrugada del martes: empezó el lunes');
  assert.equal(quietActive(q, at(8, 8, 0)), false);
  assert.equal(quietActive(q, at(12, 23, 30)), false, 'sábado: no está en los días');
  assert.equal(quietActive(q, at(12, 2, 0)), true, 'madrugada del sábado: empezó el viernes');
  assert.equal(quietActive(q, at(13, 2, 0)), false, 'madrugada del domingo: empezó el sábado');
  const nap = { ...q, from: '14:00', to: '16:30', days: [1, 2, 3, 4, 5, 6, 7] };
  assert.equal(quietActive(nap, at(13, 15, 0)), true, 'siesta');
  assert.equal(quietActive(nap, at(13, 16, 30)), false);
  assert.equal(quietActive({ ...q, scheduled: false }, at(7, 23, 30)), false);
  const now = at(7, 12).getTime();
  assert.equal(quietActive({ ...q, manual: 'on', manualUntil: now + 1000 }, at(7, 12), now), true, 'a mano, de día');
  assert.equal(quietActive({ ...q, manual: 'on', manualUntil: now - 1000 }, at(7, 12), now), false, 'a mano, ya caducado');
  assert.equal(quietActive({ ...q, manual: 'off', manualUntil: null }, at(7, 23, 30), now), false, 'quitado a mano esta noche');
});
