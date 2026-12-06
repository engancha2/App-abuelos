package com.estudiofenix.cerca.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.CercaApp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.PhoneBook
import com.estudiofenix.cerca.data.Sync
import com.estudiofenix.cerca.ui.BackButton
import com.estudiofenix.cerca.ui.BigButton
import com.estudiofenix.cerca.ui.CercaIcons
import com.estudiofenix.cerca.ui.FitText
import com.estudiofenix.cerca.ui.Palette
import com.estudiofenix.cerca.ui.rememberTap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Añadir y borrar contactos de la agenda desde el propio móvil. Añadir es fácil (nombre, número y «Guardar»);
 * borrar pide dos confirmaciones y la segunda tiene el botón al otro lado y tarda un poco en dejarse pulsar,
 * para que un doble toque sin querer nunca borre a nadie.
 */

/** Que la familia vea ya el cambio en «Su agenda», sin esperar al siguiente latido. */
private fun syncSoon(ctx: android.content.Context) {
    val app = ctx.applicationContext
    CercaApp.scope.launch { runCatching { Sync.syncNow(app) } }
}

/**
 * Hace lo que se le pase con el permiso de «modificar contactos», pidiéndolo antes si falta. Va en el mismo grupo
 * que «leer contactos»: si ese ya está, Android lo da sin preguntar. Si no lo dan, [onDenied].
 */
@Composable
private fun rememberWithWritePermission(onDenied: () -> Unit): (() -> Unit) -> Unit {
    val ctx = LocalContext.current
    val denied by rememberUpdatedState(onDenied)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val action = pending
        pending = null
        if (ok && PhoneBook.writable(ctx)) action?.invoke() else denied()
    }
    return { action ->
        if (PhoneBook.writable(ctx)) action()
        else {
            pending = action
            ask.launch(Manifest.permission.WRITE_CONTACTS)
        }
    }
}

/** «＋ Añadir», arriba a la derecha de «Contactos». */
@Composable
internal fun AddContactButton(onClick: () -> Unit) {
    val tap = rememberTap()
    Button(
        onClick = { tap(); onClick() },
        modifier = Modifier.heightIn(min = 64.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.green, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Icon(CercaIcons.Add, contentDescription = null, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.phonebook_add), fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private sealed interface Saved {
    data class Ok(val entries: List<PhoneBook.Entry>, val entry: PhoneBook.Entry?) : Saved
    data class Exists(val name: String) : Saved
    data object Failed : Saved
}

/** «Nuevo contacto»: nombre y teléfono, con letra grande. Al guardar, [onSaved] con la agenda ya releída y el nuevo. */
@Composable
fun AddContactScreen(onSaved: (List<PhoneBook.Entry>, PhoneBook.Entry?) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val onBackground = MaterialTheme.colorScheme.onBackground
    var name by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val nameFocus = remember { FocusRequester() }
    val numberFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { nameFocus.requestFocus() } }

    val needName = stringResource(R.string.phonebook_new_need_name)
    val needNumber = stringResource(R.string.phonebook_new_need_number)
    val failed = stringResource(R.string.phonebook_new_failed)
    val deniedText = stringResource(R.string.phonebook_write_denied)
    val existsText = stringResource(R.string.phonebook_new_exists)
    val withPermission = rememberWithWritePermission { error = deniedText }

    fun save() {
        val cleanName = name.trim().replace(Regex("\\s+"), " ")
        val cleanNumber = number.trim()
        when {
            cleanName.isEmpty() -> { error = needName; runCatching { nameFocus.requestFocus() }; return }
            cleanNumber.count { it.isDigit() } < 3 -> { error = needNumber; runCatching { numberFocus.requestFocus() }; return }
        }
        keyboard?.hide()
        withPermission {
            saving = true
            error = null
            scope.launch {
                val app = ctx.applicationContext
                // En el ámbito de la app: si se sale de la pantalla a medias, se termina de guardar igual
                val outcome = CercaApp.scope.async(Dispatchers.IO) {
                    PhoneBook.lookup(app, cleanNumber)?.let { return@async Saved.Exists(it.name) }
                    val id = PhoneBook.add(app, cleanName, cleanNumber) ?: return@async Saved.Failed
                    val entries = runCatching { PhoneBook.load(app) }.getOrDefault(emptyList())
                    Saved.Ok(entries, entries.firstOrNull { it.id == id })
                }.await()
                saving = false
                when (outcome) {
                    is Saved.Ok -> {
                        syncSoon(app)
                        onSaved(outcome.entries, outcome.entry)
                    }
                    is Saved.Exists -> error = existsText.format(outcome.name)
                    Saved.Failed -> error = failed
                }
            }
        }
    }

    // safeDrawingPadding incluye el teclado: con él abierto, los botones quedan encima y lo escrito se desliza
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            FitText(stringResource(R.string.phonebook_new_title), 32.sp, Modifier.padding(bottom = 16.dp),
                fontWeight = FontWeight.Bold, maxLines = 1, color = onBackground)
            BigField(
                label = stringResource(R.string.phonebook_new_name),
                value = name,
                onChange = { name = it.take(60); error = null },
                modifier = Modifier.focusRequester(nameFocus),
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                actions = KeyboardActions(onNext = { runCatching { numberFocus.requestFocus() } }),
            )
            Spacer(Modifier.height(16.dp))
            BigField(
                label = stringResource(R.string.phonebook_new_number),
                value = number,
                // Solo lo que se puede marcar: cifras, + al principio, espacios…
                onChange = { v -> number = v.filter { it.isDigit() || it in "+ *#-()" }.take(30); error = null },
                modifier = Modifier.focusRequester(numberFocus),
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                actions = KeyboardActions(onDone = { save() }),
            )
            error?.let {
                Text(it, fontSize = 22.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        BigButton(
            stringResource(if (saving) R.string.phonebook_saving else R.string.phonebook_new_save),
            Palette.green, enabled = !saving, icon = CercaIcons.Check,
        ) { save() }
        Spacer(Modifier.height(12.dp))
        BackButton(onBack)
    }
}

@Composable
private fun BigField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier,
    keyboard: KeyboardOptions,
    actions: KeyboardActions,
) {
    Text(label, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(bottom = 6.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 72.dp),
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 26.sp),
        shape = RoundedCornerShape(20.dp),
        keyboardOptions = keyboard,
        keyboardActions = actions,
    )
}

/**
 * «Borrar contacto», en su ficha. Dos preguntas: «¿Borrar a …?» y «¿Seguro?». En la segunda, «Borrar para
 * siempre» está a la izquierda (donde antes estaba «Cancelar») y no se deja pulsar hasta pasado un segundo y medio.
 */
@Composable
fun DeleteContactButton(e: PhoneBook.Entry, favorite: Boolean, enabled: Boolean, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tap = rememberTap()
    val red = MaterialTheme.colorScheme.error
    var step by remember { mutableStateOf(0) } // 0 nada, 1 «¿Borrar?», 2 «¿Seguro?»
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.phonebook_delete_failed)
    val deniedText = stringResource(R.string.phonebook_write_denied)
    val withPermission = rememberWithWritePermission { error = deniedText }
    val key = e.lookupKey ?: return

    fun delete() = withPermission {
        deleting = true
        error = null
        scope.launch {
            val app = ctx.applicationContext
            val ok = CercaApp.scope.async(Dispatchers.IO) { PhoneBook.delete(app, key) }.await()
            deleting = false
            if (ok) {
                syncSoon(app)
                onDeleted()
            } else error = failed
        }
    }

    OutlinedButton(
        onClick = { tap(); error = null; step = 1 },
        enabled = enabled && !deleting,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(2.dp, red),
    ) {
        if (deleting) CircularProgressIndicator(Modifier.size(28.dp), color = red, strokeWidth = 3.dp)
        else Icon(CercaIcons.Delete, contentDescription = null, tint = red, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(10.dp))
        FitText(stringResource(if (deleting) R.string.phonebook_deleting else R.string.phonebook_delete), 22.sp,
            textAlign = TextAlign.Center, maxLines = 2, color = red)
    }
    error?.let { Text(it, fontSize = 22.sp, textAlign = TextAlign.Center, color = red, modifier = Modifier.padding(top = 8.dp)) }

    if (step == 1) AlertDialog(
        onDismissRequest = { step = 0 },
        title = { Text(stringResource(R.string.phonebook_delete_title, e.name), fontSize = 26.sp) },
        text = {
            Text(stringResource(if (favorite) R.string.phonebook_delete_body_favorite else R.string.phonebook_delete_body), fontSize = 20.sp)
        },
        confirmButton = {
            TextButton(onClick = { tap(); step = 2 }) { Text(stringResource(R.string.phonebook_delete_yes), fontSize = 20.sp, color = red) }
        },
        dismissButton = {
            TextButton(onClick = { tap(); step = 0 }) { Text(stringResource(R.string.common_cancel), fontSize = 20.sp) }
        },
    )
    if (step == 2) {
        var armed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(1500)
            armed = true
        }
        AlertDialog(
            onDismissRequest = { step = 0 },
            title = { Text(stringResource(R.string.phonebook_delete_sure_title), fontSize = 26.sp) },
            text = { Text(stringResource(R.string.phonebook_delete_sure_body, e.name), fontSize = 20.sp) },
            // Al revés que en la primera: un segundo toque en el mismo sitio deja el contacto como estaba
            confirmButton = {
                TextButton(onClick = { tap(); step = 0 }) { Text(stringResource(R.string.phonebook_delete_keep), fontSize = 20.sp) }
            },
            dismissButton = {
                TextButton(onClick = { tap(); step = 0; delete() }, enabled = armed) {
                    Text(stringResource(R.string.phonebook_delete_forever), fontSize = 20.sp, color = if (armed) red else red.copy(alpha = 0.4f))
                }
            },
        )
    }
}
