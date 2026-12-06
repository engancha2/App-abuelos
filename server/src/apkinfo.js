// Qué versión es cada APK de descargas, leída de la propia APK (su AndroidManifest.xml binario), para que las apps
// instaladas desde la web se actualicen solas (GET /api/apps/latest) sin tener que apuntar la versión a mano:
// basta con copiar la APK nueva a descargas.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

// Las apps que se actualizan solas: su clave (la que usa cada app al preguntar) y su archivo en descargas
export const APKS = { grandpa: 'grandpa.apk', familia: 'find-my-grandpa.apk' };

const ANDROID_VERSION_CODE = 0x0101021b;
const ANDROID_VERSION_NAME = 0x0101021c;

/** El AndroidManifest.xml (aún binario) de dentro de la APK, que es un zip. */
function manifestOf(apk) {
  // Final del directorio central: desde el final del archivo, como mucho 64 KB de comentario
  let eocd = -1;
  for (let i = apk.length - 22; i >= Math.max(0, apk.length - 65557); i--) {
    if (apk.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('No es un zip');
  const entries = apk.readUInt16LE(eocd + 10);
  let p = apk.readUInt32LE(eocd + 16);
  for (let n = 0; n < entries; n++) {
    if (apk.readUInt32LE(p) !== 0x02014b50) throw new Error('Directorio del zip dañado');
    const method = apk.readUInt16LE(p + 10);
    const compressed = apk.readUInt32LE(p + 20);
    const nameLen = apk.readUInt16LE(p + 28);
    const extraLen = apk.readUInt16LE(p + 30);
    const commentLen = apk.readUInt16LE(p + 32);
    const local = apk.readUInt32LE(p + 42);
    const name = apk.toString('utf8', p + 46, p + 46 + nameLen);
    if (name === 'AndroidManifest.xml') {
      const start = local + 30 + apk.readUInt16LE(local + 26) + apk.readUInt16LE(local + 28);
      const data = apk.subarray(start, start + compressed);
      if (method === 0) return data;
      if (method === 8) return zlib.inflateRawSync(data);
      throw new Error(`Compresión ${method} no soportada`);
    }
    p += 46 + nameLen + extraLen + commentLen;
  }
  throw new Error('La APK no tiene AndroidManifest.xml');
}

/** Lee la tabla de textos del XML binario de Android. */
function stringPool(buf, at) {
  const headerSize = buf.readUInt16LE(at + 2);
  const count = buf.readUInt32LE(at + 8);
  const utf8 = (buf.readUInt32LE(at + 16) & 0x100) !== 0;
  const stringsStart = at + buf.readUInt32LE(at + 20);
  const strings = [];
  for (let i = 0; i < count; i++) {
    let s = stringsStart + buf.readUInt32LE(at + headerSize + i * 4);
    if (utf8) {
      s += buf[s] & 0x80 ? 2 : 1;               // largo en caracteres (no hace falta)
      let len = buf[s];
      if (len & 0x80) { len = ((len & 0x7f) << 8) | buf[s + 1]; s += 2; } else s += 1;
      strings.push(buf.toString('utf8', s, s + len));
    } else {
      let len = buf.readUInt16LE(s);
      if (len & 0x8000) { len = ((len & 0x7fff) << 16) | buf.readUInt16LE(s + 2); s += 4; } else s += 2;
      strings.push(buf.toString('utf16le', s, s + len * 2));
    }
  }
  return strings;
}

/** El paquete, versionCode y versionName de la etiqueta <manifest> (la primera del XML binario). */
export function manifestInfo(xml) {
  let strings = [];
  let resIds = [];
  for (let at = xml.readUInt16LE(2); at < xml.length;) {
    const type = xml.readUInt16LE(at);
    const size = xml.readUInt32LE(at + 4);
    if (type === 0x0001) strings = stringPool(xml, at);
    else if (type === 0x0180) {
      const hs = xml.readUInt16LE(at + 2);
      resIds = Array.from({ length: (size - hs) / 4 }, (_, i) => xml.readUInt32LE(at + hs + i * 4));
    } else if (type === 0x0102) {
      const attrStart = at + 16 + xml.readUInt16LE(at + 24);
      const attrSize = xml.readUInt16LE(at + 26);
      const attrCount = xml.readUInt16LE(at + 28);
      const info = {};
      for (let i = 0; i < attrCount; i++) {
        const a = attrStart + i * attrSize;
        const nameIdx = xml.readUInt32LE(a + 4);
        const raw = xml.readUInt32LE(a + 8);
        const dataType = xml[a + 15];
        const data = xml.readUInt32LE(a + 16);
        const name = strings[nameIdx];
        const id = resIds[nameIdx];
        const str = raw !== 0xffffffff ? strings[raw] : dataType === 0x03 ? strings[data] : null;
        if (name === 'package') info.package = str;
        else if (name === 'versionCode' || id === ANDROID_VERSION_CODE) info.versionCode = dataType === 0x03 ? Number(str) : data;
        else if (name === 'versionName' || id === ANDROID_VERSION_NAME) info.versionName = str;
      }
      return info;
    }
    at += size;
  }
  throw new Error('El manifiesto no tiene <manifest>');
}

const cache = new Map();

/** Paquete, versión, tamaño y huella (sha256) de una APK. Se recalcula solo si el archivo ha cambiado. */
export function apkInfo(file) {
  const st = fs.statSync(file);
  const hit = cache.get(file);
  if (hit && hit.mtimeMs === st.mtimeMs && hit.size === st.size) return hit.info;
  const apk = fs.readFileSync(file);
  const info = {
    ...manifestInfo(manifestOf(apk)),
    size: apk.length,
    sha256: crypto.createHash('sha256').update(apk).digest('hex'),
  };
  cache.set(file, { mtimeMs: st.mtimeMs, size: st.size, info });
  return info;
}

/** Las APK que hay en [dir], con su versión: { grandpa: {…, url}, familia: {…, url} } (las que falten, no salen). */
export function latestApks(dir) {
  const out = {};
  for (const [key, name] of Object.entries(APKS)) {
    const file = path.join(dir, name);
    if (!fs.existsSync(file)) continue;
    try {
      out[key] = { ...apkInfo(file), url: `/descargas/${name}` };
    } catch {
      // Una APK que no se puede leer no se ofrece (mejor no actualizar que actualizar a algo roto)
    }
  }
  return out;
}
