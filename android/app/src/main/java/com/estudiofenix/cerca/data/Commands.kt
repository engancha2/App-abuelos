package com.estudiofenix.cerca.data

import android.content.Context
import android.util.Log
import com.estudiofenix.cerca.home.HomeActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Órdenes de la familia para este móvil: llegan por la conexión en vivo (CercaService) o en el latido (Sync).
 *  - "uninstall": desinstalar una app (Android pregunta y alguien acepta aquí: Uninstaller).
 *  - "deleteContact": borrar un contacto de la agenda (sin preguntar; la familia ya lo ha confirmado).
 */
object Commands {
    private const val TAG = "Commands"

    /** Hace las órdenes. Devuelve true si ha tocado la agenda: hay que mandársela otra vez a la familia. */
    suspend fun run(ctx: Context, commands: List<WsMessage>): Boolean {
        var bookChanged = false
        for (c in commands) {
            when (c.type) {
                "uninstall" -> c.pkg?.let { Uninstaller.request(ctx, it, HomeActivity.visible) }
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
