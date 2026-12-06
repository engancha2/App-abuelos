package com.estudiofenix.cerca.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Misma forma que DEFAULT_CONFIG en el servidor (server/src/db.js). */
@Serializable
data class Config(
    val contacts: List<Contact> = emptyList(),
    val sosContactId: String? = null,
    val calls: CallsConfig = CallsConfig(),
    val location: LocationConfig = LocationConfig(),
    val blockedApps: List<String> = emptyList(),   // por defecto se ven todas; la familia oculta las que quiera
    // Orden de «Aplicaciones»: paquetes y carpetas ("folder:<id>"). Lo que no esté va al final, por nombre (AppLayout)
    val appOrder: List<String> = emptyList(),
    val appFolders: List<AppFolder> = emptyList(),
    // Contactos de su agenda que no salen en «Contactos» (p. ej. los de la operadora, que a veces no se pueden
    // borrar): sus números, como Phone.matchKey
    val hiddenContacts: List<String> = emptyList(),
    val ui: UiConfig = UiConfig(),
    val pinHash: String? = null,      // solo llega al móvil de la persona mayor
    val hasPin: Boolean = false,      // solo llega a la familia (en vez del hash); el servidor lo ignora al guardar
    val alerts: AlertsConfig = AlertsConfig(),
    val device: DeviceConfig = DeviceConfig(),
    val quiet: QuietConfig = QuietConfig(),
    val sos: SosConfig = SosConfig(),
    // Su país ("ES"): lo elige el asistente de Grandpa (viene marcado el de su SIM) o la familia. Vacío = aún no
    val country: String = "",
) {
    val sosContact: Contact? get() = contacts.firstOrNull { it.id == sosContactId } ?: contacts.firstOrNull()

    fun contactForNumber(number: String?): Contact? {
        val key = Phone.matchKey(number) ?: return null
        return contacts.firstOrNull { Phone.matchKey(it.phone) == key }
    }

    fun isBlocked(number: String?): Boolean = Phone.matchKey(number)?.let { k -> calls.blockedNumbers.any { Phone.matchKey(it) == k } } == true
    fun isAllowed(number: String?): Boolean = Phone.matchKey(number)?.let { k -> calls.allowedNumbers.any { Phone.matchKey(it) == k } } == true

    companion object {
        /** Contactos del inicio, como mucho (igual que sanitizeConfig en el servidor). */
        const val MAX_CONTACTS = 12
    }
}

/** Su móvil: lo que Grandpa mantiene encendido o avisa para encender. Igual que DEFAULT_CONFIG.device en el servidor. */
@Serializable
data class DeviceConfig(
    val keepLocationOn: Boolean = true,      // si se apaga: se enciende sola (móvil preparado por cable) o aviso de un toque
    val warnNoInternet: Boolean = true,      // aviso si se queda sin Wi-Fi ni datos, o con el modo avión
    val warnNfc: Boolean = false,            // aviso si apaga el NFC (paga con el móvil)
    val volumeMax: Boolean = false,          // timbre, llamadas, avisos y alarmas al máximo y sin modo silencio (los vídeos, a su gusto)
    val brightness: Int = 0,                 // 0 = el suyo; 20–100 = brillo fijo en %
    val simpleQuickSettings: Boolean = true, // accesos rápidos: solo la linterna (móvil preparado por cable)
)

/**
 * «No molestar»: solo suenan los contactos del inicio y los números permitidos (y quien insiste, si está activado).
 * Con horario y/o a mano desde la familia. Igual que DEFAULT_CONFIG.quiet y quietActive() en el servidor.
 */
@Serializable
data class QuietConfig(
    val scheduled: Boolean = false,
    val from: String = "23:00",
    val to: String = "08:00",
    val days: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7), // 1 = lunes … 7 = domingo (el día en que empieza)
    val manual: String? = null,              // "on" | "off" a mano; null = según el horario
    val manualUntil: Long? = null,           // hasta cuándo (ms); null = hasta que lo quiten
) {
    /** Si está puesto en ese momento (hora local de este móvil). */
    fun activeAt(cal: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
        val nowMs = cal.timeInMillis
        if (manual != null && (manualUntil == null || manualUntil > nowMs)) return manual == "on"
        if (!scheduled || from == to) return false
        val start = minutes(from) ?: return false
        val end = minutes(to) ?: return false
        val cur = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        fun isoDay(c: java.util.Calendar) = (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1 // domingo = 7
        if (start < end) return cur in start until end && isoDay(cal) in days
        // Pasa la medianoche (23:00 → 08:00): cuenta el día en que empezó
        if (cur >= start) return isoDay(cal) in days
        if (cur < end) return isoDay((cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_MONTH, -1) }) in days
        return false
    }

    /** Hasta qué hora ("08:00") dura el que está puesto ahora, para enseñarlo; null si es a mano sin fin o no está puesto. */
    fun untilLabel(cal: java.util.Calendar = java.util.Calendar.getInstance()): String? {
        if (!activeAt(cal)) return null
        if (manual == "on") {
            val until = manualUntil ?: return null
            val c = java.util.Calendar.getInstance().apply { timeInMillis = until }
            return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
        }
        return to
    }

    private fun minutes(t: String): Int? {
        val (h, m) = t.split(':').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: return null
        return h * 60 + m
    }
}

@Serializable
data class Contact(
    val id: String,
    val name: String,
    val phone: String,
    val photo: String? = null,
    val whatsapp: Boolean = false,
)

/** Una carpeta de «Aplicaciones», con sus apps (paquetes) en el orden en que salen dentro. */
@Serializable
data class AppFolder(val id: String, val name: String, val apps: List<String> = emptyList())

@Serializable
data class CallsConfig(
    val filter: String = "all",           // all | silence_unknown | block_unknown
    val allowRepeated: Boolean = true,
    // Número de la llamada seguida de un favorito que se contesta sola en manos libres (con 3: dos sin respuesta
    // y la tercera se contesta sola). P. ej. se ha caído y no llega al móvil. 0 = desactivado; si no, entre 2 y 10.
    val autoAnswerOnCall: Int = 0,
    val ringtone: String = "system",   // timbre de server/src/ringtones.js; "system" = el que ya tenga el móvil
    val ringMax: Boolean = false,      // timbre siempre a todo volumen
    val blockedNumbers: List<String> = emptyList(), // no suenan nunca: se rechazan
    val allowedNumbers: List<String> = emptyList(), // suenan siempre, aunque no estén en Contactos (médico, farmacia…)
)

@Serializable
data class LocationConfig(
    val mode: String = "off",             // off | continuous | interval | zone
    val continuousSeconds: Int = 30,
    val intervalMinutes: Int = 15,
    val outsideZoneSeconds: Int = 60,
    val zones: List<Zone> = emptyList(),
    val retentionDays: Int = 7,
)

@Serializable
data class Zone(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val radius: Double,
)

@Serializable
data class UiConfig(
    val fontScale: Float = 1f,
    val highContrast: Boolean = false,
    val showDate: Boolean = true,
    val showContacts: Boolean = true,     // botón "Contactos" (agenda del móvil) en el inicio (antes de los botones)
    val showMenuButton: Boolean = true,   // rueda ⚙ del "Menú de la familia" junto al título de "Aplicaciones"
    val showSms: Boolean = false,         // botón "Mensajes" (SMS) en el inicio y "Mensaje" en cada contacto (ídem)
    // Botones del inicio, en orden: phone | contacts | apps | sms | app:<paquete>. null = sin elegir (los de siempre)
    val homeButtons: List<String>? = null,
    // Botones dentro de un contacto: call | video | chat | sms | back. null = sin elegir
    val contactButtons: List<String>? = null,
    val homeColumns: Int = 2,            // de antes (1.0.8): 1 = todos uno por fila; ahora manda homeWide
    val homeWide: List<String>? = null,  // botones del inicio que ocupan toda la fila (los demás, de dos en dos)
    val videoApp: String = "whatsapp",    // whatsapp | meet | telegram | signal | viber | app:<paquete>
    val chatApp: String = "whatsapp",     // whatsapp | telegram | signal | viber | app:<paquete>
) {
    /** Los del inicio; sin elegir, los de siempre según «Contactos» y «Mensajes» (igual que sanitizeUi del servidor). */
    val home: List<String>
        get() = homeButtons ?: buildList {
            if (showSms) add("sms")
            add("apps")
            if (showContacts) add("contacts")
            add("phone")
        }

    /** Los de dentro de un contacto, en su orden de siempre. */
    val contact: List<String>
        get() = contactButtons?.let { list -> CONTACT_BUTTONS.filter { it in list } }
            ?: buildList { add("call"); add("video"); add("chat"); if (showSms) add("sms"); add("back") }

    /** Los que ocupan toda la fila: los elegidos o, si se eligió «uno por fila» antes de poder elegirlo por botón, todos. */
    val wide: Set<String>
        get() = (homeWide ?: if (homeColumns == 1) home else emptyList()).toSet()

    companion object {
        /**
         * Cómo se reparten [keys] en filas: los anchos, solos; los demás, de dos en dos. Si en un tramo entre anchos
         * queda uno suelto, va arriba del tramo (abajo, donde mejor llega el dedo, la fila siempre llena).
         * Lo usan su inicio y la vista previa de la familia, para que se vea igual.
         */
        fun <T> homeRows(keys: List<T>, isWide: (T) -> Boolean): List<List<T>> {
            val rows = mutableListOf<List<T>>()
            var run = mutableListOf<T>()
            fun flush() {
                if (run.size % 2 == 1) { rows += listOf(run.first()); run = run.drop(1).toMutableList() }
                rows += run.chunked(2)
                run = mutableListOf()
            }
            for (k in keys) if (isWide(k)) { flush(); rows += listOf(k) } else run += k
            flush()
            return rows
        }

        val HOME_BUTTONS = listOf("phone", "contacts", "apps", "sms")
        const val MAX_HOME_BUTTONS = 6
        val CONTACT_BUTTONS = listOf("call", "video", "chat", "sms", "back")
        val VIDEO_APPS = listOf("whatsapp", "meet", "telegram", "signal", "viber")
        val CHAT_APPS = listOf("whatsapp", "telegram", "signal", "viber")
    }
}

/**
 * El botón SOS: si se ve y qué hace al mantenerlo pulsado. Siempre avisa a la familia con su ubicación; además
 * llama a emergencias ([number], o el de su país si está vacío: 112, 911…), a su contacto de emergencia o a nadie.
 */
@Serializable
data class SosConfig(
    val show: Boolean = true,
    val call: String = "emergency",      // emergency | contact | none
    val number: String = "",             // número de emergencias; vacío = el de su país
)

@Serializable
data class AlertsConfig(
    val lowBatteryPercent: Int = 15,
    val offlineHours: Int = 6,
)

// ---- Mensajes de la API ----

@Serializable
data class PairResponse(val token: String, val seniorId: Long, val name: String)

@Serializable
data class ConfigResponse(val version: Int, val seniorId: Long, val name: String, val config: Config)

/**
 * El servidor pide que se vuelva a mandar la lista de apps o la agenda cuando no la tiene
 * (móvil recién emparejado, o se borró al desemparejar).
 */
@Serializable
data class HeartbeatResponse(
    val configVersion: Int,
    val locate: Boolean = false,
    val needApps: Boolean = false,
    val needPhoneBook: Boolean = false,
    val commands: List<WsMessage> = emptyList(), // órdenes de la familia: desinstalar una app, borrar un contacto
    val missingIcons: List<String> = emptyList(), // apps de su lista cuyo icono aún no tiene el servidor
    val shareSms: Boolean = false,                // que mande sus SMS al titular (solo la APK de la web: sms/SmsForward.kt)
    val weather: Weather? = null,                 // la temperatura donde está, para su inicio (server/src/weather.js)
)

/** La temperatura donde está su móvil: [code], el tiempo (códigos WMO de Open-Meteo); [day], de día; [ts], cuándo. */
@Serializable
data class Weather(val temp: Int, val code: Int = 0, val day: Boolean = true, val ts: Long = 0)

/**
 * Columnas de «Aplicaciones» en su móvil (y en la familia, para ordenarlas viéndolas igual): pocas (12 o menos)
 * o con letra grande, de dos en dos; si no, de tres en tres. [scale] = letra del sistema × la de la familia.
 */
object AppColumns {
    fun of(count: Int, scale: Float): Int = if (count <= 12 || scale.coerceAtMost(2f) >= 1.3f) 2 else 3
}

/** El icono de una app para la familia (para ordenarlas viéndolas como en su móvil): PNG en base64. */
@Serializable
data class AppIconUpload(val pkg: String, val png: String)

/**
 * Un contacto de la agenda de Android de su móvil. Se manda a la familia para que vea a quién tiene
 * y pueda pasarlo al inicio, con foto. Solo nombre y números: ni fotos ni otros datos.
 */
@Serializable
data class BookContact(
    val name: String,
    val numbers: List<String>,
    val key: String? = null, // LOOKUP_KEY de Android: para que la familia pueda borrarlo de su agenda
    val hasPhoto: Boolean? = null, // ya tiene foto en su móvil (la foto en sí no se manda)
    val photo: String? = null, // la foto que le ha puesto la familia (/uploads/…): la añade el servidor
)

@Serializable
data class LocationFix(
    val lat: Double,
    val lng: Double,
    val accuracy: Float? = null,
    val battery: Int? = null,
    val source: String = "gps",
    val ts: Long,
)

@Serializable
data class AppEntry(
    val pkg: String,
    val label: String,
    val removable: Boolean? = null, // false = de fábrica (no se puede desinstalar); null = no se sabe (versiones viejas)
    val icon: String? = null,       // solo para la familia: hash de su icono en el servidor (null = aún no ha llegado)
)

@Serializable
data class Heartbeat(
    val fontScale: Float? = null,          // letra del sistema de su móvil (para que la familia vea sus apps en las mismas columnas)
    val battery: Int?,
    val charging: Boolean,
    val isDefaultHome: Boolean,
    val isDefaultDialer: Boolean,
    val locationPermission: String,   // always | foreground | none
    val locationEnabled: Boolean,
    val appVersion: String,
    val apps: List<AppEntry>? = null,
    val ringtoneAllowed: Boolean? = null, // false: la familia eligió timbre pero falta "Modificar ajustes del sistema"
    val contactsAllowed: Boolean? = null, // false: falta el permiso de Contactos (la familia no puede ver su agenda)
    val contactsWritable: Boolean? = null, // false: no se pueden borrar contactos de su agenda (falta el permiso)
    val phoneBook: List<BookContact>? = null, // su agenda, solo cuando ha cambiado (o el servidor la pide)
    // «Su móvil» (null = no se sabe, p. ej. sin NFC)
    val wifiEnabled: Boolean? = null,
    val mobileDataEnabled: Boolean? = null,
    val airplaneMode: Boolean? = null,
    val nfcEnabled: Boolean? = null,
    val quietActive: Boolean? = null,     // «No molestar» puesto ahora
    val dndAccess: Boolean? = null,       // tiene «Acceso a No molestar»: también silencia los avisos
    val secureSettings: Boolean? = null,  // preparado por cable: enciende la ubicación sola y simplifica los accesos rápidos
    val smsAllowed: Boolean? = null,      // la APK de la web con permiso de SMS (para mandar sus SMS al titular); null: no lo hace
    val selfUpdate: Boolean? = null,      // true = la APK de la web (la familia puede pedir «Actualizar ahora»); false = Google Play
)

/** Una llamada de su registro: la manda al acabar (o, sin conexión, más tarde). */
@Serializable
data class CallRecord(
    val number: String,                   // "" = oculto
    val direction: String,                // in | out
    val result: String,                   // answered | missed | rejected | silenced | blocked
    val reason: String? = null,           // blocked_number | unknown | quiet
    val duration: Int? = null,            // segundos, si se contestó
    val ts: Long,
)

@Serializable
data class AlertRequest(
    val type: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val zoneName: String? = null,
    val contactName: String? = null,   // auto_answer: quién llamaba
    val call: String? = null,          // sos: a quién está llamando su móvil (emergency | contact)
    val number: String? = null,        // sos: el número de emergencias al que llama
)

@Serializable
data class WsMessage(
    val type: String,
    val version: Int? = null,
    val configVersion: Int? = null,
    val ringtone: String? = null,
    val pkg: String? = null, // uninstall
    val key: String? = null, // deleteContact, setContactPhoto
    val photo: String? = null, // setContactPhoto: /uploads/… en el servidor
)

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

object Phone {
    /** Prefijos de país de dos cifras; los de una son el 1 y el 7, y el resto tienen tres (ninguno empieza como otro). */
    private val TWO_DIGIT_CODES = setOf(
        "20", "27", "30", "31", "32", "33", "34", "36", "39", "40", "41", "43", "44", "45", "46", "47", "48", "49", "51",
        "52", "53", "54", "55", "56", "57", "58", "60", "61", "62", "63", "64", "65", "66", "81", "82", "84", "86", "90",
        "91", "92", "93", "94", "95", "98",
    )

    /**
     * La clave para saber si dos teléfonos son el mismo, en cualquier país (igual que phoneKey en el servidor):
     * sin el prefijo de país (+34, 0052…) ni los ceros de delante, los últimos 9 dígitos. +34 600 11 22 33 == 600112233,
     * +502 5123 4567 == 5123 4567 (Guatemala, 8 cifras), +44 7911 123456 == 07911 123456 (Reino Unido, con su 0).
     */
    fun matchKey(number: String?): String? {
        val raw = number?.trim() ?: return null
        var digits = raw.filter { it.isDigit() }
        if (digits.length < 3) return null
        val intl = if (raw.startsWith("+")) digits else if (digits.startsWith("00")) digits.drop(2) else null
        if (intl != null) digits = intl.drop(callingCodeLength(intl))
        // El 0 de delante (el de llamar dentro del país) fuera, pero no en los números cortos (091, 016…)
        val national = if (digits.length >= 7) digits.trimStart('0') else digits
        return if (national.length < 3) null else national.takeLast(9)
    }

    /** Cuántas cifras tiene el prefijo de país al principio de [intl] (un número internacional sin el + ni el 00). */
    fun callingCodeLength(intl: String): Int = when {
        intl.isEmpty() -> 0
        intl[0] == '1' || intl[0] == '7' -> 1
        intl.take(2) in TWO_DIGIT_CODES -> 2
        else -> 3
    }

    fun dialable(number: String): String = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
}
