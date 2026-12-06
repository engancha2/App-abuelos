package com.estudiofenix.cerca.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import android.provider.ContactsContract.PhoneLookup
import android.provider.ContactsContract.RawContacts
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import com.estudiofenix.cerca.setup.DeviceChecks
import android.provider.ContactsContract.CommonDataKinds.Phone as PhoneKind

/** Agenda del móvil (los contactos de Android), para la pantalla "Contactos". */
object PhoneBook {
    data class PhoneNumber(val label: String, val number: String)

    /** [thumbnail] es la foto pequeña (para la lista) y [photo], la grande (para la ficha); las dos, content://. */
    data class Entry(
        val id: Long,
        val name: String,
        val numbers: List<PhoneNumber>,
        val thumbnail: String? = null,
        val photo: String? = null,
        val lookupKey: String? = null,
    )

    /** Quien llama, según la agenda. Solo sirve para enseñar su nombre y su foto: no cambia qué llamadas suenan. */
    data class Caller(val name: String, val photo: String?)

    fun allowed(ctx: Context) = DeviceChecks.granted(ctx, Manifest.permission.READ_CONTACTS)

    /** Una entrada por persona, ordenadas por nombre, con sus números sin repetir. Llamar fuera del hilo principal. */
    fun load(ctx: Context): List<Entry> {
        if (!allowed(ctx)) return emptyList()
        val projection = arrayOf(
            PhoneKind.CONTACT_ID, PhoneKind.DISPLAY_NAME_PRIMARY, PhoneKind.NUMBER, PhoneKind.TYPE, PhoneKind.LABEL,
            PhoneKind.PHOTO_THUMBNAIL_URI, PhoneKind.PHOTO_URI, PhoneKind.LOOKUP_KEY,
        )
        class Pending(val name: String, val thumbnail: String?, val photo: String?, val lookupKey: String?) {
            val numbers = mutableListOf<PhoneNumber>()
        }
        val byContact = LinkedHashMap<Long, Pending>()
        ctx.contentResolver.query(
            PhoneKind.CONTENT_URI, projection, null, null,
            // El número principal primero
            "${PhoneKind.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC, ${PhoneKind.IS_SUPER_PRIMARY} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.trim().orEmpty()
                val number = c.getString(2)?.trim().orEmpty()
                if (name.isEmpty() || number.isEmpty()) continue
                val label = PhoneKind.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString()
                val numbers = byContact.getOrPut(c.getLong(0)) { Pending(name, c.getString(5), c.getString(6), c.getString(7)) }.numbers
                val key = Phone.matchKey(number) ?: number
                if (numbers.none { (Phone.matchKey(it.number) ?: it.number) == key }) numbers += PhoneNumber(label, number)
            }
        }
        return byContact.map { (id, p) -> Entry(id, p.name, p.numbers, p.thumbnail, p.photo, p.lookupKey) }
    }

    /**
     * La agenda tal y como se le manda a la familia: nombre y números, sin fotos. Con un tope por si alguien
     * tiene miles de contactos (el servidor acepta hasta 2000). Llamar fuera del hilo principal.
     */
    fun forFamily(ctx: Context): List<BookContact> =
        load(ctx).take(2000).map { e ->
            BookContact(
                e.name.take(60), e.numbers.take(5).map { it.number.take(30) }, e.lookupKey,
                hasPhoto = (e.thumbnail ?: e.photo) != null,
            )
        }

    fun writable(ctx: Context) = DeviceChecks.granted(ctx, Manifest.permission.WRITE_CONTACTS)

    /**
     * Guarda un contacto nuevo (lo añade la persona mayor desde «Contactos») y devuelve su id, o null si no se ha
     * podido. Va a la cuenta de Google donde ya tiene la agenda, para que no se pierda si cambia de móvil; si no
     * tiene ninguna, al propio móvil. Llamar fuera del hilo principal.
     */
    fun add(ctx: Context, name: String, number: String): Long? {
        if (!writable(ctx)) {
            Log.w("PhoneBook", "Sin permiso para guardar contactos")
            return null
        }
        val cr = ctx.contentResolver
        return runCatching {
            val account = googleAccount(ctx)
            val ops = arrayListOf(
                ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                    .withValue(RawContacts.ACCOUNT_TYPE, account?.let { "com.google" })
                    .withValue(RawContacts.ACCOUNT_NAME, account)
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, name)
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, PhoneKind.CONTENT_ITEM_TYPE)
                    .withValue(PhoneKind.NUMBER, number)
                    .withValue(PhoneKind.TYPE, PhoneKind.TYPE_MOBILE)
                    .build(),
            )
            val raw = ContentUris.parseId(requireNotNull(cr.applyBatch(ContactsContract.AUTHORITY, ops)[0].uri))
            // El contacto que ve la agenda (junta los de varias cuentas)
            cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID), "${RawContacts._ID} = ?", arrayOf(raw.toString()), null)
                ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.onFailure { Log.w("PhoneBook", "No se pudo guardar el contacto: ${it.message}") }.getOrNull()
    }

    /** La cuenta de Google con más contactos en este móvil (la que usa su agenda), o null si no hay. */
    private fun googleAccount(ctx: Context): String? {
        val counts = HashMap<String, Int>()
        ctx.contentResolver.query(
            RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_NAME),
            "${RawContacts.ACCOUNT_TYPE} = ? AND ${RawContacts.DELETED} = 0", arrayOf("com.google"), null,
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { counts[it] = (counts[it] ?: 0) + 1 } }
        return counts.maxByOrNull { it.value }?.key
    }

    /**
     * Borra de la agenda el contacto con esa clave (LOOKUP_KEY): lo pide la familia. Si la agenda está
     * sincronizada con Google, también se borra allí. Devuelve si se ha borrado. Llamar fuera del hilo principal.
     */
    fun delete(ctx: Context, lookupKey: String): Boolean {
        if (!writable(ctx)) {
            Log.w("PhoneBook", "Sin permiso para borrar contactos")
            return false
        }
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey)
            ctx.contentResolver.delete(uri, null, null) > 0
        }.onFailure { Log.w("PhoneBook", "No se pudo borrar el contacto: ${it.message}") }.getOrDefault(false)
    }

    /** Cuentas de apps de mensajería: sus contactos los escribe esa app y no guardan fotos nuestras. */
    private val MESSENGER_ACCOUNTS = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.viber.voip",
        "com.facebook.messenger", "com.facebook.orca", "com.skype.contacts.sync", "com.google.android.apps.tachyon",
    )

    /**
     * Pone [jpeg] como foto del contacto con esa clave (la elige la familia). Se guarda en el contacto de
     * Android, así sale en «Contactos» y al llamar; si la agenda está sincronizada con Google, también allí.
     * Llamar fuera del hilo principal.
     */
    fun setPhoto(ctx: Context, lookupKey: String, jpeg: ByteArray): Boolean {
        if (!writable(ctx)) {
            Log.w("PhoneBook", "Sin permiso para cambiar la foto del contacto")
            return false
        }
        val cr = ctx.contentResolver
        return runCatching {
            val contact = ContactsContract.Contacts.lookupContact(
                cr, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey),
            ) ?: return false
            // Un contacto puede juntar varios (Google, WhatsApp…): la foto va en el de Google o en el del móvil
            val raws = mutableListOf<Pair<Long, String?>>()
            cr.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(ContentUris.parseId(contact).toString()), null,
            )?.use { c -> while (c.moveToNext()) raws += c.getLong(0) to c.getString(1) }
            val raw = raws.firstOrNull { it.second == "com.google" } ?: raws.firstOrNull { it.second !in MESSENGER_ACCOUNTS }
                ?: return false
            val photoUri = Uri.withAppendedPath(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw.first),
                ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY,
            )
            cr.openAssetFileDescriptor(photoUri, "rw")?.use { fd -> fd.createOutputStream().use { it.write(jpeg) } } ?: return false
            true
        }.onFailure { Log.w("PhoneBook", "No se pudo poner la foto: ${it.message}") }.getOrDefault(false)
    }

    /**
     * Busca un número en la agenda igual que el teléfono de Android (con o sin prefijo, con espacios…).
     * Llamar fuera del hilo principal. Sin permiso de contactos, null.
     */
    fun lookup(ctx: Context, number: String?): Caller? {
        if (number.isNullOrBlank() || !allowed(ctx)) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val projection = arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI, PhoneLookup.PHOTO_THUMBNAIL_URI)
        return runCatching {
            ctx.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val name = c.getString(0)?.trim().orEmpty()
                if (name.isEmpty()) null else Caller(name, c.getString(1) ?: c.getString(2))
            }
        }.getOrNull()
    }
}
