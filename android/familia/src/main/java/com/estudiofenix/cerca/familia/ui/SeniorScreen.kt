package com.estudiofenix.cerca.familia.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.SeniorDetail
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.tabs.AlertsTab
import com.estudiofenix.cerca.familia.ui.tabs.AppsTab
import com.estudiofenix.cerca.familia.ui.tabs.ButtonsPage
import com.estudiofenix.cerca.familia.ui.tabs.CallLogPage
import com.estudiofenix.cerca.familia.ui.tabs.CallsTab
import com.estudiofenix.cerca.familia.ui.tabs.ContactsTab
import com.estudiofenix.cerca.familia.ui.tabs.LocationTab
import com.estudiofenix.cerca.familia.ui.tabs.MapTab
import com.estudiofenix.cerca.familia.ui.tabs.PhoneMenu
import com.estudiofenix.cerca.familia.ui.tabs.QuietPage
import com.estudiofenix.cerca.familia.ui.tabs.SettingsMenu
import com.estudiofenix.cerca.familia.ui.tabs.SettingsPage
import com.estudiofenix.cerca.familia.ui.tabs.pageTitle

/**
 * El menú de abajo: lo que pasa (Mapa, Avisos), lo que tiene su móvil y lo que se le configura.
 * «Su móvil» y «Ajustes» abren un menú; cada fila, una página («movil/registro», «ajustes/pantalla»…).
 */
private enum class Section(val key: String, @StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    MAPA("mapa", R.string.menu_map, Icons.Outlined.Map, Icons.Filled.Map),
    AVISOS("avisos", R.string.menu_alerts, Icons.Outlined.Notifications, Icons.Filled.Notifications),
    MOVIL("movil", R.string.menu_their_phone, Icons.Outlined.PhoneAndroid, Icons.Filled.PhoneAndroid),
    AJUSTES("ajustes", R.string.menu_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}

/** Las pestañas de antes (estado guardado de una versión vieja…) a su sitio nuevo. */
private fun normalize(route: String): String = when (route) {
    "contactos" -> "movil/contactos"
    "apps" -> "movil/apps"
    "llamadas" -> "ajustes/llamadas"
    "ubicacion" -> "ajustes/ubicacion"
    else -> route
}

/** La ficha de una persona mayor: el menú abajo y, si hay cambios, la barra de "Guardar" encima de él. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeniorScreen(seniorId: Long, tab: String, onTab: (String) -> Unit, onBack: () -> Unit) {
    val vm: SeniorViewModel = viewModel(key = "senior-$seniorId") { SeniorViewModel(seniorId) }
    val snackbar = remember { SnackbarHostState() }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val route = normalize(tab)
    val section = Section.entries.firstOrNull { it.key == route.substringBefore('/') } ?: Section.MAPA
    val detail = vm.detail
    val page = pageTitle(route, detail)   // null: la portada de una sección (Mapa, Avisos o un menú)

    val leave = { if (vm.dirty) confirmLeave = true else onBack() }
    // Atrás: de una página a su menú, de otra sección al mapa y del mapa a la lista
    BackHandler {
        when {
            page != null -> onTab(section.key)
            section != Section.MAPA -> onTab(Section.MAPA.key)
            else -> leave()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = { TopTitle(page, detail) },
                    navigationIcon = {
                        IconButton(onClick = { if (page != null) onTab(section.key) else leave() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.common_refresh)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                    ),
                )
                // Mes gratis a punto de acabar o ya acabado
                PlanBanner(vm)
            }
        },
        bottomBar = {
            Column {
                if (vm.dirty) SaveBar(vm)
                BottomMenu(section, pending = detail?.pendingAlerts ?: 0) { onTab(it.key) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            CompositionLocalProvider(LocalPageTitle provides page) {
                when {
                    detail == null && vm.loadError != null -> EmptyState(
                        stringResource(R.string.common_load_failed), vm.loadError, stringResource(R.string.common_retry),
                    ) { vm.refresh() }
                    detail == null || vm.draft == null -> Loading()
                    else -> when (route) {
                        "avisos" -> AlertsTab(vm)
                        "movil" -> PhoneMenu(vm, onTab)
                        "movil/registro" -> CallLogPage(vm)
                        "movil/contactos" -> ContactsTab(vm)
                        "movil/apps" -> AppsTab(vm)
                        "ajustes" -> SettingsMenu(vm, onTab)
                        "ajustes/llamadas" -> CallsTab(vm)
                        "ajustes/silencio" -> QuietPage(vm)
                        "ajustes/ubicacion" -> LocationTab(vm)
                        "ajustes/botones" -> ButtonsPage(vm)
                        else ->
                            if (page != null && route.startsWith("ajustes/")) SettingsPage(vm, route.removePrefix("ajustes/"), onDeleted = onBack)
                            else MapTab(vm) { onTab("ajustes/emparejar") }
                    }
                }
            }
        }
    }

    PaywallSheet(vm)

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.senior_unsaved_title)) },
            text = { Text(stringResource(R.string.senior_unsaved_body)) },
            confirmButton = { TextButton(onClick = { confirmLeave = false; vm.save() }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false; vm.discard(); onBack() }) { Text(stringResource(R.string.senior_leave_without_saving)) }
            },
        )
    }
}

/** Arriba: en una portada, su nombre y cómo está su móvil; en una página, el título y su nombre debajo. */
@Composable
private fun TopTitle(page: String?, detail: SeniorDetail?) {
    Column {
        Text(page ?: detail?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
        if (detail == null) return@Column
        if (page != null) {
            Text(detail.name, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(detail.online)
                Spacer(Modifier.width(6.dp))
                Text(statusLine(detail), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun statusLine(d: SeniorDetail): String {
    if (!d.paired) return str(R.string.senior_not_paired)
    val battery = d.status?.let { st -> st.battery?.let { " · 🔋 " + str(R.string.common_percent, it) + if (st.charging) " ⚡" else "" } }.orEmpty()
    return (if (d.online) str(R.string.common_connected) else str(R.string.common_last_seen, ago(d.lastSeen))) + battery
}

@Composable
private fun BottomMenu(current: Section, pending: Int, onSelect: (Section) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Section.entries.forEach { s ->
            val selected = s == current
            NavigationBarItem(
                selected = selected,
                // Tocar la sección en la que ya estás vuelve a su menú
                onClick = { onSelect(s) },
                icon = {
                    val icon = if (selected) s.selectedIcon else s.icon
                    if (s == Section.AVISOS && pending > 0) BadgedBox(badge = { Badge { Text("$pending") } }) { Icon(icon, contentDescription = null) }
                    else Icon(icon, contentDescription = null)
                },
                label = { Text(stringResource(s.label)) },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

@Composable
private fun SaveBar(vm: SeniorViewModel) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.senior_unsaved), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            OutlinedButton(onClick = { vm.discard() }, enabled = !vm.saving) { Text(stringResource(R.string.senior_discard)) }
            Button(onClick = { vm.save() }, enabled = !vm.saving) {
                if (vm.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.senior_save_send))
            }
        }
    }
}
