// Sus SMS para la familia: quien le gestiona el banco, el médico o la compañía de teléfono ve al momento los códigos y
// avisos que le llegan, porque él no sabe leérselos. Solo en la APK de la web (Google Play no deja leer SMS a una app
// que no es la de mensajes) y solo si quien lo dio de alta (el titular) lo activa. Solo los ve el titular, con un
// aviso por cada uno, y se borran solos a los 7 días (o todos al desactivarlo).

const KEEP_DAYS = 7;
const MAX_BODY = 2000;

/**
 * Las rutas de los SMS y lo que necesita el latido. [requireSenior] / [requireDevice] como en server.js;
 * [notifyOwners](seniorId, title, body, data) avisa solo al titular; [nudgeDevice](seniorId) le pide un latido ya.
 */
export function createSms({ app, db, requireSenior, requireDevice, notifyOwners, nudgeDevice, now }) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS sms (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      senior_id INTEGER NOT NULL REFERENCES seniors(id) ON DELETE CASCADE,
      sender TEXT NOT NULL,
      body TEXT NOT NULL,
      ts INTEGER NOT NULL,
      received_at INTEGER NOT NULL,
      UNIQUE (senior_id, sender, ts, body)
    );
    CREATE INDEX IF NOT EXISTS idx_sms_senior_ts ON sms(senior_id, ts);
  `);
  const cols = db.prepare(`PRAGMA table_info(seniors)`).all().map((c) => c.name);
  if (!cols.includes('sms_share')) db.exec(`ALTER TABLE seniors ADD COLUMN sms_share INTEGER NOT NULL DEFAULT 0`);

  const ownerOnly = (ctx, reply) => {
    if (ctx.senior.role === 'owner') return true;
    reply.code(403).send({ error: 'Sus SMS solo los ve quien lo dio de alta' });
    return false;
  };
  const statusOf = (seniorId) => {
    const s = db.prepare(`SELECT status_json FROM seniors WHERE id = ?`).get(seniorId);
    return s?.status_json ? JSON.parse(s.status_json) : {};
  };

  // Lo que ve el titular: si está activado, si su móvil puede (la APK de la web con el permiso) y sus SMS
  app.get('/api/seniors/:id/sms', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx || !ownerOnly(ctx, reply)) return;
    const st = statusOf(ctx.senior.id);
    return {
      share: ctx.senior.sms_share === 1,
      allowed: typeof st.smsAllowed === 'boolean' ? st.smsAllowed : null, // null: su app no sabe (versión vieja o de Play)
      messages: db.prepare(`SELECT id, sender, body, ts FROM sms WHERE senior_id = ? ORDER BY ts DESC LIMIT 300`).all(ctx.senior.id),
    };
  });

  app.post('/api/seniors/:id/sms/share', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx || !ownerOnly(ctx, reply)) return;
    const on = req.body?.on === true;
    db.prepare(`UPDATE seniors SET sms_share = ? WHERE id = ?`).run(on ? 1 : 0, ctx.senior.id);
    // Al desactivarlo no se queda ninguno guardado
    if (!on) db.prepare(`DELETE FROM sms WHERE senior_id = ?`).run(ctx.senior.id);
    nudgeDevice(ctx.senior.id);
    return { ok: true, share: on };
  });

  app.delete('/api/seniors/:id/sms/:smsId', async (req, reply) => {
    const ctx = requireSenior(req, reply);
    if (!ctx || !ownerOnly(ctx, reply)) return;
    db.prepare(`DELETE FROM sms WHERE id = ? AND senior_id = ?`).run(Number(req.params.smsId), ctx.senior.id);
    return { ok: true };
  });

  // Los que le llegan a su móvil (y, al activarlo, los de los últimos 7 días)
  app.post('/api/device/sms', async (req, reply) => {
    const senior = requireDevice(req, reply);
    if (!senior) return;
    if (senior.sms_share !== 1) return { ok: true, share: false, stored: 0 };
    const items = (Array.isArray(req.body) ? req.body : [req.body]).slice(0, 300);
    const insert = db.prepare(`INSERT OR IGNORE INTO sms(senior_id, sender, body, ts, received_at) VALUES (?,?,?,?,?)`);
    const since = now() - KEEP_DAYS * 86400_000;
    const fresh = [];
    for (const m of items) {
      const sender = String(m?.from ?? '').trim().slice(0, 60);
      const body = String(m?.body ?? '').slice(0, MAX_BODY);
      const ts = Number.isFinite(m?.ts) ? Math.min(m.ts, now()) : now();
      if (!sender || !body || ts < since) continue;
      if (insert.run(senior.id, sender, body, ts, now()).changes) fresh.push({ sender, body, ts });
    }
    // Un aviso por cada uno que acaba de llegar (no por los de días atrás, al activarlo)
    for (const m of fresh.filter((x) => now() - x.ts < 30 * 60_000).slice(-5)) {
      // El título en el idioma de cada uno (notifyMembers elige por users.lang); el cuerpo es el SMS tal cual
      const title = { es: `✉️ SMS de ${m.sender} · ${senior.name}`, en: `✉️ Text from ${m.sender} · ${senior.name}` };
      notifyOwners(senior.id, title, m.body.slice(0, 300), { type: 'sms' }).catch(() => {});
    }
    return { ok: true, share: true, stored: fresh.length };
  });

  return {
    /** Para la respuesta del latido: si su móvil tiene que mandar sus SMS. */
    shareFor: (senior) => senior.sms_share === 1,
    purge: () => db.prepare(`DELETE FROM sms WHERE ts < ?`).run(now() - KEEP_DAYS * 86400_000),
  };
}
