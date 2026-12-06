package com.estudiofenix.cerca.familia.ui.tabs

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.CallsConfig
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.Ringtone
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.PremiumLock
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.str
import com.estudiofenix.cerca.familia.ui.SeniorViewModel

/** Las tres opciones del filtro de llamadas entrantes: valor, título y explicación (las del panel). */
internal val CALL_FILTERS: List<Triple<String, String, String>> get() = listOf(
    Triple("all", str(R.string.calls_filter_all), str(R.string.calls_filter_all_desc)),
    Triple("silence_unknown", str(R.string.calls_filter_silence), str(R.string.calls_filter_silence_desc)),
    Triple("block_unknown", str(R.string.calls_filter_block), str(R.string.calls_filter_block_desc)),
)

/**
 * Ajustes → «Llamadas», como tabCalls del panel: quién puede llamarle, los números bloqueados y permitidos
 * y qué pasa si no contesta. El registro está en «Su móvil» y «No molestar» tiene su propia página.
 */
@Composable
fun CallsTab(vm: SeniorViewModel) {
    val calls = vm.draft?.calls ?: return
    fun change(update: (CallsConfig) -> CallsConfig) = vm.edit { it.copy(calls = update(it.calls)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        SectionTitle(stringResource(R.string.calls_who_can_call))
        Hint(stringResource(R.string.calls_who_hint))
        Spacer(Modifier.height(12.dp))
        SectionCard(Modifier.selectableGroup()) {
            CALL_FILTERS.forEach { (value, title, desc) ->
                CallChoice(title, desc, selected = calls.filter == value) { change { it.copy(filter = value) } }
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .toggleable(calls.allowRepeated, role = Role.Checkbox) { on -> change { it.copy(allowRepeated = on) } }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Checkbox(checked = calls.allowRepeated, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.calls_repeated), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Hint(stringResource(R.string.calls_repeated_hint))
                }
            }
        }

        NumbersSection(vm) {}

        SectionTitle(stringResource(R.string.calls_no_answer_title))
        val autoAnswerText = stringResource(R.string.calls_auto_answer_text)
        val autoAnswerConsent = stringResource(R.string.calls_auto_answer_consent)
        Text(
            buildAnnotatedString {
                append(autoAnswerText)
                append(" ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(autoAnswerConsent) }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        // De pago: sin plan no le llega a su móvil (lo elegido se guarda para cuando se suscriban)
        if (!vm.premium) {
            PremiumLock(vm, stringResource(R.string.calls_auto_answer_lock_title), stringResource(R.string.calls_auto_answer_lock_text))
            SectionTitle(stringResource(R.string.calls_ringtone_title))
            PremiumLock(vm, stringResource(R.string.calls_ringtone_lock_title), stringResource(R.string.calls_ringtone_lock_text))
            return@Column
        }
        SectionCard(Modifier.selectableGroup()) {
            Text(stringResource(R.string.calls_auto_answer_title), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            // 0 = nunca; de 2 a 5 como en el panel. El servidor admite hasta 10: si ya hay otro valor, también sale.
            val current = calls.autoAnswerOnCall
            val options = (listOf(0, 2, 3, 4, 5) + listOfNotNull(current.takeIf { it >= 2 })).distinct().sorted()
            options.forEach { n ->
                CallChoice(
                    title = if (n == 0) stringResource(R.string.calls_auto_answer_never)
                    else stringResource(R.string.calls_auto_answer_on, n, n - 1),
                    desc = null,
                    selected = current == n,
                ) { change { it.copy(autoAnswerOnCall = n) } }
            }
        }

        RingtoneSection(vm, calls) { update -> change(update) }
    }
}

/**
 * «Timbre»: timbres fuertes para quien oye poco (los fabrica el servidor). Se pueden escuchar aquí y, ya guardado,
 * hacerlo sonar en su móvil para comprobar que lo oye. Su móvil lo pone como tono de llamada.
 */
@Composable
private fun RingtoneSection(vm: SeniorViewModel, calls: CallsConfig, change: ((CallsConfig) -> CallsConfig) -> Unit) {
    val tones by produceState<List<Ringtone>?>(null) { value = runCatching { FamilyApi.ringtones() }.getOrNull() }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }
    fun stop() {
        player.value?.release()
        player.value = null
        playing = null
    }
    DisposableEffect(Unit) { onDispose { stop() } }
    fun play(id: String) {
        stop()
        playing = id
        player.value = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            setDataSource(FamilyApi.ringtoneUrl(id))
            setOnPreparedListener { it.start() }
            setOnCompletionListener { stop() }
            setOnErrorListener { _, _, _ -> stop(); vm.toast(str(R.string.calls_ringtone_play_failed)); true }
            prepareAsync()
        }
    }

    SectionTitle(stringResource(R.string.calls_ringtone_title))
    Hint(stringResource(R.string.calls_ringtone_hint))
    if (vm.detail?.status?.ringtoneAllowed == false && calls.ringtone != "system") {
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.calls_ringtone_permission),
            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
        )
    }
    Spacer(Modifier.height(12.dp))
    SectionCard(Modifier.selectableGroup()) {
        val list = tones
        if (list == null) Hint(stringResource(R.string.calls_ringtones_loading))
        list?.forEach { tone ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    CallChoice(tone.name, tone.description, selected = calls.ringtone == tone.id) {
                        change { it.copy(ringtone = tone.id) }
                    }
                }
                if (tone.id != "system") {
                    OutlinedButton(onClick = { if (playing == tone.id) stop() else play(tone.id) }) {
                        Text(stringResource(if (playing == tone.id) R.string.calls_ringtone_stop else R.string.calls_ringtone_listen))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .toggleable(calls.ringMax, role = Role.Checkbox) { on -> change { it.copy(ringMax = on) } }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = calls.ringMax, onCheckedChange = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.calls_ring_max), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Hint(stringResource(R.string.calls_ring_max_hint))
            }
        }
        Button(
            onClick = {
                if (vm.dirty) vm.toast(str(R.string.calls_ring_test_save_first))
                else vm.launch {
                    val r = FamilyApi.ringTest(vm.seniorId)
                    vm.toast(str(if (r.live || r.pushed) R.string.calls_ring_test_ringing else R.string.calls_ring_test_offline))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.calls_ring_test)) }
        Hint(stringResource(R.string.calls_ring_test_hint))
    }
}

/** Una opción de radio con su explicación debajo; toda la fila se puede tocar. */
@Composable
private fun CallChoice(title: String, desc: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = if (desc == null) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.Start,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontWeight = if (desc != null) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (desc != null) Hint(desc)
        }
    }
}
