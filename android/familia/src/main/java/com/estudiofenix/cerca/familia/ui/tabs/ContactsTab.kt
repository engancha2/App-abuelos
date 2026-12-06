package com.estudiofenix.cerca.familia.ui.tabs

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.estudiofenix.cerca.data.BookContact
import com.estudiofenix.cerca.data.Config
import com.estudiofenix.cerca.data.Contact
import com.estudiofenix.cerca.data.Countries
import com.estudiofenix.cerca.data.Phone
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.EmptyState
import com.estudiofenix.cerca.familia.ui.FamiliaColors
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.ago
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

// Los mismos límites que sanitizeConfig() en el servidor
private const val MAX_CONTACTS = 12
private const val MAX_NAME = 40

/** De su agenda se enseñan como mucho estos a la vez; el resto, buscando. */
/** Los de su agenda que se pintan de una vez; «Ver más» pinta otros tantos (con 1000 contactos, todos a la vez irían a tirones). */
private const val BOOK_SHOWN = 100

/**
 * Lo que se está escribiendo en el formulario. [id] null = contacto nuevo.
 * [options]: los números de ese contacto en su agenda, para elegir cuál se usa si tiene varios.
 */
private data class ContactForm(
    val id: String? = null,
    val name: String = "",
    val phone: String = "",
    val whatsapp: Boolean = false,
    val options: List<String> = emptyList(),
)

// Para que el formulario a medias sobreviva a girar el móvil
private val ContactFormSaver = Saver<ContactForm?, List<Any?>>(
    save = { f -> f?.let { listOf(it.id, it.name, it.phone, it.whatsapp, ArrayList(it.options)) } },
    restore = {
        ContactForm(it[0] as String?, it[1] as String, it[2] as String, it[3] as Boolean, (it[4] as List<*>).filterIsInstance<String>())
    },
)

/**
 * Pestaña «Contactos», como tabContacts del panel: los favoritos que salen en grande en su pantalla de inicio,
 * en este orden. Uno de ellos es el del botón SOS.
 */
@Composable
fun ContactsTab(vm: SeniorViewModel) {
    val draft = vm.draft ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts = draft.contacts
    val sosId = draft.sosContact?.id   // sin elegir, el SOS llama al primero (igual que en su móvil)
    val full = contacts.size >= MAX_CONTACTS

    var form by rememberSaveable(stateSaver = ContactFormSaver) { mutableStateOf<ContactForm?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingBook by remember { mutableStateOf<BookContact?>(null) }   // de su agenda, para borrarlo
    var photoFor by rememberSaveable { mutableStateOf<String?>(null) }
    var uploading by remember { mutableStateOf(emptySet<String>()) }

    // Foto: el selector de fotos de Android (no pide permisos). Se recorta aquí y se sube ya reducida.
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = photoFor
        photoFor = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        uploading = uploading + id
        vm.launch {
            try {
                val jpeg = contactPhotoJpeg(context.applicationContext, uri)
                val path = FamilyApi.uploadPhoto(vm.seniorId, jpeg)
                vm.edit { cfg -> cfg.copy(contacts = cfg.contacts.map { if (it.id == id) it.copy(photo = path) else it }) }
            } finally {
                uploading = uploading - id
            }
        }
    }

    // Foto para un contacto de SU agenda (no del inicio): se sube y su móvil la guarda en ese contacto
    var bookPhotoFor by rememberSaveable { mutableStateOf<String?>(null) }   // clave del contacto
    val pickBookPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val key = bookPhotoFor
        bookPhotoFor = null
        if (uri == null || key == null) return@rememberLauncherForActivityResult
        uploading = uploading + "book:$key"
        vm.launch {
            try {
                val jpeg = contactPhotoJpeg(context.applicationContext, uri)
                val path = FamilyApi.uploadPhoto(vm.seniorId, jpeg)
                val r = FamilyApi.setBookPhoto(vm.seniorId, key, path)
                vm.reload()
                vm.toast(
                    when {
                        r.needsUpdate -> str(R.string.contacts_photo_needs_update)
                        r.live -> str(R.string.contacts_photo_set)
                        else -> str(R.string.contacts_photo_pending)
                    },
                )
            } finally {
                uploading = uploading - "book:$key"
            }
        }
    }

    // "Elegir de mi agenda": el selector de teléfonos de Android. Da permiso para leer solo esa fila,
    // así que no hace falta pedir acceso a toda la agenda. Rellena el formulario para revisarlo.
    val pickFromAgenda = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        scope.launch {
            val picked = readAgendaPhone(context.applicationContext, uri)
            if (picked == null) {
                vm.toast(str(R.string.contacts_pick_failed))
            } else {
                val (name, phone) = picked
                form = (form ?: ContactForm()).copy(name = name.trim().take(MAX_NAME), phone = phone.trim())
            }
        }
    }

    fun openAgenda() {
        try {
            pickFromAgenda.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (e: ActivityNotFoundException) {
            vm.toast(str(R.string.contacts_no_agenda))
        }
    }

    fun saveForm(f: ContactForm) {
        if (f.id == null && contacts.size >= MAX_CONTACTS) {
            vm.toast(str(R.string.contacts_max, MAX_CONTACTS))
            return
        }
        val name = f.name.trim().take(MAX_NAME)
        val phone = Phone.dialable(f.phone.trim())   // como lo deja el servidor: solo cifras, +, * y #
        vm.edit { cfg ->
            val list = if (f.id == null) cfg.contacts + Contact(newContactId(cfg), name, phone, null, f.whatsapp)
            else cfg.contacts.map { if (it.id == f.id) it.copy(name = name, phone = phone, whatsapp = f.whatsapp) else it }
            cfg.copy(contacts = list, sosContactId = cfg.sosContactId ?: list.firstOrNull()?.id)
        }
        form = null
        // Venía de su agenda: lo siguiente es la foto (y no olvidar guardar)
        if (f.id == null && f.options.isNotEmpty()) vm.toast(str(R.string.contacts_added_from_book, name))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Hint(stringResource(R.string.contacts_hint, MAX_CONTACTS))

        if (contacts.isEmpty()) SectionCard {
            EmptyState(stringResource(R.string.contacts_empty_title), stringResource(R.string.contacts_empty_body))
        }

        contacts.forEachIndexed { i, c ->
            key(c.id) {
                ContactCard(
                    contact = c,
                    isSos = c.id == sosId,
                    canUp = i > 0,
                    canDown = i < contacts.lastIndex,
                    uploading = c.id in uploading,
                    onUp = { vm.edit { moveContact(it, c.id, -1) } },
                    onDown = { vm.edit { moveContact(it, c.id, +1) } },
                    onPhoto = {
                        photoFor = c.id
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onEdit = { form = ContactForm(c.id, c.name, c.phone, c.whatsapp) },
                    onSos = { vm.edit { it.copy(sosContactId = c.id) } },
                    onRemove = { removing = c.id },
                )
            }
        }

        if (full) Text(
            stringResource(R.string.contacts_full, MAX_CONTACTS),
            color = FamiliaColors.warning, style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = { form = ContactForm() }, enabled = !full, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.contacts_add_button))
        }
        OutlinedButton(onClick = { openAgenda() }, enabled = !full, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.contacts_pick_from_mine))
        }

        // La agenda de SU móvil: para pasar al inicio (con foto) a quien ya tiene guardado
        vm.detail?.takeIf { it.paired }?.let { detail ->
            PhoneBookSection(
                book = detail.phoneBook,
                updatedAt = detail.phoneBookAt,
                contactsAllowed = detail.status?.contactsAllowed,
                favorites = contacts,
                hidden = draft.hiddenContacts.toSet(),
                full = full,
                uploading = uploading,
                onAdd = { entry ->
                    form = ContactForm(name = entry.name.trim().take(MAX_NAME), phone = entry.numbers.first(), options = entry.numbers)
                },
                // Sin el permiso de modificar contactos en su móvil no se puede (versiones viejas: no se sabe, se deja)
                onPhoto = if (detail.status?.contactsWritable == false) null else ({ entry ->
                    bookPhotoFor = entry.key
                    pickBookPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }),
                onHide = { entry ->
                    vm.edit { cfg -> cfg.copy(hiddenContacts = (cfg.hiddenContacts + entry.numbers.mapNotNull { Phone.matchKey(it) }).distinct()) }
                    vm.toast(str(R.string.contacts_hidden_toast, entry.name))
                },
                onShow = { entry ->
                    val keys = entry.numbers.mapNotNull { Phone.matchKey(it) }.toSet()
                    vm.edit { cfg -> cfg.copy(hiddenContacts = cfg.hiddenContacts.filter { it !in keys }) }
                },
                onDelete = if (detail.status?.contactsWritable == false) null else ({ deletingBook = it }),
            )
        }
    }

    deletingBook?.let { entry ->
        AlertDialog(
            onDismissRequest = { deletingBook = null },
            title = { Text(stringResource(R.string.contacts_delete_title, entry.name)) },
            text = {
                Text(stringResource(R.string.contacts_delete_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val key = entry.key
                        deletingBook = null
                        if (key != null) vm.launch {
                            val r = FamilyApi.deleteBookContact(vm.seniorId, key)
                            vm.reload()
                            vm.toast(
                                when {
                                    r.needsUpdate -> str(R.string.contacts_delete_needs_update)
                                    r.live -> str(R.string.contacts_deleted, entry.name)
                                    else -> str(R.string.contacts_delete_pending)
                                },
                            )
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = { TextButton(onClick = { deletingBook = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    form?.let { f ->
        val editing = f.id?.let { id -> contacts.firstOrNull { it.id == id } }
        // Aviso (sin impedirlo) si ese número ya está en la lista
        val number = Phone.matchKey(f.phone)
        val duplicate = number?.let { n -> contacts.firstOrNull { it.id != f.id && Phone.matchKey(it.phone) == n } }
        ContactFormDialog(
            form = f,
            title = when {
                f.id == null -> stringResource(R.string.contacts_add)
                editing != null -> stringResource(R.string.contacts_edit_name, editing.name)
                else -> stringResource(R.string.contacts_edit)
            },
            duplicateOf = duplicate?.name,
            // Un número de ejemplo con el prefijo de su país
            phoneExample = Countries.of(vm.draft?.country)?.let { "+${it.dial} …" } ?: "+34 600 000 000",
            onChange = { form = it },
            onAgenda = if (f.id == null) ({ openAgenda() }) else null,
            onSave = { saveForm(f) },
            onDismiss = { form = null },
        )
    }

    removing?.let { id ->
        val c = contacts.firstOrNull { it.id == id } ?: return@let
        // Si era el del SOS, pasa al primero que quede
        val nextSos = if (id == sosId) contacts.firstOrNull { it.id != id } else null
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.contacts_remove_title, c.name)) },
            text = {
                Text(
                    stringResource(R.string.contacts_remove_text) + when {
                        id != sosId -> ""
                        nextSos != null -> " " + stringResource(R.string.contacts_remove_sos_next, nextSos.name)
                        else -> " " + stringResource(R.string.contacts_remove_sos_last)
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        vm.edit { cfg ->
                            val list = cfg.contacts.filterNot { it.id == id }
                            cfg.copy(contacts = list, sosContactId = if (cfg.sosContactId == id) list.firstOrNull()?.id else cfg.sosContactId)
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.common_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class) // FlowRow: los botones bajan de línea si no caben
@Composable
private fun ContactCard(
    contact: Contact,
    isSos: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    uploading: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onPhoto: () -> Unit,
    onEdit: () -> Unit,
    onSos: () -> Unit,
    onRemove: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ContactAvatar(contact, uploading)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        contact.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isSos) SosTag()
                }
                Text(
                    contact.phone + if (contact.whatsapp) " · WhatsApp" else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val up = stringResource(R.string.contacts_move_up)
            val down = stringResource(R.string.contacts_move_down)
            IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.semantics { contentDescription = up }) {
                Text("↑", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.semantics { contentDescription = down }) {
                Text("↓", style = MaterialTheme.typography.titleLarge)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ContactAction(stringResource(if (uploading) R.string.contacts_uploading else R.string.contacts_photo), onPhoto, enabled = !uploading)
            ContactAction(stringResource(R.string.contacts_edit_button), onEdit)
            if (!isSos) ContactAction(stringResource(R.string.contacts_use_for_sos), onSos)
            ContactAction(stringResource(R.string.common_remove), onRemove, danger = true)
        }
    }
}

/** La foto redonda o, si no hay, la inicial (como en su pantalla de inicio). */
@Composable
private fun ContactAvatar(contact: Contact, uploading: Boolean) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial(contact.name), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        if (contact.photo != null) AsyncImage(
            model = FamilyApi.photoUrl(contact.photo),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        if (uploading) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun SosTag() {
    Surface(color = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError, shape = RoundedCornerShape(50)) {
        Text("SOS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun ContactAction(text: String, onClick: () -> Unit, enabled: Boolean = true, danger: Boolean = false) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        colors = if (danger) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        else ButtonDefaults.outlinedButtonColors(),
    ) { Text(text) }
}

/**
 * «Su agenda»: los contactos guardados en su móvil. Se pueden pasar al inicio, ponerles foto (se guarda en el
 * contacto de su móvil), ocultarlos en su pantalla «Contactos» (los de la operadora, por ejemplo, que a veces no
 * se pueden borrar) o borrarlos de su agenda. Los ocultos van al final, para poder volver a mostrarlos.
 */
@Composable
private fun PhoneBookSection(
    book: List<BookContact>?,
    updatedAt: Long?,
    contactsAllowed: Boolean?,
    favorites: List<Contact>,
    hidden: Set<String>,
    full: Boolean,
    uploading: Set<String>,
    onAdd: (BookContact) -> Unit,
    onPhoto: ((BookContact) -> Unit)?,
    onHide: (BookContact) -> Unit,
    onShow: (BookContact) -> Unit,
    onDelete: ((BookContact) -> Unit)?,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // Cuántos se ven: al buscar otra cosa, vuelve a empezar
    var limit by rememberSaveable(query) { mutableIntStateOf(BOOK_SHOWN) }
    SectionCard {
        Text(stringResource(R.string.contacts_book_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        when {
            book == null && contactsAllowed == false -> Hint(stringResource(R.string.contacts_book_no_permission))
            book == null -> Hint(stringResource(R.string.contacts_book_not_yet))
            book.isEmpty() -> Hint(stringResource(R.string.contacts_book_empty))
            else -> {
                fun isHidden(e: BookContact) = e.numbers.any { Phone.matchKey(it) in hidden }
                val favoriteKeys = favorites.mapNotNull { Phone.matchKey(it.phone) }.toSet()
                val pending = book.filter { e -> !isHidden(e) && e.numbers.none { Phone.matchKey(it) in favoriteKeys } }
                val hiddenEntries = book.filter(::isHidden)
                val needle = normalize(query)
                val shown = if (needle.isEmpty()) pending else pending.filter { e ->
                    normalize(e.name).contains(needle) || e.numbers.any { it.filter(Char::isDigit).contains(needle.filter(Char::isDigit).ifEmpty { "-" }) }
                }
                Hint(pluralStringResource(R.plurals.contacts_book_hint, book.size, book.size, ago(updatedAt)))
                if (pending.size > 8) OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(40) },
                    label = { Text(stringResource(R.string.contacts_book_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    pending.isEmpty() -> Hint(stringResource(R.string.contacts_book_all_done))
                    shown.isEmpty() -> Hint(stringResource(R.string.contacts_book_no_match))
                }
                val toHome = stringResource(R.string.contacts_book_to_home)
                val addPhoto = stringResource(R.string.contacts_book_add_photo)
                val hide = stringResource(R.string.contacts_book_hide)
                val delete = stringResource(R.string.contacts_book_delete)
                shown.take(limit).forEach { entry ->
                    BookRow(
                        entry, uploading = entry.key != null && "book:${entry.key}" in uploading,
                        primary = toHome to { onAdd(entry) }, primaryEnabled = !full,
                        menu = buildList {
                            // Sin clave (su móvil tiene una versión vieja) no se puede tocar el contacto en su móvil
                            if (onPhoto != null && entry.key != null) add(addPhoto to { onPhoto(entry) })
                            add(hide to { onHide(entry) })
                            if (onDelete != null && entry.key != null) add(delete to { onDelete(entry) })
                        },
                    )
                }
                if (shown.size > limit) OutlinedButton(onClick = { limit += BOOK_SHOWN }, modifier = Modifier.fillMaxWidth()) {
                    Text(pluralStringResource(R.plurals.contacts_book_more, shown.size - limit, shown.size - limit))
                }
                if (hiddenEntries.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.contacts_book_hidden_title, hiddenEntries.size), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Hint(stringResource(R.string.contacts_book_hidden_hint))
                    val show = stringResource(R.string.contacts_book_show)
                    hiddenEntries.forEach { entry ->
                        BookRow(entry, uploading = false, primary = show to { onShow(entry) }, primaryEnabled = true, menu = emptyList())
                    }
                }
            }
        }
    }
}

@Composable
private fun BookRow(
    entry: BookContact,
    uploading: Boolean,
    primary: Pair<String, () -> Unit>,
    primaryEnabled: Boolean,
    menu: List<Pair<String, () -> Unit>>,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial(entry.name), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            if (entry.photo != null) AsyncImage(
                model = FamilyApi.photoUrl(entry.photo), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
            )
            if (uploading) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface)
            Text(
                entry.numbers.joinToString(" · ") +
                    if (entry.photo == null && entry.hasPhoto == true) " · " + stringResource(R.string.contacts_book_has_photo) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = primary.second, enabled = primaryEnabled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            Text(primary.first)
        }
        if (menu.isNotEmpty()) Box {
            val moreOptions = stringResource(R.string.contacts_book_more_options, entry.name)
            IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = moreOptions }) {
                Text("⋮", style = MaterialTheme.typography.titleLarge)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                menu.forEach { (text, action) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; action() }) }
            }
        }
    }
}

/** Para buscar sin que importen mayúsculas ni tildes: «José» == «jose». */
private fun normalize(s: String): String =
    Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

@OptIn(ExperimentalLayoutApi::class) // FlowRow de los números
@Composable
private fun ContactFormDialog(
    form: ContactForm,
    title: String,
    duplicateOf: String?,
    phoneExample: String,
    onChange: (ContactForm) -> Unit,
    onAgenda: (() -> Unit)?,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val valid = form.name.isNotBlank() && Phone.dialable(form.phone).any { it.isDigit() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onAgenda != null) OutlinedButton(onClick = onAgenda, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.contacts_pick_from_mine))
                }
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { onChange(form.copy(name = it.take(MAX_NAME))) },
                    label = { Text(stringResource(R.string.contacts_form_name)) },
                    supportingText = { Text(stringResource(R.string.contacts_form_name_hint, form.name.length, MAX_NAME)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                // De su agenda, con varios números: se elige cuál
                if (form.options.size > 1) {
                    Hint(pluralStringResource(R.plurals.contacts_form_numbers, form.options.size, form.options.size))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        form.options.forEach { n ->
                            FilterChip(
                                selected = Phone.matchKey(n) == Phone.matchKey(form.phone),
                                onClick = { onChange(form.copy(phone = n)) },
                                label = { Text(n) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = form.phone,
                    onValueChange = { onChange(form.copy(phone = it)) },
                    label = { Text(stringResource(R.string.contacts_form_phone)) },
                    placeholder = { Text(phoneExample) },
                    supportingText = if (duplicateOf != null) {
                        { Text(stringResource(R.string.contacts_form_duplicate, duplicateOf), color = FamiliaColors.warning) }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .toggleable(form.whatsapp, role = Role.Checkbox) { onChange(form.copy(whatsapp = it)) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = form.whatsapp, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(stringResource(R.string.contacts_form_whatsapp), color = MaterialTheme.colorScheme.onSurface)
                        Hint(stringResource(R.string.contacts_form_whatsapp_hint))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = valid) { Text(stringResource(R.string.contacts_form_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Sube ([delta] = -1) o baja (+1) un contacto en la lista. */
private fun moveContact(cfg: Config, id: String, delta: Int): Config {
    val list = cfg.contacts.toMutableList()
    val from = list.indexOfFirst { it.id == id }
    val to = from + delta
    if (from < 0 || to !in list.indices) return cfg
    list[from] = list[to].also { list[to] = list[from] }
    return cfg.copy(contacts = list)
}

/** Id corto aleatorio, como uid() del panel ("k3j9x0qa"). */
private fun newContactId(cfg: Config): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    while (true) {
        val id = (1..8).map { alphabet.random() }.joinToString("")
        if (cfg.contacts.none { it.id == id }) return id
    }
}

/** La primera letra (o emoji) en mayúscula; "?" si no hay nombre. */
private fun initial(name: String): String {
    val n = name.trim()
    return if (n.isEmpty()) "?" else n.substring(0, n.offsetByCodePoints(0, 1)).uppercase()
}

/** Nombre y número de la fila que ha devuelto el selector de teléfonos; null si no se puede leer. */
private suspend fun readAgendaPhone(context: Context, uri: Uri): Pair<String, String>? = withContext(Dispatchers.IO) {
    runCatching {
        val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val number = c.getString(1).orEmpty()
            if (number.isBlank()) null else c.getString(0).orEmpty() to number
        }
    }.getOrNull()
}
