package com.estudiofenix.cerca.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import com.estudiofenix.cerca.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.security.MessageDigest

/**
 * Todo lo que el móvil guarda en local. La app funciona sin conexión con la última
 * configuración recibida: contactos, fotos, filtro de llamadas y zonas. Sin vincular, con la que se haya
 * puesto en el propio móvil (LocalConfig).
 */
object Store {
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val configFile get() = File(dir, "config.json")
    private val queueFile get() = File(dir, "location-queue.json")
    val photosDir get() = File(dir, "photos").apply { mkdirs() }

    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config.asStateFlow()

    /** Se incrementa cuando cambia algo que la UI debe recomprobar (emparejado, permisos…). */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /**
     * Identificador de este móvil para esta app (ANDROID_ID): no cambia al reinstalar, solo al restablecer el móvil.
     * El servidor lo usa para que el mes gratis sea uno por móvil (y solo guarda un resumen cifrado).
     */
    var deviceId: String? = null
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("cerca", Context.MODE_PRIVATE)
        dir = context.filesDir
        deviceId = runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()
        runCatching { _config.value = json.decodeFromString(Config.serializer(), configFile.readText()) }
    }

    fun bump() { _revision.value++ }

    // ---- Emparejamiento ----
    /** Siempre el servidor con el que se compiló la app (cerca.serverUrl): no se puede cambiar desde el móvil. */
    val serverUrl: String get() = BuildConfig.SERVER_URL.trimEnd('/')

    var token: String?
        get() = prefs.getString("token", null)
        set(v) = prefs.edit().putString("token", v).apply()

    var seniorId: Long
        get() = prefs.getLong("seniorId", 0)
        set(v) = prefs.edit().putLong("seniorId", v).apply()

    var seniorName: String
        get() = prefs.getString("seniorName", "") ?: ""
        set(v) = prefs.edit().putString("seniorName", v).apply()

    var configVersion: Int
        get() = prefs.getInt("configVersion", 0)
        set(v) = prefs.edit().putInt("configVersion", v).apply()

    val isPaired get() = token != null

    /**
     * Desvincula el móvil (lo pide la familia o el servidor ya no lo reconoce). Lo que se ve en el inicio se queda,
     * como si se hubiera puesto aquí (LocalConfig.detach): quien lo usa no se encuentra el inicio vacío, y si se
     * vuelve a vincular se sube y se junta con lo de la familia. Lo demás vuelve a lo de siempre.
     */
    @Synchronized
    fun unpair() {
        val (kept, sections) = LocalConfig.detach(config.value)
        prefs.edit().remove("token").remove("seniorId").remove("configVersion").remove("zoneState")
            .remove("lastAppsHash").remove("lastBookHash").remove("pendingUninstall")
            .putString("pendingSections", sections.joinToString(","))
            .putBoolean("pendingMerge", sections.isNotEmpty())
            .putInt("pendingGen", pendingGen + 1)
            .apply()
        saveConfig(kept)
        // Las fotos que ya no son de nadie (las que se quedan ya tienen su nombre de este móvil)
        val keep = kept.contacts.mapNotNull { it.photo?.substringAfterLast('/') }.toSet()
        photosDir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    @Synchronized
    fun saveConfig(cfg: Config) {
        configFile.writeText(json.encodeToString(Config.serializer(), cfg))
        _config.value = cfg
    }

    /** Cambia la configuración a partir de la que hay ahora mismo (sin pisar otro cambio que llegue a la vez). */
    @Synchronized
    fun updateConfig(change: (Config) -> Config): Config = change(_config.value).also { saveConfig(it) }

    // ---- Lo cambiado en este móvil que aún no ha subido al servidor (LocalConfig) ----
    /** Las partes cambiadas (LocalConfig.CONTACTS, HOME…). */
    @Synchronized
    fun pendingSections(): Set<String> =
        prefs.getString("pendingSections", null).orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    /** Se cambió algo antes de vincularlo: al subirlo, sus contactos se juntan con los de la familia. */
    val pendingMerge: Boolean get() = prefs.getBoolean("pendingMerge", false)

    /** Cuenta los cambios: si cambia mientras se sube, lo nuevo se queda para la próxima vez. */
    val pendingGen: Int get() = prefs.getInt("pendingGen", 0)

    @Synchronized
    fun addPending(section: String) {
        val edit = prefs.edit()
            .putString("pendingSections", (pendingSections() + section).joinToString(","))
            .putInt("pendingGen", pendingGen + 1)
        if (!isPaired) edit.putBoolean("pendingMerge", true)
        edit.apply()
    }

    /** Subido lo que había hasta [gen]. */
    @Synchronized
    fun pushed(gen: Int) {
        val left = if (gen == pendingGen) emptySet() else pendingSections()
        prefs.edit().putString("pendingSections", left.joinToString(",")).putBoolean("pendingMerge", false).apply()
    }

    /** Archivo local de la foto de un contacto (descargada en la sincronización). */
    fun photoFile(photo: String?): File? =
        photo?.substringAfterLast('/')?.takeIf { it.isNotBlank() }?.let { File(photosDir, it) }?.takeIf { it.exists() }

    // ---- PIN ----
    fun checkPin(pin: String): Boolean {
        val hash = config.value.pinHash ?: return true
        val digest = MessageDigest.getInstance("SHA-256").digest("cerca:$seniorId:$pin".toByteArray())
        return digest.joinToString("") { "%02x".format(it) } == hash
    }

    // ---- Estado de zonas: "in", "out" o null (desconocido) ----
    var zoneState: String?
        get() = prefs.getString("zoneState", null)
        set(v) = prefs.edit().putString("zoneState", v).apply()

    var lastZoneName: String?
        get() = prefs.getString("lastZoneName", null)
        set(v) = prefs.edit().putString("lastZoneName", v).apply()

    // ---- Pasos manuales del asistente (no se pueden comprobar por código en Xiaomi) ----
    fun manualStepDone(key: String) = prefs.getBoolean("step_$key", false)
    fun setManualStep(key: String, done: Boolean) { prefs.edit().putBoolean("step_$key", done).apply(); bump() }

    // ---- Lista de apps enviada (para no reenviarla en cada latido) ----
    var lastAppsHash: Int
        get() = prefs.getInt("lastAppsHash", 0)
        set(v) = prefs.edit().putInt("lastAppsHash", v).apply()

    // ---- Iconos de las apps enviados a la familia (AppIcons): qué se intentó por última vez y cuándo ----
    var lastIconsKey: Int
        get() = prefs.getInt("lastIconsKey", 0)
        set(v) = prefs.edit().putInt("lastIconsKey", v).apply()
    var lastIconsAt: Long
        get() = prefs.getLong("lastIconsAt", 0)
        set(v) = prefs.edit().putLong("lastIconsAt", v).apply()

    /** Ya se ha pedido el permiso de modificar contactos (HomeActivity): no se vuelve a pedir. */
    var askedWriteContacts: Boolean
        get() = prefs.getBoolean("askedWriteContacts", false)
        set(v) = prefs.edit().putBoolean("askedWriteContacts", v).apply()

    // ---- Apps que la familia quiere desinstalar y aún no se han preguntado (Uninstaller) ----
    @Synchronized
    fun pendingUninstall(): List<String> =
        prefs.getString("pendingUninstall", null).orEmpty().split(',').filter { it.isNotBlank() }

    @Synchronized
    fun addPendingUninstall(pkg: String) {
        val list = (pendingUninstall() - pkg + pkg).takeLast(20)
        prefs.edit().putString("pendingUninstall", list.joinToString(",")).apply()
    }

    @Synchronized
    fun removePendingUninstall(pkg: String) {
        prefs.edit().putString("pendingUninstall", (pendingUninstall() - pkg).joinToString(",")).apply()
    }

    // ---- Agenda enviada a la familia (igual: solo se manda cuando cambia) ----
    var lastBookHash: Int
        get() = prefs.getInt("lastBookHash", 0)
        set(v) = prefs.edit().putInt("lastBookHash", v).apply()

    // ---- Timbre (calls/Ringer.kt) ----
    /** El timbre de Cerca puesto ahora como tono del móvil; null = el suyo de siempre. */
    var appliedRingtone: String?
        get() = prefs.getString("appliedRingtone", null)
        set(v) = prefs.edit().putString("appliedRingtone", v).apply()

    /** El tono que tenía el móvil antes de poner el de Cerca ("" = ninguno), para poder volver a él. */
    var originalRingtone: String?
        get() = prefs.getString("originalRingtone", null)
        set(v) = prefs.edit().putString("originalRingtone", v).apply()

    // ---- Llamadas repetidas de desconocidos ("dejar pasar si insiste") ----
    fun registerUnknownCall(key: String, now: Long): Boolean {
        val last = prefs.getLong("unk_$key", 0)
        prefs.edit().putLong("unk_$key", now).apply()
        return now - last < 5 * 60_000
    }

    // ---- Llamadas perdidas seguidas de un favorito ("contestar sola") ----
    // Se guardan en disco: entre una llamada y otra, Android puede cerrar la app
    private fun missedTimes(key: String, now: Long, windowMs: Long): List<Long> =
        prefs.getString("miss_$key", null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < windowMs }

    /** Llamadas perdidas de ese número en los últimos [windowMs]. */
    fun missedFavoriteCount(key: String, now: Long, windowMs: Long): Int = missedTimes(key, now, windowMs).size

    fun registerMissedFavorite(key: String, now: Long, windowMs: Long) {
        val times = (missedTimes(key, now, windowMs) + now).takeLast(10)
        prefs.edit().putString("miss_$key", times.joinToString(",")).apply()
    }

    /** Contestada, rechazada o devuelta: ya no son "seguidas sin respuesta". */
    fun clearMissedFavorite(key: String) {
        prefs.edit().remove("miss_$key").apply()
    }

    // ---- «No molestar» y «Su móvil» (device/Quiet.kt, device/DeviceGuard.kt) ----
    /** Grandpa ha puesto el «No molestar» de Android: solo entonces lo quita (si lo puso ella, se respeta). */
    var quietApplied: Boolean
        get() = prefs.getBoolean("quietApplied", false)
        set(v) = prefs.edit().putBoolean("quietApplied", v).apply()

    /** Las normas de «No molestar» que tenía el móvil antes de poner las de Grandpa (para devolverlas). */
    var savedZenPolicy: String?
        get() = prefs.getString("savedZenPolicy", null)
        set(v) = prefs.edit().putString("savedZenPolicy", v).apply()

    /** Los accesos rápidos que tenía antes de dejar solo la linterna (para devolverlos si la familia lo quita). */
    var originalQsTiles: String?
        get() = prefs.getString("originalQsTiles", null)
        set(v) = prefs.edit().putString("originalQsTiles", v).apply()

    // ---- Cola del registro de llamadas pendiente de subir ----
    private val callsFile get() = File(dir, "call-queue.json")
    private val callList = ListSerializer(CallRecord.serializer())

    @Synchronized
    fun enqueueCall(call: CallRecord) {
        val list = readCalls() + call
        callsFile.writeText(json.encodeToString(callList, list.takeLast(500)))
    }

    @Synchronized
    fun readCalls(): List<CallRecord> =
        runCatching { json.decodeFromString(callList, callsFile.readText()) }.getOrDefault(emptyList())

    @Synchronized
    fun dropCalls(count: Int) {
        val rest = readCalls().drop(count)
        if (rest.isEmpty()) callsFile.delete() else callsFile.writeText(json.encodeToString(callList, rest))
    }

    // ---- Cola de ubicaciones pendientes de subir (sin cobertura) ----
    private val fixList = ListSerializer(LocationFix.serializer())

    @Synchronized
    fun enqueue(fix: LocationFix) {
        val list = readQueue().toMutableList()
        list += fix
        queueFile.writeText(json.encodeToString(fixList, list.takeLast(2000)))
    }

    @Synchronized
    fun readQueue(): List<LocationFix> =
        runCatching { json.decodeFromString(fixList, queueFile.readText()) }.getOrDefault(emptyList())

    @Synchronized
    fun dropFromQueue(count: Int) {
        val rest = readQueue().drop(count)
        if (rest.isEmpty()) queueFile.delete() else queueFile.writeText(json.encodeToString(fixList, rest))
    }
}
