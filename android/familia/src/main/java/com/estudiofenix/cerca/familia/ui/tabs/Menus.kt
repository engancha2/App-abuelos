package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhonelinkSetup
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.CallsConfig
import com.estudiofenix.cerca.data.Countries
import com.estudiofenix.cerca.data.DeviceConfig
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.Plan
import com.estudiofenix.cerca.familia.data.SeniorDetail
import com.estudiofenix.cerca.familia.ui.FamiliaColors
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.StatusDot
import com.estudiofenix.cerca.familia.ui.ago
import com.estudiofenix.cerca.familia.plural
import com.estudiofenix.cerca.familia.str
import kotlin.math.roundToInt

/*
 * Los dos menús del botón de abajo, como en los ajustes de Android: filas con su icono, lo que tiene puesto
 * y una flecha. «Su móvil» es lo que hay en su móvil (llamadas, contactos, apps); «Ajustes», lo que se configura.
 * Cada fila abre una página («movil/registro», «ajustes/pantalla»…) con el título arriba y la flecha para volver.
 */

val CONNECTIONS_TITLE: String get() = str(R.string.menu_connections)

fun pairTitle(paired: Boolean) = str(if (paired) R.string.menu_paired else R.string.menu_pair)

/** El título de la barra de arriba para una página de los menús; null en Mapa, Avisos y los propios menús. */
fun pageTitle(route: String, detail: SeniorDetail?): String? = when (route) {
    "movil/registro" -> str(R.string.menu_call_log)
    "movil/contactos" -> str(R.string.menu_contacts)
    "movil/apps" -> str(R.string.menu_apps)
    "ajustes/llamadas" -> str(R.string.menu_calls)
    "ajustes/silencio" -> str(R.string.menu_quiet)
    "ajustes/ubicacion" -> str(R.string.menu_location)
    "ajustes/pantalla" -> str(R.string.menu_screen)
    "ajustes/pais" -> str(R.string.country_title)
    "ajustes/botones" -> BUTTONS_TITLE
    "ajustes/conexiones" -> CONNECTIONS_TITLE
    "ajustes/avisos" -> str(R.string.menu_alerts)
    "ajustes/pin" -> str(R.string.menu_pin)
    "ajustes/familia" -> str(R.string.menu_family)
    "ajustes/emparejar" -> pairTitle(detail?.paired == true)
    "ajustes/suscripcion" -> str(R.string.menu_subscription)
    "ajustes/nombre" -> str(R.string.menu_name)
    else -> null
}

// ====================================================================== Su móvil

/** «Su móvil»: cómo está (batería, conexión, Wi-Fi…) y lo que tiene dentro. */
@Composable
fun PhoneMenu(vm: SeniorViewModel, open: (String) -> Unit) {
    val detail = vm.detail ?: return
    val draft = vm.draft ?: return
    MenuColumn {
        PhoneCard(detail, locationOn = draft.location.mode != "off") { open("ajustes/emparejar") }
        MenuGroup(stringResource(R.string.menu_group_on_phone)) {
            MenuRow(Icons.Outlined.History, stringResource(R.string.menu_call_log), stringResource(R.string.menu_call_log_hint)) {
                open("movil/registro")
            }
            MenuDivider()
            val book = detail.phoneBook
            MenuRow(
                Icons.Outlined.Contacts, stringResource(R.string.menu_contacts),
                if (book != null) stringResource(R.string.menu_contacts_line_book, draft.contacts.size, book.size)
                else stringResource(R.string.menu_contacts_line, draft.contacts.size),
            ) { open("movil/contactos") }
            MenuDivider()
            val apps = detail.apps.distinctBy { it.pkg }.size
            MenuRow(
                Icons.Outlined.Apps, stringResource(R.string.menu_apps),
                when {
                    apps == 0 -> stringResource(R.string.menu_apps_no_list)
                    draft.blockedApps.isNotEmpty() -> stringResource(R.string.menu_apps_installed_hidden, apps, draft.blockedApps.size)
                    else -> stringResource(R.string.menu_apps_installed, apps)
                },
            ) { open("movil/apps") }
        }
    }
}

/** La tarjeta de arriba de «Su móvil»: modelo, si está conectado, la batería y lo que tiene encendido. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneCard(detail: SeniorDetail, locationOn: Boolean, onPair: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!detail.paired) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Outlined.PhonelinkSetup, MaterialTheme.colorScheme.secondary, 48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.map_not_paired_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Hint(stringResource(R.string.menu_not_paired_hint))
                    }
                }
                Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.menu_pair)) }
                return@Column
            }
            val st = detail.status
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.PhoneAndroid, MaterialTheme.colorScheme.primary, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        detail.device?.model ?: stringResource(R.string.menu_their_phone), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(detail.online)
                        Spacer(Modifier.width(6.dp))
                        Hint(
                            if (detail.online) stringResource(R.string.common_connected_now)
                            else stringResource(R.string.common_last_seen, ago(detail.lastSeen)),
                        )
                    }
                }
                st?.battery?.let { Battery(it, st.charging) }
            }
            if (st != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!st.isDefaultHome) Pill(stringResource(R.string.status_not_home), false)
                    if (!st.isDefaultDialer) Pill(stringResource(R.string.status_not_dialer), false)
                    if (st.airplaneMode == true) Pill(stringResource(R.string.status_airplane), false)
                    st.wifiEnabled?.let { Pill(stringResource(if (it) R.string.status_wifi_on else R.string.status_wifi_off), it) }
                    st.mobileDataEnabled?.let { Pill(stringResource(if (it) R.string.status_data_on else R.string.status_data_off), it) }
                    if (locationOn) {
                        val ok = st.locationPermission == "always" && st.locationEnabled
                        Pill(stringResource(if (ok) R.string.status_location_ok else R.string.status_location_problem), ok)
                    }
                    st.nfcEnabled?.let { Pill(stringResource(if (it) R.string.status_nfc_on else R.string.status_nfc_off), it) }
                    if (st.quietActive == true) Pill(stringResource(R.string.status_quiet), null)
                    if (st.appVersion.isNotBlank()) Pill("Grandpa ${st.appVersion}", null)
                }
            }
        }
    }
}

@Composable
private fun Battery(percent: Int, charging: Boolean) {
    val low = percent <= 20 && !charging
    val color = if (low) FamiliaColors.danger else MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            when {
                charging -> Icons.Outlined.BatteryChargingFull
                low -> Icons.Outlined.BatteryAlert
                else -> Icons.Outlined.BatteryFull
            },
            contentDescription = stringResource(if (charging) R.string.common_charging else R.string.common_battery),
            tint = if (charging) FamiliaColors.ok else color,
        )
        Text(stringResource(R.string.common_percent, percent), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

// ====================================================================== Ajustes

/** «Ajustes»: todo lo que se le configura, cada cosa con lo que tiene puesto ahora. */
@Composable
fun SettingsMenu(vm: SeniorViewModel, open: (String) -> Unit) {
    val detail = vm.detail ?: return
    val draft = vm.draft ?: return
    MenuColumn {
        MenuGroup(stringResource(R.string.menu_their_phone)) {
            MenuRow(Icons.Outlined.Call, stringResource(R.string.menu_calls), callsLine(draft.calls)) { open("ajustes/llamadas") }
            MenuDivider()
            MenuRow(Icons.Outlined.Bedtime, stringResource(R.string.menu_quiet), quietLine(draft.quiet).removePrefix("🌙 ")) { open("ajustes/silencio") }
            MenuDivider()
            val loc = draft.location
            MenuRow(
                Icons.Outlined.LocationOn, stringResource(R.string.menu_location),
                modeLabel(loc) + if (loc.zones.isNotEmpty()) " · " + pluralStringResource(R.plurals.menu_zones, loc.zones.size, loc.zones.size) else "",
            ) { open("ajustes/ubicacion") }
            MenuDivider()
            MenuRow(Icons.Outlined.TextFields, stringResource(R.string.menu_screen), screenLine(draft.ui)) { open("ajustes/pantalla") }
            MenuDivider()
            MenuRow(Icons.Outlined.TouchApp, BUTTONS_TITLE, buttonsLine(draft.ui, detail.apps)) { open("ajustes/botones") }
            MenuDivider()
            MenuRow(Icons.Outlined.Tune, CONNECTIONS_TITLE, deviceLine(draft.device)) { open("ajustes/conexiones") }
            MenuDivider()
            // Su país: el número de emergencias del SOS, el prefijo y qué llamadas son del extranjero
            val country = Countries.of(draft.country)
            MenuRow(
                Icons.Outlined.Public, stringResource(R.string.country_title),
                country?.let { stringResource(R.string.country_line, it.name(), it.sos) } ?: stringResource(R.string.country_none),
            ) { open("ajustes/pais") }
        }
        MenuGroup(stringResource(R.string.menu_group_family)) {
            MenuRow(
                Icons.Outlined.NotificationsActive, stringResource(R.string.menu_alerts),
                stringResource(R.string.menu_alerts_line, draft.alerts.lowBatteryPercent, draft.alerts.offlineHours),
            ) { open("ajustes/avisos") }
            MenuDivider()
            val n = detail.members.size
            MenuRow(
                Icons.Outlined.Group, stringResource(R.string.menu_family),
                if (n == 1) stringResource(R.string.menu_family_only_you) else pluralStringResource(R.plurals.menu_family_people, n, n),
            ) { open("ajustes/familia") }
            MenuDivider()
            MenuRow(
                Icons.Outlined.Lock, stringResource(R.string.menu_pin),
                stringResource(if (detail.config.hasPin) R.string.menu_pin_set else R.string.menu_pin_none),
                warn = !detail.config.hasPin,
            ) { open("ajustes/pin") }
        }
        MenuGroup(stringResource(R.string.menu_group_account)) {
            MenuRow(
                Icons.Outlined.PhonelinkSetup, pairTitle(detail.paired),
                if (detail.paired) detail.device?.model ?: stringResource(R.string.common_connected)
                else stringResource(R.string.menu_not_paired_yet),
                warn = !detail.paired,
            ) { open("ajustes/emparejar") }
            if (vm.plan.billingEnabled) {
                MenuDivider()
                MenuRow(Icons.Outlined.WorkspacePremium, stringResource(R.string.menu_subscription), planLine(vm.plan)) { open("ajustes/suscripcion") }
            }
            MenuDivider()
            MenuRow(
                Icons.Outlined.Badge, stringResource(R.string.menu_name),
                if (detail.isOwner) stringResource(R.string.menu_name_owner, detail.name) else detail.name,
            ) {
                open("ajustes/nombre")
            }
        }
    }
}

private fun callsLine(c: CallsConfig): String {
    val filter = CALL_FILTERS.firstOrNull { it.first == c.filter }?.second ?: str(R.string.calls_filter_all)
    val blocked = c.blockedNumbers.size
    return filter + if (blocked > 0) " · " + plural(R.plurals.menu_calls_blocked, blocked, blocked) else ""
}

private fun screenLine(ui: UiConfig): String =
    str(if (ui.highContrast) R.string.menu_screen_font_contrast else R.string.menu_screen_font, (ui.fontScale * 100).roundToInt())

private fun deviceLine(d: DeviceConfig): String {
    val parts = listOfNotNull(
        str(R.string.menu_device_location).takeIf { d.keepLocationOn },
        str(R.string.menu_device_volume).takeIf { d.volumeMax },
        str(R.string.menu_device_brightness, d.brightness).takeIf { d.brightness > 0 },
    )
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { str(R.string.menu_device_none) }
}

private fun planLine(p: Plan): String = when {
    p.isPaid -> str(if (p.autoRenew) R.string.menu_plan_active else R.string.menu_plan_cancelled)
    p.isTrial && p.trialEndsAt == null -> str(R.string.menu_plan_trial_not_started)
    p.isTrial -> (p.trialDaysLeft ?: 0).let { plural(R.plurals.menu_plan_trial_days, it, it) }
    else -> str(R.string.paywall_none)
}

// ====================================================================== Piezas

/** Columna con scroll para un menú. */
@Composable
private fun MenuColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 32.dp),
        content = content,
    )
}

/** Un grupo de filas en una tarjeta redondeada, con su nombre encima. */
@Composable
private fun MenuGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp),
    )
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(Modifier.padding(start = 72.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

/** Una fila: icono en un círculo, título, lo que tiene puesto (en rojo si [warn]) y la flecha. */
@Composable
private fun MenuRow(icon: ImageVector, title: String, subtitle: String?, warn: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
        supportingContent = subtitle?.let {
            {
                Text(
                    it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        leadingContent = { IconBubble(icon, if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        trailingContent = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Icono dentro de un círculo de su color, muy suave. */
@Composable
private fun IconBubble(icon: ImageVector, color: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.55f))
    }
}
