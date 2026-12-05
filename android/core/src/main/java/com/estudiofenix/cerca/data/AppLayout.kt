package com.estudiofenix.cerca.data

/** Una casilla de «Aplicaciones»: una app o una carpeta con sus apps, ya en orden. */
sealed interface AppSlot {
    /** El paquete, o "folder:<id>": lo que se guarda en Config.appOrder. */
    val key: String

    data class App(val pkg: String) : AppSlot {
        override val key: String get() = pkg
    }

    data class Folder(val folder: AppFolder, val apps: List<String>) : AppSlot {
        override val key: String get() = AppLayout.FOLDER + folder.id
    }
}

/**
 * Cómo se colocan las apps en «Aplicaciones». Lo mismo en su móvil, en la app de la familia y en el panel
 * (server/public/app.js, appLayout()):
 *  - primero, en el orden que ha puesto la familia (Config.appOrder: paquetes y "folder:<id>");
 *  - después, las carpetas que no estén en ese orden y las apps nuevas, por nombre;
 *  - cada app, en una sola carpeta (la primera en la que esté); las bloqueadas y las desinstaladas no salen.
 */
object AppLayout {
    const val FOLDER = "folder:"

    /**
     * [visible]: los paquetes que se ven (instalados y sin bloquear), ya por nombre.
     * [keepEmptyFolders]: la familia ve también las carpetas vacías (en su móvil no salen).
     */
    fun build(cfg: Config, visible: List<String>, keepEmptyFolders: Boolean = false): List<AppSlot> {
        val shown = visible.toSet()
        val folders = cfg.appFolders.distinctBy { it.id }
        val folderOf = HashMap<String, String>()
        for (f in folders) for (p in f.apps) if (p in shown && p !in folderOf) folderOf[p] = f.id
        val byId = folders.associateBy { it.id }
        fun slotOf(f: AppFolder) = AppSlot.Folder(f, f.apps.filter { folderOf[it] == f.id }.distinct())

        val out = ArrayList<AppSlot>()
        val used = HashSet<String>()
        fun add(slot: AppSlot) {
            if (used.add(slot.key)) out += slot
        }
        for (key in cfg.appOrder) {
            if (key.startsWith(FOLDER)) byId[key.removePrefix(FOLDER)]?.let { add(slotOf(it)) }
            else if (key in shown && key !in folderOf) add(AppSlot.App(key))
        }
        for (f in folders) add(slotOf(f))
        for (p in visible) if (p !in folderOf) add(AppSlot.App(p))
        return if (keepEmptyFolders) out else out.filter { it !is AppSlot.Folder || it.apps.isNotEmpty() }
    }
}
