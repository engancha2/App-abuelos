package com.estudiofenix.cerca.device

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.estudiofenix.cerca.data.Store

/**
 * «No molestar» que pone la familia (QuietConfig): con horario o a mano.
 *
 * Las llamadas las decide CallFilterService (solo suena la familia, los permitidos y quien insiste) y eso funciona
 * siempre. Si además tiene «Acceso a No molestar», Grandpa pone el «No molestar» de Android para que tampoco
 * suenen los avisos (WhatsApp, anuncios…): con las llamadas de cualquiera dejadas pasar, porque las filtra Grandpa,
 * y con las alarmas. Al acabar lo quita y deja las normas como estaban. Si el «No molestar» lo puso ella a mano,
 * Grandpa no lo toca.
 */
object Quiet {
    private const val TAG = "Quiet"

    fun dndAccess(ctx: Context): Boolean =
        ctx.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    /** La pantalla de Android para darle «Acceso a No molestar» a Grandpa. */
    fun accessSettings(): Intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun apply(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!dndAccess(ctx)) return
        val active = Store.config.value.quiet.activeAt()
        try {
            if (active && !Store.quietApplied) {
                Store.savedZenPolicy = nm.notificationPolicy.let { "${it.priorityCategories},${it.priorityCallSenders},${it.priorityMessageSenders},${it.suppressedVisualEffects}" }
                nm.notificationPolicy = NotificationManager.Policy(
                    NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
                        NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                )
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                Store.quietApplied = true
                Log.i(TAG, "No molestar puesto")
            } else if (!active && Store.quietApplied) {
                if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                }
                Store.savedZenPolicy?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 }?.let { (cat, calls, msgs, visual) ->
                    nm.notificationPolicy = NotificationManager.Policy(cat, calls, msgs, visual)
                }
                Store.savedZenPolicy = null
                Store.quietApplied = false
                Log.i(TAG, "No molestar quitado")
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo cambiar el No molestar: ${e.message}")
        }
    }
}
