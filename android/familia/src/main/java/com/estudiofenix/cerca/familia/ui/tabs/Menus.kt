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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.CallsConfig
import com.estudiofenix.cerca.data.DeviceConfig
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.familia.data.Plan
import com.estudiofenix.cerca.familia.data.SeniorDetail
import com.estudiofenix.cerca.familia.ui.FamiliaColors
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.StatusDot
import com.estudiofenix.cerca.familia.ui.ago
import kotlin.math.roundToInt

/*
 * Los dos menús del botón de abajo, como en los ajustes de Android: filas con su icono, lo que tiene puesto
 * y una flecha. «Su móvil» es lo que hay en su móvil (llamadas, contactos, apps); «Ajustes», lo que se configura.
 * Cada fila abre una página («movil/registro», «ajustes/pantalla»…) con el título arriba y la flecha para volver.
 */

const val CONNECTIONS_TITLE = "Conexiones, volumen y brillo"

fun pairTitle(paired: Boolean) = if (paired) "Móvil emparejado" else "Emparejar su móvil"

/** El título de la barra de arriba para una página de los menús; null en Mapa, Avisos y los propios menús. */
fun pageTitle(route: String, detail: SeniorDetail?): String? = when (route) {
    "movil/registro" -> "Registro de llamadas"
    "movil/contactos" -> "Contactos"
    "movil/apps" -> "Aplicaciones"
    "ajustes/llamadas" -> "Llamadas"
    "ajustes/silencio" -> "No molestar"
    "ajustes/ubicacion" -> "Ubicación y zonas"
    "ajustes/pantalla" -> "Pantalla"
    "ajustes/botones" -> BUTTONS_TITLE
    "ajustes/conexiones" -> CONNECTIONS_TITLE
    "ajustes/avisos" -> "Avisos"
    "ajustes/pin" -> "PIN de ajustes"
    "ajustes/familia" -> "Familiares con acceso"
    "ajustes/emparejar" -> pairTitle(detail?.paired == true)
    "ajustes/suscripcion" -> "Suscripción"
    "ajustes/nombre" -> "Nombre"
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
        MenuGroup("En su móvil") {
            MenuRow(Icons.Outlined.History, "Registro de llamadas", "Quién le llama, las que no coge y las que parecen spam") {
                open("movil/registro")
            }
            MenuDivider()
            val book = detail.phoneBook
            MenuRow(
                Icons.Outlined.Contacts, "Contactos",
                "${draft.contacts.size} en el inicio" + if (book != null) " · ${book.size} en su agenda" else "",
            ) { open("movil/contactos") }
            MenuDivider()
            val apps = detail.apps.distinctBy { it.pkg }.size
            MenuRow(
                Icons.Outlined.Apps, "Aplicaciones",
                if (apps == 0) "Aún no ha llegado la lista de su móvil"
                else "$apps instaladas" + draft.blockedApps.size.takeIf { it > 0 }?.let { " · $it ocultas" }.orEmpty(),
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
                        Text("Su móvil aún no está emparejado", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Hint("Instala Grandpa en su móvil y conéctalo con un código.")
                    }
                }
                Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text("Emparejar su móvil") }
                return@Column
            }
            val st = detail.status
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Outlined.PhoneAndroid, MaterialTheme.colorScheme.primary, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        detail.device?.model ?: "Su móvil", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(detail.online)
                        Spacer(Modifier.width(6.dp))
                        Hint(if (detail.online) "Conectado ahora" else "Visto ${ago(detail.lastSeen)}")
                    }
                }
                st?.battery?.let { Battery(it, st.charging) }
            }
            if (st != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!st.isDefaultHome) Pill("No es la pantalla de inicio", false)
                    if (!st.isDefaultDialer) Pill("No es la app de teléfono", false)
                    if (st.airplaneMode == true) Pill("✈️ Modo avión", false)
                    st.wifiEnabled?.let { Pill(if (it) "Wi-Fi ✓" else "Wi-Fi apagado", it) }
                    st.mobileDataEnabled?.let { Pill(if (it) "Datos ✓" else "Datos apagados", it) }
                    if (locationOn) {
                        val ok = st.locationPermission == "always" && st.locationEnabled
                        Pill(if (ok) "Ubicación ✓" else "Problema con la ubicación", ok)
                    }
                    st.nfcEnabled?.let { Pill(if (it) "NFC ✓" else "NFC apagado", it) }
                    if (st.quietActive == true) Pill("🌙 No molestar", null)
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
            contentDescription = if (charging) "Cargando" else "Batería",
            tint = if (charging) FamiliaColors.ok else color,
        )
        Text("$percent %", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

// ====================================================================== Ajustes

/** «Ajustes»: todo lo que se le configura, cada cosa con lo que tiene puesto ahora. */
@Composable
fun SettingsMenu(vm: SeniorViewModel, open: (String) -> Unit) {
    val detail = vm.detail ?: return
    val draft = vm.draft ?: return
    MenuColumn {
        MenuGroup("Su móvil") {
            MenuRow(Icons.Outlined.Call, "Llamadas", callsLine(draft.calls)) { open("ajustes/llamadas") }
            MenuDivider()
            MenuRow(Icons.Outlined.Bedtime, "No molestar", quietLine(draft.quiet).removePrefix("🌙 ")) { open("ajustes/silencio") }
            MenuDivider()
            val loc = draft.location
            MenuRow(
                Icons.Outlined.LocationOn, "Ubicación y zonas",
                modeLabel(loc) + if (loc.zones.isNotEmpty()) " · ${loc.zones.size} " + (if (loc.zones.size == 1) "zona" else "zonas") else "",
            ) { open("ajustes/ubicacion") }
            MenuDivider()
            MenuRow(Icons.Outlined.TextFields, "Pantalla", screenLine(draft.ui)) { open("ajustes/pantalla") }
            MenuDivider()
            MenuRow(Icons.Outlined.TouchApp, BUTTONS_TITLE, buttonsLine(draft.ui, detail.apps)) { open("ajustes/botones") }
            MenuDivider()
            MenuRow(Icons.Outlined.Tune, CONNECTIONS_TITLE, deviceLine(draft.device)) { open("ajustes/conexiones") }
        }
        MenuGroup("Familia y seguridad") {
            MenuRow(
                Icons.Outlined.NotificationsActive, "Avisos",
                "Batería por debajo del ${draft.alerts.lowBatteryPercent} % · ${draft.alerts.offlineHours} h sin conectar",
            ) { open("ajustes/avisos") }
            MenuDivider()
            val n = detail.members.size
            MenuRow(Icons.Outlined.Group, "Familiares con acceso", if (n == 1) "Solo tú" else "$n personas") { open("ajustes/familia") }
            MenuDivider()
            MenuRow(
                Icons.Outlined.Lock, "PIN de ajustes",
                if (detail.config.hasPin) "Puesto" else "Sin PIN: cualquiera puede salir de Grandpa",
                warn = !detail.config.hasPin,
            ) { open("ajustes/pin") }
        }
        MenuGroup("Cuenta") {
            MenuRow(
                Icons.Outlined.PhonelinkSetup, pairTitle(detail.paired),
                if (detail.paired) detail.device?.model ?: "Conectado" else "Aún sin emparejar",
                warn = !detail.paired,
            ) { open("ajustes/emparejar") }
            if (vm.plan.billingEnabled) {
                MenuDivider()
                MenuRow(Icons.Outlined.WorkspacePremium, "Suscripción", planLine(vm.plan)) { open("ajustes/suscripcion") }
            }
            MenuDivider()
            MenuRow(Icons.Outlined.Badge, "Nombre", detail.name + if (detail.isOwner) " · o eliminarlo de la app" else "") {
                open("ajustes/nombre")
            }
        }
    }
}

private fun callsLine(c: CallsConfig): String {
    val filter = CALL_FILTERS.firstOrNull { it.first == c.filter }?.second ?: "Todo el mundo"
    val blocked = c.blockedNumbers.size
    return filter + if (blocked > 0) " · $blocked " + (if (blocked == 1) "bloqueado" else "bloqueados") else ""
}

private fun screenLine(ui: UiConfig): String =
    "Letra al ${(ui.fontScale * 100).roundToInt()} %" + if (ui.highContrast) " · alto contraste" else ""

private fun deviceLine(d: DeviceConfig): String {
    val parts = listOfNotNull(
        "ubicación siempre encendida".takeIf { d.keepLocationOn },
        "volumen al máximo".takeIf { d.volumeMax },
        "brillo al ${d.brightness} %".takeIf { d.brightness > 0 },
    )
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "No se toca nada" }
}

private fun planLine(p: Plan): String = when {
    p.isPaid -> if (p.autoRenew) "Activa" else "Cancelada: sigue hasta que acabe"
    p.isTrial && p.trialEndsAt == null -> "Mes gratis: empieza al conectar su móvil"
    p.isTrial -> "Mes gratis: quedan ${p.trialDaysLeft} días"
    else -> "Sin suscripción"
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
