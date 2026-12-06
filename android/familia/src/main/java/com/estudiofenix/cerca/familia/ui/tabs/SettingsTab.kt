package com.estudiofenix.cerca.familia.ui.tabs

import android.content.Context
import android.content.Intent
import android.util.Patterns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import com.estudiofenix.cerca.data.AlertsConfig
import com.estudiofenix.cerca.data.DeviceConfig
import com.estudiofenix.cerca.data.UiConfig
import com.estudiofenix.cerca.familia.BuildConfig
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.DeviceStatus
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.Member
import com.estudiofenix.cerca.familia.data.SeniorDetail
import com.estudiofenix.cerca.familia.data.Session
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.StatusDot
import com.estudiofenix.cerca.familia.ui.SubscriptionSection
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.ago
import com.estudiofenix.cerca.familia.ui.clockFmt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Una página del menú «Ajustes» (lo de tabSettings del panel, cada cosa por separado): [page] es lo que va tras
 * «ajustes/» en la ruta. [onDeleted]: tras eliminar a la persona, volver a la lista.
 * Pantalla, conexiones y avisos van al borrador (se envían con "Guardar"); lo demás se hace al momento en el servidor.
 */
@Composable
fun SettingsPage(vm: SeniorViewModel, page: String, onDeleted: () -> Unit) {
    val detail = vm.detail ?: return
    val draft = vm.draft ?: return
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
    ) {
        when (page) {
            "emparejar" -> PhoneSection(vm, detail, locationOn = draft.location.mode != "off")
            "suscripcion" -> SubscriptionSection(vm)
            "pantalla" -> ScreenSection(vm, draft.ui)
            "pais" -> CountryField(vm)
            "conexiones" -> DeviceSection(vm, draft.device, detail.status)
            "pin" -> PinSection(vm, detail.config.hasPin)
            "avisos" -> AlertSettingsSection(vm, draft.alerts)
            "familia" -> MembersSection(vm, detail)
            "nombre" -> {
                NameSection(vm, detail.name)
                if (detail.isOwner) DangerSection(vm, detail.name, onDeleted)
            }
        }
    }
}

// ---------------------------------------------------------------- Móvil

private enum class PhoneAsk { NEW_CODE, UNPAIR }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneSection(vm: SeniorViewModel, detail: SeniorDetail, locationOn: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ask by remember { mutableStateOf<PhoneAsk?>(null) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val code = detail.pairCode
    val expires = detail.pairExpires

    // Mientras hay un código, cada 3 s se mira si su móvil ya lo ha usado (como pollPairing del panel).
    // Solo con la app a la vista; al volver a ella se sigue mirando.
    LaunchedEffect(code, expires) {
        if (code == null || expires == null) return@LaunchedEffect
        val wasPaired = detail.paired
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                if (now >= expires) break
                delay(3_000)
                try {
                    vm.reload()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    continue // sin conexión: se vuelve a probar en 3 s
                }
                val fresh = vm.detail ?: continue
                // Al usarse, el servidor borra el código. Si ya había otro móvil, que no sea que ha caducado sin más.
                if (fresh.paired && fresh.pairCode == null && (!wasPaired || System.currentTimeMillis() < expires)) {
                    vm.toast(str(R.string.settings_paired_toast))
                    break
                }
            }
        }
    }

    fun newCode() {
        if (busy) return
        busy = true
        vm.launch {
            try {
                FamilyApi.pairCode(vm.seniorId)
                vm.reload()
            } finally {
                busy = false
            }
        }
    }

    fun unpair() {
        if (busy) return
        busy = true
        vm.launch {
            try {
                FamilyApi.unpair(vm.seniorId)
                vm.reload()
                vm.toast(str(R.string.settings_unpaired_toast))
            } finally {
                busy = false
            }
        }
    }

    SectionTitle(pairTitle(detail.paired))
    SectionCard {
        if (detail.paired) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(detail.online)
                Spacer(Modifier.width(10.dp))
                Text(detail.device?.model ?: stringResource(R.string.settings_paired_phone), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Hint(stringResource(R.string.common_last_seen, ago(detail.lastSeen)))
            }
            detail.status?.let { StatusPills(it, locationOn) }
            detail.status?.let { AppUpdateRow(vm, it, detail.appLatest) }
        }

        // El código: siempre que no esté emparejado y, si lo está, mientras se cambia de móvil
        if (!detail.paired || code != null) {
            if (detail.paired) {
                Text(stringResource(R.string.settings_pair_change_hint))
            } else {
                Text(boldPart(stringResource(R.string.settings_pair_install, "Grandpa"), "Grandpa"))
            }
            if (code != null && expires != null) {
                if (now < expires) {
                    PairCodeBox(code)
                    Text(
                        expiresIn(expires, now),
                        Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Hint(stringResource(R.string.settings_pair_waiting))
                    }
                    // Por si se le dicta por teléfono o WhatsApp a quien esté con él
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { shareCode(context, code) }) { Text(stringResource(R.string.settings_share_code)) }
                    }
                } else {
                    Hint(stringResource(R.string.settings_code_expired))
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (detail.paired && code == null) {
                OutlinedButton(onClick = { ask = PhoneAsk.NEW_CODE }, enabled = !busy) { Text(stringResource(R.string.settings_pair_other)) }
            } else {
                Button(onClick = { newCode() }, enabled = !busy) {
                    Text(stringResource(if (code != null) R.string.settings_generate_other else R.string.settings_generate_code))
                }
            }
            if (detail.paired) DangerButton(stringResource(R.string.settings_unpair), enabled = !busy) { ask = PhoneAsk.UNPAIR }
        }
    }

    when (ask) {
        PhoneAsk.NEW_CODE -> ConfirmDialog(
            title = stringResource(R.string.settings_pair_other_title),
            text = stringResource(R.string.settings_pair_other_body),
            confirm = stringResource(R.string.settings_generate_code),
            onConfirm = { ask = null; newCode() },
            onDismiss = { ask = null },
        )
        PhoneAsk.UNPAIR -> ConfirmDialog(
            title = stringResource(R.string.settings_unpair_title),
            text = stringResource(R.string.settings_unpair_body),
            confirm = stringResource(R.string.settings_unpair),
            danger = true,
            onConfirm = { ask = null; unpair() },
            onDismiss = { ask = null },
        )
        null -> {}
    }
}

/** Lo que cuenta el móvil: si Cerca es la pantalla de inicio y la app de teléfono, la ubicación y la versión. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusPills(st: DeviceStatus, locationOn: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Pill(stringResource(if (st.isDefaultHome) R.string.status_home_ok else R.string.status_not_home), st.isDefaultHome)
        Pill(stringResource(if (st.isDefaultDialer) R.string.status_dialer_ok else R.string.status_not_dialer), st.isDefaultDialer)
        if (locationOn) {
            val ok = st.locationPermission == "always" && st.locationEnabled
            Pill(stringResource(if (ok) R.string.status_location_ok else R.string.status_location_problem), ok)
        }
        if (st.appVersion.isNotBlank()) Pill("v${st.appVersion}", null)
    }
}

/** La Grandpa de su móvil frente a la última de la web, con «Actualizar ahora» (la de Google Play se actualiza allí). */
@Composable
private fun AppUpdateRow(vm: SeniorViewModel, st: DeviceStatus, latest: String?) {
    val version = st.appVersion
    if (version.isBlank() || latest == null || st.selfUpdate == false) return
    if (!isOlder(version, latest)) {
        Hint(stringResource(R.string.settings_app_uptodate, version))
        return
    }
    var asked by rememberSaveable(version) { mutableStateOf(false) }
    var tooOld by rememberSaveable(version) { mutableStateOf(false) }
    if (tooOld) {
        // Su versión aún no lo entiende: se pondrá sola, o se instala a mano desde la web
        val web = BuildConfig.SERVER_URL.substringAfter("://").trimEnd('/') + "/descargas"
        Hint(stringResource(R.string.settings_app_update_old, web))
        return
    }
    Text(stringResource(R.string.settings_app_outdated, version, latest))
    Button(
        onClick = {
            asked = true
            vm.launch {
                try {
                    val r = FamilyApi.updateApp(vm.seniorId)
                    if (r.needsUpdate) tooOld = true
                    else vm.toast(str(if (r.live) R.string.settings_app_update_live else R.string.settings_app_update_later))
                } catch (e: Exception) {
                    asked = false
                    throw e
                }
            }
        },
        enabled = !asked,
    ) { Text(stringResource(R.string.settings_app_update)) }
}

/** «1.0.9» es más vieja que «1.0.16» (número a número, no como texto). */
private fun isOlder(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: 0 }
    val b = than.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x < y
    }
    return false
}

/** El código en muy grande y en dos grupos ("123 456"), para leerlo de un vistazo. */
@Composable
private fun PairCodeBox(code: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Text(
            spacedCode(code),
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 3.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun spacedCode(code: String) = code.chunked(3).joinToString(" ")

/** "Caduca en 25 min" (el código dura media hora). */
private fun expiresIn(expires: Long, now: Long): String {
    val min = ((expires - now + 59_999) / 60_000).coerceAtLeast(1)
    return if (min < 60) str(R.string.settings_code_expires_in, min) else str(R.string.settings_code_expires_at, clockFmt(expires))
}

private fun shareCode(context: Context, code: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.settings_share_text, spacedCode(code)))
    context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_share_code)))
}

/** [text] con [bold] en negrita (el nombre de la app, la palabra que hay que escribir…), esté donde esté en la frase. */
private fun boldPart(text: String, bold: String): AnnotatedString = buildAnnotatedString {
    val i = text.indexOf(bold)
    if (i < 0) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, i))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
    append(text.substring(i + bold.length))
}

// ---------------------------------------------------------------- Pantalla

@Composable
private fun ScreenSection(vm: SeniorViewModel, ui: UiConfig) {
    SectionTitle(stringResource(R.string.menu_screen))
    SectionCard {
        val size = stringResource(R.string.common_percent, (ui.fontScale * 100).roundToInt())
        Text(boldPart(stringResource(R.string.settings_text_size, size), size))
        Slider(
            value = ui.fontScale,
            // De 0,1 en 0,1 y redondeado, para que no se guarde 1.2000001
            onValueChange = { v ->
                val scale = (v * 10).roundToInt() / 10f
                vm.edit { it.copy(ui = it.ui.copy(fontScale = scale)) }
            },
            valueRange = 0.8f..1.6f,
            steps = 7,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Hint(stringResource(R.string.common_percent, 80))
            Hint(stringResource(R.string.common_percent, 160))
        }
        HorizontalDivider()
        SwitchRow(stringResource(R.string.settings_high_contrast), stringResource(R.string.settings_high_contrast_hint), ui.highContrast) { v ->
            vm.edit { it.copy(ui = it.ui.copy(highContrast = v)) }
        }
        SwitchRow(stringResource(R.string.settings_show_date), null, ui.showDate) { v ->
            vm.edit { it.copy(ui = it.ui.copy(showDate = v)) }
        }
        // Los botones «Contactos» y «Mensajes» del inicio están ahora en Ajustes → «Botones» (ButtonsPage.kt)
        SwitchRow(
            stringResource(R.string.settings_menu_button),
            stringResource(R.string.settings_menu_button_hint),
            ui.showMenuButton,
        ) { v -> vm.edit { it.copy(ui = it.ui.copy(showMenuButton = v)) } }
    }
}

// ---------------------------------------------------------------- Su móvil

/**
 * «Su móvil», como en el panel: lo que Grandpa mantiene bien. Android no deja a ninguna app encender el Wi-Fi,
 * los datos o el NFC: si los apaga, le sale en el inicio un aviso grande con un botón para encenderlos.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceSection(vm: SeniorViewModel, d: DeviceConfig, st: DeviceStatus?) {
    fun change(update: (DeviceConfig) -> DeviceConfig) = vm.edit { it.copy(device = update(it.device)) }
    SectionTitle(CONNECTIONS_TITLE)
    Hint(stringResource(R.string.settings_device_hint))
    Spacer(Modifier.height(12.dp))
    SectionCard {
        if (st?.wifiEnabled != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (st.airplaneMode == true) Pill(stringResource(R.string.status_airplane), false)
                Pill(stringResource(if (st.wifiEnabled == true) R.string.status_wifi_on else R.string.status_wifi_off), st.wifiEnabled)
                Pill(stringResource(if (st.mobileDataEnabled == true) R.string.status_data_on else R.string.status_data_off), st.mobileDataEnabled)
                st.nfcEnabled?.let { Pill(stringResource(if (it) R.string.status_nfc_on else R.string.status_nfc_off), it) }
                if (st.quietActive == true) Pill(stringResource(R.string.status_quiet), null)
            }
        }
        SwitchRow(
            stringResource(R.string.settings_keep_location),
            stringResource(if (st?.secureSettings == true) R.string.settings_keep_location_auto else R.string.settings_keep_location_notice),
            d.keepLocationOn,
        ) { v -> change { it.copy(keepLocationOn = v) } }
        SwitchRow(
            stringResource(R.string.settings_warn_internet),
            stringResource(R.string.settings_warn_internet_hint),
            d.warnNoInternet,
        ) { v -> change { it.copy(warnNoInternet = v) } }
        SwitchRow(
            stringResource(R.string.settings_warn_nfc),
            stringResource(R.string.settings_warn_nfc_hint),
            d.warnNfc,
        ) { v -> change { it.copy(warnNfc = v) } }
        SwitchRow(
            stringResource(R.string.settings_volume_max),
            stringResource(R.string.settings_volume_max_hint),
            d.volumeMax,
        ) { v -> change { it.copy(volumeMax = v) } }
        SwitchRow(
            stringResource(R.string.settings_quick_settings),
            stringResource(
                if (st?.secureSettings == false) R.string.settings_quick_settings_hint_not_ready else R.string.settings_quick_settings_hint,
            ),
            d.simpleQuickSettings,
        ) { v -> change { it.copy(simpleQuickSettings = v) } }
        HorizontalDivider()
        Text(stringResource(R.string.settings_brightness), style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOf(0, 40, 60, 80, 100) + listOfNotNull(d.brightness.takeIf { it > 0 })).distinct().sorted().forEach { v ->
                FilterChip(
                    selected = d.brightness == v,
                    onClick = { change { it.copy(brightness = v) } },
                    label = { Text(if (v == 0) stringResource(R.string.settings_brightness_own) else stringResource(R.string.common_percent, v)) },
                )
            }
        }
        Hint(
            when (d.brightness) {
                0 -> stringResource(R.string.settings_brightness_untouched)
                100 -> stringResource(R.string.settings_brightness_max, d.brightness)
                else -> stringResource(R.string.settings_brightness_fixed, d.brightness)
            },
        )
    }
}

/** Fila con interruptor; se puede tocar en cualquier parte de la fila. */
@Composable
private fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Hint(hint)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

// ---------------------------------------------------------------- PIN

/** El PIN no va en el borrador: se manda al momento por su propia llamada (el servidor solo guarda el hash). */
@Composable
private fun PinSection(vm: SeniorViewModel, hasPin: Boolean) {
    val focus = LocalFocusManager.current
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val valid = pin.length in 4..8

    fun send() {
        if (!valid || busy) return
        busy = true
        focus.clearFocus()
        vm.launch {
            try {
                FamilyApi.setPin(vm.seniorId, pin)
                pin = ""
                vm.reload()
                vm.toast(str(R.string.settings_pin_saved))
            } finally {
                busy = false
            }
        }
    }

    SectionTitle(stringResource(R.string.menu_pin))
    val warn = MaterialTheme.colorScheme.secondary
    val intro = stringResource(R.string.settings_pin_intro)
    val state = stringResource(if (hasPin) R.string.settings_pin_set else R.string.settings_pin_none)
    Text(
        buildAnnotatedString {
            append(intro)
            append(" ")
            if (hasPin) append(state)
            else withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = warn)) { append(state) }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it.filter(Char::isDigit).take(8) },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(if (hasPin) R.string.settings_pin_new else R.string.settings_pin)) },
                placeholder = { Text(stringResource(R.string.settings_pin_placeholder)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { send() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send() }, enabled = valid && !busy) {
                Text(stringResource(if (hasPin) R.string.settings_pin_change else R.string.settings_pin_put))
            }
        }
    }
}

// ---------------------------------------------------------------- Avisos

@Composable
private fun AlertSettingsSection(vm: SeniorViewModel, alerts: AlertsConfig) {
    SectionTitle(stringResource(R.string.menu_alerts))
    SectionCard {
        NumberRow(stringResource(R.string.settings_low_battery), alerts.lowBatteryPercent, 5..50) { v ->
            vm.edit { it.copy(alerts = it.alerts.copy(lowBatteryPercent = v)) }
        }
        NumberRow(stringResource(R.string.settings_offline_hours), alerts.offlineHours, 1..72) { v ->
            vm.edit { it.copy(alerts = it.alerts.copy(offlineHours = v)) }
        }
    }
}

/**
 * Número con sus límites (los de sanitizeConfig del servidor). Al borrador solo pasa un valor válido;
 * si se deja a medias o fuera de rango, al salir del campo vuelve al último bueno.
 */
@Composable
private fun NumberRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(value.toString()) }
    // Si cambia desde fuera (Descartar, Guardar…), se enseña el nuevo
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = value.toString() }
    val ok = text.toIntOrNull()?.let { it in range } == true

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            Text(
                stringResource(if (ok) R.string.settings_range else R.string.settings_range_error, range.first, range.last),
                style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        OutlinedTextField(
            value = text,
            onValueChange = { t ->
                text = t.filter(Char::isDigit).take(3)
                text.toIntOrNull()?.takeIf { it in range }?.let(onChange)
            },
            modifier = Modifier.width(96.dp).onFocusChanged { if (!it.isFocused) text = value.toString() },
            singleLine = true,
            isError = !ok,
            textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
}

// ---------------------------------------------------------------- Familia

@Composable
private fun MembersSection(vm: SeniorViewModel, detail: SeniorDetail) {
    val focus = LocalFocusManager.current
    var email by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Member?>(null) }
    val me = Session.email
    val valid = Patterns.EMAIL_ADDRESS.matcher(email).matches()

    fun invite() {
        if (!valid || busy) return
        busy = true
        focus.clearFocus()
        vm.launch {
            try {
                FamilyApi.addMember(vm.seniorId, email)
                email = ""
                vm.reload()
                vm.toast(str(R.string.settings_member_added))
            } finally {
                busy = false
            }
        }
    }

    SectionTitle(stringResource(R.string.menu_family))
    SectionCard {
        detail.members.forEach { m ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (me.equals(m.email, ignoreCase = true)) stringResource(R.string.settings_member_you, m.name) else m.name,
                        fontWeight = FontWeight.Medium,
                    )
                    Hint(m.email)
                }
                when {
                    m.role == "owner" -> Pill(stringResource(R.string.settings_member_owner), null)
                    // Solo quien lo creó puede quitar a los demás
                    detail.isOwner -> TextButton(
                        onClick = { removing = m },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.common_remove)) }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it.trim() },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.settings_member_email)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { invite() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { invite() }, enabled = valid && !busy) { Text(stringResource(R.string.settings_member_invite)) }
        }
        Hint(stringResource(R.string.settings_member_hint))
    }

    removing?.let { m ->
        ConfirmDialog(
            title = stringResource(R.string.settings_member_remove_title, m.name),
            text = stringResource(R.string.settings_member_remove_body, detail.name),
            confirm = stringResource(R.string.common_remove),
            danger = true,
            onConfirm = {
                removing = null
                vm.launch {
                    FamilyApi.removeMember(vm.seniorId, m.id)
                    vm.reload()
                    vm.toast(str(R.string.settings_member_removed, m.name))
                }
            },
            onDismiss = { removing = null },
        )
    }
}

// ---------------------------------------------------------------- Nombre

@Composable
private fun NameSection(vm: SeniorViewModel, name: String) {
    val focus = LocalFocusManager.current
    var text by remember(name) { mutableStateOf(name) }
    var busy by remember { mutableStateOf(false) }
    val canSave = text.isNotBlank() && text.trim() != name && !busy

    fun rename() {
        if (!canSave) return
        busy = true
        focus.clearFocus()
        vm.launch {
            try {
                FamilyApi.rename(vm.seniorId, text)
                vm.reload()
                vm.toast(str(R.string.settings_name_changed))
            } finally {
                busy = false
            }
        }
    }

    SectionTitle(stringResource(R.string.menu_name))
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(60) }, // como el servidor
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { rename() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { rename() }, enabled = canSave) { Text(stringResource(R.string.settings_name_change)) }
        }
    }
}

// ---------------------------------------------------------------- Zona peligrosa

@Composable
private fun DangerSection(vm: SeniorViewModel, name: String, onDeleted: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.settings_danger_zone))
    SectionCard {
        DangerButton(stringResource(R.string.settings_delete_senior, name), Modifier.fillMaxWidth()) { asking = true }
    }
    if (asking) DeleteDialog(vm, name, onDismiss = { asking = false }, onDeleted = onDeleted)
}

/** Hay que escribir ELIMINAR (en inglés, DELETE: la palabra va en strings.xml), como en el panel: no se puede deshacer. */
@Composable
private fun DeleteDialog(vm: SeniorViewModel, name: String, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val word = stringResource(R.string.settings_delete_word)
    val ok = typed.trim() == word
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.settings_delete_title, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.settings_delete_body))
                Text(boldPart(stringResource(R.string.settings_delete_type, word), word))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    placeholder = { Text(word) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = ok && !busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = {
                    busy = true
                    vm.launch {
                        try {
                            FamilyApi.deleteSenior(vm.seniorId)
                            vm.discard() // que no quede nada "sin guardar" de alguien que ya no existe
                            onDeleted()
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.settings_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.common_cancel)) } },
    )
}

// ---------------------------------------------------------------- Piezas comunes de esta pestaña

/** Etiqueta redondeada: verde si va bien, roja si no, neutra con [ok] = null. */
@Composable
internal fun Pill(text: String, ok: Boolean?) {
    val bg = when (ok) {
        true -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        false -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        null -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when (ok) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(50)) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun DangerButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
    ) { Text(text) }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.textButtonColors(),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
