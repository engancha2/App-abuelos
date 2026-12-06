package com.estudiofenix.cerca.data

import com.estudiofenix.cerca.home.WeatherNow
import com.estudiofenix.cerca.sms.SmsForward
import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.estudiofenix.cerca.BuildConfig
import com.estudiofenix.cerca.calls.CallHistory
import com.estudiofenix.cerca.calls.Ringer
import com.estudiofenix.cerca.device.DeviceGuard
import com.estudiofenix.cerca.device.Quiet
import com.estudiofenix.cerca.location.CercaService
import com.estudiofenix.cerca.location.Locator
import com.estudiofenix.cerca.setup.DeviceChecks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val TAG = "CercaSync"

object Sync {
    private val mutex = Mutex()
    private val uploadMutex = Mutex()

    /**
     * Latido + configuración + fotos + cola de ubicaciones.
     * Lo llaman el servicio (cada 10 min y al recibir "config"), WorkManager (respaldo cada 15 min) y la UI.
     */
    suspend fun syncNow(ctx: Context, forceConfig: Boolean = false) = mutex.withLock {
        if (!Store.isPaired) return@withLock
        try {
            // Lo cambiado en el propio móvil (contactos, botones, letra…), lo primero: así la configuración que se
            // trae después ya lo lleva. Si no se puede subir, se queda para la próxima y lo demás sigue igual
            try {
                LocalConfig.push()
            } catch (e: ApiException) {
                if (e.code == 401) throw e
                Log.w(TAG, "Cambios del móvil sin subir: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "Cambios del móvil sin subir: ${e.message}")
            }
            var out = withContext(Dispatchers.IO) { buildHeartbeat(ctx) }
            var hb = Api.heartbeat(out.heartbeat)
            out.markSent()
            // Órdenes de la familia que han esperado a este latido (desinstalar, borrar un contacto)
            val bookTouched = Commands.run(ctx, hb.commands)
            // El servidor no tiene la lista de apps o la agenda (recién emparejado…), o se ha borrado un contacto:
            // se manda otra vez ya
            if (hb.needApps || hb.needPhoneBook || bookTouched) {
                if (hb.needApps) Store.lastAppsHash = 0
                if (hb.needPhoneBook) Store.lastBookHash = 0
                out = withContext(Dispatchers.IO) { buildHeartbeat(ctx) }
                if (out.carriesLists) {
                    hb = Api.heartbeat(out.heartbeat)
                    out.markSent()
                }
            }
            if (forceConfig || hb.configVersion != Store.configVersion) pullConfig(ctx)
            // Los iconos de sus apps que aún no tiene la familia (para ordenarlas como en su móvil)
            runCatching { withContext(Dispatchers.IO) { AppIcons.upload(ctx, hb.missingIcons) } }
                .onFailure { Log.w(TAG, "Iconos no enviados: ${it.message}") }
            if (hb.locate) Locator.locateAndSend(ctx, "request")
            flushLocations()
            CallHistory.flush()
            // Sus SMS para el titular, si lo ha activado (solo la APK de la web)
            if (BuildConfig.DIRECTA) SmsForward.onHeartbeat(ctx, hb.shareSms)
            // La temperatura donde está, para su inicio: la del servidor, con su última posición; con la ubicación
            // apagada el servidor no sabe dónde está, y la pide el propio móvil (sin mandarle la posición)
            if (Store.config.value.location.mode == "off") WeatherNow.refreshHere(ctx) else WeatherNow.update(ctx, hb.weather)
            // El timbre elegido por la familia (y el volumen, si lo han bajado)
            Ringer.apply(ctx, Store.config.value.calls)
            // «Su móvil» y «No molestar»
            DeviceGuard.apply(ctx)
        } catch (e: ApiException) {
            if (e.code == 401) {
                Log.w(TAG, "El servidor ya no reconoce este móvil: se desempareja")
                Store.unpair()
                Store.bump()
            } else Log.w(TAG, "Sync fallido: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Sync fallido: ${e.message}")
        }
        CercaService.ensure(ctx)
    }

    private suspend fun pullConfig(ctx: Context) {
        val res = Api.config()
        // Primero las fotos, para que la pantalla de inicio nunca muestre un hueco
        for (c in res.config.contacts) {
            val photo = c.photo?.takeUnless(LocalConfig::isLocalPhoto) ?: continue
            val dest = java.io.File(Store.photosDir, photo.substringAfterLast('/'))
            if (!dest.exists()) runCatching { Api.download(photo, dest) }.onFailure { Log.w(TAG, "Foto: ${it.message}") }
        }

        var old = Store.config.value
        // Con lo cambiado en el móvil que aún no ha subido (si no, se perdería)
        val cfg = Store.updateConfig { local -> old = local; LocalConfig.overlay(res.config, local) }
        val keep = cfg.contacts.mapNotNull { it.photo?.substringAfterLast('/') }.toSet()
        // (una foto recién elegida en el móvil puede estar a punto de ponerse a su contacto: esa no)
        val now = System.currentTimeMillis()
        Store.photosDir.listFiles()
            ?.filter { it.name !in keep && !(it.name.startsWith(Favorites.LOCAL_PREFIX) && now - it.lastModified() < 60_000) }
            ?.forEach { it.delete() }
        Store.configVersion = res.version
        Store.seniorName = res.name
        // Si cambian las zonas, el estado dentro/fuera se recalcula con la siguiente posición.
        // El servicio aplica el nuevo modo en CercaService.ensure(), al final de syncNow().
        if (old.location.zones != res.config.location.zones) Store.zoneState = null
        Store.bump()
        // Los móviles ya instalados, sin país aún: el de su SIM (para el SOS y el prefijo de WhatsApp)
        if (res.config.country.isEmpty()) runCatching { HomeCountry.fillIfEmpty(ctx) }.onFailure { Log.w(TAG, "País: ${it.message}") }
    }

    /**
     * Un latido listo para mandar. La lista de apps y la agenda solo van cuando han cambiado; sus resúmenes se
     * guardan después de que el servidor las haya recibido (antes se guardaban al prepararlo y, si el envío
     * fallaba, la lista nueva no llegaba nunca).
     */
    private class Outgoing(val heartbeat: Heartbeat, private val appsHash: Int?, private val bookHash: Int?) {
        val carriesLists get() = appsHash != null || bookHash != null
        fun markSent() {
            appsHash?.let { Store.lastAppsHash = it }
            bookHash?.let { Store.lastBookHash = it }
        }
    }

    private fun buildHeartbeat(ctx: Context): Outgoing {
        val (battery, charging) = DeviceChecks.battery(ctx)
        val apps = Apps.launchable(ctx)
        val appsHash = apps.hashCode().takeIf { it != Store.lastAppsHash }
        val contactsAllowed = PhoneBook.allowed(ctx)
        val contactsWritable = PhoneBook.writable(ctx)
        val book = if (contactsAllowed) runCatching { PhoneBook.forFamily(ctx) }.getOrNull() else null
        val bookHash = book?.hashCode()?.takeIf { it != Store.lastBookHash }
        val heartbeat = Heartbeat(
            battery = battery,
            charging = charging,
            isDefaultHome = DeviceChecks.isDefaultHome(ctx),
            isDefaultDialer = DeviceChecks.isDefaultDialer(ctx),
            locationPermission = DeviceChecks.locationPermission(ctx),
            locationEnabled = DeviceChecks.locationEnabled(ctx),
            appVersion = BuildConfig.VERSION_NAME,
            fontScale = ctx.resources.configuration.fontScale,
            apps = if (appsHash != null) apps else null,
            ringtoneAllowed = Ringer.allowed(ctx),
            contactsAllowed = contactsAllowed,
            contactsWritable = contactsWritable,
            phoneBook = if (bookHash != null) book else null,
            wifiEnabled = DeviceGuard.wifiEnabled(ctx),
            mobileDataEnabled = DeviceGuard.mobileDataEnabled(ctx),
            airplaneMode = DeviceGuard.airplaneMode(ctx),
            nfcEnabled = DeviceGuard.nfcEnabled(ctx),
            quietActive = Store.config.value.quiet.activeAt(),
            dndAccess = Quiet.dndAccess(ctx),
            secureSettings = DeviceGuard.secureSettings(ctx),
            smsAllowed = if (BuildConfig.DIRECTA) SmsForward.allowed(ctx) else null,
            selfUpdate = BuildConfig.DIRECTA,
        )
        return Outgoing(heartbeat, appsHash, bookHash)
    }

    /** Guarda la posición en la cola y la intenta subir. Sin cobertura se queda en la cola. */
    suspend fun sendLocation(fix: LocationFix) {
        Store.enqueue(fix)
        flushLocations()
    }

    suspend fun flushLocations() = uploadMutex.withLock {
        while (true) {
            val batch = Store.readQueue().take(200)
            if (batch.isEmpty()) return@withLock
            try {
                Api.uploadLocations(batch)
                Store.dropFromQueue(batch.size)
            } catch (e: Exception) {
                Log.w(TAG, "Ubicaciones en cola (${batch.size}): ${e.message}")
                return@withLock
            }
        }
    }

    // ---------------------------------------------------------------- WorkManager
    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        wm.enqueueUniquePeriodicWork(
            "cerca-sync",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
        )
    }

    fun runOnce(ctx: Context) {
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "cerca-sync-now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net).build(),
        )
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Sync.syncNow(applicationContext)
        return Result.success()
    }
}
