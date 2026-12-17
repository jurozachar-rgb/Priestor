package sk.kvz.priestor.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.SuggestionChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.data.assigneeOf
import sk.kvz.priestor.data.baseRepeat
import sk.kvz.priestor.data.repeatLabel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Bez diakritiky a malými písmenami – „Pečivo“ → „pecivo“. */
internal fun normalizeForSearch(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
        .trim()

/**
 * Návrhy názvov podľa toho, čo už v oblasti niekedy bolo (aj v archíve).
 * Stačia 2 znaky; hľadá sa od začiatku názvu alebo od začiatku ktoréhokoľvek slova, bez ohľadu na diakritiku.
 * Najprv tie, ktoré začínajú zadaným textom, potom naposledy použité.
 */
internal fun titleSuggestions(query: String, tasks: List<TaskItem>, limit: Int = 6): List<TaskItem> {
    val q = normalizeForSearch(query)
    if (q.length < 2) return emptyList()
    return tasks
        .map { it to normalizeForSearch(it.title) }
        .filter { (_, n) -> n != q && (n.startsWith(q) || n.split(' ', '-', ',', '/').any { w -> w.startsWith(q) }) }
        .sortedWith(
            compareBy<Pair<TaskItem, String>>({ !it.second.startsWith(q) }, { it.first.done })
                .thenByDescending { maxOf(it.first.doneAt ?: 0L, it.first.createdAt.takeIf { c -> c != Long.MAX_VALUE } ?: 0L) }
        )
        .distinctBy { it.second }
        .take(limit)
        .map { it.first }
}

/**
 * Spodný panel na pridanie alebo úpravu úlohy. [task] == null → nová úloha.
 * [allTasks] = všetky úlohy oblasti vrátane archívu – z nich sa ponúkajú návrhy pri písaní.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(
    space: Space,
    task: TaskItem?,
    defaultSectionId: String?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    allTasks: List<TaskItem> = emptyList(),
) {
    val zone = ZoneId.systemDefault()
    val initialDue = task?.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }

    var titleField by remember { mutableStateOf(TextFieldValue(task?.title ?: "")) }
    val title = titleField.text
    var note by remember { mutableStateOf(task?.note ?: "") }
    var sectionId by remember { mutableStateOf(task?.sectionId ?: defaultSectionId) }
    var date by remember { mutableStateOf<LocalDate?>(initialDue?.toLocalDate()) }
    var time by remember { mutableStateOf<LocalTime?>(if (task?.hasTime == true) initialDue?.toLocalTime() else null) }
    var repeat by remember { mutableStateOf(baseRepeat(task?.repeat)) }
    var assignee by remember { mutableStateOf(task?.let { space.assigneeOf(it) }) }
    var pickRepeat by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (task == null) {
            delay(250)
            runCatching { focus.requestFocus() }
        }
    }

    fun save() {
        if (title.isBlank()) return
        val dueAt = date?.let { d -> d.atTime(time ?: LocalTime.MIDNIGHT).atZone(zone).toInstant().toEpochMilli() }
        // Ak sa termín ani opakovanie nezmenili, necháme pôvodný kód (pamätá si deň v mesiaci, napr. 31.).
        val same = task != null && task.dueAt == dueAt && baseRepeat(task.repeat) == repeat
        Repo.saveTask(
            space.id, task, title, note, sectionId, dueAt, time != null,
            repeat = if (same) task?.repeat else repeat,
            assignee = assignee,
        )
        onSaved()
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (task == null) "Nová úloha" else "Upraviť úlohu", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = titleField, onValueChange = { titleField = it },
                label = { Text("Čo treba urobiť") },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            // Návrhy z toho, čo už tu niekedy bolo (napr. „pec“ → Pečivo z archívu). Ťuknutím sa doplní.
            val suggestions = remember(title, allTasks) {
                if (task == null) titleSuggestions(title, allTasks) else emptyList()
            }
            if (suggestions.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    suggestions.forEach { sug ->
                        val pick: () -> Unit = {
                            titleField = TextFieldValue(sug.title, selection = TextRange(sug.title.length))
                            // sekciu prevezmeme z minula, ak ešte nie je vybraná
                            if (sectionId == null && space.sections.any { it.id == sug.sectionId }) sectionId = sug.sectionId
                        }
                        if (sug.done) {
                            SuggestionChip(
                                onClick = pick,
                                label = { Text(sug.title) },
                                icon = { Icon(Icons.Rounded.History, null) },
                            )
                        } else {
                            SuggestionChip(onClick = pick, label = { Text("${sug.title} · už v zozname") })
                        }
                    }
                }
            }
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                label = { Text("Poznámka (nepovinné)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1, maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            if (space.sections.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = sectionId == null, onClick = { sectionId = null }, label = { Text("Bez sekcie") })
                    space.sections.forEach { s ->
                        FilterChip(selected = sectionId == s.id, onClick = { sectionId = s.id }, label = { Text(s.name) })
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val d = date
                if (d == null) {
                    AssistChip(
                        onClick = { pickDate = true },
                        label = { Text("Termín") },
                        leadingIcon = { Icon(Icons.Rounded.Event, null) },
                    )
                } else {
                    InputChip(
                        selected = true,
                        onClick = { pickDate = true },
                        label = { Text(formatDue(d.atStartOfDay(zone).toInstant().toEpochMilli(), false)) },
                        leadingIcon = { Icon(Icons.Rounded.Event, null) },
                    )
                    InputChip(
                        selected = time != null,
                        onClick = { pickTime = true },
                        label = { Text(time?.let { "%d:%02d".format(it.hour, it.minute) } ?: "Čas") },
                        leadingIcon = { Icon(Icons.Rounded.Schedule, null) },
                    )
                    TextButton(onClick = { date = null; time = null; repeat = null }) { Text("Bez termínu") }
                }
            }

            if (date != null) {
                InputChip(
                    selected = repeat != null,
                    onClick = { pickRepeat = true },
                    label = { Text(repeatLabel(repeat)?.let { "Opakovať $it" } ?: "Opakovať") },
                    leadingIcon = { Icon(Icons.Rounded.Repeat, null) },
                )
            }

            if (space.members.size > 1) {
                Text("Kto to urobí", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = assignee == null, onClick = { assignee = null }, label = { Text("Ktokoľvek") })
                    space.members.forEach { id ->
                        FilterChip(
                            selected = assignee == id, onClick = { assignee = id },
                            label = { Text(if (id == Repo.uid) "Ja" else space.memberName(id)) },
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (task != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Zmazať", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Zrušiť") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = ::save, enabled = title.isNotBlank()) { Text("Uložiť") }
            }
            if (task != null && task.createdByName != null) {
                Text(
                    "Pridal(a): ${task.createdByName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (pickDate) {
        // DatePicker pracuje s polnocou v UTC
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: LocalDate.now(zone)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Zrušiť") } },
        ) { DatePicker(state = state) }
    }

    if (pickRepeat) {
        RepeatDialog(repeat, onDismiss = { pickRepeat = false }) { repeat = it; pickRepeat = false }
    }

    if (pickTime) {
        val now = time ?: LocalTime.of(9, 0)
        val state = rememberTimePickerState(initialHour = now.hour, initialMinute = now.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = { time = LocalTime.of(state.hour, state.minute); pickTime = false }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    if (time != null) TextButton(onClick = { time = null; pickTime = false }) { Text("Bez času") }
                    TextButton(onClick = { pickTime = false }) { Text("Zrušiť") }
                }
            },
        )
    }

    if (confirmDelete && task != null) {
        ConfirmDialog("Zmazať úlohu?", task.title, "Zmazať", onDismiss = { confirmDelete = false }) {
            Repo.deleteTask(task)
            onSaved()
            onDismiss()
        }
    }
}
