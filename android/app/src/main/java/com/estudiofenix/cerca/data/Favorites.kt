package com.estudiofenix.cerca.data

import android.content.Context
import com.estudiofenix.cerca.R

/**
 * Favoritos = los contactos grandes del inicio (Config.contacts). Se guardan en el servidor,
 * así la familia los ve y los puede cambiar; el móvil solo pide añadir o quitar.
 */
object Favorites {
    fun isFavorite(cfg: Config, number: String): Boolean = cfg.contactForNumber(number) != null

    /** Añade o quita un favorito y trae la configuración nueva. Devuelve el mensaje de error, o null si ha ido bien. */
    suspend fun set(ctx: Context, name: String, number: String, favorite: Boolean): String? {
        if (!Store.isPaired) return ctx.getString(R.string.favorites_not_paired)
        return try {
            Api.setFavorite(name, number, favorite)
            Sync.syncNow(ctx.applicationContext, forceConfig = true)
            null
        } catch (e: ApiException) {
            e.message ?: ctx.getString(R.string.favorites_save_failed)
        } catch (e: Exception) {
            ctx.getString(R.string.favorites_no_connection)
        }
    }
}
