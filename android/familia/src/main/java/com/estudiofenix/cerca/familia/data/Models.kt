package com.estudiofenix.cerca.familia.data

import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.BookContact
import com.estudiofenix.cerca.data.Config
import kotlinx.serialization.Serializable

// Respuestas de la API de la familia (server/src/server.js). La configuración en sí es la de :core.

@Serializable
data class Meta(val allowRegistration: Boolean = true)

@Serializable
data class TokenResponse(val token: String)

@Serializable
data class User(val id: Long, val email: String, val name: String)

/** Lo que el móvil del mayor cuenta en cada latido. */
@Serializable
data class DeviceStatus(
    val battery: Int? = null,
    val charging: Boolean = false,
    val isDefaultHome: Boolean = true,
    val isDefaultDialer: Boolean = true,
    val locationPermission: String? = null,   // always | foreground | none
    val locationEnabled: Boolean = true,
    val appVersion: String = "",
    val ringtoneAllowed: Boolean? = null,     // false: falta "Modificar ajustes del sistema" para poner el timbre
    val contactsAllowed: Boolean? = null,     // false: falta el permiso de Contactos (no llega su agenda)
    val contactsWritable: Boolean? = null,    // false: no se pueden borrar contactos de su agenda
    // «Su móvil» (null = versión vieja de Grandpa, o sin NFC)
    val wifiEnabled: Boolean? = null,
    val mobileDataEnabled: Boolean? = null,
    val airplaneMode: Boolean? = null,
    val nfcEnabled: Boolean? = null,
    val quietActive: Boolean? = null,         // «No molestar» puesto ahora
    val dndAccess: Boolean? = null,           // false: los avisos (WhatsApp…) siguen sonando con «No molestar»
    val secureSettings: Boolean? = null,      // preparado por cable: enciende la ubicación sola
    val fontScale: Float? = null,             // letra del sistema de su móvil (columnas de sus apps)
    val selfUpdate: Boolean? = null,          // true = Grandpa de la web (se puede «Actualizar ahora»); false = Google Play
    val ts: Long? = null,
)

/** Una llamada de su registro, con quién es (si se sabe) y pistas de spam (server.js: GET /calls). */
@Serializable
data class CallLogEntry(
    val id: Long,
    val number: String,                       // "" = oculto
    val name: String? = null,
    val known: String? = null,                // family | phonebook | null
    val direction: String = "in",             // in | out
    val result: String,                       // answered | missed | rejected | silenced | blocked
    val reason: String? = null,               // blocked_number | unknown | quiet
    val duration: Int? = null,
    val ts: Long,
    val list: String? = null,                 // blocked | allowed | null
    val hints: List<String> = emptyList(),
    val suspect: Boolean = false,
)

@Serializable
data class NumbersResponse(val blockedNumbers: List<String> = emptyList(), val allowedNumbers: List<String> = emptyList())

@Serializable
data class QuietResponse(val quiet: com.estudiofenix.cerca.data.QuietConfig = com.estudiofenix.cerca.data.QuietConfig())

/** Un timbre de la biblioteca (server/src/ringtones.js). "system" = el que ya tenga su móvil. */
@Serializable
data class Ringtone(val id: String, val name: String, val description: String = "")

@Serializable
data class DeviceInfo(val model: String? = null, val android: String? = null)

@Serializable
data class LocationPoint(
    val lat: Double,
    val lng: Double,
    val accuracy: Double? = null,
    val battery: Int? = null,
    val source: String? = null,
    val ts: Long,
)

/** Sus SMS para el titular (server/src/sms.js). [allowed]: su móvil tiene la APK de la web con permiso; null = no lo sabe. */
@Serializable
data class SmsInfo(
    val share: Boolean = false,
    val allowed: Boolean? = null,
    val messages: List<SmsMessage> = emptyList(),
)

@Serializable
data class SmsMessage(val id: Long, val sender: String, val body: String, val ts: Long)

/**
 * Un trayecto: de un sitio donde se quedó un rato a otro (los parte el servidor, server/src/trips.js).
 * [from] y [to] son la zona de la que sale y a la que llega, si alguna; [path], su camino como [lat, lng].
 */
@Serializable
data class Trip(
    val start: Long,
    val end: Long,
    val distance: Int,
    val from: String? = null,
    val to: String? = null,
    val ongoing: Boolean = false,
    val path: List<List<Double>> = emptyList(),
)

/**
 * El plan de una persona (server/src/billing.js):
 * - trial: mes gratis ([trialEndsAt] null = aún no ha empezado: empieza al emparejar su móvil)
 * - premium: suscripción pagada (por cualquiera de la familia) hasta [premiumUntil]
 * - free: se acabó el mes gratis y no hay suscripción: lo de pago no le llega a su móvil
 */
@Serializable
data class Plan(
    val status: String = "premium",
    val premium: Boolean = true,
    val billingEnabled: Boolean = false,
    val trialEndsAt: Long? = null,
    val trialDaysLeft: Int? = null,
    val premiumUntil: Long? = null,
    val autoRenew: Boolean = false,
) {
    val isTrial: Boolean get() = billingEnabled && status == "trial"
    val isFree: Boolean get() = billingEnabled && status == "free"
    val isPaid: Boolean get() = billingEnabled && status == "premium"
}

/** Respuesta al mandar una compra: pending = pago aún sin completar (p. ej. en efectivo en una tienda). */
@Serializable
data class SubscriptionResponse(val pending: Boolean = false, val plan: Plan = Plan())

/** Una persona mayor en la lista de inicio. */
@Serializable
data class SeniorSummary(
    val id: Long,
    val name: String,
    val role: String = "member",              // owner = quien lo creó
    val paired: Boolean = false,
    val online: Boolean = false,              // con la conexión en vivo abierta ahora mismo
    val pushReady: Boolean = false,           // se le puede despertar al instante por Firebase
    val lastSeen: Long? = null,
    val status: DeviceStatus? = null,
    val device: DeviceInfo? = null,
    val lastLocation: LocationPoint? = null,
    val pendingAlerts: Int = 0,
    val plan: Plan = Plan(),
)

@Serializable
data class Member(val id: Long, val email: String, val name: String, val role: String = "member")

/** Todo lo de una persona mayor: lo del resumen más su configuración, sus apps y su familia. */
@Serializable
data class SeniorDetail(
    val id: Long,
    val name: String,
    val role: String = "member",
    val paired: Boolean = false,
    val online: Boolean = false,
    val pushReady: Boolean = false,
    val lastSeen: Long? = null,
    val status: DeviceStatus? = null,
    val device: DeviceInfo? = null,
    val lastLocation: LocationPoint? = null,
    val pendingAlerts: Int = 0,
    val config: Config = Config(),
    val configVersion: Int = 1,
    val apps: List<AppEntry> = emptyList(),   // las apps instaladas en su móvil
    val phoneBook: List<BookContact>? = null, // la agenda de su móvil; null = aún no ha llegado
    val phoneBookAt: Long? = null,
    val members: List<Member> = emptyList(),
    val pairCode: String? = null,
    val pairExpires: Long? = null,
    val plan: Plan = Plan(),
    val billingRef: String? = null,           // quién compra, para Google Play (obfuscatedAccountId)
    val appLatest: String? = null,            // la última Grandpa de la web, para ver si la de su móvil está al día
) {
    val isOwner: Boolean get() = role == "owner"
    /** Le llegan los cambios en segundos (conexión en vivo o Firebase). */
    val reachable: Boolean get() = online || pushReady
}

@Serializable
data class Alert(
    val id: Long,
    val type: String,          // sos | zone_exit | zone_enter | low_battery | offline | setup_problem | auto_answer
    val message: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val ts: Long,
    val acknowledged: Int = 0, // SQLite: 0 / 1
) {
    val seen: Boolean get() = acknowledged != 0
}

@Serializable
data class PairCode(val code: String, val expires: Long)

@Serializable
data class LocateResponse(
    val live: Boolean = false,
    val pushed: Boolean = false,
    val needsUpdate: Boolean = false, // órdenes: su móvil tiene una versión vieja y la hará al actualizarse
)

@Serializable
data class IdResponse(val id: Long)

@Serializable
data class VersionResponse(val version: Int = 0)

@Serializable
data class PhotoResponse(val photo: String)

@Serializable
data class DeleteResponse(val removedSeniors: Int = 0, val cancelSubscription: Boolean = false)
