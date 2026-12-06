package com.estudiofenix.cerca.setup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.estudiofenix.cerca.R
import com.estudiofenix.cerca.data.Countries
import com.estudiofenix.cerca.data.HomeCountry
import com.estudiofenix.cerca.data.Store
import com.estudiofenix.cerca.ui.Palette
import kotlinx.coroutines.launch
import java.text.Normalizer

/**
 * «País y emergencias»: viene marcado el de su tarjeta SIM y solo hay que confirmarlo (o elegir otro). De él salen el
 * número al que llama el SOS y el prefijo para WhatsApp; se guarda en el servidor y la familia lo ve y lo puede cambiar.
 */
@Composable
internal fun CountryStep(paired: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by Store.config.collectAsState()
    val chosen = Countries.of(config.country)
    val shown = chosen ?: Countries.of(HomeCountry.detected(ctx))
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.setup_connect_failed)

    fun save(code: String) {
        busy = true; error = null
        scope.launch {
            runCatching { HomeCountry.choose(ctx, code) }.onFailure { error = failed }
            busy = false
        }
    }

    StepCard(stringResource(R.string.setup_step_country), paired && chosen != null) {
        if (!paired) {
            Text(stringResource(R.string.setup_country_pair_first), fontSize = 16.sp)
            return@StepCard
        }
        Text(stringResource(R.string.setup_country_body), fontSize = 16.sp)
        if (shown != null) {
            Text(shown.name(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            // El número del SOS: el que haya puesto la familia o el de este país
            val sos = config.sos.number.ifEmpty { shown.sos }
            Text(stringResource(R.string.setup_country_sos, sos), fontSize = 16.sp)
        }
        error?.let { Text(it, color = Palette.red, fontSize = 15.sp) }
        Row {
            if (chosen == null && shown != null) {
                Button(onClick = { save(shown.code) }, enabled = !busy) { Text(stringResource(R.string.setup_country_confirm)) }
                TextButton(onClick = { picking = true }, enabled = !busy) { Text(stringResource(R.string.setup_country_other)) }
            } else {
                OutlinedButton(onClick = { picking = true }, enabled = !busy) { Text(stringResource(R.string.setup_country_change)) }
            }
        }
    }

    if (picking) CountryPicker(current = config.country, onDismiss = { picking = false }) { code ->
        picking = false
        save(code)
    }
}

/** Sin tildes ni mayúsculas, para buscar «Mexico» y encontrar «México». */
private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

@Composable
private fun CountryPicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = remember { Countries.sorted() }
    val shown = remember(query) { fold(query.trim()).let { q -> if (q.isEmpty()) all else all.filter { fold(it.name()).contains(q) } } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setup_country_pick_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.setup_country_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.code }) { c ->
                        Text(
                            c.name(),
                            fontSize = 18.sp,
                            fontWeight = if (c.code == current) FontWeight.Bold else FontWeight.Normal,
                            color = if (c.code == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(c.code) }.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.setup_country_cancel)) } },
    )
}
