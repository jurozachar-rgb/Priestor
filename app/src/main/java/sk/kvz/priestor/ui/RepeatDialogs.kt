package sk.kvz.priestor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import sk.kvz.priestor.data.REPEAT_PRESETS
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.parseRepeat
import sk.kvz.priestor.data.repeatLabel

/** Ako často sa má úloha opakovať. Vráti kód (pozri Repeat.kt) alebo null. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatDialog(current: String?, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    val start = parseRepeat(current)
    var custom by remember { mutableStateOf(current != null && current !in REPEAT_PRESETS) }
    var choice by remember { mutableStateOf(current) }
    var every by remember { mutableStateOf((start?.every ?: 1).toString()) }
    var unit by remember { mutableStateOf(start?.unit ?: 'm') }
    val result = if (custom) "$every$unit" else choice
    val valid = result == null || parseRepeat(result) != null

    @Composable
    fun option(label: String, selected: Boolean, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opakovanie") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                option("Neopakovať", !custom && choice == null) { custom = false; choice = null }
                REPEAT_PRESETS.forEach { code ->
                    option(repeatLabel(code).orEmpty(), !custom && choice == code) { custom = false; choice = code }
                }
                option("vlastné…", custom) { custom = true }
                if (custom) {
                    OutlinedTextField(
                        value = every, onValueChange = { v -> every = v.filter { it.isDigit() }.take(2) },
                        label = { Text("Každých") }, singleLine = true, isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(120.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf('d' to "dní", 'w' to "týždňov", 'm' to "mesiacov", 'y' to "rokov").forEach { (u, label) ->
                            FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(label) })
                        }
                    }
                }
                Text(
                    "Po odškrtnutí sa úloha sama vytvorí znova s ďalším termínom.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(result) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušiť") } },
    )
}

/** Činnosť: po koľkých dňoch od posledného záznamu pripomenúť. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntervalDialog(activity: Space, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var days by remember { mutableStateOf(activity.interval?.toString().orEmpty()) }
    val n = days.toIntOrNull()?.takeIf { it in 1..3650 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pripomínať: ${activity.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Keď od posledného záznamu ubehne zvolený čas, o 8:00 príde upozornenie a činnosť sa ukáže na obrazovke Dnes.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "Týždeň", 14 to "2 týždne", 30 to "Mesiac", 91 to "3 mesiace", 182 to "Pol roka", 365 to "Rok").forEach { (d, label) ->
                        FilterChip(selected = n == d, onClick = { days = d.toString() }, label = { Text(label) })
                    }
                }
                OutlinedTextField(
                    value = days, onValueChange = { v -> days = v.filter { it.isDigit() }.take(4) },
                    label = { Text("Počet dní") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (activity.members.size > 1) {
                    Text(
                        "Platí pre všetkých členov tejto činnosti.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = n != null, onClick = { onSave(n) }) { Text("Uložiť") } },
        dismissButton = {
            Row {
                if (activity.interval != null) {
                    TextButton(onClick = { onSave(null) }) { Text("Nepripomínať", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Zrušiť") }
            }
        },
    )
}
