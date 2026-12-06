package com.estudiofenix.cerca.familia.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.SeniorSummary
import com.estudiofenix.cerca.familia.data.Session
import com.estudiofenix.cerca.familia.data.friendlyError
import kotlinx.coroutines.launch

/** Inicio: las personas mayores que cuida esta cuenta. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeniorsScreen(onOpen: (id: Long, tab: String) -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var seniors by remember { mutableStateOf<List<SeniorSummary>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) ThemePicker { picking = false }
    val context = LocalContext.current

    suspend fun load() {
        loading = true
        try {
            seniors = FamilyApi.seniors()
            error = null
        } catch (e: Exception) {
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }
    // Al volver a la app (o de la ficha de alguien) se actualiza: batería, avisos, conexión…
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { load() } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.seniors_more_options)) }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.seniors_sign_out, Session.email.orEmpty())) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null) },
                            // Con el token, este móvil deja de recibir los avisos de esta cuenta
                            onClick = { menu = false; scope.launch { FamilyApi.logout(Session.fcmToken) } },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.theme_menu)) },
                            leadingIcon = { Icon(Icons.Outlined.DarkMode, contentDescription = null) },
                            onClick = { menu = false; picking = true },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.seniors_privacy)) },
                            leadingIcon = { Icon(Icons.Outlined.PrivacyTip, contentDescription = null) },
                            onClick = { menu = false; openUrl(context, FamilyApi.privacyUrl()) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.seniors_delete_account), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; deleting = true },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                text = { Text(stringResource(R.string.seniors_add)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading && seniors != null,
            onRefresh = { scope.launch { load() } },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val list = seniors
            when {
                list == null && error != null -> EmptyState(
                    stringResource(R.string.common_load_failed), error, stringResource(R.string.common_retry),
                ) { scope.launch { load() } }
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    stringResource(R.string.seniors_empty_title),
                    stringResource(R.string.seniors_empty_body),
                    stringResource(R.string.seniors_add),
                ) { adding = true }
                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Si cuida de varios: dónde está cada uno, de un vistazo (tocar a uno abre su ficha)
                    if (list.any { it.lastLocation != null }) item(key = "mapa") {
                        Text(stringResource(if (list.size > 1) R.string.seniors_where_each else R.string.seniors_where_one), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        FamilyMap(list, onOpen = { id -> onOpen(id, "mapa") }, Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(24.dp)))
                    }
                    items(list, key = { it.id }) { s -> SeniorCard(s) { onOpen(s.id, if (s.paired) "mapa" else "ajustes/emparejar") } }
                    if (error != null) item { Hint(error!!) }
                }
            }
        }
    }

    if (deleting) {
        DeleteAccountDialog(
            onDismiss = { deleting = false },
            // Al borrarla se cierra la sesión y la app vuelve sola a la pantalla de entrar
            onDeleted = { mustCancel ->
                deleting = false
                if (mustCancel) openPlaySubscriptions(context)
            },
        )
    }

    if (adding) {
        AddSeniorDialog(
            onDismiss = { adding = false },
            onAdd = { name ->
                scope.launch {
                    try {
                        val id = FamilyApi.createSenior(name)
                        adding = false
                        onOpen(id, "ajustes/emparejar") // lo primero: generar el código para su móvil
                    } catch (e: Exception) {
                        snackbar.showSnackbar(friendlyError(e))
                    }
                }
            },
        )
    }
}

@Composable
private fun SeniorCard(s: SeniorSummary, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            // Su inicial en un círculo, con el punto verde (conectado) o gris en la esquina
            Box {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        s.name.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Box(
                    Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) { StatusDot(s.online) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val status = s.status
                Text(
                    when {
                        !s.paired -> stringResource(R.string.seniors_not_connected)
                        s.online -> stringResource(R.string.common_connected) +
                            (status?.battery?.let { " · 🔋 " + stringResource(R.string.common_percent, it) + if (status.charging) " ⚡" else "" } ?: "")
                        else -> stringResource(R.string.common_last_seen, ago(s.lastSeen)) +
                            (status?.battery?.let { " · 🔋 " + stringResource(R.string.common_percent, it) } ?: "")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if ((status?.battery ?: 100) <= 20 && status?.charging != true) FamiliaColors.danger
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (s.pendingAlerts > 0) Badge { Text("${s.pendingAlerts}") }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/**
 * Borrar la cuenta (Google Play lo exige dentro de la app). Pide la contraseña y explica qué se borra.
 * [onDeleted] recibe true si pagaba una suscripción: hay que cancelarla en Google Play, no se cancela sola.
 */
@Composable
private fun DeleteAccountDialog(onDismiss: () -> Unit, onDeleted: (mustCancelSubscription: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.seniors_delete_account)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.seniors_delete_body))
                Text(stringResource(R.string.seniors_delete_subscription), fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    password, { password = it; error = null }, label = { Text(stringResource(R.string.seniors_your_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = error != null, supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotEmpty() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            onDeleted(FamilyApi.deleteAccount(password))
                        } catch (e: Exception) {
                            error = friendlyError(e)
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.seniors_delete_forever), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Abre una página en el navegador. */
fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Composable
private fun AddSeniorDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.seniors_add)) },
        text = {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.seniors_name_hint)) }, singleLine = true)
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onAdd(name) }) { Text(stringResource(R.string.common_add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
