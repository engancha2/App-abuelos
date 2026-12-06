package com.estudiofenix.cerca.familia.ui.tabs

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.QuietConfig
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.data.CallLogEntry
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.clockFmt
import com.estudiofenix.cerca.familia.ui.timeFmt
import java.util.Calendar

/** Si Grandpa en su móvil es más vieja que [min] ("1.0.5"): lo nuevo no le llega hasta que se la actualicen. */
internal fun outdated(vm: SeniorViewModel, min: String): String? {
    val v = vm.detail?.status?.appVersion?.takeIf { it.isNotBlank() } ?: return null
    val a = v.split('.').map { it.toIntOrNull() ?: return v }
    val b = min.split('.').map { it.toInt() }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return if (x > y) null else v
    }
    return null
}

@Composable
private fun UpdateHint(vm: SeniorViewModel) {
    outdated(vm, "1.0.5")?.let {
        Hint(stringResource(R.string.calllog_update_hint, it, "1.0.5"))
    }
}

// ====================================================================== Registro de llamadas
private val RESULTS = mapOf(
    "answered" to ("📞" to R.string.calllog_result_answered),
    "missed" to ("❗" to R.string.calllog_result_missed),
    "rejected" to ("↩️" to R.string.calllog_result_rejected),
    "silenced" to ("🔕" to R.string.calllog_result_silenced),
    "blocked" to ("🚫" to R.string.calllog_result_blocked),
)
private val REASONS = mapOf(
    "blocked_number" to R.string.calllog_reason_blocked,
    "unknown" to R.string.calllog_reason_unknown,
    "quiet" to R.string.menu_quiet,
)

private fun durationLabel(s: Int) = when {
    s < 60 -> str(R.string.calllog_duration_s, s)
    s % 60 != 0 -> str(R.string.calllog_duration_min_s, s / 60, s % 60)
    else -> str(R.string.calllog_duration_min, s / 60)
}

/** Su móvil → «Registro de llamadas». Al bloquear o permitir un número se vuelve a pedir, para que salga marcado. */
@Composable
fun CallLogPage(vm: SeniorViewModel) {
    var reload by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        CallLogSection(vm, reload) { reload++ }
    }
}

/** Ajustes → «No molestar». */
@Composable
fun QuietPage(vm: SeniorViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        QuietSection(vm)
    }
}

/**
 * Las llamadas de los últimos 7 días, como el panel: quién era, qué pasó y pistas de spam, con botones para
 * bloquear o permitir el número al momento. [reload] cambia cuando hay que volver a pedirlas.
 */
@Composable
fun CallLogSection(vm: SeniorViewModel, reload: Int, onChanged: () -> Unit) {
    SectionTitle(stringResource(R.string.menu_call_log))
    Hint(stringResource(R.string.calllog_hint))
    Spacer(Modifier.height(12.dp))
    if (outdated(vm, "1.0.5") != null) {
        SectionCard { UpdateHint(vm) }
        return
    }
    var rows by remember { mutableStateOf<List<CallLogEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    LaunchedEffect(vm.seniorId, reload) {
        runCatching { FamilyApi.calls(vm.seniorId) }
            .onSuccess { rows = it; error = null }
            .onFailure { error = com.estudiofenix.cerca.familia.data.friendlyError(it) }
    }
    SectionCard {
        val list = rows
        when {
            error != null && list == null -> Hint(error!!)
            list == null -> Hint(stringResource(R.string.calllog_loading))
            list.isEmpty() -> Hint(stringResource(R.string.calllog_empty))
            else -> {
                // Por número: el mismo pesado llamando tres veces es uno
                val suspects = list.filter { it.suspect && it.list != "blocked" }.map { it.number.ifEmpty { "oculto" } }.toSet().size
                if (suspects > 0) {
                    Text(
                        pluralStringResource(R.plurals.calllog_suspects, suspects, suspects),
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                    )
                }
                val shown = if (showAll) list.take(100) else list.take(15)
                shown.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider()
                    CallRow(vm, r, onChanged)
                }
                if (!showAll && list.size > shown.size) {
                    TextButton(onClick = { showAll = true }) { Text(stringResource(R.string.calllog_show_more, list.size - shown.size)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CallRow(vm: SeniorViewModel, r: CallLogEntry, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val (icon, label) = if (r.direction == "out") {
        "↗️" to stringResource(if (r.result == "answered") R.string.calllog_outgoing else R.string.calllog_outgoing_unanswered)
    } else {
        RESULTS[r.result]?.let { (emoji, res) -> emoji to stringResource(res) } ?: ("📞" to r.result)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$icon  ", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.weight(1f)) {
                Text(r.name ?: r.number.ifEmpty { stringResource(R.string.calllog_hidden_number) }, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                if (r.name != null) Hint(r.number)
            }
            when (r.list) {
                "blocked" -> Text(stringResource(R.string.calllog_blocked), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                "allowed" -> Text(stringResource(R.string.calllog_allowed), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
        Hint(listOfNotNull(
            label + (r.reason?.let { " (${REASONS[it]?.let { res -> stringResource(res) } ?: it})" } ?: ""),
            r.duration?.takeIf { it > 0 }?.let(::durationLabel),
            timeFmt(r.ts),
        ).joinToString(" · "))
        r.hints.forEach { Text("⚠️ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        if (r.number.isNotEmpty() && r.known != "family") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fun set(list: String?) = vm.launch { setList(vm, r.number, list); onChanged() }
                if (r.list == "blocked") OutlinedButton(onClick = { set(null) }) { Text(stringResource(R.string.calllog_unblock)) }
                else OutlinedButton(onClick = { set("blocked") }) { Text(stringResource(R.string.calllog_block)) }
                if (r.list == "allowed") OutlinedButton(onClick = { set(null) }) { Text(stringResource(R.string.calllog_remove_allowed)) }
                else if (r.list != "blocked" && r.known == null) OutlinedButton(onClick = { set("allowed") }) { Text(stringResource(R.string.calllog_allow_always)) }
                if (r.known == null) {
                    AssistChip(
                        onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(r.number))))
                            }
                        },
                        label = { Text(stringResource(R.string.calllog_who_is_it)) },
                    )
                }
            }
        }
    }
}

private suspend fun setList(vm: SeniorViewModel, number: String, list: String?) {
    val r = FamilyApi.setNumberList(vm.seniorId, number, list)
    vm.applySaved { it.copy(calls = it.calls.copy(blockedNumbers = r.blockedNumbers, allowedNumbers = r.allowedNumbers)) }
    vm.toast(
        when (list) {
            "blocked" -> str(R.string.calllog_blocked_toast)
            "allowed" -> str(R.string.calllog_allowed_toast)
            else -> str(R.string.calllog_removed_toast)
        },
    )
}

// ====================================================================== Bloqueados y permitidos
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NumbersSection(vm: SeniorViewModel, onChanged: () -> Unit) {
    val calls = vm.detail?.config?.calls ?: return
    var number by remember { mutableStateOf("") }
    SectionTitle(stringResource(R.string.calls_numbers_title))
    Hint(stringResource(R.string.calls_numbers_hint))
    Spacer(Modifier.height(12.dp))
    SectionCard {
        listOf(
            stringResource(R.string.calls_numbers_blocked) to calls.blockedNumbers,
            stringResource(R.string.calls_numbers_allowed) to calls.allowedNumbers,
        ).forEach { (title, list) ->
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            if (list.isEmpty()) Hint(stringResource(R.string.calls_numbers_none))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { n ->
                    FilterChip(
                        selected = false,
                        onClick = { vm.launch { setList(vm, n, null); onChanged() } },
                        label = { Text("$n  ✕") },
                    )
                }
            }
        }
        OutlinedTextField(
            value = number, onValueChange = { number = it.take(30) }, singleLine = true,
            label = { Text(stringResource(R.string.calls_numbers_field)) }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "blocked" to stringResource(R.string.calls_numbers_block),
                "allowed" to stringResource(R.string.calls_numbers_allow),
            ).forEach { (list, text) ->
                OutlinedButton(
                    enabled = number.count { it.isDigit() } >= 3,
                    onClick = { vm.launch { setList(vm, number, list); number = ""; onChanged() } },
                ) { Text(text) }
            }
        }
    }
}

// ====================================================================== No molestar
// Las iniciales de los días (de lunes a domingo) están en strings.xml (quiet_days): cambian con el idioma

internal fun quietLine(q: QuietConfig): String {
    val now = System.currentTimeMillis()
    val manualAlive = q.manual != null && (q.manualUntil == null || q.manualUntil!! > now)
    if (q.activeAt()) {
        if (manualAlive) return q.manualUntil?.let { str(R.string.quiet_on_until, clockFmt(it)) } ?: str(R.string.quiet_on_until_removed)
        return str(R.string.quiet_on_schedule, q.to)
    }
    if (manualAlive && q.manual == "off") return q.manualUntil?.let { str(R.string.quiet_off_until, clockFmt(it)) } ?: str(R.string.quiet_off)
    return if (q.scheduled) str(R.string.quiet_scheduled, q.from, q.to) else str(R.string.quiet_off_now)
}

/** Minutos hasta la próxima vez que el reloj marque [t] ("08:00"). */
private fun minutesUntil(t: String): Int {
    val (h, m) = t.split(':').map { it.toInt() }
    val c = Calendar.getInstance()
    val diff = h * 60 + m - (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
    return if (diff > 0) diff else diff + 24 * 60
}

/** Hora "HH:MM" válida, o null mientras se está escribiendo. */
private fun validTime(s: String): String? {
    val p = s.split(':')
    val h = p.getOrNull(0)?.toIntOrNull() ?: return null
    val m = p.getOrNull(1)?.takeIf { it.length == 2 }?.toIntOrNull() ?: return null
    return if (p.size == 2 && h in 0..23 && m in 0..59) "%02d:%02d".format(h, m) else null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuietSection(vm: SeniorViewModel) {
    val q = vm.draft?.quiet ?: return
    val saved = vm.detail?.config?.quiet ?: q
    fun change(update: (QuietConfig) -> QuietConfig) = vm.edit { it.copy(quiet = update(it.quiet)) }
    fun setNow(manual: String?, minutes: Int?) = vm.launch {
        val r = FamilyApi.setQuiet(vm.seniorId, manual, minutes)
        vm.applySaved { it.copy(quiet = it.quiet.copy(manual = r.quiet.manual, manualUntil = r.quiet.manualUntil)) }
        vm.toast(str(if (vm.detail?.reachable == true) R.string.quiet_done_sent else R.string.quiet_done_pending))
    }
    var minutes by remember { mutableIntStateOf(60) }
    var from by remember(q.from) { mutableStateOf(q.from) }
    var to by remember(q.to) { mutableStateOf(q.to) }

    SectionTitle(stringResource(R.string.menu_quiet))
    Hint(stringResource(R.string.quiet_hint))
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Text(quietLine(saved), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                60 to pluralStringResource(R.plurals.quiet_hours, 1, 1),
                120 to pluralStringResource(R.plurals.quiet_hours, 2, 2),
                240 to pluralStringResource(R.plurals.quiet_hours, 4, 4),
                0 to stringResource(R.string.quiet_until_removed),
            ).forEach { (m, label) ->
                FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { setNow("on", minutes.takeIf { it > 0 }) }) { Text(stringResource(R.string.quiet_turn_on_now)) }
            if (saved.activeAt()) {
                OutlinedButton(onClick = {
                    // Si es por el horario, se salta solo esta vez (hasta la hora de fin); si era a mano, se quita
                    val bySchedule = saved.copy(manual = null).activeAt()
                    if (bySchedule) setNow("off", minutesUntil(saved.to)) else setNow(null, null)
                }) { Text(stringResource(R.string.quiet_turn_off_now)) }
            }
        }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .toggleable(q.scheduled, role = Role.Checkbox) { on -> change { it.copy(scheduled = on) } }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = q.scheduled, onCheckedChange = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.quiet_schedule), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Hint(stringResource(R.string.quiet_schedule_hint))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = from, singleLine = true, label = { Text(stringResource(R.string.quiet_from)) }, modifier = Modifier.weight(1f),
                onValueChange = { v -> from = v.take(5); validTime(from)?.let { t -> change { it.copy(from = t) } } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = validTime(from) == null,
            )
            OutlinedTextField(
                value = to, singleLine = true, label = { Text(stringResource(R.string.quiet_to)) }, modifier = Modifier.weight(1f),
                onValueChange = { v -> to = v.take(5); validTime(to)?.let { t -> change { it.copy(to = t) } } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = validTime(to) == null,
            )
        }
        val days = stringArrayResource(R.array.quiet_days)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            days.forEachIndexed { i, d ->
                val day = i + 1
                FilterChip(
                    selected = day in q.days,
                    onClick = { change { it.copy(days = if (day in it.days) it.days - day else (it.days + day).sorted()) } },
                    label = { Text(d) },
                )
            }
        }
        if (vm.detail?.status?.dndAccess == false) {
            Hint(stringResource(R.string.quiet_no_dnd_access))
        }
        UpdateHint(vm)
    }
}
