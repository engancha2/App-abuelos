// Los iconos de las apps de su móvil, para que la familia las ordene viéndolas como en su móvil (panel y app).
// Su móvil (Grandpa 1.0.8+) manda los que le pide el latido (missingIcons), como PNG pequeños; aquí se guardan
// en la base de datos (unos 4 KB cada uno) y se sirven a la familia con caché.
import { createHash } from 'node:crypto';

const PKG = /^[\w.]{3,150}$/;
const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const MAX_BYTES = 64 * 1024;
const MAX_MISSING = 300;

export function createIcons(db) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS app_icons (
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      pkg TEXT NOT NULL,
      png BLOB NOT NULL,
      hash TEXT NOT NULL,      -- los 12 primeros de su sha256: para la caché del navegador y de la app
      ts INTEGER NOT NULL,
      PRIMARY KEY (senior_id, pkg)
    );
  `);
  const q = {
    hashes: db.prepare(`SELECT pkg, hash FROM app_icons WHERE senior_id = ?`),
    get: db.prepare(`SELECT png, hash FROM app_icons WHERE senior_id = ? AND pkg = ?`),
    put: db.prepare(`INSERT INTO app_icons(senior_id, pkg, png, hash, ts) VALUES (?,?,?,?,?)
      ON CONFLICT(senior_id, pkg) DO UPDATE SET png = excluded.png, hash = excluded.hash, ts = excluded.ts`),
    del: db.prepare(`DELETE FROM app_icons WHERE senior_id = ? AND pkg = ?`),
    clear: db.prepare(`DELETE FROM app_icons WHERE senior_id = ?`),
  };

  /** paquete → hash de los iconos que hay de esta persona. */
  const hashes = (seniorId) => new Map(q.hashes.all(seniorId).map((r) => [r.pkg, r.hash]));

  return {
    hashes,

    /** Las apps de su lista que aún no tienen icono (las que se le piden a su móvil en el latido). */
    missing(seniorId, apps) {
      const have = hashes(seniorId);
      return (apps ?? []).map((a) => a.pkg).filter((p) => !have.has(p)).slice(0, MAX_MISSING);
    },

    /** Su lista de apps con el hash del icono de cada una (null si aún no lo hay). */
    withIcons(seniorId, apps) {
      const have = hashes(seniorId);
      return (apps ?? []).map((a) => ({ ...a, icon: have.get(a.pkg) ?? null }));
    },

    /** Guarda los que manda su móvil ([{ pkg, png: base64 }]). Lo que no sea un PNG razonable se ignora. */
    save(seniorId, items, ts) {
      let n = 0;
      for (const it of Array.isArray(items) ? items.slice(0, 50) : []) {
        if (!it || !PKG.test(String(it.pkg)) || typeof it.png !== 'string') continue;
        const png = Buffer.from(it.png, 'base64');
        if (png.length < 64 || png.length > MAX_BYTES || !png.subarray(0, 8).equals(PNG_SIGNATURE)) continue;
        const hash = createHash('sha256').update(png).digest('hex').slice(0, 12);
        q.put.run(seniorId, it.pkg, png, hash, ts);
        n++;
      }
      return n;
    },

    get(seniorId, pkg) {
      const row = q.get.get(seniorId, pkg);
      return row ? { png: Buffer.from(row.png), hash: row.hash } : null;
    },

    /** Al llegar su lista de apps: fuera los iconos de las que ya no tiene. */
    prune(seniorId, pkgs) {
      const keep = new Set(pkgs);
      for (const pkg of hashes(seniorId).keys()) if (!keep.has(pkg)) q.del.run(seniorId, pkg);
    },

    /** Otro móvil o desemparejado: sus apps eran las de ese móvil. */
    clear(seniorId) {
      q.clear.run(seniorId);
    },
  };
}
