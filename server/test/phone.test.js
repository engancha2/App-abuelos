import { test } from 'node:test';
import assert from 'node:assert/strict';
import { callingCodeOf, phoneKey } from '../src/util.js';

test('teléfonos: el mismo número con o sin prefijo, en cualquier país', () => {
  const same = (a, b, why) => assert.equal(phoneKey(a), phoneKey(b), `${a} == ${b} (${why})`);
  same('+34 600 11 22 33', '600112233', 'España');
  same('0034 600 11 22 33', '600 11 22 33', 'España con 00');
  same('+34 91 123 45 67', '911234567', 'fijo de Madrid');
  same('+502 5123 4567', '5123 4567', 'Guatemala, 8 cifras');
  same('+506 8312 3456', '83123456', 'Costa Rica, 8 cifras');
  same('+45 12 34 56 78', '12345678', 'Dinamarca, 8 cifras');
  same('+598 99 123 456', '099 123 456', 'Uruguay, con su 0');
  same('+44 7911 123456', '07911 123456', 'Reino Unido, con su 0');
  same('+39 06 1234 5678', '06 1234 5678', 'Italia, el 0 es parte del número');
  same('+1 (212) 555-1234', '212-555-1234', 'Estados Unidos');
  same('+52 55 1234 5678', '55 1234 5678', 'México');
  same('+7 912 345 67 89', '8 912 345 67 89', 'Rusia, con su 8');
  assert.notEqual(phoneKey('+34 600 11 22 33'), phoneKey('+34 700 11 22 33'));
  assert.notEqual(phoneKey('+502 5123 4567'), phoneKey('+502 4123 4567'));
});

test('teléfonos: las claves de España no cambian (las guardadas siguen valiendo)', () => {
  // Antes: los últimos 9 dígitos
  for (const n of ['+34 600 11 22 33', '600112233', '0034600112233', '+34 977 12 34 56', '91 123 45 67']) {
    assert.equal(phoneKey(n), n.replace(/\D/g, '').slice(-9), n);
  }
  assert.equal(phoneKey('091'), '091', 'los números cortos conservan su 0');
  assert.equal(phoneKey('016'), '016');
  assert.equal(phoneKey('112'), '112');
  assert.equal(phoneKey('12'), null);
  assert.equal(phoneKey(''), null);
  assert.equal(phoneKey(null), null);
});

test('teléfonos: el prefijo de país de un número internacional', () => {
  assert.equal(callingCodeOf('+34 600 11 22 33'), '34');
  assert.equal(callingCodeOf('0052 55 1234 5678'), '52');
  assert.equal(callingCodeOf('+1 212 555 1234'), '1');
  assert.equal(callingCodeOf('+502 5123 4567'), '502');
  assert.equal(callingCodeOf('+351 912 345 678'), '351');
  assert.equal(callingCodeOf('600 11 22 33'), null, 'sin prefijo');
});
