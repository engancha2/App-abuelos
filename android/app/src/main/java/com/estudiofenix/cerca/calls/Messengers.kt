package com.estudiofenix.cerca.calls

import android.accounts.AccountManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import android.widget.Toast
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.Apps
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.data.PhoneBook

/**
 * Videollamadas y chats con la app que elija la familia (WhatsApp, Google Meet, Telegram, Signal, Viber u otra).
 *
 * Ninguna tiene una forma oficial de empezar una videollamada desde otra app, pero casi todas apuntan en la agenda
 * de Android, para cada contacto que la usa, filas como «Videollamada» o «Mensaje» (las que salen en la ficha de
 * Contactos). Abrir esa fila con su app hace eso directamente. Solo existen si el contacto está en la agenda del
 * móvil; si no, se abre el chat (y la videollamada es la cámara de arriba) o, como mucho, la app.
 *
 * Con cualquier otra app («app:<paquete>»: WeChat, LINE, imo, Botim, Threema…) se buscan igual las filas que haya
 * apuntado en la agenda, reconociéndolas por su cuenta de Android (la que crea la app), así que funciona también con
 * apps nuevas. Las que no apuntan nada (WeChat, Messenger, LINE…) solo se pueden abrir.
 */
object Messengers {
    /**
     * [token]: lo que llevan sus filas de la agenda en el tipo (MIMETYPE). [video]/[chat]: cómo reconocer cada fila.
     * [chatLink]: enlace para abrir el chat con un número internacional (solo cifras, sin el +).
     */
    class App(
        val key: String,
        val name: String,
        val packages: List<String>,
        val token: String,
        val video: (String) -> Boolean,
        val chat: (String) -> Boolean,
        val chatLink: ((String) -> Uri)? = null,
    )

    private fun hasVideo(mime: String) = "video" in mime
    private fun isMessage(mime: String) =
        ("profile" in mime || "message" in mime || "chat" in mime || mime.endsWith(".contact")) && "call" !in mime && "video" !in mime

    val ALL = listOf(
        App("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b"), "whatsapp", ::hasVideo, ::isMessage,
            chatLink = { Uri.parse("https://wa.me/$it") }),
        // La de Android: Google Meet (antes Duo). Su fila «.phone» es la videollamada y «.phone.audio» la de voz
        App("meet", "Google Meet", listOf("com.google.android.apps.tachyon"), "tachyon",
            video = { it.endsWith(".phone") || hasVideo(it) }, chat = { false }),
        App("telegram", "Telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web"), "telegram", ::hasVideo, ::isMessage,
            chatLink = { Uri.parse("tg://resolve?phone=$it") }),
        App("signal", "Signal", listOf("org.thoughtcrime.securesms"), "thoughtcrime", ::hasVideo, ::isMessage,
            chatLink = { Uri.parse("https://signal.me/#p/+$it") }),
        App("viber", "Viber", listOf("com.viber.voip"), "viber", ::hasVideo, ::isMessage,
            chatLink = { Uri.parse("viber://chat?number=%2B$it") }),
    )

    /** La app de [key]: una de [ALL] u «app:<paquete>» (otra cualquiera de su móvil). */
    fun app(ctx: Context, key: String): App? {
        ALL.firstOrNull { it.key == key }?.let { return it }
        val pkg = key.removePrefix("app:").takeIf { key.startsWith("app:") } ?: return null
        return App(key, Apps.label(ctx, pkg) ?: pkg, listOf(pkg), pkg, ::hasVideo, ::isMessage)
    }

    /** Qué hay para un contacto: la app instalada ([pkg]) y sus filas de la agenda (null si no está en ella). */
    class Target(val app: App, val pkg: String, val videoRow: Pair<Uri, String>?, val chatRow: Pair<Uri, String>?)

    /** null si la app no está instalada. Lee la agenda: llamar fuera del hilo principal. */
    fun target(ctx: Context, key: String, numbers: List<String>): Target? {
        val app = app(ctx, key) ?: return null
        val pkg = app.packages.firstOrNull { Apps.installed(ctx, it) } ?: return null
        val rows = if (PhoneBook.allowed(ctx)) rows(ctx, app, numbers) else emptyList()
        return Target(
            app, pkg,
            videoRow = rows.firstOrNull { app.video(it.second) },
            chatRow = rows.firstOrNull { app.chat(it.second) },
        )
    }

    /** Los tipos de cuenta de Android que crea esa app: sus filas en la agenda son de una cuenta de ese tipo. */
    private fun accountTypes(ctx: Context, packages: List<String>): Set<String> = runCatching {
        AccountManager.get(ctx).authenticatorTypes.filter { it.packageName in packages }.map { it.type }.toSet()
    }.getOrDefault(emptySet())

    /**
     * Sus filas en la agenda para esos números: las del mismo contacto que sean de la app (por su tipo, o por su
     * cuenta de Android) y, en WhatsApp, también por su identificador.
     */
    private fun rows(ctx: Context, app: App, numbers: List<String>): List<Pair<Uri, String>> = runCatching {
        val keys = numbers.mapNotNull(Phone::matchKey).toSet()
        if (keys.isEmpty()) return emptyList()
        val contactIds = numbers.flatMap { contactIdsFor(ctx, it) }.toSet()
        val out = mutableListOf<Pair<Uri, String>>()
        // Todas las filas de ese contacto que sean de una cuenta de la app (así sirve para cualquier app)
        val types = accountTypes(ctx, app.packages)
        if (types.isNotEmpty() && contactIds.isNotEmpty()) ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.ACCOUNT_TYPE_AND_DATA_SET),
            "${ContactsContract.Data.CONTACT_ID} IN (${contactIds.joinToString(",")})", null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(1) ?: continue
                val account = c.getString(2)?.substringBefore('/') ?: continue
                if (account in types) out += ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, c.getLong(0)) to mime
            }
        }
        ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.CONTACT_ID, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.MIMETYPE} LIKE ?", arrayOf("%${app.token}%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(1) ?: continue
                // WhatsApp guarda su identificador en DATA1: "34600112233@s.whatsapp.net"
                val byId = Phone.matchKey(c.getString(3)?.substringBefore('@')) in keys
                if (c.getLong(2) in contactIds || byId) {
                    out += ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, c.getLong(0)) to mime
                }
            }
        }
        out.distinctBy { it.first }
    }.getOrDefault(emptyList())

    private fun contactIdsFor(ctx: Context, number: String): List<Long> = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }.orEmpty()
    }.getOrDefault(emptyList())

    private fun open(ctx: Context, row: Pair<Uri, String>, pkg: String): Boolean = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(row.first, row.second).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /** Empieza la videollamada; si no se puede, abre el chat y explica dónde está la cámara (o, como mucho, la app). */
    fun videoCall(ctx: Context, t: Target, number: String) {
        if (t.videoRow != null && open(ctx, t.videoRow, t.pkg)) return
        if (t.app.key == "meet" && meetCall(ctx, t.pkg, number)) return
        if (openChat(ctx, t, number)) {
            Toast.makeText(ctx, ctx.getString(R.string.messengers_video_hint), Toast.LENGTH_LONG).show()
        } else if (!Apps.launch(ctx, t.pkg)) {
            Toast.makeText(ctx, ctx.getString(R.string.messengers_open_failed, t.app.name), Toast.LENGTH_LONG).show()
        }
    }

    /** Google Meet acepta que otra app le pida una llamada a un número (lo usa la app de Teléfono de Google). */
    private fun meetCall(ctx: Context, pkg: String, number: String): Boolean = runCatching {
        ctx.startActivity(
            Intent("com.google.android.apps.tachyon.action.CALL", Uri.parse("tel:${Phone.dialable(number)}"))
                .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    /** Abre el chat con ese número, para escribirle. */
    fun openChat(ctx: Context, t: Target, number: String): Boolean {
        if (t.chatRow != null && open(ctx, t.chatRow, t.pkg)) return true
        val link = t.app.chatLink ?: return false
        return runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, link(international(ctx, number))).setPackage(t.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    /**
     * El número con su prefijo de país, solo cifras ("34600112233"). Si se guardó sin prefijo, se pone el del país
     * de su tarjeta SIM (sin el 0 de delante que se marca dentro del país, salvo en Italia, que lo conserva).
     */
    fun international(ctx: Context, number: String): String {
        val n = number.trim()
        val digits = n.filter { it.isDigit() }
        if (n.startsWith("+")) return digits
        if (n.startsWith("00")) return digits.drop(2)
        val iso = runCatching { ctx.getSystemService(TelephonyManager::class.java)?.simCountryIso?.lowercase() }.getOrNull()
        val code = COUNTRY_CODES[iso ?: ""] ?: "34"
        val national = if (iso != "it" && digits.startsWith("0")) digits.drop(1) else digits
        return code + national
    }

    // Los países más probables (Europa y América); los demás, como España
    private val COUNTRY_CODES = mapOf(
        "es" to "34", "pt" to "351", "fr" to "33", "it" to "39", "de" to "49", "gb" to "44", "ie" to "353",
        "nl" to "31", "be" to "32", "ch" to "41", "at" to "43", "ad" to "376", "us" to "1", "ca" to "1",
        "mx" to "52", "ar" to "54", "co" to "57", "cl" to "56", "pe" to "51", "ve" to "58", "ec" to "593",
        "uy" to "598", "py" to "595", "bo" to "591", "do" to "1", "cu" to "53", "br" to "55", "ma" to "212",
        "ro" to "40", "pl" to "48",
    )
}
