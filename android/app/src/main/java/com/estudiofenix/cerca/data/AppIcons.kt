package com.estudiofenix.cerca.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream

/**
 * Los iconos de sus apps, para que la familia las ordene viéndolas como en su móvil (panel y app de la familia).
 * El servidor dice en cada latido cuáles le faltan (missingIcons) y se le mandan de 20 en 20, como PNG pequeños.
 * Si alguno no se puede dibujar, no se insiste: como mucho se vuelve a probar cada media hora.
 */
object AppIcons {
    private const val TAG = "CercaIcons"
    private const val SIZE = 96          // px: se ven a unos 48 dp en una pantalla normal
    private const val BATCH = 20
    private const val RETRY_MS = 30 * 60_000L

    fun png(ctx: Context, pkg: String): ByteArray? = runCatching {
        val bitmap = Apps.icon(ctx, pkg)?.toBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888) ?: return null
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }.getOrNull()

    /** Manda los que pide el servidor. Fuera del hilo principal. */
    suspend fun upload(ctx: Context, missing: List<String>) {
        if (missing.isEmpty()) return
        // Lo mismo que la última vez y hace poco: algún icono que no se puede dibujar; no se insiste en cada latido
        val key = missing.hashCode()
        if (key == Store.lastIconsKey && System.currentTimeMillis() - Store.lastIconsAt < RETRY_MS) return
        Store.lastIconsKey = key
        Store.lastIconsAt = System.currentTimeMillis()
        for (chunk in missing.take(300).chunked(BATCH)) {
            val items = chunk.mapNotNull { pkg -> png(ctx, pkg)?.let { AppIconUpload(pkg, Base64.encodeToString(it, Base64.NO_WRAP)) } }
            if (items.isEmpty()) continue
            Api.uploadIcons(items)
            Log.i(TAG, "Iconos enviados: ${items.size}")
        }
    }
}
