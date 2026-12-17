package sk.kvz.priestor.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem

/** Poradie v checkliste: ako ich niekto poukladal, nové na konci. Zaškrtnutie poradie nemení. */
private val checklistOrder = compareBy<TaskItem>({ it.order ?: Double.MAX_VALUE }, { it.createdAt })

private fun progressText(items: List<TaskItem>): String {
    val done = items.count { it.done }
    return when {
        items.isEmpty() -> "Zatiaľ bez položiek"
        done == items.size -> "Všetko zaškrtnuté ($done)"
        else -> "Zaškrtnuté $done z ${items.size}"
    }
}

/** Prehľad checklistov (Dovolenka, Chata, Lyžovačka…). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChecklistsScreen(onOpen: (String) -> Unit, onBack: () -> Unit) {
    val flow = remember { Repo.checklistsFlow() }
    val lists by flow.collectAsStateWithLifecycle(initialValue = null)
    var creating by remember { mutableStateOf(false) }
    val all = lists

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Checklisty") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť") } },
            )
        },
        floatingActionButton = {
            if (!all.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { creating = true },
                    icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text("Nový checklist") },
                )
            }
        },
    ) { padding ->
        when {
            all == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            all.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.Checklist, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Zoznam na kontrolu, či máte všetko – napríklad pri balení na dovolenku. " +
                        "Zaškrtnuté položky v ňom zostanú a pred ďalšou cestou ich jedným tlačidlom vyčistíte.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = { creating = true }) { Text("Vytvoriť checklist") }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(all, key = { it.id }) { list -> ChecklistCard(list) { onOpen(list.id) } }
            }
        }
    }

    if (creating) {
        NewChecklistDialog(
            usedColors = all.orEmpty().map { it.color },
            onDismiss = { creating = false },
            onCreate = { name, color ->
                creating = false
                onOpen(Repo.createChecklist(name, color))
            },
        )
    }
}

@Composable
private fun ChecklistCard(list: Space, onClick: () -> Unit) {
    val flow = remember(list.id) { Repo.tasksFlow(list.id) }
    val items by flow.collectAsStateWithLifecycle(initialValue = null)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(spaceColor(list.color)),
                contentAlignment = Alignment.Center,
            ) {
                Text(list.name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    items?.let { progressText(it) } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list.members.size > 1) {
                Icon(
                    Icons.Rounded.People, contentDescription = "Zdieľané",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
                )
                Text(
                    " ${list.members.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Jeden checklist. Zaškrtnuté položky zostávajú na svojom mieste, kým ich používateľ naraz nevyčistí. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChecklistScreen(spaceId: String, onBack: () -> Unit, onMembers: () -> Unit, onOpenCopy: (String) -> Unit, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val spaceFlow = remember(spaceId) { Repo.spaceFlow(spaceId) }
    val tasksFlow = remember(spaceId) { Repo.tasksFlow(spaceId) }
    val space by spaceFlow.collectAsStateWithLifecycle(initialValue = null)
    val tasks by tasksFlow.collectAsStateWithLifecycle(initialValue = null)

    // Checklist zmizol (zmazaný alebo nás odobrali) – vrátime sa na zoznam.
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(space) {
        if (space != null) seen = true
        else if (seen) onGone()
    }

    var newTitle by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<TaskItem?>(null) }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) } // rename, color, delete, leave
    val snackbar = remember { SnackbarHostState() }

    val saved = remember(tasks) { tasks.orEmpty().sortedWith(checklistOrder) }
    val checked = saved.filter { it.done }

    fun showUndo(text: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(text, actionLabel = "Späť", withDismissAction = true) == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun add() {
        if (newTitle.isBlank()) return
        val last = maxOf(saved.size - 1.0, saved.maxOfOrNull { it.order ?: 0.0 } ?: -1.0)
        Repo.addChecklistItem(spaceId, newTitle, last + 1)
        newTitle = ""
    }

    fun clear() {
        val ids = checked.map { it.id }
        Repo.setAllDone(spaceId, ids, false)
        showUndo("Zaškrtnutia sú vyčistené.") { Repo.setAllDone(spaceId, ids, true) }
    }

    fun remove(item: TaskItem, index: Int) {
        Repo.deleteTask(item)
        showUndo("Zmazané: ${item.title}") { Repo.restoreChecklistItem(item, item.order ?: index.toDouble()) }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(space?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Späť") } },
                actions = {
                    IconButton(onClick = onMembers) { Icon(Icons.Rounded.PersonAdd, "Členovia a pozvánky") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Ďalšie") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Vytvoriť kópiu") }, onClick = { menu = false; dialog = "copy" })
                            DropdownMenuItem(text = { Text("Premenovať") }, onClick = { menu = false; dialog = "rename" })
                            DropdownMenuItem(text = { Text("Zmeniť farbu") }, onClick = { menu = false; dialog = "color" })
                            if (space?.ownerId == Repo.user?.uid) {
                                DropdownMenuItem(text = { Text("Zmazať checklist") }, onClick = { menu = false; dialog = "delete" })
                            } else {
                                DropdownMenuItem(text = { Text("Opustiť checklist") }, onClick = { menu = false; dialog = "leave" })
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (space == null || tasks == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }

        // Počas ťahania prstom zobrazujeme lokálne poradie; po uložení ho nahradí poradie z databázy.
        var pending by remember { mutableStateOf<List<TaskItem>?>(null) }
        var dragging by remember { mutableStateOf(false) }
        LaunchedEffect(saved) { if (!dragging) pending = null }
        val rows = pending ?: saved

        val haptic = LocalHapticFeedback.current
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            val cur = pending
            if (cur != null) {
                val a = cur.indexOfFirst { it.id == from.key }
                val b = cur.indexOfFirst { it.id == to.key }
                if (a >= 0 && b >= 0) {
                    pending = cur.toMutableList().apply { add(b, removeAt(a)) }
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }

        fun saveOrder(list: List<TaskItem>) =
            Repo.reorderTasks(spaceId, list.map { it.id }, list.associate { it.id to it.order })

        fun dragStarted() {
            pending = rows
            dragging = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }

        fun dragStopped() {
            dragging = false
            pending?.let { saveOrder(it) }
        }

        fun move(from: Int, to: Int) = saveOrder(saved.toMutableList().apply { add(to, removeAt(from)) })

        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it.take(500) },
                    placeholder = { Text("Pridať položku…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done,
                    ),
                    // klávesnica zostane otvorená, aby sa dalo písať ďalej
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { add() }, enabled = newTitle.isNotBlank()) { Icon(Icons.Rounded.Add, "Pridať položku") }
            }

            if (saved.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Zatiaľ bez položiek.\nNapíšte prvú do poľa hore.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(progressText(saved), style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(
                        progress = { checked.size.toFloat() / saved.size },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedButton(onClick = { clear() }, enabled = checked.isNotEmpty()) { Text("Vyčistiť zaškrtnutia") }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                itemsIndexed(rows, key = { _, it -> it.id }) { index, item ->
                    ReorderableItem(reorderState, key = item.id) { isDragging ->
                        val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag")
                        Surface(shadowElevation = elevation, color = MaterialTheme.colorScheme.background) {
                            ChecklistRow(
                                item = item,
                                onToggle = { Repo.setDone(item, it) },
                                onEdit = { editing = item },
                                onDelete = { remove(item, index) },
                                onUp = if (index > 0) ({ move(index, index - 1) }) else null,
                                onDown = if (index < rows.lastIndex) ({ move(index, index + 1) }) else null,
                                handle = Modifier.draggableHandle(
                                    onDragStarted = { dragStarted() },
                                    onDragStopped = { dragStopped() },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { item ->
        TextInputDialog("Upraviť položku", item.title, "Uložiť", onDismiss = { editing = null }, maxLength = 500) {
            Repo.renameChecklistItem(item, it); editing = null
        }
    }

    val s = space ?: return
    when (dialog) {
        "copy" -> TextInputDialog("Názov kópie", "${s.name.take(91)} – kópia", "Vytvoriť", onDismiss = { dialog = null }) {
            dialog = null
            onOpenCopy(Repo.copyChecklist(it, (s.color + 1).mod(spaceColors.size), saved))
        }
        "rename" -> TextInputDialog("Premenovať checklist", s.name, "Uložiť", onDismiss = { dialog = null }) {
            Repo.renameSpace(s.id, it); dialog = null
        }
        "color" -> {
            var c by remember { mutableIntStateOf(s.color) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Farba checklistu") },
                text = { ColorPicker(c) { c = it } },
                confirmButton = { TextButton(onClick = { Repo.setColor(s.id, c); dialog = null }) { Text("Uložiť") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Zrušiť") } },
            )
        }
        "delete" -> ConfirmDialog(
            "Zmazať „${s.name}“?",
            "Zmaže sa celý checklist aj s položkami, pre všetkých členov. Nedá sa to vrátiť.",
            "Zmazať", onDismiss = { dialog = null },
        ) {
            // Po zmazaní dokumentu sa obrazovka zavrie sama (onGone).
            dialog = null
            scope.launch {
                runCatching { Repo.deleteSpace(s.id) }
                    .onFailure { snackbar.showSnackbar("Checklist sa nepodarilo zmazať. Skontrolujte internet.") }
            }
        }
        "leave" -> ConfirmDialog(
            "Opustiť „${s.name}“?",
            "Checklist zmizne z vášho zoznamu. Späť sa dostanete len cez novú pozvánku.",
            "Opustiť", onDismiss = { dialog = null },
        ) {
            dialog = null
            scope.launch {
                runCatching { Repo.leaveSpace(s.id) }
                    .onFailure { snackbar.showSnackbar("Checklist sa nepodarilo opustiť. Skontrolujte internet.") }
            }
        }
    }
}

@Composable
private fun ChecklistRow(
    item: TaskItem,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    handle: Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // ťuknutie kdekoľvek na názov zaškrtne alebo odškrtne
        Row(
            Modifier.weight(1f)
                .toggleable(value = item.done, role = Role.Checkbox, onValueChange = onToggle)
                .padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = item.done, onCheckedChange = null)
            Spacer(Modifier.width(16.dp))
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Možnosti: ${item.title}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                onUp?.let { DropdownMenuItem(text = { Text("Posunúť hore") }, onClick = { menu = false; it() }) }
                onDown?.let { DropdownMenuItem(text = { Text("Posunúť dole") }, onClick = { menu = false; it() }) }
                DropdownMenuItem(text = { Text("Upraviť") }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(
                    text = { Text("Zmazať", color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
        Icon(
            Icons.Rounded.DragIndicator,
            contentDescription = "Presunúť",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = handle.padding(8.dp),
        )
    }
}

@Composable
private fun NewChecklistDialog(
    usedColors: Collection<Int>,
    onDismiss: () -> Unit,
    onCreate: (name: String, color: Int) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableIntStateOf(firstFreeColor(usedColors)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nový checklist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(100) },
                    label = { Text("Názov") }, placeholder = { Text("napr. Dovolenka pri mori") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                ColorPicker(color) { color = it }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name, color) }) { Text("Vytvoriť") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušiť") } },
    )
}
