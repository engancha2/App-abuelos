package com.estudiofenix.cerca.settings

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.AppEntry
import com.estudiofenix.cerca.data.Apps
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.data.Contact
import com.estudiofenix.cerca.data.Favorites
import com.estudiofenix.cerca.data.HomeCountry
import com.estudiofenix.cerca.data.LocalConfig
import com.estudiofenix.cerca.data.MessengerApps
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.data.PhoneBook
import com.estudiofenix.cerca.data.SosConfig
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.data.moved
import com.estudiofenix.cerca.home.SearchField
import com.estudiofenix.cerca.home.appIcon
import com.estudiofenix.cerca.home.rememberBookPhoto
import com.estudiofenix.cerca.ui.Avatar
import com.estudiofenix.cerca.ui.BackButton
import com.estudiofenix.cerca.ui.BigButton
import com.estudiofenix.cerca.ui.CenteredMessage
import com.estudiofenix.cerca.ui.FitText
import com.estudiofenix.cerca.ui.Palette
import com.estudiofenix.cerca.ui.rememberTap
import com.estudiofenix.cerca.ui.strongBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

/*
 * «Personalizar», en el menú de la familia (mantener pulsada la hora 3 s, con su PIN si lo hay): todo lo que se ve en
 * el inicio, cambiado en el propio móvil. Para quien usa Grandpa sin nadie que se lo configure desde la app de los
 * hijos; vinculado, la familia lo ve y lo puede seguir cambiando (data/LocalConfig.kt).
 *
 * Pantallas grandes, una cosa en cada una, con «Volver» abajo como en el resto de Grandpa. Los cambios se guardan al
 * momento (no hay «Guardar» que olvidar) y se ven en cuanto se vuelve al inicio; la letra y los colores, ya aquí.
 */

/** Las pantallas de «Personalizar». [parent]: a dónde lleva «Volver» (null = al menú de la familia). */
sealed interface CustomizePage {
    val parent: CustomizePage? get() = null

    data object Favorites : CustomizePage
    data class Favorite(val id: String) : CustomizePage { override val parent get() = Favorites }
    data object AddFavorite : CustomizePage { override val parent get() = Favorites }
    data object Home : CustomizePage
    data object Sos : CustomizePage
    data object Text : CustomizePage
    data object ContactButtons : CustomizePage
}

/**
 * Una pantalla de «Personalizar». [onPickPhoto]: se va a abrir la galería (otra app): el inicio no debe volver solo a
 * la pantalla principal mientras tanto, como hace al salir a otra app.
 */
@Composable
fun CustomizeScreen(
    page: CustomizePage,
    cfg: Config,
    paired: Boolean,
    open: (CustomizePage) -> Unit,
    onBack: () -> Unit,
    onPickPhoto: () -> Unit,
) {
    when (page) {
        CustomizePage.Favorites -> FavoritesPage(cfg, open, onBack)
        is CustomizePage.Favorite -> FavoritePage(cfg, page.id, onBack, onPickPhoto)
        CustomizePage.AddFavorite -> AddFavoritePage(cfg, onAdded = { open(CustomizePage.Favorite(it)) }, onBack)
        CustomizePage.Home -> HomeButtonsPage(cfg, onBack)
        CustomizePage.Sos -> SosPage(cfg, paired, onBack)
        CustomizePage.Text -> TextPage(cfg, onBack)
        CustomizePage.ContactButtons -> ContactButtonsPage(cfg, onBack)
    }
}

/** Las entradas de «Personalizar» del menú de la familia, cada una con lo que hay puesto ahora. */
@Composable
fun CustomizeEntries(cfg: Config, paired: Boolean, open: (CustomizePage) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.customize_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Hint(stringResource(if (paired) R.string.customize_hint_paired else R.string.customize_hint_unpaired))
        val count = cfg.contacts.size
        MenuCard(
            stringResource(R.string.customize_favorites_title),
            if (count == 0) stringResource(R.string.customize_favorites_none)
            else pluralStringResource(R.plurals.customize_favorites_count, count, count),
        ) { open(CustomizePage.Favorites) }
        val labels = homeLabels()
        MenuCard(
            stringResource(R.string.customize_home_title),
            cfg.ui.home.joinToString(", ") { homeLabel(ctx, it, labels) }.ifEmpty { stringResource(R.string.customize_home_none) },
        ) { open(CustomizePage.Home) }
        MenuCard(stringResource(R.string.customize_sos_title), sosSummary(cfg)) { open(CustomizePage.Sos) }
        val size = TEXT_SIZES.firstOrNull { abs(it.first - cfg.ui.fontScale) < 0.05f }?.second
        MenuCard(
            stringResource(R.string.customize_text_title),
            listOfNotNull(
                size?.let { stringResource(it) } ?: stringResource(R.string.customize_text_percent, (cfg.ui.fontScale * 100).toInt()),
                stringResource(R.string.customize_colors_contrast).takeIf { cfg.ui.highContrast },
            ).joinToString(" · "),
        ) { open(CustomizePage.Text) }
        val contactLabels = contactButtonLabels()
        MenuCard(
            stringResource(R.string.customize_contact_title),
            cfg.ui.contact.joinToString(", ") { contactLabels.getValue(it) }.ifEmpty { stringResource(R.string.customize_home_none) },
        ) { open(CustomizePage.ContactButtons) }
    }
}

@Composable
private fun sosSummary(cfg: Config): String {
    val ctx = LocalContext.current
    if (!cfg.sos.show) return stringResource(R.string.customize_sos_hidden)
    return when (cfg.sos.call) {
        "contact" -> cfg.sosContact?.let { stringResource(R.string.customize_sos_calls_name, it.name) }
            ?: stringResource(R.string.customize_sos_calls_nobody)
        "none" -> stringResource(R.string.customize_sos_calls_nobody)
        else -> stringResource(R.string.customize_sos_calls_number, emergencyNumber(ctx, cfg.sos))
    }
}

private fun emergencyNumber(ctx: android.content.Context, sos: SosConfig): String =
    sos.number.ifEmpty { HomeCountry.current(ctx)?.sos ?: "112" }

// ====================================================================== PIEZAS

/** Cada pantalla: título arriba, lo suyo en medio (se desliza si no cabe) y, abajo, [footer] y «Volver». */
@Composable
private fun PageLayout(
    title: String,
    onBack: () -> Unit,
    hint: String? = null,
    footer: @Composable ColumnScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp)) {
        FitText(title, 32.sp, fontWeight = FontWeight.Bold, maxLines = 2, color = MaterialTheme.colorScheme.onBackground)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (hint != null) item { Hint(hint) }
            content()
        }
        footer()
        BackButton(onBack)
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 20.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f))
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, Modifier.padding(top = 8.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
}

/** Una tarjeta que lleva a otra pantalla: lo que es y, debajo, lo que hay puesto. */
@Composable
private fun MenuCard(
    title: String,
    summary: String?,
    leading: (@Composable () -> Unit)? = null,
    chevron: Boolean = true, // false: hace algo aquí mismo (no lleva a otra pantalla)
    onClick: () -> Unit,
) {
    val tap = rememberTap()
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(strongBorder(), shape).clickable(role = Role.Button) { tap(); onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let { it(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (!summary.isNullOrEmpty()) Text(summary, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f), maxLines = 3)
        }
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Una opción grande: la elegida, con borde gordo y ✓. [square]: casilla que se marca y desmarca (puede haber
 * varias); si no, una de varias (redonda).
 */
@Composable
private fun OptionCard(
    title: String,
    selected: Boolean,
    hint: String? = null,
    square: Boolean = false,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tap = rememberTap()
    val shape = RoundedCornerShape(20.dp)
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f)
    val click = { tap(); onClick() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(if (selected) 4.dp else 2.dp, if (selected) primary else MaterialTheme.colorScheme.outline, shape)
            .then(
                if (square) Modifier.toggleable(selected, enabled, Role.Checkbox) { click() }
                else Modifier.selectable(selected, enabled, Role.RadioButton, onClick = click),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(if (square) RoundedCornerShape(8.dp) else CircleShape)
                .background(if (selected) primary else Color.Transparent)
                .border(3.dp, if (selected) primary else onSurface, if (square) RoundedCornerShape(8.dp) else CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.width(16.dp))
        leading?.let { it(); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = onSurface)
            if (hint != null) Text(hint, fontSize = 18.sp, color = onSurface.copy(alpha = 0.75f * onSurface.alpha))
        }
    }
}

/** Botón cuadrado con un dibujo (subir, bajar, quitar), del tamaño de un dedo. */
@Composable
private fun SquareButton(icon: ImageVector, description: String, enabled: Boolean = true, tint: Color? = null, onClick: () -> Unit) {
    val tap = rememberTap()
    val color = tint ?: MaterialTheme.colorScheme.onSurface
    OutlinedButton(
        onClick = { tap(); onClick() }, enabled = enabled, modifier = Modifier.size(60.dp),
        shape = RoundedCornerShape(16.dp), border = strongBorder(), contentPadding = PaddingValues(0.dp),
    ) {
        Icon(icon, description, Modifier.size(38.dp), tint = if (enabled) color else color.copy(alpha = 0.25f))
    }
}

/** Dos o más opciones en una fila (Normal / Grande): la elegida, rellena. */
@Composable
private fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val tap = rememberTap()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 60.dp).clip(shape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                    .border(2.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, shape)
                    .selectable(on, role = Role.RadioButton) { tap(); onSelect(i) }
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                FitText(
                    label, 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** ¿Seguro? Con los dos botones grandes, uno debajo del otro. */
@Composable
private fun ConfirmDialog(title: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                BigButton(confirm, Palette.red, height = 72.dp, onClick = onConfirm)
                BigButton(stringResource(R.string.common_cancel), Palette.back, height = 64.dp, onClick = onDismiss)
            }
        },
        confirmButton = {},
    )
}

/** Un campo de texto grande. */
@Composable
private fun BigField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    placeholder: String? = null,
    phone: Boolean = false,
    error: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 26.sp),
        label = { Text(label, fontSize = 18.sp) },
        placeholder = placeholder?.let { { Text(it, fontSize = 24.sp) } },
        isError = error != null,
        supportingText = error?.let { { Text(it, fontSize = 18.sp) } },
        shape = RoundedCornerShape(20.dp),
        keyboardOptions = if (phone) KeyboardOptions(keyboardType = KeyboardType.Phone)
        else KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
}

// ====================================================================== CONTACTOS DEL INICIO

@Composable
private fun FavoritesPage(cfg: Config, open: (CustomizePage) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val contacts = cfg.contacts.distinctBy { it.id }
    PageLayout(
        stringResource(R.string.customize_favorites_title), onBack,
        hint = stringResource(R.string.customize_favorites_hint),
        footer = {
            if (contacts.size < Config.MAX_CONTACTS) {
                BigButton(stringResource(R.string.customize_favorites_add), Palette.green, height = 80.dp, icon = Icons.Filled.Add) {
                    open(CustomizePage.AddFavorite)
                }
            } else Hint(stringResource(R.string.customize_favorites_full, Config.MAX_CONTACTS))
            Spacer(Modifier.height(12.dp))
        },
    ) {
        if (contacts.isEmpty()) item { CenteredMessage(stringResource(R.string.customize_favorites_none), stringResource(R.string.customize_favorites_empty)) }
        itemsIndexed(contacts, key = { _, c -> c.id }) { i, c ->
            val tap = rememberTap()
            val shape = RoundedCornerShape(20.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface).border(strongBorder(), shape)
                    .clickable { tap(); open(CustomizePage.Favorite(c.id)) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(c.photo, c.name, 64.dp, photoUri = rememberBookPhoto(c))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    FitText(c.name, 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, color = MaterialTheme.colorScheme.onSurface)
                    Text(c.phone, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                    Text(stringResource(R.string.customize_favorites_tap_to_change), fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SquareButton(Icons.Filled.KeyboardArrowUp, stringResource(R.string.customize_move_up), enabled = i > 0) { Favorites.move(ctx, c.id, -1) }
                    SquareButton(Icons.Filled.KeyboardArrowDown, stringResource(R.string.customize_move_down), enabled = i < contacts.lastIndex) {
                        Favorites.move(ctx, c.id, 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritePage(cfg: Config, id: String, onBack: () -> Unit, onPickPhoto: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val contact = cfg.contacts.firstOrNull { it.id == id }
    // Ya no está (lo ha quitado aquí o la familia): a la lista. Con un momento de margen: recién añadido, la
    // configuración nueva llega a la pantalla un instante después que la orden de abrirlo
    LaunchedEffect(contact == null) {
        if (contact == null) {
            delay(400)
            onBack()
        }
    }
    if (contact == null) return
    var editing by remember { mutableStateOf<String?>(null) } // "name" | "phone"
    var confirmRemove by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            photoError = !Favorites.setPhoto(ctx, id, uri)
            busy = false
        }
    }
    BackHandler(enabled = editing != null) { editing = null }

    editing?.let { what ->
        EditContactField(cfg, contact, what, onDone = { editing = null })
        return
    }

    PageLayout(contact.name, onBack) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(contact.photo, contact.name, 160.dp, photoUri = rememberBookPhoto(contact))
                Spacer(Modifier.height(8.dp))
                Text(contact.phone, fontSize = 24.sp, color = MaterialTheme.colorScheme.onBackground)
                if (busy) Hint(stringResource(R.string.common_loading))
                if (photoError) Text(stringResource(R.string.customize_photo_error), fontSize = 20.sp, color = MaterialTheme.colorScheme.error)
            }
        }
        item {
            BigButton(stringResource(if (contact.photo == null) R.string.customize_photo_choose else R.string.customize_photo_change), Palette.chat, height = 80.dp, enabled = !busy) {
                photoError = false
                onPickPhoto()
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        if (contact.photo != null) item {
            MenuCard(stringResource(R.string.customize_photo_remove), stringResource(R.string.customize_photo_remove_hint), chevron = false) {
                Favorites.removePhoto(ctx, id)
            }
        }
        item { MenuCard(stringResource(R.string.customize_contact_name), contact.name) { editing = "name" } }
        item { MenuCard(stringResource(R.string.customize_contact_number), contact.phone) { editing = "phone" } }
        item {
            OptionCard(
                stringResource(R.string.customize_contact_whatsapp), contact.whatsapp,
                hint = stringResource(R.string.customize_contact_whatsapp_hint), square = true,
            ) { Favorites.update(ctx, id) { it.copy(whatsapp = !it.whatsapp) } }
        }
        item { BigButton(stringResource(R.string.customize_contact_remove), Palette.red, height = 72.dp) { confirmRemove = true } }
    }

    if (confirmRemove) ConfirmDialog(
        stringResource(R.string.customize_contact_remove_confirm, contact.name),
        stringResource(R.string.customize_contact_remove_yes),
        onConfirm = { confirmRemove = false; Favorites.remove(ctx, id) },
        onDismiss = { confirmRemove = false },
    )
}

/** Cambiar el nombre o el número de un contacto del inicio. */
@Composable
private fun EditContactField(cfg: Config, contact: Contact, what: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val isPhone = what == "phone"
    var value by remember { mutableStateOf(if (isPhone) contact.phone else contact.name) }
    var error by remember { mutableStateOf<String?>(null) }
    val badNumber = stringResource(R.string.customize_number_invalid)
    val takenBy = cfg.contacts.firstOrNull { it.id != contact.id && isPhone && Phone.matchKey(it.phone) == Phone.matchKey(value) }?.name
    val taken = takenBy?.let { stringResource(R.string.customize_number_taken, it) }
    PageLayout(
        stringResource(if (isPhone) R.string.customize_contact_number else R.string.customize_contact_name), onDone,
        footer = {
            BigButton(stringResource(R.string.customize_save), Palette.green, height = 80.dp) {
                if (isPhone) {
                    when {
                        Phone.matchKey(value) == null -> error = badNumber
                        taken != null -> error = taken
                        else -> { Favorites.update(ctx, contact.id) { it.copy(phone = Favorites.cleanNumber(value)) }; onDone() }
                    }
                } else {
                    Favorites.update(ctx, contact.id) { it.copy(name = value.trim().take(40).ifEmpty { it.phone }) }
                    onDone()
                }
            }
            Spacer(Modifier.height(12.dp))
        },
    ) {
        item {
            BigField(
                value, { value = if (isPhone) it.filter { c -> c.isDigit() || c in "+*# " }.take(30) else it.take(40); error = null },
                stringResource(if (isPhone) R.string.customize_contact_number else R.string.customize_contact_name),
                phone = isPhone, error = error,
            )
        }
    }
}

/** Añadir uno al inicio: de su agenda o escribiendo el nombre y el número. */
@Composable
private fun AddFavoritePage(cfg: Config, onAdded: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf<String?>(null) } // "book" | "manual"
    BackHandler(enabled = mode != null) { mode = null }
    val full = stringResource(R.string.customize_favorites_full, Config.MAX_CONTACTS)
    fun add(name: String, number: String): String? {
        val id = Favorites.add(ctx, name, number) ?: return full
        onAdded(id)
        return null
    }
    when (mode) {
        "book" -> PhoneBookPicker(cfg, onPick = { name, number -> add(name, number) }, onBack = { mode = null })
        "manual" -> ManualContact(cfg, onSave = ::add, onBack = { mode = null })
        else -> PageLayout(stringResource(R.string.customize_add_title), onBack) {
            item { MenuCard(stringResource(R.string.customize_add_from_book), stringResource(R.string.customize_add_from_book_hint)) { mode = "book" } }
            item { MenuCard(stringResource(R.string.customize_add_manual), stringResource(R.string.customize_add_manual_hint)) { mode = "manual" } }
        }
    }
}

@Composable
private fun ManualContact(cfg: Config, onSave: (String, String) -> String?, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val badNumber = stringResource(R.string.customize_number_invalid)
    val taken = cfg.contactForNumber(number)?.let { stringResource(R.string.customize_number_taken, it.name) }
    PageLayout(
        stringResource(R.string.customize_add_manual), onBack,
        footer = {
            BigButton(stringResource(R.string.customize_save), Palette.green, height = 80.dp) {
                error = when {
                    Phone.matchKey(number) == null -> badNumber
                    taken != null -> taken
                    else -> onSave(name, number)
                }
            }
            Spacer(Modifier.height(12.dp))
        },
    ) {
        item { BigField(name, { name = it.take(40) }, stringResource(R.string.customize_contact_name)) }
        item {
            BigField(number, { number = it.filter { c -> c.isDigit() || c in "+*# " }.take(30); error = null },
                stringResource(R.string.customize_contact_number), phone = true, error = error)
        }
    }
}

/** Su agenda, con buscador: al tocar a alguien se añade (si tiene varios números, se elige cuál). */
@Composable
private fun PhoneBookPicker(cfg: Config, onPick: (String, String) -> String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var allowed by remember { mutableStateOf(PhoneBook.allowed(ctx)) }
    var denied by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; denied = !it }
    val entries by produceState<List<PhoneBook.Entry>?>(null, allowed) {
        if (allowed) value = withContext(Dispatchers.IO) { runCatching { PhoneBook.load(ctx) }.getOrDefault(emptyList()) }
    }
    var query by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf<PhoneBook.Entry?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = choosing != null) { choosing = null }

    choosing?.let { e ->
        PageLayout(e.name, { choosing = null }, hint = stringResource(R.string.customize_add_which_number)) {
            items(e.numbers) { n -> MenuCard(n.number, n.label) { error = onPick(e.name, n.number); choosing = null } }
        }
        return
    }

    PageLayout(stringResource(R.string.customize_add_from_book), onBack) {
        when {
            !allowed -> item {
                CenteredMessage(
                    stringResource(R.string.phonebook_permission_title),
                    stringResource(if (denied) R.string.phonebook_permission_denied else R.string.phonebook_permission_ask),
                )
                BigButton(stringResource(if (denied) R.string.common_open_settings else R.string.phonebook_allow), Palette.brand) {
                    if (denied) com.estudiofenix.cerca.setup.DeviceChecks.startFirst(ctx, listOf(com.estudiofenix.cerca.setup.DeviceChecks.appDetails(ctx)))
                    else askPermission.launch(Manifest.permission.READ_CONTACTS)
                }
            }
            entries == null -> item { CenteredMessage(stringResource(R.string.common_loading)) }
            entries!!.isEmpty() -> item { CenteredMessage(stringResource(R.string.phonebook_empty_title)) }
            else -> {
                item { SearchField(query, { query = it }, onSearch = { keyboard?.hide() }) }
                error?.let { item { Text(it, fontSize = 20.sp, color = MaterialTheme.colorScheme.error) } }
                // Por nombre (todas las palabras) o, si se escriben cifras, por número
                val words = query.lowercase(Locale.getDefault()).split(' ').filter { it.isNotBlank() }
                val digits = query.filter(Char::isDigit)
                val shown = entries!!.filter { e ->
                    words.all { e.name.lowercase(Locale.getDefault()).contains(it) } ||
                        (digits.length >= 3 && e.numbers.any { n -> n.number.filter(Char::isDigit).contains(digits) })
                }
                items(shown, key = { it.id }) { e ->
                    val already = e.numbers.any { cfg.contactForNumber(it.number) != null }
                    MenuCard(
                        e.name,
                        if (already) stringResource(R.string.customize_add_already) else e.numbers.firstOrNull()?.number,
                        leading = { Avatar(null, e.name, 56.dp, photoUri = e.thumbnail ?: e.photo) },
                    ) {
                        keyboard?.hide()
                        if (e.numbers.size == 1) error = onPick(e.name, e.numbers.first().number) else choosing = e
                    }
                }
            }
        }
    }
}

// ====================================================================== BOTONES DEL INICIO

@Composable
private fun homeLabels(): Map<String, String> = mapOf(
    "phone" to stringResource(R.string.home_button_phone),
    "contacts" to stringResource(R.string.home_button_contacts),
    "apps" to stringResource(R.string.home_button_apps),
    "sms" to stringResource(R.string.home_button_messages),
)

private fun homeLabel(ctx: android.content.Context, key: String, fixed: Map<String, String>): String =
    fixed[key] ?: key.removePrefix("app:").let { Apps.label(ctx, it) ?: it }

@Composable
private fun HomeButtonsPage(cfg: Config, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val home = cfg.ui.home
    val wide = cfg.ui.wide
    val labels = homeLabels()
    val icons = remember { mutableMapOf<String, ImageBitmap>() }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = adding) { adding = false }

    /**
     * Sobre lo guardado ahora mismo (dos toques seguidos no se pisan), y siempre los dos: cuáles (en orden) y cuáles
     * ocupan toda la fila.
     */
    fun save(change: (List<String>, Set<String>) -> Pair<List<String>, Set<String>>) = LocalConfig.edit(ctx, LocalConfig.HOME) {
        val (buttons, wideOnes) = change(it.ui.home, it.ui.wide)
        it.copy(ui = it.ui.copy(homeButtons = buttons, homeWide = buttons.filter { k -> k in wideOnes }))
    }
    fun move(key: String, delta: Int) = save { b, w -> b.moved(b.indexOf(key), delta) to w }

    if (adding) {
        AddHomeButton(home.toSet(), labels, onAdd = { key ->
            adding = false
            save { b, w -> (b + key).distinct().take(UiConfig.MAX_HOME_BUTTONS) to w }
        }, onBack = { adding = false })
        return
    }

    PageLayout(
        stringResource(R.string.customize_home_title), onBack,
        hint = stringResource(R.string.customize_home_hint),
        footer = {
            if (home.size < UiConfig.MAX_HOME_BUTTONS) {
                BigButton(stringResource(R.string.customize_home_add), Palette.green, height = 80.dp, icon = Icons.Filled.Add) { adding = true }
            } else Hint(pluralStringResource(R.plurals.customize_home_max, UiConfig.MAX_HOME_BUTTONS, UiConfig.MAX_HOME_BUTTONS))
            Spacer(Modifier.height(12.dp))
        },
    ) {
        item { HomePreview(UiConfig.homeRows(home) { it in wide }.map { row -> row.map { homeLabel(ctx, it, labels) } }, cfg.sos.show) }
        if (home.isEmpty()) item { Hint(stringResource(R.string.customize_home_empty)) }
        itemsIndexed(home, key = { _, k -> k }) { i, key ->
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface).border(strongBorder(), shape).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (key.startsWith("app:")) {
                        appIcon(key.removePrefix("app:"), icons)?.let { Image(it, null, Modifier.size(44.dp)) }
                        Spacer(Modifier.width(10.dp))
                    }
                    FitText(homeLabel(ctx, key, labels), 24.sp, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2,
                        color = MaterialTheme.colorScheme.onSurface)
                    SquareButton(Icons.Filled.Close, stringResource(R.string.customize_remove), tint = Palette.red) { removing = key }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segmented(
                        listOf(stringResource(R.string.customize_size_normal), stringResource(R.string.customize_size_big)),
                        selected = if (key in wide) 1 else 0, modifier = Modifier.weight(1f),
                    ) { big -> save { b, w -> b to (if (big == 1) w + key else w - key) } }
                    SquareButton(Icons.Filled.KeyboardArrowUp, stringResource(R.string.customize_move_up), enabled = i > 0) { move(key, -1) }
                    SquareButton(Icons.Filled.KeyboardArrowDown, stringResource(R.string.customize_move_down), enabled = i < home.lastIndex) {
                        move(key, 1)
                    }
                }
            }
        }
        if ("apps" !in home) item { Hint(stringResource(R.string.customize_home_no_apps)) }
    }

    removing?.let { key ->
        ConfirmDialog(
            stringResource(R.string.customize_home_remove_confirm, homeLabel(ctx, key, labels)),
            stringResource(R.string.customize_remove),
            onConfirm = { removing = null; save { b, w -> (b - key) to (w - key) } },
            onDismiss = { removing = null },
        )
    }
}

/** Así quedan en el inicio, en pequeño: el SOS y los botones (de dos en dos o a toda la fila). */
@Composable
private fun HomePreview(rows: List<List<String>>, showSos: Boolean) {
    if (rows.isEmpty() && !showSos) return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.customize_preview), fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showSos) Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.red.copy(alpha = 0.85f)).padding(8.dp),
            contentAlignment = Alignment.Center,
        ) { Text("SOS", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White) }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { label ->
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface).border(strongBorder(), RoundedCornerShape(12.dp)).padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        FitText(label, 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddHomeButton(taken: Set<String>, labels: Map<String, String>, onAdd: (String) -> Unit, onBack: () -> Unit) {
    var choosingApp by remember { mutableStateOf(false) }
    BackHandler(enabled = choosingApp) { choosingApp = false }
    if (choosingApp) {
        AppPicker(stringResource(R.string.customize_home_add_app), exclude = taken.map { it.removePrefix("app:") }.toSet(),
            onPick = { onAdd("app:$it") }, onBack = { choosingApp = false })
        return
    }
    val hints = mapOf(
        "phone" to stringResource(R.string.customize_home_hint_phone),
        "contacts" to stringResource(R.string.customize_home_hint_contacts),
        "apps" to stringResource(R.string.customize_home_hint_apps),
        "sms" to stringResource(R.string.customize_home_hint_sms),
    )
    PageLayout(stringResource(R.string.customize_home_add), onBack) {
        items(UiConfig.HOME_BUTTONS.filter { it !in taken }) { key -> MenuCard(labels.getValue(key), hints[key]) { onAdd(key) } }
        item { MenuCard(stringResource(R.string.customize_home_add_app), stringResource(R.string.customize_home_add_app_hint)) { choosingApp = true } }
    }
}

/** Las apps del móvil (las de mensajería primero), con buscador. Devuelve el paquete. */
@Composable
private fun AppPicker(title: String, exclude: Set<String>, onPick: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val apps by produceState<List<AppEntry>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { Apps.launchable(ctx) }.getOrDefault(emptyList())
                .sortedWith(compareBy<AppEntry> { MessengerApps.POPULAR.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } })
        }
    }
    val icons = remember { mutableMapOf<String, ImageBitmap>() }
    var query by remember { mutableStateOf("") }
    PageLayout(title, onBack) {
        val list = apps
        if (list == null) {
            item { CenteredMessage(stringResource(R.string.common_loading)) }
            return@PageLayout
        }
        item { SearchField(query, { query = it }, onSearch = { keyboard?.hide() }, hint = stringResource(R.string.customize_search_app)) }
        val shown = list.filter { it.pkg !in exclude && (query.isBlank() || it.label.contains(query.trim(), ignoreCase = true)) }
        items(shown, key = { it.pkg }) { app ->
            MenuCard(app.label, null, leading = {
                val icon = appIcon(app.pkg, icons)
                if (icon != null) Image(icon, null, Modifier.size(48.dp)) else Spacer(Modifier.size(48.dp))
            }) { keyboard?.hide(); onPick(app.pkg) }
        }
    }
}

// ====================================================================== SOS

@Composable
private fun SosPage(cfg: Config, paired: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val sos = cfg.sos
    fun save(change: (Config) -> Config) = LocalConfig.edit(ctx, LocalConfig.SOS, change)
    var number by remember { mutableStateOf(sos.number) }
    val defaultNumber = HomeCountry.current(ctx)?.sos ?: "112"

    PageLayout(
        stringResource(R.string.customize_sos_title), onBack,
        hint = stringResource(if (paired) R.string.customize_sos_hint_paired else R.string.customize_sos_hint_unpaired),
    ) {
        item { SectionLabel(stringResource(R.string.customize_sos_show_question)) }
        item { OptionCard(stringResource(R.string.customize_sos_show_yes), sos.show) { save { it.copy(sos = it.sos.copy(show = true)) } } }
        item {
            OptionCard(stringResource(R.string.customize_sos_show_no), !sos.show, hint = stringResource(R.string.customize_sos_show_no_hint)) {
                save { it.copy(sos = it.sos.copy(show = false)) }
            }
        }
        if (!sos.show) return@PageLayout

        item { SectionLabel(stringResource(R.string.customize_sos_call_question)) }
        item {
            OptionCard(
                stringResource(R.string.customize_sos_emergency, emergencyNumber(ctx, sos)), sos.call == "emergency",
                hint = stringResource(R.string.customize_sos_emergency_hint),
            ) { save { it.copy(sos = it.sos.copy(call = "emergency")) } }
        }
        val noContacts = cfg.contacts.isEmpty()
        item {
            OptionCard(
                stringResource(R.string.customize_sos_contact), sos.call == "contact",
                hint = if (noContacts) stringResource(R.string.customize_sos_contact_add_first)
                else cfg.sosContact?.let { stringResource(R.string.customize_sos_calls_name, it.name) },
                enabled = !noContacts || sos.call == "contact",
            ) { save { it.copy(sos = it.sos.copy(call = "contact")) } }
        }
        item {
            OptionCard(
                stringResource(R.string.customize_sos_nobody), sos.call == "none",
                hint = stringResource(if (paired) R.string.customize_sos_nobody_hint_paired else R.string.customize_sos_nobody_hint_unpaired),
            ) { save { it.copy(sos = it.sos.copy(call = "none")) } }
        }

        if (sos.call == "contact" && !noContacts) {
            item { SectionLabel(stringResource(R.string.customize_sos_which_contact)) }
            items(cfg.contacts.distinctBy { it.id }, key = { "sos-" + it.id }) { c ->
                OptionCard(c.name, cfg.sosContact?.id == c.id, hint = c.phone, leading = { Avatar(c.photo, c.name, 48.dp, photoUri = rememberBookPhoto(c)) }) {
                    save { it.copy(sosContactId = c.id) }
                }
            }
        }
        if (sos.call == "emergency") {
            item { SectionLabel(stringResource(R.string.customize_sos_number)) }
            item {
                BigField(
                    number,
                    { v -> number = v.filter(Char::isDigit).take(15); save { it.copy(sos = it.sos.copy(number = number)) } },
                    stringResource(R.string.customize_sos_number), placeholder = defaultNumber, phone = true,
                )
            }
            item { Hint(stringResource(R.string.customize_sos_number_hint, defaultNumber)) }
        }
    }
}

// ====================================================================== LETRA Y COLORES

private val TEXT_SIZES = listOf(
    1.0f to R.string.customize_text_normal,
    1.2f to R.string.customize_text_big,
    1.4f to R.string.customize_text_bigger,
    1.6f to R.string.customize_text_huge,
)

@Composable
private fun TextPage(cfg: Config, onBack: () -> Unit) {
    val ctx = LocalContext.current
    fun save(change: (UiConfig) -> UiConfig) = LocalConfig.edit(ctx, LocalConfig.TEXT) { it.copy(ui = change(it.ui)) }
    val current = cfg.ui.fontScale
    PageLayout(stringResource(R.string.customize_text_title), onBack, hint = stringResource(R.string.customize_text_hint)) {
        item { SectionLabel(stringResource(R.string.customize_text_size)) }
        items(TEXT_SIZES) { (scale, label) ->
            // «Aa» del tamaño que tendría (la pantalla ya está con la letra elegida ahora)
            OptionCard(stringResource(label), abs(current - scale) < 0.05f, leading = {
                Text("Aa", fontSize = (24f * scale / current).sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }) { save { it.copy(fontScale = scale) } }
        }
        item { SectionLabel(stringResource(R.string.customize_colors_title)) }
        item {
            OptionCard(stringResource(R.string.customize_colors_normal), !cfg.ui.highContrast, hint = stringResource(R.string.customize_colors_normal_hint)) {
                save { it.copy(highContrast = false) }
            }
        }
        item {
            OptionCard(stringResource(R.string.customize_colors_contrast), cfg.ui.highContrast, hint = stringResource(R.string.customize_colors_contrast_hint)) {
                save { it.copy(highContrast = true) }
            }
        }
    }
}

// ====================================================================== DENTRO DE UN CONTACTO

@Composable
private fun contactButtonLabels(): Map<String, String> = mapOf(
    "call" to stringResource(R.string.common_call),
    "video" to stringResource(R.string.contact_video_call),
    "chat" to stringResource(R.string.contact_send_message),
    "sms" to stringResource(R.string.contact_sms),
    "back" to stringResource(R.string.common_back),
)

@Composable
private fun ContactButtonsPage(cfg: Config, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val ui = cfg.ui
    val on = ui.contact
    val labels = contactButtonLabels()
    fun save(change: (UiConfig) -> UiConfig) = LocalConfig.edit(ctx, LocalConfig.CONTACT_BUTTONS) { it.copy(ui = change(it.ui)) }
    var picking by remember { mutableStateOf<String?>(null) } // "video" | "chat": otra app
    BackHandler(enabled = picking != null) { picking = null }

    picking?.let { what ->
        AppPicker(
            stringResource(if (what == "video") R.string.customize_video_other else R.string.customize_chat_other), emptySet(),
            onPick = { pkg ->
                picking = null
                val key = MessengerApps.keyFor(pkg)
                save { if (what == "video") it.copy(videoApp = key) else it.copy(chatApp = key) }
            },
            onBack = { picking = null },
        )
        return
    }

    val hints = mapOf(
        "call" to stringResource(R.string.customize_contact_hint_call),
        "sms" to stringResource(R.string.customize_contact_hint_sms),
        "back" to stringResource(R.string.customize_contact_hint_back),
    )
    val videoWith = stringResource(R.string.customize_video_with)
    val chatWith = stringResource(R.string.customize_chat_with)
    val otherApp = stringResource(R.string.customize_other_app)
    val notInstalled = stringResource(R.string.customize_not_installed)
    PageLayout(stringResource(R.string.customize_contact_title), onBack, hint = stringResource(R.string.customize_contact_hint)) {
        items(UiConfig.CONTACT_BUTTONS) { key ->
            OptionCard(labels.getValue(key), key in on, hint = hints[key], square = true) {
                save { it.copy(contactButtons = it.contact.let { cur -> if (key in cur) cur - key else cur + key }) }
            }
        }
        if ("video" in on) messengerChoice(
            ctx, videoWith, video = true, selected = ui.videoApp, otherLabel = otherApp, notInstalled = notInstalled,
            onSelect = { k -> save { it.copy(videoApp = k) } }, onOther = { picking = "video" },
        )
        if ("chat" in on) messengerChoice(
            ctx, chatWith, video = false, selected = ui.chatApp, otherLabel = otherApp, notInstalled = notInstalled,
            onSelect = { k -> save { it.copy(chatApp = k) } }, onOther = { picking = "chat" },
        )
    }
}

/** Con qué app: las conocidas que tiene instaladas (y la elegida) y, al final, «Otra app…». */
private fun LazyListScope.messengerChoice(
    ctx: android.content.Context,
    title: String,
    video: Boolean,
    selected: String,
    otherLabel: String,
    notInstalled: String,
    onSelect: (String) -> Unit,
    onOther: () -> Unit,
) {
    val installed = { pkg: String -> Apps.installed(ctx, pkg) }
    val options = MessengerApps.options(video, selected, known = true, installed = installed)
    item { SectionLabel(title) }
    items(options, key = { "$title-$it" }) { key ->
        val missing = MessengerApps.packagesOf(key).none(installed)
        OptionCard(MessengerApps.NAMES[key] ?: key, selected == key, hint = if (missing) notInstalled else null) { onSelect(key) }
    }
    val other = selected !in options
    item(key = "$title-other") {
        OptionCard(
            if (other) Apps.label(ctx, selected.removePrefix("app:")) ?: selected.removePrefix("app:") else otherLabel, other,
            hint = if (other) otherLabel else null,
        ) { onOther() }
    }
}
