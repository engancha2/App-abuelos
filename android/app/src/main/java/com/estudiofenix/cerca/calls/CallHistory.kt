package com.estudiofenix.cerca.calls

import android.telecom.Call
import android.telecom.DisconnectCause
import android.util.Log
import com.estudiofenix.cerca.CercaApp
import com.estudiofenix.cerca.data.Api
import com.estudiofenix.cerca.data.CallRecord
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.data.Store
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Registro de llamadas para la familia: quién llama, si lo cogió, y qué ha silenciado o bloqueado Grandpa.
 * Lo apunta Grandpa (no lee el registro de Android: no hace falta ese permiso). Se sube al acabar cada llamada
 * y, si no hay conexión, en la siguiente sincronización.
 */
object CallHistory {
    private const val TAG = "CallHistory"
    private val uploadMutex = Mutex()

    /** Llamadas que el filtro ha dejado entrar en silencio, y por qué (número → motivo, momento). */
    private val silenced = mutableMapOf<String, Pair<String, Long>>()

    /** El filtro ha silenciado esta llamada: al acabar, se apunta como "silenciada" (salvo que la coja). */
    @Synchronized
    fun silenced(number: String?, reason: String) {
        silenced[key(number)] = reason to System.currentTimeMillis()
    }

    /** El filtro la ha rechazado: no llega a sonar ni a la pantalla de llamada, así que se apunta ya. */
    fun blocked(number: String?, reason: String) =
        record(CallRecord(number.orEmpty(), "in", "blocked", reason, null, System.currentTimeMillis()))

    /** La llamada ha terminado (InCallService.onCallRemoved). */
    fun onCallRemoved(call: Call) {
        val d = runCatching { call.details }.getOrNull() ?: return
        val number = d.handle?.schemeSpecificPart.orEmpty()
        val incoming = d.callDirection != Call.Details.DIRECTION_OUTGOING
        val start = d.creationTimeMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
        val connected = d.connectTimeMillis > 0
        val silencedReason = synchronized(this) {
            silenced.remove(key(number))?.takeIf { (_, at) -> System.currentTimeMillis() - at < 10 * 60_000 }?.first
        }
        val result = when {
            connected -> "answered"
            !incoming -> "missed" // saliente sin respuesta
            silencedReason != null -> "silenced"
            d.disconnectCause?.code == DisconnectCause.REJECTED -> "rejected"
            else -> "missed"
        }
        val duration = if (connected) ((System.currentTimeMillis() - d.connectTimeMillis) / 1000).toInt().coerceAtLeast(0) else null
        record(CallRecord(number, if (incoming) "in" else "out", result, silencedReason.takeIf { result == "silenced" }, duration, start))
    }

    private fun record(call: CallRecord) {
        Store.enqueueCall(call)
        CercaApp.scope.launch { flush() }
    }

    /** Sube lo pendiente. Sin conexión, se queda en la cola para la siguiente vez. */
    suspend fun flush() = uploadMutex.withLock {
        if (!Store.isPaired) return@withLock
        while (true) {
            val batch = Store.readCalls().take(200)
            if (batch.isEmpty()) return@withLock
            try {
                Api.uploadCalls(batch)
                Store.dropCalls(batch.size)
            } catch (e: Exception) {
                Log.w(TAG, "Llamadas en cola (${batch.size}): ${e.message}")
                return@withLock
            }
        }
    }

    private fun key(number: String?) = Phone.matchKey(number) ?: "oculto"
}
