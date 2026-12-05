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
    // borrar): sus números, como Phone.matchKey (los 9 últimos dígitos)
    val hiddenContacts: List<String> = emptyList(),
    val ui: UiConfig = UiConfig(),
    val pinHash: String? = null,      // solo llega al móvil de la persona mayor
    val hasPin: Boolean = false,      // solo llega a la familia (en vez del hash); el servidor lo ignora al guardar
    val alerts: AlertsConfig = AlertsConfig(),
) {
    val sosContact: Contact? get() = contacts.firstOrNull { it.id == sosContactId } ?: contacts.firstOrNull()

    fun contactForNumber(number: String?): Contact? {
        val key = Phone.matchKey(number) ?: return null
        return contacts.firstOrNull { Phone.matchKey(it.phone) == key }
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
    val showContacts: Boolean = true,     // botón "Contactos" (agenda del móvil) en el inicio
    val showMenuButton: Boolean = true,   // rueda ⚙ del "Menú de la familia" junto al título de "Aplicaciones"
    val showSms: Boolean = false,         // botón "Mensajes" (SMS) en el inicio y "Mensaje" en cada contacto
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
)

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
)

@Serializable
data class Heartbeat(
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
)

@Serializable
data class AlertRequest(
    val type: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val zoneName: String? = null,
    val contactName: String? = null,   // auto_answer: quién llamaba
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
    /** Compara por los últimos 9 dígitos: +34 600 11 22 33 == 600112233. */
    fun matchKey(number: String?): String? {
        val digits = number?.filter { it.isDigit() } ?: return null
        if (digits.length < 3) return null
        return digits.takeLast(9)
    }

    fun dialable(number: String): String = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
}
