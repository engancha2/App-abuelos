package com.estudiofenix.cerca.familia.ui.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.estudiofenix.cerca.data.Countries
import com.estudiofenix.cerca.familia.R
import com.estudiofenix.cerca.familia.ui.Hint
import com.estudiofenix.cerca.familia.ui.SectionCard
import com.estudiofenix.cerca.familia.ui.SectionTitle
import com.estudiofenix.cerca.familia.ui.SeniorViewModel
import java.text.Normalizer

/**
 * «País», en Ajustes → Móvil (como en el panel): de él salen el número de emergencias del SOS, el prefijo para
 * WhatsApp y qué llamadas son del extranjero. Lo pone su móvil al instalar Grandpa; aquí se puede cambiar.
 */
@Composable
fun CountryField(vm: SeniorViewModel) {
    val code = vm.draft?.country ?: return
    var picking by rememberSaveable { mutableStateOf(false) }
    val country = Countries.of(code)
    SectionTitle(stringResource(R.string.country_title))
    SectionCard {
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
            Text(country?.name() ?: stringResource(R.string.country_none))
        }
        if (country != null) Text(stringResource(R.string.country_sos, country.sos), fontWeight = FontWeight.SemiBold)
        Hint(stringResource(R.string.country_hint))
    }
    if (picking) CountryPicker(code, onDismiss = { picking = false }) { picked ->
        picking = false
        vm.edit { it.copy(country = picked) }
    }
}

/** Sin tildes ni mayúsculas, para buscar «Mexico» y encontrar «México». */
private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

@Composable
private fun CountryPicker(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember { Countries.sorted() }
    val shown = remember(query) { fold(query.trim()).let { q -> if (q.isEmpty()) all else all.filter { fold(it.name()).contains(q) } } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.country_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.country_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.code }) { c ->
                        Text(
                            c.name(),
                            fontWeight = if (c.code == current) FontWeight.Bold else FontWeight.Normal,
                            color = if (c.code == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(c.code) }.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
