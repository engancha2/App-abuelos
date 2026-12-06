package com.estudiofenix.cerca.familia.ui.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.data.FamilyApi
import com.estudiofenix.cerca.familia.data.SmsInfo
import com.estudiofenix.cerca.familia.data.SmsMessage
import com.estudiofenix.cerca.familia.data.friendlyError
import com.estudiofenix.cerca.familia.ui.EmptyState
import com.estudiofenix.cerca.familia.ui.FamiliaColors
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.Loading
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import com.estudiofenix.cerca.familia.ui.timeFmt
import com.estudiofenix.cerca.familia.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Un código de verificación dentro del SMS (4 a 8 cifras seguidas), para copiarlo de un toque. Puede acabar la frase
 * («es 482913.»), pero no ser parte de un número más largo («1.234,56», «10:30», «28/11»).
 */
private val CODE = Regex("""(?<![\d.,/:])\d{4,8}(?!\d|[.,/:]\d)""")

/**
 * «Sus SMS» (solo el titular): los SMS que le llegan a su móvil, para quien le gestiona el banco, el médico o la
 * compañía de teléfono y necesita sus códigos. Se abre desde Avisos. Mientras se ve, se actualiza cada 10 s.
 */
@Composable
fun SmsScreen(vm: SeniorViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var info by remember { mutableStateOf<SmsInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmOn by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    val name = vm.detail?.name.orEmpty()

    suspend fun load() {
        try {
            info = FamilyApi.sms(vm.seniorId)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (info == null) error = friendlyError(e)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                load()
                delay(10_000)
            }
        }
    }

    fun setShare(on: Boolean) {
        busy = true
        vm.launch {
            try {
                FamilyApi.setSmsShare(vm.seniorId, on)
                load()
            } finally {
                busy = false
            }
        }
    }

    fun delete(m: SmsMessage) {
        vm.launch {
            FamilyApi.deleteSms(vm.seniorId, m.id)
            info = info?.let { it.copy(messages = it.messages.filterNot { x -> x.id == m.id }) }
        }
    }

    if (confirmOn) AlertDialog(
        onDismissRequest = { confirmOn = false },
        title = { Text(stringResource(R.string.sms_confirm_on_title)) },
        text = { Text(stringResource(R.string.sms_confirm_on_text, name)) },
        confirmButton = { TextButton(onClick = { confirmOn = false; setShare(true) }) { Text(stringResource(R.string.sms_activate)) } },
        dismissButton = { TextButton(onClick = { confirmOn = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text(stringResource(R.string.sms_confirm_off_title)) },
        text = { Text(stringResource(R.string.sms_confirm_off_text)) },
        confirmButton = {
            TextButton(onClick = { confirmOff = false; setShare(false) }) { Text(stringResource(R.string.sms_stop), color = FamiliaColors.danger) }
        },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text(stringResource(R.string.common_cancel)) } },
    )

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.sms_back)) }
            Text(stringResource(R.string.sms_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        val i = info
        when {
            i == null && error != null -> EmptyState(stringResource(R.string.sms_load_failed), error, stringResource(R.string.common_retry)) { scope.launch { load() } }
            i == null -> Loading()
            !i.share -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionCard {
                    Text(stringResource(R.string.sms_intro_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.sms_intro_text))
                    Hint(stringResource(R.string.sms_intro_hint))
                    Button(onClick = { confirmOn = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.sms_turn_on))
                    }
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Por qué no llegan, si es por su móvil
                val problem = when (i.allowed) {
                    false -> str(R.string.sms_no_permission)
                    null -> str(R.string.sms_too_old)
                    else -> null
                }
                problem?.let { item(key = "problem") { Text(it, color = FamiliaColors.warning, fontWeight = FontWeight.SemiBold) } }
                item(key = "hint") { Hint(stringResource(R.string.sms_hint)) }
                if (i.messages.isEmpty()) item(key = "empty") { Hint(stringResource(R.string.sms_empty)) }
                items(i.messages, key = { it.id }) { m ->
                    SmsCard(
                        m,
                        onCopy = { code ->
                            clipboard.setText(AnnotatedString(code))
                            vm.toast(str(R.string.sms_code_copied, code))
                        },
                        onDelete = { delete(m) },
                    )
                }
                item(key = "off") {
                    OutlinedButton(
                        onClick = { confirmOff = true },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = FamiliaColors.danger),
                        border = BorderStroke(1.dp, FamiliaColors.danger),
                    ) { Text(stringResource(R.string.sms_turn_off)) }
                }
            }
        }
    }
}

@Composable
private fun SmsCard(m: SmsMessage, onCopy: (String) -> Unit, onDelete: () -> Unit) {
    val code = remember(m.body) { CODE.find(m.body)?.value }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.sender, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(timeFmt(m.ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SelectionContainer { Text(m.body, style = MaterialTheme.typography.bodyLarge) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (code != null) FilledTonalButton(onClick = { onCopy(code) }) { Text(stringResource(R.string.sms_copy_code, code)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
