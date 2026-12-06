package com.estudiofenix.cerca

import com.estudiofenix.cerca.update.SelfUpdate
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.data.Sync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class CercaApp : Application() {

    companion object {
        /** Ámbito de la app para trabajos que no deben morir con una pantalla (SOS, alertas). */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        const val CHANNEL_SERVICE = "service"
        const val CHANNEL_INCOMING = "incoming_call"
        const val CHANNEL_ONGOING = "ongoing_call"
    }

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        createChannels()
        Sync.schedule(this)
        // La APK de descargas se actualiza sola desde el servidor (mientras no está en Google Play)
        if (BuildConfig.SELF_UPDATE) SelfUpdate.schedule(this, Store.serverUrl, "grandpa")
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                // Los nombres se vuelven a poner en cada arranque: si cambia el idioma del móvil, se actualizan
                NotificationChannel(CHANNEL_SERVICE, getString(R.string.notif_channel_service), NotificationManager.IMPORTANCE_MIN).apply {
                    description = getString(R.string.notif_channel_service_desc)
                    setShowBadge(false)
                },
                NotificationChannel(CHANNEL_INCOMING, getString(R.string.notif_channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = getString(R.string.notif_channel_incoming_desc)
                    setSound(null, null) // el tono lo pone el sistema (Telecom)
                    enableVibration(false)
                },
                NotificationChannel(CHANNEL_ONGOING, getString(R.string.notif_channel_ongoing), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                },
            ),
        )
    }
}
