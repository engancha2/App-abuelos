// SEO de la web pública: robots.txt, sitemap.xml (uno por dominio, con cada página en los dos idiomas) y una
// revisión de las páginas para /admin (título, descripción, enlace canónico, idiomas…).

// Cada dominio con sus páginas: dirección → archivo de server/pages. La misma página en el otro idioma va en la
// misma posición del otro dominio (para hreflang).
export const SITES = {
  'dondeestamiabuelo.com': { lang: 'es', pages: [['/', 'index'], ['/descargas', 'descargas'], ['/privacidad', 'privacidad'], ['/borrar-cuenta', 'borrar-cuenta']] },
  'findmygrandpa.com': { lang: 'en', pages: [['/', 'en/index'], ['/downloads', 'en/downloads'], ['/privacy', 'en/privacy'], ['/delete-account', 'en/delete-account']] },
};

const siteOf = (host) => {
  const h = String(host ?? '').toLowerCase().replace(/:\d+$/, '').replace(/^www\./, '');
  return SITES[h] ? h : null;
};

/** robots.txt: todo se puede rastrear menos la API, /admin y las fotos de las familias. */
export function robotsTxt(host) {
  const site = siteOf(host);
  return [
    'User-agent: *',
    'Disallow: /api/',
    'Disallow: /admin',
    'Disallow: /uploads/',
    'Allow: /',
    ...(site ? ['', `Sitemap: https://${site}/sitemap.xml`] : []),
    '',
  ].join('\n');
}

/** sitemap.xml del dominio (null si no es uno de los de la web), con la misma página en el otro idioma. */
// Sin <lastmod>: cada despliegue clona el repositorio de nuevo y la fecha de los archivos no dice cuándo cambiaron.
export function sitemapXml(host) {
  const site = siteOf(host);
  if (!site) return null;
  const others = Object.entries(SITES);
  const urls = SITES[site].pages.map(([path], i) => {
    const alternates = others.map(([h, s]) => `    <xhtml:link rel="alternate" hreflang="${s.lang}" href="https://${h}${s.pages[i][0]}"/>`);
    return `  <url>\n    <loc>https://${site}${path}</loc>\n${alternates.join('\n')}\n  </url>`;
  });
  return `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
${urls.join('\n')}
</urlset>
`;
}

const attr = (tag, name) => tag?.match(new RegExp(`\\b${name}="([^"]*)"`, 'i'))?.[1] ?? null;
const decode = (s) => String(s ?? '').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'");

/**
 * Revisa una página ya rellenada: lo que mira Google en los resultados (título y descripción), el enlace canónico
 * (la misma web sale en tres dominios), los idiomas y si queda algún dato sin poner ([falta …]).
 */
export function auditHtml(html, url) {
  const head = html.match(/<head[\s\S]*?<\/head>/i)?.[0] ?? '';
  const title = decode(head.match(/<title[^>]*>([\s\S]*?)<\/title>/i)?.[1]?.trim() ?? '');
  const description = decode(attr(head.match(/<meta[^>]+name="description"[^>]*>/i)?.[0], 'content') ?? '');
  const canonical = attr(head.match(/<link[^>]+rel="canonical"[^>]*>/i)?.[0], 'href');
  const hreflang = [...head.matchAll(/<link[^>]+rel="alternate"[^>]*hreflang="[^"]*"[^>]*>/gi)].map((m) => attr(m[0], 'hreflang'));
  const h1 = (html.match(/<h1[\s>]/gi) ?? []).length;
  const missing = [...new Set([...html.matchAll(/\[falta (\w+)\]/g)].map((m) => m[1]))];
  const issues = [];
  if (!title) issues.push('Sin título');
  else if (title.length > 65) issues.push(`Título largo (${title.length} letras): Google corta a partir de unas 60`);
  if (!description) issues.push('Sin descripción: Google pondrá un trozo cualquiera de la página');
  else if (description.length > 160) issues.push(`Descripción larga (${description.length} letras): Google corta a partir de unas 155`);
  else if (description.length < 70) issues.push(`Descripción corta (${description.length} letras)`);
  if (!canonical) issues.push('Sin enlace canónico (la misma página sale en varios dominios)');
  else if (canonical !== url) issues.push(`El canónico apunta a otra dirección: ${canonical}`);
  if (!hreflang.length) issues.push('Sin la versión en el otro idioma (hreflang)');
  if (h1 !== 1) issues.push(h1 ? `${h1} títulos h1 (mejor uno)` : 'Sin título h1');
  if (/<meta[^>]+name="robots"[^>]+noindex/i.test(head)) issues.push('Marcada para que Google no la muestre (noindex)');
  if (missing.length) issues.push(`Faltan datos: ${missing.join(', ')}`);
  return { url, title, titleLength: title.length, description, descriptionLength: description.length, canonical, hreflang, h1, issues };
}

/** La revisión de todas las páginas de los dos dominios. [render] rellena una página de server/pages. */
export function auditSite(render) {
  return Object.entries(SITES).flatMap(([host, site]) => site.pages.map(([path, file]) => {
    const url = `https://${host}${path}`;
    try { return { host, path, ...auditHtml(render(file), url) }; } catch (err) { return { host, path, url, issues: [`No se puede leer: ${err.message}`] }; }
  }));
}
