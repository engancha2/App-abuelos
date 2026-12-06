package com.estudiofenix.cerca.update

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Autoactualización de las APK de la web (findmygrandpa.com/descargas), mientras las apps no están en Google Play:
 * se publica una versión nueva en descargas y los móviles se actualizan solos, sin ir a tocarlos.
 *
 * Cada 3 h (y al abrir la app) pregunta al servidor qué versión hay (GET /api/apps/latest). Si es más nueva que la
 * instalada, la descarga, comprueba su huella (sha256) y la instala encima:
 * - Android 12 o posterior: sin preguntar nada (una app puede actualizarse a sí misma), cuando no estorba: sin
 *   llamada y con la pantalla apagada o la app en segundo plano. Si no es buen momento, en cuanto se apague la
 *   pantalla (o en 30 min, si la app ya no está en marcha).
 * - Android 11 o anterior (o si el móvil pide confirmarlo igualmente): Android exige un toque. Se pide la próxima vez
 *   que se vea la app ([onForeground]), sin llamada, como mucho una vez cada 6 h.
 * Android solo la acepta si está firmada con la misma clave que la instalada: no se puede colar otra app.
 *
 * Necesita «Instalar apps desconocidas» para la propia app (REQUEST_INSTALL_PACKAGES, que solo lleva el sabor
 * «directa» de cada app: Google Play no permite que una app se actualice por su cuenta).
 */
object SelfUpdate {
    private const val TAG = "SelfUpdate"
    private const val JOB_PERIODIC = 47_101
    private const val JOB_SOON = 47_102
    private const val PERIOD_MS = 3 * 3_600_000L
    private const val RETRY_MS = 30 * 60_000L
    private const val CHECK_EVERY_MS = 30 * 60_000L   // al volver a la app, como mucho cada media hora
    private const val PROMPT_EVERY_MS = 6 * 3_600_000L

    internal const val EXTRA_INTERACTIVE = "interactive"
    internal const val EXTRA_SHA = "sha"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("self_update", Context.MODE_PRIVATE)

    /**
     * Al arrancar la app (Application.onCreate): dónde preguntar ([serverUrl]), con qué nombre ([appKey]: "grandpa" o
     * "familia", como en /api/apps/latest) y que lo compruebe cada 3 h.
     */
    fun schedule(ctx: Context, serverUrl: String, appKey: String) {
        prefs(ctx).edit().putString("server", serverUrl.trimEnd('/')).putString("key", appKey).apply()
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_PERIODIC) != null) return
        val job = JobInfo.Builder(JOB_PERIODIC, ComponentName(ctx, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(PERIOD_MS, RETRY_MS)
        // Que siga tras reiniciar el móvil (si la app puede saberlo; si no, se vuelve a programar al abrirla)
        if (ctx.checkSelfPermission(Manifest.permission.RECEIVE_BOOT_COMPLETED) == PackageManager.PERMISSION_GRANTED) {
            job.setPersisted(true)
        }
        runCatching { js.schedule(job.build()) }.onFailure { Log.w(TAG, "No se ha podido programar", it) }
    }

    /**
     * Que siga la comprobación de cada 3 h. Algún móvil la borra sin avisar (un POCO M8 Pro con HyperOS 3 se quedó sin
     * ella en las dos apps y no se actualizaban) y solo se programaba al arrancar la app: ahora también al verla.
     */
    private fun ensureScheduled(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_PERIODIC) != null) return
        val p = prefs(ctx)
        val server = p.getString("server", null) ?: return
        val key = p.getString("key", null) ?: return
        Log.w(TAG, "La comprobación de cada 3 h había desaparecido: se vuelve a programar")
        schedule(ctx, server, key)
    }

    /** Una comprobación aparte, en cuanto haya red (o pasados [delayMs]). */
    private fun runSoon(ctx: Context, delayMs: Long = 0) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(JOB_SOON, ComponentName(ctx, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(delayMs)
            .build()
        runCatching { js.schedule(job) }
    }

    /**
     * Cada vez que se ve la app (onResume de su pantalla principal): si hay una actualización que pide un toque, la
     * pide (como mucho cada 6 h y nunca en una llamada); si no, de paso comprueba si hay una nueva.
     */
    fun onForeground(activity: Activity) {
        val ctx = activity.applicationContext
        runCatching { ensureScheduled(ctx) }
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val pending = p.getString("pending", null)
        if (pending == null) {
            if (now - p.getLong("checkedAt", 0) > CHECK_EVERY_MS) runSoon(ctx)
            return
        }
        val apk = File(pending)
        val sha = p.getString("pendingSha", null)
        if (!apk.exists() || sha == null || archiveVersion(ctx, apk) <= installedVersion(ctx)) {
            clearPending(ctx)
            return
        }
        if (now - p.getLong("promptedAt", 0) < PROMPT_EVERY_MS || inCall(ctx)) return
        p.edit().putLong("promptedAt", now).apply()
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            // Sin el permiso no se puede: su pantalla, para activarlo (una vez cada 6 h, como mucho)
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            }
            return
        }
        Thread { runCatching { install(ctx, apk, sha, interactive = true) }.onFailure { Log.w(TAG, "Instalar", it) } }.start()
    }

    /**
     * «Actualizar ahora», pedido por la familia (orden "update"): comprueba ya y, si hay una nueva, la instala sin esperar
     * a que no se use (pero nunca en una llamada), aunque esa misma hubiera fallado antes. En Android 11 o anterior hace
     * falta un toque: se pide en cuanto se vea la app.
     */
    fun updateNow(ctx: Context) {
        val app = ctx.applicationContext
        prefs(app).edit().remove("promptedAt").apply()
        Thread { runCatching { run(app, force = true) }.onFailure { Log.w(TAG, "Actualizar ahora", it) } }.start()
    }

    /** La comprobación en sí (en segundo plano: [UpdateJobService]; [force]: la ha pedido la familia, [updateNow]). */
    internal fun run(ctx: Context, force: Boolean = false) {
        val p = prefs(ctx)
        val server = debugServer(ctx) ?: p.getString("server", null) ?: return
        val key = p.getString("key", null) ?: return
        p.edit().putLong("checkedAt", System.currentTimeMillis()).apply()
        val latest = JSONObject(httpGet("$server/api/apps/latest")).optJSONObject(key) ?: return
        if (latest.optString("package") != ctx.packageName) return
        val code = latest.getLong("versionCode")
        val sha = latest.getString("sha256").lowercase()
        if (code <= installedVersion(ctx)) {
            clearPending(ctx)
            return
        }
        if (!force && p.getString("failedSha", null) == sha) return // esa misma ya falló: no insistir hasta que haya otra
        Log.i(TAG, "Hay una versión nueva: ${latest.optString("versionName")} ($code)" + if (force) ", pedida por la familia" else "")
        val apk = download(ctx, server + latest.getString("url"), sha, "$key-$code.apk") ?: return
        // Ya se sabe que este móvil no la deja instalar sin preguntar: se espera al toque (o se pide ya, si es la familia)
        if (p.getString("pendingSha", null) == sha) {
            if (force) needsTap(ctx, sha)
            return
        }
        install(ctx, apk, sha, interactive = false, force = force)
    }

    /**
     * El móvil no la deja instalar sin preguntar (los Xiaomi con HyperOS): se pide el toque de Android, «¿Actualizar esta
     * aplicación?». Ya, si se está viendo la app (y no se ha pedido en las últimas 6 h, ni hay llamada); si no, la próxima
     * vez que se vea ([onForeground]). «Actualizar ahora» de la familia ([updateNow]) se salta las 6 h.
     */
    internal fun needsTap(ctx: Context, sha: String) {
        markPending(ctx, sha)
        if (!inForeground()) return
        val p = prefs(ctx)
        val apk = p.getString("pending", null)?.let(::File)?.takeIf { it.exists() } ?: return
        val now = System.currentTimeMillis()
        if (now - p.getLong("promptedAt", 0) < PROMPT_EVERY_MS || inCall(ctx)) return
        p.edit().putLong("promptedAt", now).apply()
        Thread { runCatching { install(ctx, apk, sha, interactive = true) }.onFailure { Log.w(TAG, "Instalar", it) } }.start()
    }

    /** Se está viendo alguna pantalla de la app. */
    private fun inForeground(): Boolean {
        val me = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        return me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun install(ctx: Context, apk: File, sha: String, interactive: Boolean, force: Boolean = false) {
        val pm = ctx.packageManager
        if (!interactive) {
            // Sin el toque no se puede en Android 11 o anterior, ni sin el permiso: se pide al ver la app
            if (Build.VERSION.SDK_INT < 31 || !pm.canRequestPackageInstalls()) {
                markPending(ctx, apk, sha)
                return
            }
            if (if (force) inCall(ctx) else !quietMoment(ctx)) {
                Log.i(TAG, "No es buen momento (llamada o usándola): al apagar la pantalla o en 30 min")
                installWhenScreenOff(ctx, apk, sha)
                runSoon(ctx, RETRY_MS)
                return
            }
        }
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31 && !interactive) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val status = Intent(ctx, UpdateStatusReceiver::class.java)
                .putExtra(EXTRA_INTERACTIVE, interactive)
                .putExtra(EXTRA_SHA, sha)
            // MUTABLE: Android le añade el resultado
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, status, flags).intentSender)
        }
        Log.i(TAG, "Instalando ${apk.name}" + if (interactive) " (con confirmación)" else "")
    }

    @Volatile private var screenOff: BroadcastReceiver? = null

    /**
     * Si no era buen momento, se instala en cuanto se apague la pantalla. Esperar a la comprobación siguiente no
     * bastaba: con la pantalla apagada Android aplaza las tareas hasta que se vuelve a encender, justo cuando ya no es
     * buen momento (y en Grandpa, que es el inicio, con la pantalla encendida casi nunca lo es). El móvil de uso diario
     * del padre (Redmi Note 14, Android 16) se quedó horas con la versión nueva descargada sin instalarla.
     * Vale mientras la app siga en marcha (Grandpa lo está siempre); si no, queda la comprobación de dentro de 30 min.
     */
    private fun installWhenScreenOff(ctx: Context, apk: File, sha: String) {
        val app = ctx.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                synchronized(this@SelfUpdate) {
                    if (screenOff !== this) return
                    screenOff = null
                }
                runCatching { app.unregisterReceiver(this) }
                val done = goAsync()
                Thread {
                    try {
                        // install() vuelve a mirar si es buen momento: si la ha apagado una llamada, espera a la próxima
                        if (apk.exists() && archiveVersion(app, apk) > installedVersion(app)) install(app, apk, sha, interactive = false)
                    } catch (e: Exception) {
                        Log.w(TAG, "Instalar al apagar la pantalla", e)
                    } finally {
                        done.finish()
                    }
                }.start()
            }
        }
        val old = synchronized(this) { screenOff.also { screenOff = receiver } }
        old?.let { runCatching { app.unregisterReceiver(it) } }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(receiver, filter)
        }.onFailure { Log.w(TAG, "No se puede esperar a que se apague la pantalla", it) }
    }

    /** Descarga la APK (o reutiliza la ya descargada) y comprueba su huella; null si no cuadra. */
    private fun download(ctx: Context, url: String, sha: String, name: String): File? {
        val dir = File(ctx.noBackupFilesDir, "update").apply { mkdirs() }
        val file = File(dir, name)
        if (file.exists() && sha256(file) == sha) return file
        dir.listFiles()?.forEach { it.delete() } // las de versiones anteriores, fuera
        val part = File(dir, "$name.part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 60_000 }
        try {
            if (conn.responseCode != 200) return null
            conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        } finally {
            conn.disconnect()
        }
        if (sha256(part) != sha) {
            Log.w(TAG, "La descarga no cuadra con su huella: se descarta")
            part.delete()
            return null
        }
        part.renameTo(file)
        return file
    }

    internal fun markPending(ctx: Context, apk: File, sha: String) {
        prefs(ctx).edit().putString("pending", apk.absolutePath).putString("pendingSha", sha).apply()
    }

    internal fun markPending(ctx: Context, sha: String) {
        val apk = File(ctx.noBackupFilesDir, "update").listFiles()?.firstOrNull { it.name.endsWith(".apk") } ?: return
        markPending(ctx, apk, sha)
    }

    internal fun clearPending(ctx: Context) {
        prefs(ctx).edit().remove("pending").remove("pendingSha").apply()
    }

    internal fun failed(ctx: Context, sha: String?) {
        prefs(ctx).edit().putString("failedSha", sha).remove("pending").remove("pendingSha").apply()
    }

    /** Buen momento para instalar sin preguntar: sin llamada, y con la pantalla apagada o la app en segundo plano. */
    private fun quietMoment(ctx: Context): Boolean {
        if (inCall(ctx)) return false
        val screenOn = ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!screenOn) return true
        val me = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        return me.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun inCall(ctx: Context): Boolean {
        val mode = ctx.getSystemService(AudioManager::class.java)?.mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE) return true
        // Con permiso de teléfono (Grandpa), también lo que diga el propio sistema de llamadas
        return runCatching { ctx.getSystemService(TelecomManager::class.java)?.isInCall == true }.getOrDefault(false)
    }

    private fun installedVersion(ctx: Context): Long =
        runCatching { versionOf(ctx.packageManager.getPackageInfo(ctx.packageName, 0)) }.getOrDefault(Long.MAX_VALUE)

    private fun archiveVersion(ctx: Context, apk: File): Long =
        ctx.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.let(::versionOf) ?: 0

    @Suppress("DEPRECATION")
    private fun versionOf(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    /** Solo en las versiones de depuración: otro servidor para probarlo (files/update_url.txt, con adb run-as). */
    private fun debugServer(ctx: Context): String? {
        if (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
        return File(ctx.filesDir, "update_url.txt").takeIf { it.exists() }?.readText()?.trim()?.trimEnd('/')?.ifEmpty { null }
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 20_000 }
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
