package com.estudiofenix.cerca.calls

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.estudiofenix.cerca.CercaApp
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.R
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob

/**
 * Android nos entrega aquí todas las llamadas (entrantes y salientes) porque somos la app de teléfono
 * predeterminada. Enseñamos nuestra propia pantalla de llamada, grande y sencilla.
 */
class CercaInCallService : InCallService() {

    companion object {
        private const val NOTIF_ID = 20
        /** Lo que se espera a que aparezca la pantalla de llamada antes de sacar el aviso a pantalla completa. */
        private const val SCREEN_GRACE_MS = 800L
        const val ACTION_ANSWER = "com.estudiofenix.cerca.ANSWER"
        const val ACTION_HANGUP = "com.estudiofenix.cerca.HANGUP"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        CallManager.attach(this)
        // La notificación sigue al estado de la llamada principal (al nombre de la agenda, cuando llega, y a si
        // la pantalla de llamada está a la vista)
        scope.launch {
            combine(CallManager.state, CallManager.callers, CallManager.callScreenVisible) { snapshot, _, visible ->
                snapshot to visible
            }.collectLatest { (snapshot, visible) ->
                val call = snapshot.primary
                when {
                    call == null -> cancelNotification()
                    // Sonando y sin la pantalla de llamada delante: el aviso a pantalla completa la abre (móvil
                    // bloqueado) o sale flotando para poder contestar. Antes se espera un momento: la pantalla de
                    // llamada se acaba de abrir y, si aparece, no hace falta (el aviso flotante tapaba la foto).
                    call.stateCompat == Call.STATE_RINGING && !visible -> {
                        delay(SCREEN_GRACE_MS)
                        showNotification(call, prominent = true)
                    }
                    else -> showNotification(call, prominent = false)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        cancelNotification() // con el ámbito cancelado, ya no lo haría el collect de arriba
        CallManager.attach(null)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        if (fromOtherApp(call)) return
        CallManager.add(call)
        // El nombre de la agenda se busca aparte: la pantalla de llamada se abre ya, sin esperar
        scope.launch { CallManager.lookUpCaller(applicationContext, call.number) }
        AutoAnswer.onCallAdded(applicationContext, call)
        openCallScreen()
    }

    /** Android pide volver a enseñar la llamada (p. ej. al tocar el aviso de llamada en curso del sistema). */
    override fun onBringToForeground(showDialpad: Boolean) {
        openCallScreen()
    }

    override fun onCallRemoved(call: Call) {
        if (fromOtherApp(call)) return
        AutoAnswer.onCallRemoved(call)
        CallManager.remove(call)
        CallHistory.onCallRemoved(call) // al registro para la familia
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallManager.onAudio(audioState)
    }

    // Android 14+: por dónde va de verdad el audio (altavoz, auricular, Bluetooth…) y qué salidas hay
    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        CallManager.onEndpoint(callEndpoint)
    }

    @RequiresApi(34)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        CallManager.onEndpoints(availableEndpoints)
    }

    /**
     * Llamadas que gestiona otra app (WhatsApp…): solo llegan en la versión de pruebas, que las pide para sus
     * llamadas de prueba. Las de otras apps las enseña su propia app, no Cerca.
     */
    private fun fromOtherApp(call: Call): Boolean =
        call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) &&
            call.details.accountHandle?.componentName?.packageName != packageName

    private fun openCallScreen() {
        // Si el launcher está en pantalla (lo normal), Android deja abrir la actividad directamente.
        // Si no, la notificación de pantalla completa la abre (con el móvil bloqueado, por ejemplo).
        try {
            startActivity(InCallActivity.intent(this))
        } catch (e: Exception) {
            Log.w("InCallService", "No se pudo abrir la pantalla de llamada: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- Notificación de llamada
    /** Si el último aviso publicado era el flotante (canal de llamadas entrantes). */
    private var prominentShown = false

    /**
     * [prominent]: aviso de llamada entrante a pantalla completa / flotante. Si no, va por el canal de llamada en
     * curso, que no sale flotando: es lo que se usa mientras la pantalla de llamada está a la vista.
     */
    private fun showNotification(call: Call, prominent: Boolean) {
        val who = CallManager.who(this, Store.config.value, call.number)
        val name = who.name
        val person = Person.Builder().setName(name).setImportant(who.favorite).build()
        val ringing = call.stateCompat == Call.STATE_RINGING && prominent
        // Si estaba flotando, se quita: cambiarlo de canal no siempre lo esconde (en Xiaomi, por ejemplo)
        if (prominentShown && !ringing) cancelNotification()
        prominentShown = ringing

        val fullScreen = PendingIntent.getActivity(
            this, 0, InCallActivity.intent(this), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hangUp = actionIntent(ACTION_HANGUP, 1)

        val builder = NotificationCompat.Builder(this, if (ringing) CercaApp.CHANNEL_INCOMING else CercaApp.CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(name)
            .setContentText(
                getString(
                    when (call.stateCompat) {
                        Call.STATE_RINGING -> R.string.call_status_ringing
                        Call.STATE_HOLDING -> R.string.call_status_on_hold
                        Call.STATE_ACTIVE -> R.string.call_status_active
                        Call.STATE_DISCONNECTING -> R.string.call_status_ended
                        else -> R.string.call_status_dialing
                    },
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(fullScreen)
            .addPerson(person)
        if (ringing) {
            // CallStyle exige pantalla completa o servicio en primer plano: solo la usamos al sonar
            // "Contestar" abre directamente la pantalla de llamada: desde Android 12 un receiver lanzado por una
            // notificación no puede abrir actividades (trampolín bloqueado)
            val answer = PendingIntent.getActivity(
                this, 2, InCallActivity.intent(this).setAction(ACTION_ANSWER),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(person, hangUp, answer))
                .setFullScreenIntent(fullScreen, true)
        } else {
            builder.addAction(0, getString(R.string.call_hang_up), hangUp)
            // El contador de tiempo, solo con la llamada ya en curso (sonando con la pantalla delante, no)
            if (call.stateCompat != Call.STATE_RINGING) {
                builder.setUsesChronometer(true)
                    .setWhen(call.details.connectTimeMillis.takeIf { it > 0 } ?: System.currentTimeMillis())
            }
        }

        val notification: Notification = builder.build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification)
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
        this, requestCode, Intent(this, CallActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun cancelNotification() {
        prominentShown = false
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }
}

/** Botones "Contestar" / "Colgar" de la notificación. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val call = CallManager.state.value.primary ?: return
        when (intent.action) {
            CercaInCallService.ACTION_ANSWER -> CallManager.answer(call)
            CercaInCallService.ACTION_HANGUP -> CallManager.hangUp(call)
        }
    }
}
