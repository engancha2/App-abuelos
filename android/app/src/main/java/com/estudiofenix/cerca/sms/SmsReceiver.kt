package com.estudiofenix.cerca.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.estudiofenix.cerca.CercaApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Le ha llegado un SMS: a [SmsForward]. Solo está en el manifiesto de la APK de la web (src/directa), con el permiso
 * de recibir SMS; la de Google Play no lo lleva.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val ctx = context.applicationContext
        // Que Android no corte el proceso mientras se manda (como mucho 9 s; si no da tiempo, queda en la cola)
        val pending = goAsync()
        CercaApp.scope.launch {
            try {
                withTimeoutOrNull(9_000) { SmsForward.onReceived(ctx, intent) }
            } finally {
                pending.finish()
            }
        }
    }
}
