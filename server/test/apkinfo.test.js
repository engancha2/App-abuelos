import { test } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildServer } from '../src/server.js';
import { latestApks } from '../src/apkinfo.js';

const descargas = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'public', 'descargas');

test('la versión de cada APK de descargas se lee de la propia APK', () => {
  const apps = latestApks(descargas);
  assert.equal(apps.grandpa.package, 'com.estudiofenix.cerca');
  assert.equal(apps.familia.package, 'com.estudiofenix.cerca.familia');
  for (const [key, a] of Object.entries(apps)) {
    assert.ok(Number.isInteger(a.versionCode) && a.versionCode > 0, `${key}: versionCode ${a.versionCode}`);
    assert.match(a.versionName, /^\d+\.\d+\.\d+$/, key);
    const file = fs.readFileSync(path.join(descargas, path.basename(a.url)));
    assert.equal(a.size, file.length);
    assert.equal(a.sha256, crypto.createHash('sha256').update(file).digest('hex'));
  }
});

test('GET /api/apps/latest: lo que hay en descargas, sin sesión; y una APK nueva se nota sin reiniciar', async (t) => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-descargas-'));
  fs.copyFileSync(path.join(descargas, 'grandpa.apk'), path.join(dir, 'grandpa.apk'));
  process.env.DESCARGAS_DIR = dir;
  const app = await buildServer({ dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'cerca-')), logger: false });
  t.after(async () => { delete process.env.DESCARGAS_DIR; await app.close(); });

  const latest = async () => JSON.parse((await app.inject({ method: 'GET', url: '/api/apps/latest' })).body);
  const first = await latest();
  assert.equal(first.grandpa.url, '/descargas/grandpa.apk');
  assert.equal(first.familia, undefined, 'la que no está, no sale');
  const apk = await app.inject({ method: 'GET', url: '/descargas/grandpa.apk' });
  assert.equal(apk.statusCode, 200);
  assert.equal(crypto.createHash('sha256').update(apk.rawPayload).digest('hex'), first.grandpa.sha256);
  assert.equal((await app.inject({ method: 'GET', url: '/descargas/..%2Fsecreto.apk' })).statusCode, 404);

  // Se publica la de la familia: sale en la siguiente pregunta
  fs.copyFileSync(path.join(descargas, 'find-my-grandpa.apk'), path.join(dir, 'find-my-grandpa.apk'));
  assert.equal((await latest()).familia.package, 'com.estudiofenix.cerca.familia');
});
