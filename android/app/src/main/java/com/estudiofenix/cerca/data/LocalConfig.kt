package com.estudiofenix.cerca.data

import android.content.Context
import android.util.Log
import com.estudiofenix.cerca.CercaApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Lo que se cambia en el propio móvil (menú de la familia → «Personalizar»): contactos del inicio con foto, botones
 * del inicio, SOS, letra y colores, botones de dentro de un contacto y su país. Para quien usa Grandpa sin familia que
 * se lo configure.
 *
 * - Sin vincular, se queda en el móvil (Store) y ya está.
 * - Vinculado, se guarda aquí al momento y se sube al servidor (enseguida o, sin conexión, en cuanto la haya). La
 *   familia lo ve y lo puede seguir cambiando desde su app: lo último que se guarda, manda.
 * - Al vincular un móvil ya personalizado, lo cambiado aquí se sube antes de traer la configuración de la familia y
 *   manda en esas mismas partes; sus contactos se juntan con los que ya tuviera la familia, sin repetir números
 *   (servidor: applyDeviceSections). Lo que no se ha tocado aquí se queda como lo tenga la familia.
 *
 * Solo se sube lo que se ha tocado (por partes): así un cambio de letra en el móvil no deshace los botones que acaba
 * de poner la familia.
 */
object LocalConfig {
    private const val TAG = "LocalConfig"

    const val CONTACTS = "contacts"               // contactos del inicio (y a quién llama el SOS)
    const val HOME = "home"                       // botones del inicio: cuáles, en qué orden y su tamaño
    const val TEXT = "text"                       // tamaño de letra y alto contraste
    const val CONTACT_BUTTONS = "contactButtons"  // botones de dentro de un contacto y apps de videollamada y mensajes
    const val SOS = "sos"                         // botón SOS (y a quién llama)
    const val COUNTRY = "country"

    /** Los campos de `ui` de cada parte (los mismos que acepta el servidor: DEVICE_UI_FIELDS). */
    private val UI_FIELDS = mapOf(
        HOME to listOf("homeButtons", "homeWide"),
        TEXT to listOf("fontScale", "highContrast"),
        CONTACT_BUTTONS to listOf("contactButtons", "videoApp", "chatApp"),
    )

    /** Las fotos puestas en este móvil y aún sin subir: «/local/<archivo>» en Store.photosDir. */
    private const val LOCAL_PHOTO = "/local/"
    fun isLocalPhoto(photo: String?) = photo?.startsWith(LOCAL_PHOTO) == true
    fun localPhoto(file: File) = LOCAL_PHOTO + file.name

    private var pushJob: Job? = null

    /** Cambia [section] en este móvil. Vinculado, la sube (unos segundos después del último toque). */
    fun edit(ctx: Context, section: String, change: (Config) -> Config) {
        Store.updateConfig(change)
        Store.addPending(section)
        if (!Store.isPaired) return
        val app = ctx.applicationContext
        // Varios toques seguidos (subir un botón tres puestos): se sube una vez. Con WorkManager: sin conexión, en
        // cuanto vuelva
        synchronized(this) {
            pushJob?.cancel()
            pushJob = CercaApp.scope.launch {
                delay(1500)
                Sync.runOnce(app)
            }
        }
    }

    /**
     * Sube lo cambiado aquí (lo llama Sync antes del latido). Primero las fotos nuevas: el servidor solo guarda en
     * los contactos las fotos que tiene él. Si algo falla, lanza la excepción y todo se queda para la próxima vez.
     */
    suspend fun push() {
        val sections = Store.pendingSections()
        if (sections.isEmpty()) return
        val gen = Store.pendingGen
        val merge = Store.pendingMerge
        if (CONTACTS in sections) uploadPhotos()
        val cfg = Store.config.value
        val fields = sections.flatMap { UI_FIELDS[it].orEmpty() }.toSet()
        val body = buildJsonObject {
            put("merge", merge)
            put("sections", buildJsonObject {
                if (CONTACTS in sections) {
                    put("contacts", json.encodeToJsonElement(ListSerializer(Contact.serializer()), cfg.contacts))
                }
                if (CONTACTS in sections || SOS in sections) put("sosContactId", cfg.sosContactId?.let(::JsonPrimitive) ?: JsonNull)
                if (fields.isNotEmpty()) {
                    val ui = json.encodeToJsonElement(UiConfig.serializer(), cfg.ui).jsonObject
                    put("ui", JsonObject(ui.filterKeys { it in fields }))
                }
                if (SOS in sections) put("sos", json.encodeToJsonElement(SosConfig.serializer(), cfg.sos))
                if (COUNTRY in sections) put("country", cfg.country)
            })
        }
        Api.pushConfig(body.toString())
        Store.pushed(gen)
        Log.i(TAG, "Subido lo cambiado en el móvil: ${sections.joinToString()}${if (merge) " (al vincular)" else ""}")
    }

    /** Las fotos puestas aquí pasan al servidor; el archivo se queda con su nombre de allí (no se vuelve a bajar). */
    private suspend fun uploadPhotos() {
        for (c in Store.config.value.contacts) {
            val photo = c.photo?.takeIf(::isLocalPhoto) ?: continue
            val file = Store.photoFile(photo)
            val uploaded = file?.let { Api.uploadPhoto(it) }
            if (file != null && uploaded != null) file.renameTo(File(Store.photosDir, uploaded.substringAfterLast('/')))
            Store.updateConfig { cfg ->
                cfg.copy(contacts = cfg.contacts.map { if (it.id == c.id && it.photo == photo) it.copy(photo = uploaded) else it })
            }
        }
    }

    /**
     * Al desvincular (Store.unpair), lo que se ve en el inicio se queda: contactos con sus fotos, botones, SOS, letra y
     * colores, botones de un contacto, su país y el orden y las carpetas de «Aplicaciones». Lo demás (ubicación,
     * filtro de llamadas, «No molestar», apps ocultas, PIN de la familia…) vuelve a lo de siempre: sin familia, nadie
     * podría cambiarlo, y el PIN ya no se podría comprobar.
     *
     * Las fotos del servidor pasan a ser de este móvil («/local/…»): si se vuelve a vincular, se suben de nuevo.
     * Devuelve también las partes que no son las de siempre, para subirlas (juntándolas) si se vuelve a vincular.
     */
    fun detach(cfg: Config): Pair<Config, Set<String>> {
        val contacts = cfg.contacts.map { c ->
            val photo = c.photo?.takeUnless(::isLocalPhoto) ?: return@map c
            val file = Store.photoFile(photo) ?: return@map c.copy(photo = null)
            val local = File(Store.photosDir, Favorites.LOCAL_PREFIX + file.name)
            if (file.renameTo(local)) c.copy(photo = localPhoto(local)) else c.copy(photo = null)
        }
        val kept = Config(
            contacts = contacts,
            sosContactId = cfg.sosContactId,
            ui = cfg.ui,
            sos = cfg.sos,
            country = cfg.country,
            appOrder = cfg.appOrder,
            appFolders = cfg.appFolders,
        )
        val d = Config()
        val sections = buildSet {
            if (kept.contacts.isNotEmpty()) add(CONTACTS)
            if (kept.ui.home != d.ui.home || kept.ui.wide != d.ui.wide) add(HOME)
            if (kept.ui.fontScale != d.ui.fontScale || kept.ui.highContrast != d.ui.highContrast) add(TEXT)
            if (kept.ui.contact != d.ui.contact || kept.ui.videoApp != d.ui.videoApp || kept.ui.chatApp != d.ui.chatApp) {
                add(CONTACT_BUTTONS)
            }
            if (kept.sos != d.sos) add(SOS)
            if (kept.country.isNotEmpty()) add(COUNTRY)
        }
        return kept to sections
    }

    /**
     * La configuración que llega del servidor con lo cambiado aquí que aún no ha subido (si no, se perdería al
     * traerla). Normalmente no hay nada: se sube justo antes.
     */
    fun overlay(server: Config, local: Config): Config {
        val sections = Store.pendingSections()
        var out = server
        if (CONTACTS in sections) out = out.copy(contacts = local.contacts, sosContactId = local.sosContactId)
        if (HOME in sections) out = out.copy(ui = out.ui.copy(homeButtons = local.ui.homeButtons, homeWide = local.ui.homeWide))
        if (TEXT in sections) out = out.copy(ui = out.ui.copy(fontScale = local.ui.fontScale, highContrast = local.ui.highContrast))
        if (CONTACT_BUTTONS in sections) {
            out = out.copy(ui = out.ui.copy(contactButtons = local.ui.contactButtons, videoApp = local.ui.videoApp, chatApp = local.ui.chatApp))
        }
        if (SOS in sections) out = out.copy(sos = local.sos, sosContactId = local.sosContactId)
        if (COUNTRY in sections) out = out.copy(country = local.country)
        return out
    }
}
