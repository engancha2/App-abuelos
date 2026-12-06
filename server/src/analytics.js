// Estadísticas de la web pública, sin cookies y sin datos personales (RGPD): no se guarda la IP (ni entera ni a
// trozos), ni el navegador, ni nada de cada visita. Solo contadores por día: cuántas veces se ha visto cada página
// en cada dominio, de dónde llegan (la web que enlaza o las utm_ del enlace), las descargas de las APK y las
// visitas de los buscadores (para el SEO). Las «entradas» son las visitas que llegan de fuera (de Google, de un
// enlace, escribiendo la dirección…), no al pasar de una página a otra de la web: sirven de «visitas» sin seguir a
// nadie.

// Las webs propias: llegar desde ellas es pasar de una página a otra, no una entrada
export const OWN_HOSTS = ['dondeestamiabuelo.com', 'findmygrandpa.com', 'cerca.estudiofenixsoftware.com'];
const TIME_ZONE = 'Europe/Madrid'; // los días, los de España
const KEEP_DAYS = 2 * 365;         // se guardan dos años
const MAX_SOURCES_PER_DAY = 300;   // más orígenes distintos en un día (spam de utm), juntos en «(otros)»

// Robots: los de los buscadores y las IA se cuentan aparte (¿nos rastrea Google?); los demás, juntos
const CRAWLERS = [
  [/googlebot|google-inspectiontool|storebot-google|googleother|adsbot-google/i, 'Google'],
  [/bingbot|bingpreview|msnbot|adidxbot/i, 'Bing'],
  [/duckduckbot|duckassistbot/i, 'DuckDuckGo'],
  [/yandex/i, 'Yandex'],
  [/applebot/i, 'Apple'],
  [/baiduspider/i, 'Baidu'],
  [/gptbot|oai-searchbot|chatgpt-user/i, 'ChatGPT'],
  [/claudebot|claude-user|claude-searchbot/i, 'Claude'],
  [/perplexity/i, 'Perplexity'],
  [/facebookexternalhit|meta-externalagent|facebookcatalog/i, 'Facebook'],
  [/whatsapp/i, 'WhatsApp'],
  [/telegrambot/i, 'Telegram'],
  [/twitterbot/i, 'X'],
  [/linkedinbot/i, 'LinkedIn'],
];
const GENERIC_BOT = /bot\b|bot\/|crawl|spider|slurp|preview|fetch|monitor|scan|curl|wget|python|go-http|java\/|okhttp|axios|undici|headless|lighthouse|pingdom|uptime|dalvik/i;

/** El nombre del robot (Google, Bing…; «otros» para los demás), o null si es una persona con su navegador. */
export function crawlerOf(userAgent) {
  const ua = String(userAgent ?? '');
  for (const [re, name] of CRAWLERS) if (re.test(ua)) return name;
  if (!/mozilla|opera/i.test(ua) || GENERIC_BOT.test(ua)) return 'otros';
  return null;
}

/** El dominio sin www. ni puerto, en minúsculas (los raros, como «otro»). */
export function normalizeHost(host) {
  const h = String(host ?? '').toLowerCase().replace(/:\d+$/, '').replace(/^www\./, '');
  return /^[a-z0-9.-]{1,100}$/.test(h) ? h : 'otro';
}

const clean = (s, max = 60) => String(s ?? '').toLowerCase().normalize('NFKD').replace(/[̀-ͯ]/g, '')
  .replace(/[^a-z0-9._+-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, max);

// De dónde viene, según la web que enlaza. medium: organic (buscador) | ai | social | email | referral | direct | cpc
const REFERRERS = [
  [/^gemini\.google\.com$|^bard\.google\.com$/, 'gemini', 'ai'],
  [/^mail\.google\.com$|^com\.google\.android\.gm$/, 'gmail', 'email'], // antes que Google: la app de Gmail es com.google…
  [/(^|\.)google\.[a-z.]+$|^com\.google\.android\.googlequicksearchbox$/, 'google', 'organic'],
  [/(^|\.)bing\.com$/, 'bing', 'organic'],
  [/(^|\.)duckduckgo\.com$/, 'duckduckgo', 'organic'],
  [/^mail\.yahoo\.com$/, 'yahoo-mail', 'email'],
  [/(^|\.)yahoo\.com$/, 'yahoo', 'organic'],
  [/(^|\.)ecosia\.org$/, 'ecosia', 'organic'],
  [/(^|\.)yandex\.[a-z.]+$/, 'yandex', 'organic'],
  [/(^|\.)baidu\.com$/, 'baidu', 'organic'],
  [/(^|\.)qwant\.com$/, 'qwant', 'organic'],
  [/(^|\.)startpage\.com$/, 'startpage', 'organic'],
  [/^search\.brave\.com$/, 'brave', 'organic'],
  [/^(chatgpt\.com|chat\.openai\.com)$/, 'chatgpt', 'ai'],
  [/(^|\.)perplexity\.ai$/, 'perplexity', 'ai'],
  [/^claude\.ai$/, 'claude', 'ai'],
  [/^copilot\.microsoft\.com$/, 'copilot', 'ai'],
  [/(^|\.)(facebook\.com|fb\.com|fb\.me)$|^com\.facebook\.(katana|orca)$/, 'facebook', 'social'],
  [/(^|\.)instagram\.com$|^com\.instagram\.android$/, 'instagram', 'social'],
  [/^(t\.co|x\.com|twitter\.com)$|^com\.twitter\.android$/, 'x', 'social'],
  [/(^|\.)(linkedin\.com|lnkd\.in)$|^com\.linkedin\.android$/, 'linkedin', 'social'],
  [/(^|\.)pinterest\.[a-z.]+$/, 'pinterest', 'social'],
  [/(^|\.)reddit\.com$/, 'reddit', 'social'],
  [/(^|\.)tiktok\.com$/, 'tiktok', 'social'],
  [/(^|\.)(youtube\.com|youtu\.be)$/, 'youtube', 'social'],
  [/(^|\.)(whatsapp\.com|wa\.me)$|^com\.whatsapp(\.w4b)?$/, 'whatsapp', 'social'],
  [/^(t\.me|telegram\.org|web\.telegram\.org)$|^org\.telegram\.messenger$/, 'telegram', 'social'],
  [/(^|\.)(threads\.net|bsky\.app)$/, (h) => (h.includes('threads') ? 'threads' : 'bluesky'), 'social'],
  [/^(outlook\.live\.com|outlook\.office\.com|outlook\.office365\.com)$/, 'outlook', 'email'],
];

/**
 * De dónde llega una visita: { source, medium, campaign }. Mandan las utm_ del enlace (las que se ponen en los
 * anuncios, correos y publicaciones); si no hay, la web que enlaza; si no hay ninguna, «(directo)». null si viene
 * de la propia web (no es una entrada).
 */
export function sourceOf({ referer, query = {}, host }) {
  const own = new Set([...OWN_HOSTS, normalizeHost(host)]);
  let refHost = null;
  if (referer) {
    try {
      const u = new URL(String(referer));
      refHost = u.protocol === 'android-app:' ? u.hostname.toLowerCase() : normalizeHost(u.hostname).replace(/^(m|l|lm)\./, '');
    } catch { refHost = null; }
  }
  const utmSource = clean(query.utm_source);
  if (utmSource) return { source: utmSource, medium: clean(query.utm_medium) || 'campaign', campaign: clean(query.utm_campaign) };
  if (refHost && own.has(refHost)) return null;
  if (query.gclid || query.gbraid || query.wbraid) return { source: 'google', medium: 'cpc', campaign: '' };
  if (!refHost) {
    if (query.fbclid) return { source: 'facebook', medium: 'social', campaign: '' };
    return { source: '(directo)', medium: 'direct', campaign: '' };
  }
  for (const [re, name, medium] of REFERRERS) {
    if (re.test(refHost)) return { source: typeof name === 'function' ? name(refHost) : name, medium, campaign: '' };
  }
  return { source: clean(refHost, 100) || 'otro', medium: 'referral', campaign: '' };
}

/** El día (AAAA-MM-DD) de [ts] en España. */
export function dayOf(ts = Date.now(), timeZone = TIME_ZONE) {
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-US', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' })
    .formatToParts(ts).map((p) => [p.type, p.value]));
  return `${parts.year}-${parts.month}-${parts.day}`;
}

/** [day] menos [n] días. */
export function addDays(day, n) {
  const [y, m, d] = day.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
}

// Las descargas de /descargas/*.apk: desde el navegador (web) o la propia app al actualizarse sola (update: su
// HttpURLConnection dice «Dalvik/…»). Un trozo (Range) que no empieza por el principio no es otra descarga.
const isFirstChunk = (range) => !range || /^bytes=0-/.test(String(range));

export function createAnalytics(db, { now = () => Date.now() } = {}) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS stats_pages (
      day TEXT NOT NULL, host TEXT NOT NULL, path TEXT NOT NULL,
      views INTEGER NOT NULL DEFAULT 0,   -- veces que se ha visto
      entries INTEGER NOT NULL DEFAULT 0, -- de ellas, llegando de fuera
      PRIMARY KEY (day, host, path)
    );
    CREATE TABLE IF NOT EXISTS stats_sources (
      day TEXT NOT NULL, host TEXT NOT NULL, source TEXT NOT NULL, medium TEXT NOT NULL, campaign TEXT NOT NULL,
      entries INTEGER NOT NULL DEFAULT 0,
      PRIMARY KEY (day, host, source, medium, campaign)
    );
    CREATE TABLE IF NOT EXISTS stats_downloads (
      day TEXT NOT NULL, host TEXT NOT NULL, file TEXT NOT NULL, kind TEXT NOT NULL,
      n INTEGER NOT NULL DEFAULT 0,
      PRIMARY KEY (day, host, file, kind)
    );
    CREATE TABLE IF NOT EXISTS stats_crawlers (
      day TEXT NOT NULL, host TEXT NOT NULL, bot TEXT NOT NULL,
      n INTEGER NOT NULL DEFAULT 0,
      PRIMARY KEY (day, host, bot)
    );
  `);
  const q = {
    page: db.prepare(`INSERT INTO stats_pages(day, host, path, views, entries) VALUES (?,?,?,1,?)
      ON CONFLICT(day, host, path) DO UPDATE SET views = views + 1, entries = entries + excluded.entries`),
    sourceBump: db.prepare(`UPDATE stats_sources SET entries = entries + 1 WHERE day = ? AND host = ? AND source = ? AND medium = ? AND campaign = ?`),
    sourceCount: db.prepare(`SELECT COUNT(*) AS n FROM stats_sources WHERE day = ? AND host = ?`),
    sourceAdd: db.prepare(`INSERT INTO stats_sources(day, host, source, medium, campaign, entries) VALUES (?,?,?,?,?,1)
      ON CONFLICT(day, host, source, medium, campaign) DO UPDATE SET entries = entries + 1`),
    download: db.prepare(`INSERT INTO stats_downloads(day, host, file, kind, n) VALUES (?,?,?,?,1)
      ON CONFLICT(day, host, file, kind) DO UPDATE SET n = n + 1`),
    crawler: db.prepare(`INSERT INTO stats_crawlers(day, host, bot, n) VALUES (?,?,?,1)
      ON CONFLICT(day, host, bot) DO UPDATE SET n = n + 1`),
  };

  function addSource(day, host, { source, medium, campaign }) {
    if (q.sourceBump.run(day, host, source, medium, campaign).changes) return;
    if (q.sourceCount.get(day, host).n >= MAX_SOURCES_PER_DAY) q.sourceAdd.run(day, host, '(otros)', 'referral', '');
    else q.sourceAdd.run(day, host, source, medium, campaign);
  }

  /**
   * Una página vista: [path] es la página (/, /privacidad…), sin lo que lleve detrás. Los robots solo cuentan como
   * robots; con robotsOnly (robots.txt, sitemap.xml), las personas no cuentan.
   */
  function pageView(req, path, { robotsOnly = false } = {}) {
    try {
      if (req.method !== 'GET') return;
      const h = req.headers;
      // Lo que el navegador carga por si acaso (precarga) no es una visita
      if (/prefetch|prerender/i.test(`${h['sec-purpose'] ?? ''} ${h.purpose ?? ''} ${h['x-moz'] ?? ''}`)) return;
      const day = dayOf(now());
      const host = normalizeHost(req.hostname);
      const bot = crawlerOf(h['user-agent']);
      if (bot) { q.crawler.run(day, host, bot); return; }
      if (robotsOnly) return;
      const source = sourceOf({ referer: h.referer, query: req.query ?? {}, host: req.hostname });
      q.page.run(day, host, path, source ? 1 : 0);
      if (source) addSource(day, host, source);
    } catch { /* las estadísticas nunca rompen una página */ }
  }

  /** Al acabar de mandar una respuesta: si era una APK de /descargas, cuenta la descarga. */
  function download(req, statusCode) {
    try {
      if (req.method !== 'GET') return;
      const file = String(req.url ?? '').split('?')[0].match(/^\/descargas\/([\w.-]+\.apk)$/)?.[1];
      if (!file) return;
      if (!(statusCode === 200 || (statusCode === 206 && isFirstChunk(req.headers.range)))) return;
      const ua = String(req.headers['user-agent'] ?? '');
      const kind = /^dalvik\//i.test(ua) ? 'update' : crawlerOf(ua) ? null : 'web';
      if (kind) q.download.run(dayOf(now()), normalizeHost(req.hostname), file, kind);
    } catch { /* ídem */ }
  }

  /**
   * El resumen para /admin: de los últimos [days] días (hoy incluido) y de un dominio ([host]; vacío = todos).
   */
  function report({ days = 30, host = '' } = {}) {
    days = Math.min(730, Math.max(1, Math.round(Number(days)) || 30));
    const to = dayOf(now());
    const from = addDays(to, -(days - 1));
    const hostSql = host ? ' AND host = ?' : '';
    const args = host ? [from, to, host] : [from, to];
    const all = (sql) => db.prepare(sql).all(...args);

    const byDay = new Map();
    for (let d = from; d <= to; d = addDays(d, 1)) byDay.set(d, { day: d, views: 0, entries: 0, downloads: 0, updates: 0 });
    for (const r of all(`SELECT day, SUM(views) AS views, SUM(entries) AS entries FROM stats_pages WHERE day BETWEEN ? AND ?${hostSql} GROUP BY day`)) {
      Object.assign(byDay.get(r.day) ?? {}, { views: r.views, entries: r.entries });
    }
    for (const r of all(`SELECT day, kind, SUM(n) AS n FROM stats_downloads WHERE day BETWEEN ? AND ?${hostSql} GROUP BY day, kind`)) {
      const d = byDay.get(r.day);
      if (d) d[r.kind === 'update' ? 'updates' : 'downloads'] += r.n;
    }
    const daily = [...byDay.values()];
    const sum = (k) => daily.reduce((a, d) => a + d[k], 0);

    const downloads = all(`SELECT file, kind, SUM(n) AS n FROM stats_downloads WHERE day BETWEEN ? AND ?${hostSql}
      GROUP BY file, kind ORDER BY n DESC`);
    return {
      from, to, days, host,
      hosts: db.prepare(`SELECT host FROM stats_pages WHERE day BETWEEN ? AND ? UNION SELECT host FROM stats_downloads WHERE day BETWEEN ? AND ?
        ORDER BY host`).all(from, to, from, to).map((r) => r.host),
      totals: { views: sum('views'), entries: sum('entries'), downloads: sum('downloads'), updates: sum('updates') },
      daily,
      pages: all(`SELECT host, path, SUM(views) AS views, SUM(entries) AS entries FROM stats_pages WHERE day BETWEEN ? AND ?${hostSql}
        GROUP BY host, path ORDER BY views DESC LIMIT 100`),
      mediums: all(`SELECT medium, SUM(entries) AS entries FROM stats_sources WHERE day BETWEEN ? AND ?${hostSql}
        GROUP BY medium ORDER BY entries DESC`),
      sources: all(`SELECT source, medium, campaign, SUM(entries) AS entries FROM stats_sources WHERE day BETWEEN ? AND ?${hostSql}
        GROUP BY source, medium, campaign ORDER BY entries DESC LIMIT 100`),
      downloads,
      crawlers: all(`SELECT bot, SUM(n) AS n, MAX(day) AS lastDay FROM stats_crawlers WHERE day BETWEEN ? AND ?${hostSql}
        GROUP BY bot ORDER BY n DESC`),
    };
  }

  /** Fuera lo de hace más de dos años. */
  function purge() {
    const limit = addDays(dayOf(now()), -KEEP_DAYS);
    for (const table of ['stats_pages', 'stats_sources', 'stats_downloads', 'stats_crawlers']) {
      db.prepare(`DELETE FROM ${table} WHERE day < ?`).run(limit);
    }
  }

  return { pageView, download, report, purge };
}
