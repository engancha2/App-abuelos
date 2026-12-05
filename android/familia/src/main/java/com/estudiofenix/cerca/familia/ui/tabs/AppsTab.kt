package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.AppFolder
import com.estudiofenix.cerca.data.AppLayout
import com.estudiofenix.cerca.data.AppSlot
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.ui.EmptyState
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.spanish
import java.text.Normalizer

private const val APPS_HINT = "Así salen en «Aplicaciones» de su móvil, en este orden. Muévelas con ↑ ↓, agrúpalas " +
    "en carpetas con ⋮ y bloquea las que no use. Las que instale más adelante saldrán al final."

/** Nombre de una carpeta nueva o que se renombra. [id] null = nueva; [thenPut]: la app que se mete en ella. */
private data class FolderNaming(val id: String?, val name: String, val thenPut: String? = null)

/**
 * Pestaña «Apps», como tabApps del panel: qué aplicaciones de su móvil se ven en «Aplicaciones», en qué orden
 * y en qué carpetas (AppLayout, igual que en su móvil), y desinstalar las que no hacen falta.
 */
@Composable
fun AppsTab(vm: SeniorViewModel) {
    val draft = vm.draft ?: return
    val apps = remember(vm.detail?.apps) { vm.detail?.apps.orEmpty().distinctBy { it.pkg } }
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val blocked = remember(draft.blockedApps) { draft.blockedApps.toSet() }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var moving by remember { mutableStateOf<String?>(null) }          // app a la que se le elige carpeta
    var naming by remember { mutableStateOf<FolderNaming?>(null) }
    var deletingFolder by remember { mutableStateOf<AppFolder?>(null) }
    var uninstalling by remember { mutableStateOf<AppEntry?>(null) }
    val focus = LocalFocusManager.current

    if (apps.isEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(APPS_HINT)
            SectionCard {
                EmptyState("Todavía sin aplicaciones","El móvil aún no ha enviado su lista de aplicaciones. Aparecerá cuando se conecte.")
            }
        }
        return
    }

    // Las guardadas, en su orden: así, si se deshace un cambio a mano, deja de haber "cambios sin guardar"
    fun setBlocked(next: Set<String>) = vm.edit { cfg ->
        val saved = vm.detail?.config?.blockedApps.orEmpty()
        cfg.copy(blockedApps = (saved + cfg.blockedApps + apps.map { it.pkg }).distinct().filter { it in next })
    }

    val visible = apps.map { it.pkg }.filter { it !in blocked }
    val slots = remember(draft, apps) { AppLayout.build(draft, visible, keepEmptyFolders = true) }
    val hidden = apps.filter { it.pkg in blocked }
    val folders = slots.filterIsInstance<AppSlot.Folder>()
    fun label(pkg: String) = byPkg[pkg]?.label ?: pkg
    fun edit(change: (Config, List<String>) -> Config) = vm.edit { change(it, visible) }

    val shown = remember(apps, query) {
        val q = fold(query)
        if (q.isEmpty()) apps else apps.filter { fold(it.label).contains(q) || it.pkg.contains(q, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize()) {
        // Arriba, fijos: la lista puede tener más de 60 apps
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { setBlocked(emptySet()) }, enabled = blocked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text("Mostrar todas")
                }
                OutlinedButton(onClick = { naming = FolderNaming(null, "") }, modifier = Modifier.weight(1f)) {
                    Text("＋ Carpeta")
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar por nombre") },
                singleLine = true,
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }, modifier = Modifier.semantics { contentDescription = "Borrar la búsqueda" }) {
                            Text("✕")
                        }
                    }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "${visible.size} de ${apps.size} visibles" + if (folders.isNotEmpty()) " · ${folders.size} carpetas" else "",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            if (query.isNotBlank()) {
                // Buscando: lista simple, solo para ver o bloquear
                if (shown.isEmpty()) item { Hint("Ninguna aplicación coincide con «${query.trim()}».") }
                itemsIndexed(shown, key = { _, app -> "q:" + app.pkg }) { i, app ->
                    AppRow(app, visible = app.pkg !in blocked, shape = groupShape(i, shown.size), divider = i > 0) { v ->
                        setBlocked(if (v) blocked - app.pkg else blocked + app.pkg)
                    }
                }
                return@LazyColumn
            }

            item {
                Hint(APPS_HINT)
                Spacer(Modifier.height(12.dp))
            }
            if (slots.isEmpty()) item { Hint("Todas están bloqueadas: en su móvil, «Aplicaciones» sale vacía.") }
            itemsIndexed(slots, key = { _, s -> s.key }) { i, slot ->
                val shape = groupShape(i, slots.size)
                when (slot) {
                    is AppSlot.App -> OrderRow(
                        title = label(slot.pkg), shape = shape, divider = i > 0,
                        canUp = i > 0, canDown = i < slots.lastIndex,
                        onUp = { edit { c, v -> moveSlot(c, v, slot.key, -1) } },
                        onDown = { edit { c, v -> moveSlot(c, v, slot.key, +1) } },
                        menu = appMenu(
                            byPkg[slot.pkg], inFolder = false,
                            onFolder = { moving = slot.pkg },
                            onBlock = { setBlocked(blocked + slot.pkg) },
                            onUninstall = { uninstalling = it },
                        ),
                    )
                    is AppSlot.Folder -> {
                        val open = slot.folder.id in expanded
                        Surface(color = MaterialTheme.colorScheme.surface, shape = shape) {
                            Column {
                                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                                OrderRow(
                                    title = "📁 ${slot.folder.name}",
                                    subtitle = when (slot.apps.size) {
                                        0 -> "Vacía: en su móvil no sale"
                                        1 -> "1 aplicación"
                                        else -> "${slot.apps.size} aplicaciones"
                                    } + if (open) " · tocar para cerrar" else " · tocar para abrir",
                                    shape = RectangleShape, divider = false, bold = true,
                                    canUp = i > 0, canDown = i < slots.lastIndex,
                                    onClick = { expanded = if (open) expanded - slot.folder.id else expanded + slot.folder.id },
                                    onUp = { edit { c, v -> moveSlot(c, v, slot.key, -1) } },
                                    onDown = { edit { c, v -> moveSlot(c, v, slot.key, +1) } },
                                    menu = listOf(
                                        "Cambiar el nombre" to { naming = FolderNaming(slot.folder.id, slot.folder.name) },
                                        "Borrar la carpeta" to { deletingFolder = slot.folder },
                                    ),
                                )
                                if (open) {
                                    if (slot.apps.isEmpty()) Hint(
                                        "Mete aplicaciones con ⋮ → «Meter en una carpeta».",
                                        Modifier.padding(start = 32.dp, end = 16.dp, bottom = 12.dp),
                                    )
                                    slot.apps.forEachIndexed { j, pkg ->
                                        OrderRow(
                                            title = label(pkg), shape = RectangleShape, divider = true, indent = true,
                                            canUp = j > 0, canDown = j < slot.apps.lastIndex,
                                            onUp = { edit { c, v -> moveInFolder(c, v, slot.folder.id, pkg, -1) } },
                                            onDown = { edit { c, v -> moveInFolder(c, v, slot.folder.id, pkg, +1) } },
                                            menu = appMenu(
                                                byPkg[pkg], inFolder = true,
                                                onFolder = { moving = pkg },
                                                onOut = { edit { c, v -> putInFolder(c, v, pkg, null) } },
                                                onBlock = { setBlocked(blocked + pkg) },
                                                onUninstall = { uninstalling = it },
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (hidden.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(20.dp))
                    Text("Bloqueadas (${hidden.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Hint("No salen en su móvil. Márcalas para que vuelvan a salir.")
                    Spacer(Modifier.height(8.dp))
                }
                itemsIndexed(hidden, key = { _, app -> "b:" + app.pkg }) { i, app ->
                    AppRow(app, visible = false, shape = groupShape(i, hidden.size), divider = i > 0) { v ->
                        if (v) setBlocked(blocked - app.pkg)
                    }
                }
            }
        }
    }

    // ---- Diálogos
    moving?.let { pkg ->
        val current = folders.firstOrNull { pkg in it.apps }?.folder
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text("¿En qué carpeta va «${label(pkg)}»?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    folders.filter { it.folder.id != current?.id }.forEach { f ->
                        TextButton(onClick = { moving = null; edit { c, v -> putInFolder(c, v, pkg, f.folder.id) } }, modifier = Modifier.fillMaxWidth()) {
                            Text("📁 ${f.folder.name}", modifier = Modifier.fillMaxWidth())
                        }
                    }
                    TextButton(onClick = { moving = null; naming = FolderNaming(null, "", thenPut = pkg) }, modifier = Modifier.fillMaxWidth()) {
                        Text("＋ Carpeta nueva…", modifier = Modifier.fillMaxWidth())
                    }
                    if (current != null) TextButton(onClick = { moving = null; edit { c, v -> putInFolder(c, v, pkg, null) } }, modifier = Modifier.fillMaxWidth()) {
                        Text("Sacarla de «${current.name}»", modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text("Cancelar") } },
        )
    }

    naming?.let { n ->
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(if (n.id == null) "Carpeta nueva" else "Cambiar el nombre") },
            text = {
                OutlinedTextField(
                    value = n.name,
                    onValueChange = { naming = n.copy(name = it.take(30)) },
                    label = { Text("Nombre («Juegos», «Fotos», «Bancos»…)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(enabled = n.name.isNotBlank(), onClick = {
                    naming = null
                    if (n.id != null) vm.edit { renameFolder(it, n.id, n.name) }
                    else edit { c, v ->
                        val (withFolder, id) = addFolder(c, v, n.name)
                        if (n.thenPut != null) putInFolder(withFolder, v, n.thenPut, id) else withFolder
                    }
                    if (n.id == null) vm.toast("Carpeta creada. Mete aplicaciones con ⋮ y pulsa «Guardar y enviar».")
                }) { Text(if (n.id == null) "Crear" else "Guardar") }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text("Cancelar") } },
        )
    }

    deletingFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { deletingFolder = null },
            title = { Text("¿Borrar la carpeta «${f.name}»?") },
            text = { Text("Las aplicaciones de dentro no se borran: vuelven a la lista, donde estaba la carpeta.") },
            confirmButton = {
                TextButton(
                    onClick = { deletingFolder = null; edit { c, v -> deleteFolder(c, v, f.id) } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Borrar carpeta") }
            },
            dismissButton = { TextButton(onClick = { deletingFolder = null }) { Text("Cancelar") } },
        )
    }

    uninstalling?.let { app ->
        AlertDialog(
            onDismissRequest = { uninstalling = null },
            title = { Text("¿Desinstalar «${app.label}» de su móvil?") },
            text = {
                Text(
                    "Android no deja hacerlo sin preguntar: en su móvil saldrá «¿Quieres desinstalar esta aplicación?» y " +
                        "alguien tiene que tocar «Aceptar» (puedes llamarla y decírselo). Si ahora no está conectado, " +
                        "le saldrá en cuanto se conecte.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        uninstalling = null
                        vm.launch {
                            val r = FamilyApi.uninstall(vm.seniorId, app.pkg)
                            vm.toast(
                                when {
                                    r.needsUpdate -> "Le saldrá la pregunta cuando su móvil tenga la versión nueva de Grandpa."
                                    r.live -> "En su móvil ha salido la pregunta: alguien tiene que tocar «Aceptar»."
                                    else -> "Su móvil no está conectado: le saldrá la pregunta en cuanto se conecte."
                                },
                            )
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Desinstalar") }
            },
            dismissButton = { TextButton(onClick = { uninstalling = null }) { Text("Cancelar") } },
        )
    }
}

/** Las opciones del ⋮ de una app. Desinstalar, solo si no es de fábrica. */
private fun appMenu(
    app: AppEntry?,
    inFolder: Boolean,
    onFolder: () -> Unit,
    onBlock: () -> Unit,
    onUninstall: (AppEntry) -> Unit,
    onOut: (() -> Unit)? = null,
): List<Pair<String, () -> Unit>> = buildList {
    add((if (inFolder) "Cambiar de carpeta" else "Meter en una carpeta") to onFolder)
    if (inFolder && onOut != null) add("Sacar de la carpeta" to onOut)
    add("Bloquear (que no salga)" to onBlock)
    if (app != null && app.removable == true) add("Desinstalar de su móvil…" to { onUninstall(app) })
}

/** Una fila de la lista ordenada: nombre, ↑ ↓ y el menú ⋮. */
@Composable
private fun OrderRow(
    title: String,
    shape: Shape,
    divider: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    menu: List<Pair<String, () -> Unit>>,
    subtitle: String? = null,
    bold: Boolean = false,
    indent: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface, shape = shape) {
        Column {
            if (divider) HorizontalDivider(Modifier.padding(start = if (indent) 32.dp else 16.dp, end = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            Row(
                Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(start = if (indent) 32.dp else 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.semantics { contentDescription = "Subir $title" }) {
                    Text("↑", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.semantics { contentDescription = "Bajar $title" }) {
                    Text("↓", style = MaterialTheme.typography.titleLarge)
                }
                Column {
                    IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = "Más opciones de $title" }) {
                        Text("⋮", style = MaterialTheme.typography.titleLarge)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        menu.forEach { (text, action) ->
                            DropdownMenuItem(text = { Text(text) }, onClick = { open = false; action() })
                        }
                    }
                }
            }
        }
    }
}

/** Una app con su casilla "visible"; toda la fila se puede tocar. */
@Composable
private fun AppRow(app: AppEntry, visible: Boolean, shape: Shape, divider: Boolean, onChange: (Boolean) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = shape, tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column {
            if (divider) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(visible, role = Role.Checkbox, onValueChange = onChange)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = visible, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            app.label, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!visible) BlockedTag()
                    }
                    Text(
                        app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BlockedTag() {
    Surface(color = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError, shape = RoundedCornerShape(50)) {
        Text("Bloqueada", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** Las filas forman una sola tarjeta: esquinas redondeadas solo arriba del todo y abajo del todo. */
private fun groupShape(index: Int, count: Int): Shape {
    val r = 12.dp
    return when {
        count == 1 -> RoundedCornerShape(r)
        index == 0 -> RoundedCornerShape(topStart = r, topEnd = r)
        index == count - 1 -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
        else -> RectangleShape
    }
}

private val MARKS = Regex("\\p{Mn}+")

/** Para buscar sin tildes ni mayúsculas: "cámara" encuentra "Camara" y al revés. */
private fun fold(s: String): String = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(MARKS, "").lowercase(spanish)

// ---------------------------------------------------------------- Cambios de orden y carpetas
// Todos parten de lo que se ve ahora (AppLayout) y guardan el orden completo: así las apps nuevas van al final.

private fun moveSlot(cfg: Config, visible: List<String>, key: String, delta: Int): Config {
    val order = AppLayout.build(cfg, visible, keepEmptyFolders = true).map { it.key }.toMutableList()
    val from = order.indexOf(key)
    val to = from + delta
    if (from < 0 || to !in order.indices) return cfg
    order[from] = order[to].also { order[to] = order[from] }
    return cfg.copy(appOrder = order)
}

private fun moveInFolder(cfg: Config, visible: List<String>, folderId: String, pkg: String, delta: Int): Config {
    val slot = AppLayout.build(cfg, visible, keepEmptyFolders = true)
        .filterIsInstance<AppSlot.Folder>().firstOrNull { it.folder.id == folderId } ?: return cfg
    val shown = slot.apps.toMutableList()
    val from = shown.indexOf(pkg)
    val to = from + delta
    if (from < 0 || to !in shown.indices) return cfg
    shown[from] = shown[to].also { shown[to] = shown[from] }
    // Las bloqueadas o desinstaladas que hubiera dentro se quedan, al final
    return cfg.copy(appFolders = cfg.appFolders.map { f -> if (f.id == folderId) f.copy(apps = shown + f.apps.filter { it !in shown }) else f })
}

/** Mete [pkg] al final de la carpeta [folderId], o la saca de su carpeta (null): queda justo detrás de ella. */
private fun putInFolder(cfg: Config, visible: List<String>, pkg: String, folderId: String?): Config {
    val slots = AppLayout.build(cfg, visible, keepEmptyFolders = true)
    val current = slots.filterIsInstance<AppSlot.Folder>().firstOrNull { pkg in it.apps }
    val order = slots.map { it.key }.toMutableList()
    order.remove(pkg)
    if (folderId == null) {
        val at = current?.let { order.indexOf(it.key) + 1 } ?: order.size
        order.add(at.coerceIn(0, order.size), pkg)
    }
    val folders = cfg.appFolders.map { f -> f.copy(apps = f.apps.filter { it != pkg }) }
        .map { f -> if (f.id == folderId) f.copy(apps = f.apps + pkg) else f }
    return cfg.copy(appFolders = folders, appOrder = order)
}

/** Carpeta nueva, al final de la lista. Devuelve la configuración y el id de la carpeta. */
private fun addFolder(cfg: Config, visible: List<String>, name: String): Pair<Config, String> {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    var id: String
    do { id = (1..8).map { alphabet.random() }.joinToString("") } while (cfg.appFolders.any { it.id == id })
    val order = AppLayout.build(cfg, visible, keepEmptyFolders = true).map { it.key } + (AppLayout.FOLDER + id)
    return cfg.copy(appFolders = cfg.appFolders + AppFolder(id, name.trim().take(30)), appOrder = order) to id
}

private fun renameFolder(cfg: Config, id: String, name: String): Config =
    cfg.copy(appFolders = cfg.appFolders.map { if (it.id == id) it.copy(name = name.trim().take(30)) else it })

/** Borra la carpeta: sus apps vuelven a la lista, donde estaba ella. */
private fun deleteFolder(cfg: Config, visible: List<String>, id: String): Config {
    val order = AppLayout.build(cfg, visible, keepEmptyFolders = true)
        .flatMap { s -> if (s is AppSlot.Folder && s.folder.id == id) s.apps else listOf(s.key) }
    return cfg.copy(appFolders = cfg.appFolders.filter { it.id != id }, appOrder = order)
}
