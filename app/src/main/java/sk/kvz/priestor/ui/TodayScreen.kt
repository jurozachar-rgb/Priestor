package sk.kvz.priestor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import sk.kvz.priestor.data.LogEntry
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.data.assigneeOf
import sk.kvz.priestor.reminders.Reminders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Položka obrazovky Dnes: úloha s termínom, alebo činnosť, na ktorú je už čas ([task] == null). */
private class TodayItem(
    val space: Space, val day: LocalDate, val sort: Long, val late: Boolean, val task: TaskItem? = null, val last: LocalDate? = null,
) {
    val key: String get() = task?.let { "${space.id}/${it.id}" } ?: space.id
}

private inline fun <reified T> combineAll(flows: List<Flow<List<T>>>): Flow<List<T>?> =
    if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { parts: Array<List<T>> -> parts.flatMap { it } }

/** Termíny zo všetkých oblastí a činnosti s pravidelnou pripomienkou: po termíne, dnes, najbližších 7 dní. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(onBack: () -> Unit, onActivity: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val areasFlow = remember { Repo.spacesFlow() }
    val activitiesFlow = remember { Repo.activitiesFlow() }
    val areas by areasFlow.collectAsStateWithLifecycle(initialValue = null)
    val activities by activitiesFlow.collectAsStateWithLifecycle(initialValue = null)

    val areaIds = areas?.map { it.id }
    val tasksFlow = remember(areaIds) {
        if (areaIds == null) flowOf<List<TaskItem>?>(null) else combineAll(areaIds.map { Repo.openTasksFlow(it) })
    }
    val tasks by tasksFlow.collectAsStateWithLifecycle(initialValue = null)

    val timed = activities.orEmpty().filter { it.interval != null }
    val timedIds = timed.map { it.id }
    val entriesFlow = remember(timedIds) { combineAll<LogEntry>(timedIds.map { Repo.entriesFlow(it) }) }
    val entries by entriesFlow.collectAsStateWithLifecycle(initialValue = null)

    var onlyMine by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TodayItem?>(null) }

    fun undoable(text: String, undo: () -> Unit) {
        Reminders.syncNow(context)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(text, actionLabel = "Späť", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                undo()
                Reminders.syncNow(context)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Dnes") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val open = tasks
        if (open == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val weekEnd = today.plusDays(7)
        val byId = areas.orEmpty().associateBy { it.id }
        val all = open.mapNotNull { t ->
            val space = byId[t.spaceId] ?: return@mapNotNull null
            val due = t.dueAt ?: return@mapNotNull null
            TodayItem(space, Instant.ofEpochMilli(due).atZone(zone).toLocalDate(), due, isOverdue(due, t.hasTime), task = t)
        } + timed.mapNotNull { a ->
            val (last, due) = activityDue(a, entries.orEmpty().filter { it.spaceId == a.id }.map { it.date }, today)
                ?: return@mapNotNull null
            TodayItem(a, due, due.atStartOfDay(zone).toInstant().toEpochMilli(), due.isBefore(today), last = last)
        }
        val soon = all.filter { !it.day.isAfter(weekEnd) }.sortedBy { it.sort }
        fun foreign(i: TodayItem): Boolean = i.task?.let { i.space.assigneeOf(it) }?.let { it != Repo.uid } ?: false
        val hasForeign = soon.any { foreign(it) }
        val shown = if (onlyMine && hasForeign) soon.filterNot { foreign(it) } else soon
        val groups = listOf(
            "Po termíne" to shown.filter { it.late },
            "Dnes" to shown.filter { !it.late && it.day == today },
            "Najbližších 7 dní" to shown.filter { !it.late && it.day.isAfter(today) },
        ).filter { it.second.isNotEmpty() }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            if (hasForeign) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !onlyMine, onClick = { onlyMine = false }, label = { Text("Všetky") })
                        FilterChip(selected = onlyMine, onClick = { onlyMine = true }, label = { Text("Moje a nepriradené") })
                    }
                }
            }
            if (groups.isEmpty()) {
                item {
                    Text(
                        "Na dnes ani na najbližší týždeň nie je nič s termínom.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            groups.forEach { (title, list) ->
                item(key = "h-$title") { SectionHeader(title) }
                items(list, key = { it.key }) { i ->
                    val task = i.task
                    if (task != null) {
                        TaskRow(
                            task, i.space.name,
                            onCheck = { undoable("Hotovo: ${task.title}", Repo.completeTask(task)) },
                            onClick = { editing = i },
                            assignee = i.space.assigneeLabel(task),
                        )
                    } else {
                        ActivityRow(i, today, onOpen = { onActivity(i.space.id) }) {
                            undoable("Zapísané na dnes: ${i.space.name}", Repo.addEntry(i.space.id, today, ""))
                        }
                    }
                }
            }
        }
    }

    editing?.let { i ->
        TaskEditor(
            space = i.space, task = i.task, defaultSectionId = null,
            onDismiss = { editing = null }, onSaved = { Reminders.syncNow(context) },
        )
    }
}

@Composable
private fun ActivityRow(item: TodayItem, today: LocalDate, onOpen: () -> Unit, onLog: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).background(spaceColor(item.space.color), CircleShape))
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(item.space.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                "termín ${relativeDays(item.day, today)}" + (item.last?.let { " · naposledy ${relativeDays(it, today)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = if (item.late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onLog) { Text("Zapísať dnes") }
    }
}
