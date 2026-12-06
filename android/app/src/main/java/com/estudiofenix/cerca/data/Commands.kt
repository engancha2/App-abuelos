package com.estudiofenix.cerca.data

import android.content.Context
import android.util.Log
import com.estudiofenix.cerca.BuildConfig
import com.estudiofenix.cerca.home.HomeActivity
import com.estudiofenix.cerca.update.SelfUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Órdenes de la familia para este móvil: llegan por la conexión en vivo (CercaService) o en el latido (Sync).
 *  - "uninstall": desinstalar una app (Android pregunta y alguien acepta aquí: Uninstaller).
 *  - "deleteContact": borrar un contacto de la agenda (sin preguntar; la familia ya lo ha confirmado).
 *  - "setContactPhoto": poner una foto a un contacto de la agenda (desde la 1.0.4).
 *  - "update": «Actualizar ahora» desde la familia: la última versión de la web, ya (desde la 1.0.17; solo esa APK).
 */
object Commands {
    private const val TAG = "Commands"

    /** Hace las órdenes. Devuelve true si ha tocado la agenda: hay que mandársela otra vez a la familia. */
    suspend fun run(ctx: Context, commands: List<WsMessage>): Boolean {
        var bookChanged = false
        for (c in commands) {
            when (c.type) {
                "uninstall" -> c.pkg?.let { Uninstaller.request(ctx, it, HomeActivity.visible) }
                "update" -> if (BuildConfig.DIRECTA) SelfUpdate.updateNow(ctx)
                // Foto que la familia le pone a un contacto de su agenda: se descarga y se guarda en el contacto
                "setContactPhoto" -> {
                    val key = c.key
                    val photo = c.photo
                    if (key != null && photo != null) {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val tmp = File(ctx.cacheDir, "foto-contacto.jpg")
                                Api.download(photo, tmp)
                                PhoneBook.setPhoto(ctx, key, tmp.readBytes()).also { tmp.delete() }
                            }.getOrDefault(false)
                        }
                        Log.i(TAG, if (ok) "Foto puesta en el contacto" else "No se ha podido poner la foto")
                        bookChanged = true
                    }
                }
                "deleteContact" -> c.key?.let { key ->
                    val ok = withContext(Dispatchers.IO) { PhoneBook.delete(ctx, key) }
                    Log.i(TAG, if (ok) "Contacto borrado de la agenda" else "No se ha podido borrar el contacto")
                    // Aunque no se haya podido, se manda la agenda de verdad: el servidor ya lo había quitado
                    bookChanged = true
                }
            }
        }
        if (bookChanged) Store.lastBookHash = 0
        return bookChanged
    }
}
