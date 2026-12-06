package com.estudiofenix.cerca.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.setup.DeviceChecks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * «Su móvil»: lo que la familia quiere que esté siempre bien (DeviceConfig).
 *
 * Android no deja que una app normal encienda el Wi-Fi, los datos, el NFC ni quite el modo avión: para eso,
 * aviso grande en su inicio con un botón que abre el interruptor (problems()). Lo que sí se puede, se mantiene
 * solo (apply()): volumen, brillo (con «Modificar ajustes del sistema»), y en los móviles preparados por cable
 * (permiso WRITE_SECURE_SETTINGS dado con adb) también la ubicación y los accesos rápidos.
 */
object DeviceGuard {
    private const val TAG = "DeviceGuard"
    private const val QS_TILES = "sysui_qs_tiles"
    private const val SIMPLE_TILES = "flashlight"
    private val mutex = Mutex()

    /** Preparado por cable: `adb shell pm grant com.estudiofenix.cerca android.permission.WRITE_SECURE_SETTINGS`. */
    fun secureSettings(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun wifiEnabled(ctx: Context): Boolean? = runCatching { ctx.getSystemService(WifiManager::class.java)?.isWifiEnabled }.getOrNull()

    /** Datos móviles activados (con SIM). Sin SIM, false: no hay datos que activar. */
    fun mobileDataEnabled(ctx: Context): Boolean? = runCatching {
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return@runCatching null
        tm.simState == TelephonyManager.SIM_STATE_READY && tm.isDataEnabled
    }.getOrNull()

    fun airplaneMode(ctx: Context): Boolean =
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    /** null = el móvil no tiene NFC. */
    fun nfcEnabled(ctx: Context): Boolean? = runCatching { NfcAdapter.getDefaultAdapter(ctx)?.isEnabled }.getOrNull()

    enum class Problem { LOCATION, AIRPLANE, INTERNET, NFC }

    /** Lo que se le enseña en el inicio para que lo arregle con un toque (lo más grave primero). */
    fun problems(ctx: Context, cfg: Config): List<Problem> = buildList {
        val d = cfg.device
        if (d.warnNoInternet && airplaneMode(ctx)) add(Problem.AIRPLANE)
        else if (d.warnNoInternet && wifiEnabled(ctx) == false && mobileDataEnabled(ctx) != true) add(Problem.INTERNET)
        if (d.keepLocationOn && !DeviceChecks.locationEnabled(ctx)) add(Problem.LOCATION)
        if (d.warnNfc && nfcEnabled(ctx) == false) add(Problem.NFC)
    }

    /** La pantalla que lo arregla (para la ubicación, HomeActivity prueba antes la ventanita de Google). */
    fun fixIntent(problem: Problem): Intent = when (problem) {
        Problem.AIRPLANE -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        Problem.INTERNET -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        Problem.NFC -> Intent(Settings.Panel.ACTION_NFC)
        Problem.LOCATION -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    }

    /** Lo aplica todo. Seguro de llamar a menudo (sincronización, cada minuto en el servicio, al volver al inicio). */
    suspend fun apply(ctx: Context) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val cfg = Store.config.value
            if (!Store.isPaired) return@withContext
            Quiet.apply(ctx)
            val quiet = cfg.quiet.activeAt()
            runCatching { keepLocation(ctx, cfg) }.onFailure { Log.w(TAG, "Ubicación: ${it.message}") }
            runCatching { quickSettings(ctx, cfg) }.onFailure { Log.w(TAG, "Accesos rápidos: ${it.message}") }
            // Con «No molestar» no se sube el volumen ni se quita el silencio: es justo lo que se quiere
            if (cfg.device.volumeMax && !quiet) runCatching { maxVolume(ctx) }.onFailure { Log.w(TAG, "Volumen: ${it.message}") }
            runCatching { brightness(ctx, cfg.device.brightness) }.onFailure { Log.w(TAG, "Brillo: ${it.message}") }
        }
    }

    private fun keepLocation(ctx: Context, cfg: Config) {
        if (!cfg.device.keepLocationOn || DeviceChecks.locationEnabled(ctx) || !secureSettings(ctx)) return
        @Suppress("DEPRECATION")
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_HIGH_ACCURACY)
        Log.i(TAG, "Ubicación encendida de nuevo")
    }

    /** Accesos rápidos: solo la linterna, para que no apague sin querer la ubicación, el sonido o ponga el modo avión. */
    private fun quickSettings(ctx: Context, cfg: Config) {
        if (!secureSettings(ctx)) return
        val cr = ctx.contentResolver
        val current = Settings.Secure.getString(cr, QS_TILES)
        if (cfg.device.simpleQuickSettings) {
            if (current == SIMPLE_TILES) return
            if (Store.originalQsTiles == null && current != null) Store.originalQsTiles = current
            Settings.Secure.putString(cr, QS_TILES, SIMPLE_TILES)
            Log.i(TAG, "Accesos rápidos: solo la linterna")
        } else if (current == SIMPLE_TILES) {
            // Los que tenía; si no los sabemos (los quitó otra versión o el ordenador), los de fábrica
            Settings.Secure.putString(cr, QS_TILES, Store.originalQsTiles)
            Store.originalQsTiles = null
            Log.i(TAG, "Accesos rápidos: vuelven los de antes")
        }
    }

    /**
     * Lo que tiene que oír siempre: el timbre, la voz en las llamadas, los avisos y las alarmas. El de vídeos y música
     * (STREAM_MUSIC) no: ese lo pone él a su gusto (con TikTok o YouTube al máximo se queda sordo él y la casa).
     */
    private fun maxVolume(ctx: Context) {
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return
        runCatching { if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
        for (stream in listOf(
            AudioManager.STREAM_RING, AudioManager.STREAM_VOICE_CALL,
            AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION,
        )) {
            val max = audio.getStreamMaxVolume(stream)
            if (audio.getStreamVolume(stream) < max) runCatching { audio.setStreamVolume(stream, max, 0) }
        }
    }

    /** 0 = no se toca (el suyo, automático o no); 20–100 = brillo fijo. Necesita «Modificar ajustes del sistema». */
    private fun brightness(ctx: Context, percent: Int) {
        if (percent <= 0 || !Settings.System.canWrite(ctx)) return
        val cr = ctx.contentResolver
        val target = (maxBrightness() * percent.coerceIn(20, 100) / 100f).toInt().coerceAtLeast(1)
        if (Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, -1) != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        }
        if (Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1) != target) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, target)
        }
    }

    /**
     * El valor más alto del ajuste de brillo. Android usa 0–255, pero Xiaomi lo cambia (0–2047 en MIUI 12.5,
     * comprobado en un Redmi 9A).
     */
    private fun maxBrightness(): Int {
        val res = Resources.getSystem()
        val id = res.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        val framework = if (id != 0) runCatching { res.getInteger(id) }.getOrDefault(255) else 255
        return if (DeviceChecks.isXiaomi) maxOf(framework, 2047) else framework
    }
}
