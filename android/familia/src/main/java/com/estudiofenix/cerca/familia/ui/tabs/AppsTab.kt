package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.AppColumns
import com.estudiofenix.cerca.data.AppFolder
import com.estudiofenix.cerca.data.AppLayout
import com.estudiofenix.cerca.data.AppSlot
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.Session
import com.estudiofenix.cerca.familia.ui.EmptyState
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import kotlinx.coroutines.delay
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Las de buscar y las ocultas (no imitan su móvil). */
private const val LIST_COLUMNS = 4

/** Nombre de una carpeta nueva o que se renombra. [id] null = nueva; [thenPut]: la app que se mete en ella. */
private data class FolderNaming(val id: String?, val name: String, val thenPut: String? = null)

/**
 * Pestaña «Apps», como tabApps del panel: sus aplicaciones con sus iconos, como en «Aplicaciones» de su móvil
 * (AppLayout), para ordenarlas arrastrándolas, meterlas en carpetas, ocultarlas y desinstalar las que sobran.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsTab(vm: SeniorViewModel) {
    val draft = vm.draft ?: return
    val apps = remember(vm.detail?.apps) { vm.detail?.apps.orEmpty().distinctBy { it.pkg } }
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val blocked = remember(draft.blockedApps) { draft.blockedApps.toSet() }
    var query by rememberSaveable { mutableStateOf("") }
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<String?>(null) }         // la app cuyas opciones se ven
    var naming by remember { mutableStateOf<FolderNaming?>(null) }
    var deletingFolder by remember { mutableStateOf<AppFolder?>(null) }
    var uninstalling by remember { mutableStateOf<AppEntry?>(null) }
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()

    if (apps.isEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(stringResource(R.string.apps_hint))
            SectionCard {
                EmptyState(stringResource(R.string.apps_empty_title), stringResource(R.string.apps_empty_body))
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
    val open = folders.firstOrNull { it.folder.id == openFolder }
    fun label(pkg: String) = byPkg[pkg]?.label ?: pkg
    // Las mismas columnas que en su móvil: depende de cuántas haya y de su letra (la del sistema × la de la familia)
    val scale = (vm.detail?.status?.fontScale ?: 1f) * draft.ui.fontScale
    val columns = AppColumns.of(slots.count { it !is AppSlot.Folder || it.apps.isNotEmpty() }, scale)
    fun edit(change: (Config, List<String>) -> Config) = vm.edit { change(it, visible) }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { naming = FolderNaming(null, "") }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.CreateNewFolder, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.apps_folder))
            }
            OutlinedButton(onClick = { setBlocked(emptySet()) }, enabled = blocked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.apps_show_all))
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.apps_search)) },
            singleLine = true,
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.apps_clear_search)) } }
            } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Hint(
            if (query.isBlank()) stringResource(R.string.apps_hint)
            else stringResource(R.string.apps_visible_count, visible.size, apps.size) +
                if (folders.isNotEmpty()) " · " + pluralStringResource(R.plurals.apps_folders_count, folders.size, folders.size) else "",
        )
        if (apps.none { it.icon != null }) {
            Spacer(Modifier.height(6.dp))
            Hint(stringResource(R.string.apps_icons_hint))
        }
        Spacer(Modifier.height(12.dp))

        if (query.isNotBlank()) {
            // Buscando: solo las que coinciden, para tocarlas (sin arrastrar)
            val q = fold(query)
            val found = apps.filter { fold(it.label).contains(q) || it.pkg.contains(q, ignoreCase = true) }
            SectionCard {
                if (found.isEmpty()) Hint(stringResource(R.string.apps_no_match, query.trim()))
                else StaticGrid(found.map { it.pkg }) { pkg ->
                    AppTile(vm, byPkg[pkg], label(pkg), dimmed = pkg in blocked) { options = pkg }
                }
            }
            return@Column
        }

        SectionCard {
            if (slots.isEmpty()) Hint(stringResource(R.string.apps_all_hidden))
            else DraggableGrid(
                keys = slots.map { it.key },
                columns = columns,
                scroll = scroll,
                canDropInto = { dragged, target -> !dragged.startsWith(AppLayout.FOLDER) && target.startsWith(AppLayout.FOLDER) },
                onTap = { key ->
                    if (key.startsWith(AppLayout.FOLDER)) {
                        val id = key.removePrefix(AppLayout.FOLDER)
                        openFolder = if (openFolder == id) null else id
                    } else options = key
                },
                onReorder = { keys -> vm.edit { it.copy(appOrder = keys) } },
                onDropInto = { pkg, folderKey -> edit { c, v -> putInFolder(c, v, pkg, folderKey.removePrefix(AppLayout.FOLDER)) } },
            ) { key, highlight ->
                val slot = slots.first { it.key == key }
                when (slot) {
                    is AppSlot.App -> AppTile(vm, byPkg[slot.pkg], label(slot.pkg), big = columns == 2)
                    is AppSlot.Folder -> FolderTile(vm, slot, byPkg, open = slot.folder.id == openFolder || highlight, big = columns == 2)
                }
            }
        }

        // La carpeta abierta: sus apps, que también se ordenan arrastrando
        if (open != null) {
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(open.folder.name, fontWeight = FontWeight.Bold)
                        Hint(
                            if (open.apps.isEmpty()) stringResource(R.string.apps_folder_empty)
                            else pluralStringResource(R.plurals.apps_count, open.apps.size, open.apps.size),
                        )
                    }
                    IconButton(onClick = { naming = FolderNaming(open.folder.id, open.folder.name) }) {
                        Icon(Icons.Outlined.DriveFileRenameOutline, stringResource(R.string.apps_rename))
                    }
                    IconButton(onClick = { deletingFolder = open.folder }) {
                        Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.apps_delete_folder_desc), tint = MaterialTheme.colorScheme.error)
                    }
                    IconButton(onClick = { openFolder = null }) { Icon(Icons.Filled.Close, stringResource(R.string.apps_close_folder)) }
                }
                if (open.apps.isEmpty()) Hint(stringResource(R.string.apps_folder_drag_hint))
                else DraggableGrid(
                    keys = open.apps,
                    columns = AppColumns.of(open.apps.size, scale),
                    scroll = scroll,
                    onTap = { options = it },
                    onReorder = { keys ->
                        vm.edit { c ->
                            c.copy(appFolders = c.appFolders.map { f -> if (f.id == open.folder.id) f.copy(apps = keys + f.apps.filter { it !in keys }) else f })
                        }
                    },
                ) { pkg, _ -> AppTile(vm, byPkg[pkg], label(pkg), big = AppColumns.of(open.apps.size, scale) == 2) }
            }
        }

        if (hidden.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.apps_hidden_title, hidden.size), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Hint(stringResource(R.string.apps_hidden_hint))
            Spacer(Modifier.height(8.dp))
            SectionCard {
                StaticGrid(hidden.map { it.pkg }) { pkg ->
                    AppTile(vm, byPkg[pkg], label(pkg), dimmed = true) { setBlocked(blocked - pkg) }
                }
            }
        }
    }

    // ---- Opciones de una app (al tocarla)
    options?.let { pkg ->
        val app = byPkg[pkg]
        val current = folders.firstOrNull { pkg in it.apps }?.folder
        ModalBottomSheet(onDismissRequest = { options = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(vm, app, label(pkg), size = 48)
                    Spacer(Modifier.width(16.dp))
                    Text(label(pkg), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                if (pkg in blocked) {
                    SheetRow(Icons.Outlined.VisibilityOff, stringResource(R.string.apps_show_again)) { options = null; setBlocked(blocked - pkg) }
                } else {
                    folders.filter { it.folder.id != current?.id }.forEach { f ->
                        SheetRow(Icons.Outlined.Folder, stringResource(R.string.apps_move_to, f.folder.name)) {
                            options = null
                            edit { c, v -> putInFolder(c, v, pkg, f.folder.id) }
                        }
                    }
                    SheetRow(Icons.Outlined.CreateNewFolder, stringResource(R.string.apps_move_to_new)) { options = null; naming = FolderNaming(null, "", thenPut = pkg) }
                    if (current != null) SheetRow(Icons.Outlined.FolderOff, stringResource(R.string.apps_take_out, current.name)) {
                        options = null
                        edit { c, v -> putInFolder(c, v, pkg, null) }
                    }
                    SheetRow(Icons.Outlined.VisibilityOff, stringResource(R.string.apps_hide)) { options = null; setBlocked(blocked + pkg) }
                }
                if (app?.removable == true) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    SheetRow(Icons.Outlined.DeleteOutline, stringResource(R.string.apps_uninstall_more), danger = true) { options = null; uninstalling = app }
                }
            }
        }
    }

    // ---- Diálogos
    naming?.let { n ->
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(stringResource(if (n.id == null) R.string.apps_new_folder else R.string.apps_rename)) },
            text = {
                OutlinedTextField(
                    value = n.name,
                    onValueChange = { naming = n.copy(name = it.take(30)) },
                    label = { Text(stringResource(R.string.apps_folder_name_label)) },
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
                    if (n.id == null && n.thenPut == null) vm.toast(str(R.string.apps_folder_created))
                }) { Text(stringResource(if (n.id == null) R.string.apps_create else R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    deletingFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { deletingFolder = null },
            title = { Text(stringResource(R.string.apps_delete_folder_title, f.name)) },
            text = { Text(stringResource(R.string.apps_delete_folder_body)) },
            confirmButton = {
                TextButton(
                    onClick = { deletingFolder = null; openFolder = null; edit { c, v -> deleteFolder(c, v, f.id) } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.apps_delete_folder)) }
            },
            dismissButton = { TextButton(onClick = { deletingFolder = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    uninstalling?.let { app ->
        AlertDialog(
            onDismissRequest = { uninstalling = null },
            title = { Text(stringResource(R.string.apps_uninstall_title, app.label)) },
            text = {
                Text(stringResource(R.string.apps_uninstall_body))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        uninstalling = null
                        vm.launch {
                            val r = FamilyApi.uninstall(vm.seniorId, app.pkg)
                            vm.toast(
                                when {
                                    r.needsUpdate -> str(R.string.apps_uninstall_needs_update)
                                    r.live -> str(R.string.apps_uninstall_live)
                                    else -> str(R.string.apps_uninstall_offline)
                                },
                            )
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.apps_uninstall)) }
            },
            dismissButton = { TextButton(onClick = { uninstalling = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

// ====================================================================== Cuadrícula que se ordena arrastrando

/**
 * Cuadrícula de [columns] columnas (las de su móvil) que se ordena como en un móvil: mantener pulsado, arrastrar y soltar. Mientras
 * se arrastra, las demás se apartan; cerca del borde de arriba o de abajo, la pantalla se desplaza sola.
 * Si [canDropInto] lo permite y se suelta en el centro de otra (una carpeta), se llama a [onDropInto].
 * El gesto lo lleva la cuadrícula entera (no cada icono), para que no se corte al moverse los iconos.
 */
@Composable
private fun DraggableGrid(
    keys: List<String>,
    columns: Int,
    scroll: ScrollState,
    onTap: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    canDropInto: (dragged: String, target: String) -> Boolean = { _, _ -> false },
    onDropInto: (dragged: String, target: String) -> Unit = { _, _ -> },
    tile: @Composable (key: String, highlight: Boolean) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val order = remember { mutableStateListOf<String>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dropTarget by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }      // dónde está el dedo, en la cuadrícula
    var grab by remember { mutableStateOf(Offset.Zero) }         // dónde se cogió el icono, dentro de él
    var grid by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cells = remember { mutableStateMapOf<String, LayoutCoordinates>() }
    var viewport by remember { mutableStateOf(Rect.Zero) }       // la parte de la cuadrícula que se ve
    // Fuera de un arrastre, el orden es el que llega
    if (dragging == null && order.toList() != keys) { order.clear(); order.addAll(keys) }

    fun rectOf(key: String): Rect? {
        val g = grid ?: return null
        val c = cells[key]?.takeIf { it.isAttached } ?: return null
        return g.localBoundingBoxOf(c)
    }
    fun keyAt(p: Offset): String? = order.firstOrNull { rectOf(it)?.contains(p) == true }

    fun follow() {
        val dragged = dragging ?: return
        val over = keyAt(pointer)
        dropTarget = null
        if (over == null || over == dragged) return
        val r = rectOf(over) ?: return
        val center = abs(pointer.x - r.center.x) < r.width / 4 && abs(pointer.y - r.center.y) < r.height / 4
        if (center && canDropInto(dragged, over)) { dropTarget = over; return }
        val from = order.indexOf(dragged)
        val to = order.indexOf(over)
        if (from >= 0 && to >= 0) order.add(to, order.removeAt(from))
    }

    // Arrastrando cerca de un borde de lo que se ve: se desplaza la página (y el dedo «avanza» por la cuadrícula)
    LaunchedEffect(dragging) {
        while (dragging != null) {
            val edge = 96f
            val speed = when {
                pointer.y < viewport.top + edge -> -18f
                pointer.y > viewport.bottom - edge -> 18f
                else -> 0f
            }
            if (speed != 0f) {
                val moved = scroll.scrollBy(speed)
                if (moved != 0f) { pointer = pointer.copy(y = pointer.y + moved); follow() }
            }
            delay(16)
        }
    }

    Box(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { c ->
                grid = c
                // Lo que se ve de la cuadrícula: su parte dentro de la ventana con scroll
                val parent = c.parentLayoutCoordinates?.parentLayoutCoordinates
                viewport = parent?.let { p ->
                    val bounds = c.localBoundingBoxOf(p, clipBounds = false)
                    Rect(0f, maxOf(0f, bounds.top), c.size.width.toFloat(), bounds.bottom)
                } ?: Rect(0f, 0f, c.size.width.toFloat(), c.size.height.toFloat())
            }
            .pointerInput(Unit) { detectTapGestures(onTap = { p -> keyAt(p)?.let(onTap) }) }
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { p ->
                        val key = keyAt(p) ?: return@detectDragGesturesAfterLongPress
                        val r = rectOf(key) ?: return@detectDragGesturesAfterLongPress
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragging = key
                        pointer = p
                        grab = p - r.topLeft
                    },
                    onDrag = { change, amount ->
                        if (dragging == null) return@detectDragGesturesAfterLongPress
                        change.consume()
                        pointer += amount
                        follow()
                    },
                    onDragEnd = {
                        val dragged = dragging
                        val target = dropTarget
                        dragging = null
                        dropTarget = null
                        if (dragged == null) return@detectDragGesturesAfterLongPress
                        if (target != null) onDropInto(dragged, target)
                        else if (order.toList() != keys) onReorder(order.toList())
                    },
                    onDragCancel = { dragging = null; dropTarget = null; order.clear(); order.addAll(keys) },
                )
            },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            order.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { key ->
                        Box(
                            Modifier.weight(1f)
                                .onGloballyPositioned { cells[key] = it }
                                .alpha(if (key == dragging) 0.25f else 1f),
                        ) { tile(key, key == dropTarget) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        // El icono que se arrastra, siguiendo al dedo
        dragging?.let { key ->
            val r = rectOf(key)
            if (r != null) Box(
                Modifier.zIndex(1f)
                    .offset { IntOffset((pointer.x - grab.x).roundToInt(), (pointer.y - grab.y).roundToInt()) }
                    .width(with(androidx.compose.ui.platform.LocalDensity.current) { r.width.toDp() })
                    .shadow(10.dp, RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)),
            ) { tile(key, false) }
        }
    }
}

/** La misma cuadrícula, quieta (para buscar y para las ocultas). */
@Composable
private fun StaticGrid(keys: List<String>, tile: @Composable (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        keys.chunked(LIST_COLUMNS).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { key -> Box(Modifier.weight(1f)) { tile(key) } }
                repeat(LIST_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ====================================================================== Iconos

/** Su icono (lo manda su móvil desde Grandpa 1.0.8) o, mientras no llega, su inicial en un cuadrado. */
@Composable
private fun AppIcon(vm: SeniorViewModel, app: AppEntry?, label: String, size: Int = 52, dimmed: Boolean = false) {
    val shape = RoundedCornerShape((size * 0.27f).dp)
    val icon = app?.icon
    if (app != null && icon != null) {
        val ctx = LocalContext.current
        val request = remember(app.pkg, icon) {
            ImageRequest.Builder(ctx)
                .data(FamilyApi.photoUrl("/api/seniors/${vm.seniorId}/apps/${app.pkg}/icon?v=$icon"))
                .apply { Session.token?.let { addHeader("Authorization", "Bearer $it") } }
                .crossfade(true)
                .build()
        }
        AsyncImage(
            model = request, contentDescription = null,
            modifier = Modifier.size(size.dp).clip(shape),
            colorFilter = if (dimmed) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
        )
    } else {
        Box(
            Modifier.size(size.dp).clip(shape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.trim().take(1).uppercase().ifEmpty { "?" }, fontWeight = FontWeight.Bold,
                fontSize = (size * 0.42f).sp, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun AppTile(vm: SeniorViewModel, app: AppEntry?, label: String, dimmed: Boolean = false, big: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (dimmed) 0.55f else 1f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(vm, app, label, size = if (big) 72 else 52, dimmed = dimmed)
        Spacer(Modifier.height(6.dp))
        TileLabel(label, big)
    }
}

@Composable
private fun FolderTile(vm: SeniorViewModel, slot: AppSlot.Folder, byPkg: Map<String, AppEntry>, open: Boolean, big: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .then(
                if (open) Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                else Modifier,
            )
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Los iconos de sus 4 primeras apps, en pequeño, como las carpetas de su móvil
        Box(
            Modifier.size(if (big) 72.dp else 52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(5.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                slot.apps.take(4).chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        pair.forEach { pkg -> AppIcon(vm, byPkg[pkg], byPkg[pkg]?.label ?: pkg, size = if (big) 28 else 19) }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        TileLabel(slot.folder.name, big)
    }
}

@Composable
private fun TileLabel(text: String, big: Boolean = false) {
    Text(
        text, style = if (big) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, maxLines = 2,
        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface, lineHeight = if (big) 20.sp else 15.sp,
    )
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    ListItem(
        headlineContent = { Text(text, color = color) },
        leadingContent = { Icon(icon, null, tint = color) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp),
    )
}

private val MARKS = Regex("\\p{Mn}+")

/** Para buscar sin tildes ni mayúsculas: "cámara" encuentra "Camara" y al revés. */
private fun fold(s: String): String = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

// ---------------------------------------------------------------- Cambios de carpetas
// Todos parten de lo que se ve ahora (AppLayout) y guardan el orden completo: así las apps nuevas van al final.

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
