package com.estudiofenix.cerca.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import com.estudiofenix.cerca.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Favoritos = los contactos grandes del inicio (Config.contacts). Se cambian en el propio móvil (desde su agenda o
 * desde el menú de la familia → «Contactos del inicio») y, si está vinculado, también los ve y cambia la familia:
 * LocalConfig los sube.
 */
object Favorites {
    /** Las fotos elegidas en este móvil, antes de subirlas: «local-…jpg» en Store.photosDir. */
    const val LOCAL_PREFIX = "local-"

    fun isFavorite(cfg: Config, number: String): Boolean = cfg.contactForNumber(number) != null

    /** Añade o quita un favorito desde su agenda. Devuelve el mensaje de error, o null si ha ido bien. */
    fun set(ctx: Context, name: String, number: String, favorite: Boolean): String? {
        if (!favorite) {
            Store.config.value.contactForNumber(number)?.let { remove(ctx, it.id) }
            return null
        }
        return if (add(ctx, name, number) == null) ctx.getString(R.string.favorites_full, Config.MAX_CONTACTS) else null
    }

    /** Lo añade al final (o, si ya estaba ese número, nada). Devuelve su id; null si ya hay [Config.MAX_CONTACTS]. */
    fun add(ctx: Context, name: String, phone: String): String? {
        Store.config.value.contactForNumber(phone)?.let { return it.id }
        if (Store.config.value.contacts.size >= Config.MAX_CONTACTS) return null
        val contact = Contact(id = newId(), name = name.trim().take(40).ifEmpty { phone }, phone = cleanNumber(phone))
        LocalConfig.edit(ctx, LocalConfig.CONTACTS) { it.copy(contacts = (it.contacts + contact).take(Config.MAX_CONTACTS)) }
        return contact.id
    }

    /** Cambia uno (nombre, número, WhatsApp…). */
    fun update(ctx: Context, id: String, change: (Contact) -> Contact) {
        LocalConfig.edit(ctx, LocalConfig.CONTACTS) { cfg -> cfg.copy(contacts = cfg.contacts.map { if (it.id == id) change(it) else it }) }
    }

    /** Lo quita del inicio (de su agenda no). Si era su contacto de emergencia, pasa a serlo el primero. */
    fun remove(ctx: Context, id: String) {
        var gone: Contact? = null
        LocalConfig.edit(ctx, LocalConfig.CONTACTS) { cfg ->
            gone = cfg.contacts.firstOrNull { it.id == id }
            val rest = cfg.contacts.filter { it.id != id }
            cfg.copy(contacts = rest, sosContactId = cfg.sosContactId.takeIf { it != id } ?: rest.firstOrNull()?.id)
        }
        deleteIfLocal(gone?.photo)
    }

    /** Lo sube (−1) o lo baja (+1) un puesto. */
    fun move(ctx: Context, id: String, delta: Int) {
        LocalConfig.edit(ctx, LocalConfig.CONTACTS) { cfg ->
            cfg.copy(contacts = cfg.contacts.moved(cfg.contacts.indexOfFirst { it.id == id }, delta))
        }
    }

    /**
     * Le pone la foto de [uri] (de su galería). Se guarda ya reducida (unos 100 KB) y girada como se ve; vinculado,
     * LocalConfig la sube. Devuelve false si no se ha podido leer.
     */
    suspend fun setPhoto(ctx: Context, id: String, uri: Uri): Boolean {
        val file = File(Store.photosDir, "$LOCAL_PREFIX${newId()}.jpg")
        val saved = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val shortSide = min(info.size.width, info.size.height)
                    if (shortSide > PHOTO_SIDE) {
                        val scale = PHOTO_SIDE.toFloat() / shortSide
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                }
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                bitmap.recycle()
            }.onFailure { Log.w("Favorites", "Foto no válida: ${it.message}"); file.delete() }.isSuccess
        }
        if (!saved) return false
        var old: String? = null
        update(ctx, id) { old = it.photo; it.copy(photo = LocalConfig.localPhoto(file)) }
        deleteIfLocal(old)
        return true
    }

    /** Le quita la foto (sale la de su agenda, si la tiene, o su inicial). */
    fun removePhoto(ctx: Context, id: String) {
        var old: String? = null
        update(ctx, id) { old = it.photo; it.copy(photo = null) }
        deleteIfLocal(old)
    }

    /** Las fotos del servidor las borra la próxima sincronización; las de aquí, ya. */
    private fun deleteIfLocal(photo: String?) {
        if (LocalConfig.isLocalPhoto(photo)) Store.photoFile(photo)?.delete()
    }

    /** Solo lo que se puede marcar: cifras, +, * y #. */
    fun cleanNumber(number: String): String = number.filter { it.isDigit() || it in "+*#" }.take(30)

    private const val PHOTO_SIDE = 720
    private val ID_CHARS = ('a'..'z') + ('0'..'9')
    private fun newId(): String = (1..10).map { ID_CHARS.random() }.joinToString("")
}
