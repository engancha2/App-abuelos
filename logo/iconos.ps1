# Iconos de Grandpa y Find My Grandpa a partir de los de esta carpeta («icono grandpa.png», «icono hijos.png» y,
# para la web pública, «icono web publica.png» y «logo web publica.png»): en los de las apps, lo de fuera del cuadrado redondeado se rellena con su propio degradado (el móvil, Google Play y el navegador ya le
# ponen su forma) y se escala a cada tamaño. Escribe:
#   android/{app,familia}/src/main/res/mipmap-*/ic_launcher_foreground.png  (icono de las apps)
#   docs/play-store/icono-{grandpa,familia}.png                              (Google Play, 512×512)
#   server/public/icon-grandpa-192.png, icon-hijos-{192,512,apple}.png      (tarjetas de las apps y panel)
#   server/public/icon-web-{192,512,apple}.png, logo-web-{es,en}.png       (web pública: pestaña y cabecera)
# Uso, en PowerShell de Windows: .\logo\iconos.ps1
# Después, rehacer los gráficos de Google Play con docs/play-store/src/grafico-*.html (1024×500).
param([string]$Root = (Split-Path -Parent $PSScriptRoot))

$src = @'
using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
public static class Ico {
  public static int[] AlphaBox(Bitmap b) {
    int minX = b.Width, minY = b.Height, maxX = -1, maxY = -1;
    for (int y = 0; y < b.Height; y++) for (int x = 0; x < b.Width; x += 1) {
      if (b.GetPixel(x, y).A > 200) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y; }
    }
    return new int[] { minX, minY, maxX, maxY };
  }
  // Cuadrado opaco: lo que queda fuera del cuadrado redondeado (y su borde, que tiene un filo más claro) se
  // rellena con el color que hay justo por dentro, en la misma dirección; así el degradado sigue hasta la esquina.
  public static Bitmap Flatten(Bitmap src, int[] box) {
    int w = box[2] - box[0] + 1, h = box[3] - box[1] + 1;
    var full = new Rectangle(0, 0, src.Width, src.Height);
    var sd = src.LockBits(full, ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
    var spx = new int[src.Width * src.Height];
    Marshal.Copy(sd.Scan0, spx, 0, spx.Length);
    src.UnlockBits(sd);
    Func<int, int, int> at = (x, y) => spx[(box[1] + Math.Max(0, Math.Min(h - 1, y))) * src.Width + box[0] + Math.Max(0, Math.Min(w - 1, x))];
    // Radio del redondeo, por lo transparente que es la esquina en diagonal: d = r (1 - 1/√2)
    int d = 0;
    while (d < w / 2 && ((at(d, d) >> 24) & 0xFF) < 250) d++;
    double r = d / (1 - 1 / Math.Sqrt(2));
    double margin = Math.Max(4, w * 0.015);
    var outPx = new int[w * h];
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
      double qx = Math.Max(r, Math.Min(w - 1 - r, x)), qy = Math.Max(r, Math.Min(h - 1 - r, y));
      double vx = x - qx, vy = y - qy, len = Math.Sqrt(vx * vx + vy * vy);
      int c;
      if (len - r > -margin && len > 0) {
        double k = (r - margin - 3) / len;
        c = at((int)Math.Round(qx + vx * k), (int)Math.Round(qy + vy * k));
      } else {
        c = at(x, y);
      }
      outPx[y * w + x] = c | unchecked((int)0xFF000000);
    }
    var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb);
    var od = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
    Marshal.Copy(outPx, 0, od.Scan0, outPx.Length);
    bmp.UnlockBits(od);
    return bmp;
  }
  // [img] escalado a [inner]×[inner] en el centro de un lienzo transparente de [canvas]×[canvas]
  public static Bitmap Place(Bitmap img, int canvas, int inner) {
    var b = new Bitmap(canvas, canvas, PixelFormat.Format32bppArgb);
    using (var g = Graphics.FromImage(b))
    using (var attrs = new ImageAttributes()) {
      attrs.SetWrapMode(WrapMode.TileFlipXY); // sin borde raro al escalar
      g.Clear(Color.Transparent);
      g.CompositingQuality = CompositingQuality.HighQuality;
      g.InterpolationMode = InterpolationMode.HighQualityBicubic;
      g.PixelOffsetMode = PixelOffsetMode.HighQuality;
      g.SmoothingMode = SmoothingMode.HighQuality;
      int o = (canvas - inner) / 2;
      g.DrawImage(img, new Rectangle(o, o, inner, inner), 0, 0, img.Width, img.Height, GraphicsUnit.Pixel, attrs);
    }
    return b;
  }
  // Los de la web pública vienen recortados con «polvo» casi transparente alrededor y el dibujo al 98 %:
  // fuera el polvo (alfa < 41), el dibujo opaco del todo (alfa ≥ 245) y recortado a lo que ocupa
  public static Bitmap CleanTrim(Bitmap src) {
    int w = src.Width, h = src.Height;
    var d = src.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
    var px = new int[w * h];
    Marshal.Copy(d.Scan0, px, 0, px.Length);
    src.UnlockBits(d);
    int minX = w, minY = h, maxX = -1, maxY = -1;
    for (int i = 0; i < px.Length; i++) {
      int a = (px[i] >> 24) & 255;
      if (a < 41) { px[i] = 0; continue; }
      if (a >= 245) px[i] |= unchecked((int)0xFF000000);
      int x = i % w, y = i / w;
      if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y;
    }
    int cw = maxX - minX + 1, ch = maxY - minY + 1;
    var outPx = new int[cw * ch];
    for (int y = 0; y < ch; y++) Array.Copy(px, (minY + y) * w + minX, outPx, y * cw, cw);
    var b = new Bitmap(cw, ch, PixelFormat.Format32bppArgb);
    var od = b.LockBits(new Rectangle(0, 0, cw, ch), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
    Marshal.Copy(outPx, 0, od.Scan0, outPx.Length);
    b.UnlockBits(od);
    return b;
  }
  // [img] entero (sin deformar) en un lienzo de [cw]×[ch] con [margin] de margen por lado y fondo [bg]
  public static Bitmap Fit(Bitmap img, int cw, int ch, double margin, Color bg) {
    var b = new Bitmap(cw, ch, PixelFormat.Format32bppArgb);
    using (var g = Graphics.FromImage(b))
    using (var attrs = new ImageAttributes()) {
      attrs.SetWrapMode(WrapMode.TileFlipXY);
      g.Clear(bg);
      g.CompositingQuality = CompositingQuality.HighQuality;
      g.InterpolationMode = InterpolationMode.HighQualityBicubic;
      g.PixelOffsetMode = PixelOffsetMode.HighQuality;
      double k = Math.Min(cw * (1 - 2 * margin) / img.Width, ch * (1 - 2 * margin) / img.Height);
      int w = (int)Math.Round(img.Width * k), h = (int)Math.Round(img.Height * k);
      g.DrawImage(img, new Rectangle((cw - w) / 2, (ch - h) / 2, w, h), 0, 0, img.Width, img.Height, GraphicsUnit.Pixel, attrs);
    }
    return b;
  }
}
'@
Add-Type -TypeDefinition $src -ReferencedAssemblies System.Drawing
Add-Type -AssemblyName System.Drawing
$png = [System.Drawing.Imaging.ImageFormat]::Png

function Save-Png($bmp, $path) {
  New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
  $bmp.Save($path, $png)
  $bmp.Dispose()
}

$apps = @(
  @{ logo = 'icono grandpa'; module = 'app'; play = 'icono-grandpa'; web = 'icon-grandpa'; panel = $false },
  @{ logo = 'icono hijos'; module = 'familia'; play = 'icono-familia'; web = 'icon-hijos'; panel = $true }
)
$densities = @{ mdpi = 1.0; hdpi = 1.5; xhdpi = 2.0; xxhdpi = 3.0; xxxhdpi = 4.0 }

foreach ($a in $apps) {
  $orig = [System.Drawing.Bitmap]::FromFile("$Root\logo\$($a.logo).png")
  $box = [Ico]::AlphaBox($orig)
  $square = [Ico]::Flatten($orig, $box)
  $orig.Dispose()

  # Android: capa de delante de 108 dp con el icono en los 72 dp del centro (lo que se ve con cualquier forma)
  foreach ($d in $densities.GetEnumerator()) {
    $canvas = [int](108 * $d.Value); $inner = [int](72 * $d.Value)
    Save-Png ([Ico]::Place($square, $canvas, $inner)) "$Root\android\$($a.module)\src\main\res\mipmap-$($d.Key)\ic_launcher_foreground.png"
  }
  # Google Play: 512×512 a sangre (Google le pone las esquinas)
  Save-Png ([Ico]::Place($square, 512, 512)) "$Root\docs\play-store\$($a.play).png"
  # Web: su tarjeta en la página de inicio; el de la familia, además, el panel (pestaña, barra y al instalarlo)
  Save-Png ([Ico]::Place($square, 192, 192)) "$Root\server\public\$($a.web)-192.png"
  if ($a.panel) {
    Save-Png ([Ico]::Place($square, 512, 512)) "$Root\server\public\$($a.web)-512.png"
    Save-Png ([Ico]::Place($square, 180, 180)) "$Root\server\public\$($a.web)-apple.png"
  }
  "{0}: caja {1}  cuadrado {2}px" -f $a.logo, ($box -join ','), $square.Width
  $square.Dispose()
}
# Web pública (findmygrandpa.com): su icono en la pestaña y su logo en la cabecera
$icon = [System.Drawing.Bitmap]::FromFile("$Root\logo\icono web publica.png")
$clean = [Ico]::CleanTrim($icon); $icon.Dispose()
$clear = [System.Drawing.Color]::Transparent
foreach ($size in 192, 512) { Save-Png ([Ico]::Fit($clean, $size, $size, 0.03, $clear)) "$Root\server\public\icon-web-$size.png" }
# iPhone pone negro lo transparente: sobre blanco
Save-Png ([Ico]::Fit($clean, 180, 180, 0.08, [System.Drawing.Color]::White)) "$Root\server\public\icon-web-apple.png"
"icono web publica: {0}x{1}" -f $clean.Width, $clean.Height
$clean.Dispose()

# Logo de cada idioma, el del abuelo en el marcador como el icono: «¿Dónde está mi Abuelo?» (español,
# dondeestamiabuelo.com) y «Find My Grandpa?» (inglés, findmygrandpa.com). Los de borde blanco («logo web
# publica.png» y «logo web publica es.png») no se usan: son de otro estilo que el icono de la web.
foreach ($l in @(@{ file = 'logo web publica español'; out = 'logo-web-es' }, @{ file = 'logo web publica ingles'; out = 'logo-web-en' })) {
  $logo = [System.Drawing.Bitmap]::FromFile("$Root\logo\$($l.file).png")
  $clean = [Ico]::CleanTrim($logo); $logo.Dispose()
  # 160 px de alto: nítido en pantallas de alta densidad a unos 40–50 px
  $h = 160; $w = [int][Math]::Round($clean.Width * $h / $clean.Height)
  Save-Png ([Ico]::Fit($clean, $w, $h, 0, $clear)) "$Root\server\public\$($l.out).png"
  "{0}: {1}x{2} -> {3}x{4}" -f $l.file, $clean.Width, $clean.Height, $w, $h
  $clean.Dispose()
}
