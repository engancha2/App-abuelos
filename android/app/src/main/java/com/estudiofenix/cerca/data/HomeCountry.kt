package com.estudiofenix.cerca.data

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * Su país: el elegido en el asistente (o por la familia) y, mientras no haya ninguno, el de su tarjeta SIM. De él salen
 * el número de emergencias del SOS y el prefijo para WhatsApp (Countries).
 */
object HomeCountry {
    /** El de su tarjeta SIM; si no, el de la red o el del idioma del móvil. Es el que viene marcado en el asistente. */
    fun detected(ctx: Context): String? {
        val tm = runCatching { ctx.getSystemService(TelephonyManager::class.java) }.getOrNull()
        return listOfNotNull(
            runCatching { tm?.simCountryIso }.getOrNull(),
            runCatching { tm?.networkCountryIso }.getOrNull(),
            Locale.getDefault().country,
        ).map { it.uppercase() }.firstOrNull { Countries.of(it) != null }
    }

    /** El suyo: el elegido o, si aún no hay, el detectado. */
    fun current(ctx: Context): Countries.Country? = Countries.of(Store.config.value.country) ?: Countries.of(detected(ctx))

    /** Lo guarda en el servidor (la familia lo ve y lo puede cambiar) y trae la configuración ya con él. */
    suspend fun choose(ctx: Context, code: String) {
        Api.setCountry(code, ifEmpty = false)
        Sync.syncNow(ctx.applicationContext, forceConfig = true)
    }

    /** Los móviles que ya estaban instalados: si aún no tiene país, el de su SIM (sin pisar uno que elija la familia). */
    suspend fun fillIfEmpty(ctx: Context) {
        if (Store.config.value.country.isNotEmpty()) return
        detected(ctx)?.let { Api.setCountry(it, ifEmpty = true) }
    }
}
