package com.estudiofenix.cerca.calls

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.data.Store

/**
 * Filtro de llamadas entrantes. Como somos la app de teléfono predeterminada, Android nos pasa
 * todas las llamadas entrantes antes de que suenen.
 *
 * Por orden: los contactos del inicio suenan siempre; los números bloqueados por la familia se rechazan;
 * los permitidos suenan siempre; con «No molestar» puesto, el resto entra en silencio; y si no, el filtro de
 * desconocidos que haya elegido la familia. «Si insiste» deja pasar a quien llama dos veces en 5 minutos
 * (puede ser una urgencia), también con «No molestar».
 */
class CallFilterService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val response = CallScreeningService.CallResponse.Builder()

        if (details.callDirection == Call.Details.DIRECTION_INCOMING) {
            val cfg = Store.config.value
            val number = details.handle?.schemeSpecificPart
            val family = cfg.contactForNumber(number) != null

            when {
                family -> {}
                cfg.isBlocked(number) -> {
                    response.setDisallowCall(true).setRejectCall(true)
                        .setSkipCallLog(false)        // que quede en el registro para la familia
                        .setSkipNotification(true)    // bloqueado por la familia: ni aviso de llamada perdida
                    CallHistory.blocked(number, "blocked_number")
                    Log.i("CallFilter", "Número bloqueado por la familia")
                }
                cfg.isAllowed(number) -> {}
                else -> {
                    val quiet = cfg.quiet.activeAt()
                    val unknownFiltered = cfg.calls.filter != "all"
                    if (quiet || unknownFiltered) {
                        val key = Phone.matchKey(number)
                        // "Si insiste": un desconocido que llama 2 veces en 5 minutos pasa (puede ser una urgencia)
                        val insists = cfg.calls.allowRepeated && key != null &&
                            Store.registerUnknownCall(key, System.currentTimeMillis())
                        if (!insists) {
                            when {
                                // "Solo contactos" rechaza aunque sea de noche
                                unknownFiltered && cfg.calls.filter == "block_unknown" -> {
                                    response.setDisallowCall(true).setRejectCall(true)
                                        .setSkipCallLog(false).setSkipNotification(false)
                                    CallHistory.blocked(number, "unknown")
                                }
                                else -> {
                                    response.setSilenceCall(true)
                                    CallHistory.silenced(number, if (quiet) "quiet" else "unknown")
                                }
                            }
                            Log.i("CallFilter", "Llamada filtrada (${if (quiet) "no molestar" else cfg.calls.filter})")
                        }
                    }
                }
            }
        }
        respondToCall(details, response.build())
    }
}
