package com.estudiofenix.cerca.sms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import com.estudiofenix.cerca.BuildConfig
import com.estudiofenix.cerca.data.Api
import com.estudiofenix.cerca.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Un SMS tal y como se manda al servidor (POST /api/device/sms). */
@Serializable
data class SmsRecord(val from: String, val body: String, val ts: Long)

/**
 * Sus SMS para quien le gestiona sus cosas (banco, médico, compañía de teléfono…), que vive lejos y necesita los
 * códigos y avisos que le llegan: se mandan al servidor al momento y, al activarlo, también los de los últimos 7
 * días. Solo si el titular de la familia lo ha activado, solo con el permiso de SMS dado y solo en la APK de la web
 * (Google Play no deja leer SMS a una app que no es la de mensajes). En el servidor: server/src/sms.js.
 *
 * Grandpa es la app de teléfono por defecto: por eso le llegan al momento también los códigos de verificación, que
 * Android 16 retrasa 3 horas al resto de apps.
 */
object SmsForward {
    private const val TAG = "SmsForward"
    private const val BACKFILL_MS = 7 * 86_400_000L
    private const val MAX_QUEUE = 300
    private const val ASK_EVERY_MS = 6 * 3_600_000L // «Ahora no»: se le vuelve a preguntar como mucho cada 6 h
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(SmsRecord.serializer())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sms_forward", Context.MODE_PRIVATE)
    private fun queueFile(ctx: Context) = File(ctx.filesDir, "sms-queue.json")

    /** Puede mandarlos: es la APK de la web y tiene el permiso de recibir y leer SMS. */
    fun allowed(ctx: Context): Boolean =
        BuildConfig.DIRECTA && granted(ctx, Manifest.permission.RECEIVE_SMS) && granted(ctx, Manifest.permission.READ_SMS)

    private fun granted(ctx: Context, permission: String) = ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun sharing(ctx: Context) = prefs(ctx).getBoolean("share", false)

    /**
     * El titular lo ha activado y a su móvil le falta el permiso: el inicio se lo pide ([HomeActivity], primero con
     * una explicación con letra grande y luego la ventana de Android). Se actualiza en cada latido.
     */
    val needsPermission = MutableStateFlow(false)

    /** Toca pedírselo: hace falta, no se le ha pedido en las últimas [ASK_EVERY_MS] y Android aún deja preguntar. */
    fun shouldAsk(ctx: Context): Boolean {
        if (!needsPermission.value || allowed(ctx)) return false
        val p = prefs(ctx)
        return !p.getBoolean("ask_blocked", false) && System.currentTimeMillis() - p.getLong("asked_at", 0) > ASK_EVERY_MS
    }

    fun markAsked(ctx: Context) = prefs(ctx).edit().putLong("asked_at", System.currentTimeMillis()).apply()

    /**
     * La respuesta a la ventana de Android. Si lo ha rechazado y Android ya no deja volver a preguntar (dos veces
     * «No permitir»), no se le pide más: la familia ve que falta y se lo da en Ajustes. Volver a activarlo lo reinicia.
     */
    fun onAskResult(ctx: Context, granted: Boolean, canAskAgain: Boolean) {
        needsPermission.value = sharing(ctx) && !allowed(ctx)
        if (!granted && !canAskAgain) prefs(ctx).edit().putBoolean("ask_blocked", true).apply()
    }

    /** Ha llegado un SMS ([SmsReceiver]): a la cola y al servidor. */
    suspend fun onReceived(ctx: Context, intent: Intent) {
        if (!sharing(ctx) || !allowed(ctx)) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val now = System.currentTimeMillis()
        // Un SMS largo llega en trozos: se juntan, uno por remitente
        val messages = parts.filterNotNull()
            .groupBy { it.displayOriginatingAddress ?: it.originatingAddress.orEmpty() }
            .mapNotNull { (from, pieces) ->
                val body = pieces.joinToString("") { it.displayMessageBody ?: it.messageBody.orEmpty() }
                if (from.isBlank() || body.isBlank()) null else SmsRecord(from, body, now)
            }
        if (messages.isEmpty()) return
        enqueue(ctx, messages)
        flush(ctx)
    }

    /** En cada latido: si el titular lo ha activado o quitado, y lo que quede en la cola. */
    suspend fun onHeartbeat(ctx: Context, share: Boolean) {
        val p = prefs(ctx)
        if (share != p.getBoolean("share", false)) {
            // Activado o quitado: si vuelven a activarlo, se le vuelve a pedir el permiso al momento
            p.edit().putBoolean("share", share).putBoolean("backfilled", false).remove("asked_at").remove("ask_blocked").apply()
        }
        needsPermission.value = share && !allowed(ctx)
        if (!share) {
            queueFile(ctx).delete()
            return
        }
        if (!allowed(ctx)) return
        // Recién activado: los de los últimos 7 días, para que tenga también los de antes
        if (!p.getBoolean("backfilled", false)) {
            runCatching { enqueue(ctx, readInbox(ctx, System.currentTimeMillis() - BACKFILL_MS)) }
                .onSuccess { p.edit().putBoolean("backfilled", true).apply() }
                .onFailure { Log.w(TAG, "No se ha podido leer la bandeja de entrada: ${it.message}") }
        }
        flush(ctx)
    }

    private fun readInbox(ctx: Context, since: Long): List<SmsRecord> {
        val cols = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        return ctx.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, cols, "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val from = c.getString(0).orEmpty()
                    val body = c.getString(1).orEmpty()
                    if (from.isNotBlank() && body.isNotBlank()) add(SmsRecord(from, body, c.getLong(2)))
                }
            }
        }.orEmpty()
    }

    @Synchronized
    private fun readQueue(ctx: Context): List<SmsRecord> =
        runCatching { json.decodeFromString(listSerializer, queueFile(ctx).readText()) }.getOrDefault(emptyList())

    @Synchronized
    private fun enqueue(ctx: Context, items: List<SmsRecord>) {
        if (items.isEmpty()) return
        queueFile(ctx).writeText(json.encodeToString(listSerializer, (readQueue(ctx) + items).takeLast(MAX_QUEUE)))
    }

    @Synchronized
    private fun drop(ctx: Context, count: Int) {
        val rest = readQueue(ctx).drop(count)
        if (rest.isEmpty()) queueFile(ctx).delete() else queueFile(ctx).writeText(json.encodeToString(listSerializer, rest))
    }

    /** Manda la cola al servidor (si no hay conexión, se queda para el siguiente latido). */
    suspend fun flush(ctx: Context) = mutex.withLock {
        if (!Store.isPaired) return@withLock
        while (true) {
            val batch = readQueue(ctx).take(100)
            if (batch.isEmpty()) return@withLock
            try {
                Api.uploadSms(batch)
                drop(ctx, batch.size)
            } catch (e: Exception) {
                Log.w(TAG, "SMS en cola (${batch.size}): ${e.message}")
                return@withLock
            }
        }
    }
}
