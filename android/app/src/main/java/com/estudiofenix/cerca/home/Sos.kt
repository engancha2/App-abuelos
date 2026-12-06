package com.estudiofenix.cerca.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.TelephonyManager
import android.util.Log
import com.estudiofenix.cerca.CercaApp
import com.estudiofenix.cerca.calls.CallManager
import com.estudiofenix.cerca.data.AlertRequest
import com.estudiofenix.cerca.data.Api
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.data.Sync
import com.estudiofenix.cerca.location.Locator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Sos {
    /** Países donde el número de emergencias es el 911 (en el resto vale el 112, también en casi cualquier móvil GSM). */
    private val NINE_ONE_ONE = setOf("us", "ca", "mx", "pr", "pa", "cr", "sv", "gt", "hn", "ni", "do", "ar", "py", "uy", "bo", "ec", "pe", "ve")

    /** Lo que ha elegido la familia: emergency | contact | none. */
    val action: String get() = Store.config.value.sos.call

    /** El número de emergencias: el que haya puesto la familia o, si no, el de su país (por la tarjeta SIM). */
    fun emergencyNumber(ctx: Context): String {
        Store.config.value.sos.number.filter { it.isDigit() }.takeIf { it.isNotEmpty() }?.let { return it }
        val iso = runCatching { ctx.getSystemService(TelephonyManager::class.java)?.simCountryIso?.lowercase() }.getOrNull()
        return if (iso in NINE_ONE_ONE) "911" else "112"
    }

    /**
     * Llama a quien haya elegido la familia (emergencias, su contacto de emergencia o nadie) y, a la vez, manda la
     * alerta con la ubicación a la familia. La alerta se reintenta durante unos minutos si no hay cobertura.
     * Devuelve true si ha empezado una llamada; si no, la pantalla de inicio avisa de que se está avisando a la familia.
     */
    fun trigger(ctx: Context, call: String = action): Boolean {
        val app = ctx.applicationContext
        val cfg = Store.config.value
        val number = when (call) {
            "emergency" -> emergencyNumber(ctx)
            "contact" -> cfg.sosContact?.phone
            else -> null
        }
        var calling = number != null && CallManager.placeCall(ctx, number)
        // Si Android no deja llamar a emergencias directamente, al menos el teclado con el número ya puesto
        if (!calling && call == "emergency" && number != null) {
            calling = runCatching {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
        }

        CercaApp.scope.launch {
            val loc = Locator.current(app, timeoutMs = 25_000)
            if (loc != null) runCatching { Sync.sendLocation(Locator.toFix(app, loc, "sos")) }
            val req = AlertRequest(
                "sos", loc?.latitude, loc?.longitude,
                call = call.takeIf { calling && it != "none" },
                number = number.takeIf { calling && call == "emergency" },
            )
            for (attempt in 1..10) {
                try {
                    withContext(Dispatchers.IO) { Api.alert(req) }
                    return@launch
                } catch (e: Exception) {
                    Log.w("Sos", "Intento $attempt fallido: ${e.message}")
                    delay(20_000L * attempt)
                }
            }
        }
        return calling
    }
}
