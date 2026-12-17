package sk.kvz.priestor.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import org.json.JSONArray
import org.json.JSONObject
import sk.kvz.priestor.MainActivity
import sk.kvz.priestor.R
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.data.assigneeOf
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.ui.formatDue
import sk.kvz.priestor.ui.isOverdue
import sk.kvz.priestor.ui.spaceColor
import sk.kvz.priestor.ui.taskOrder
import sk.kvz.priestor.ui.theme.DarkColors
import sk.kvz.priestor.ui.theme.LightColors
import java.time.LocalDate
import java.time.ZoneId

/** Riadok vo widgete. */
internal data class WidgetItem(val taskId: String, val spaceId: String, val title: String, val meta: String, val late: Boolean)

/**
 * Obsah widgetu je uložený v jeho stave (nie čítaný pri kreslení) – Glance pri obnove nekreslí znova
 * celý widget, iba načíta nový stav.
 */
private val SPACE = stringPreferencesKey("space")
private val TITLE = stringPreferencesKey("title")
private val COLOR = intPreferencesKey("color")
private val ITEMS = stringPreferencesKey("items")
private val MESSAGE = stringPreferencesKey("message")

private val P_TASK = ActionParameters.Key<String>("task")
private val P_SPACE = ActionParameters.Key<String>("space")

private val widgetColors = ColorProviders(light = LightColors, dark = DarkColors)

/** Widget na plochu: jedna oblasť (napr. Nákup) alebo Dnes. Úlohy sa dajú odškrtnúť priamo v ňom. */
class PriestorWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlanceTheme(colors = widgetColors) { Content(currentState()) }
        }
    }
}

class PriestorWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PriestorWidget()
}

@Composable
private fun Content(state: Preferences) {
    val context = LocalContext.current
    val items = decode(state[ITEMS])
    val openApp = actionStartActivity(
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(Reminders.EXTRA_SPACE_ID, state[SPACE])
    )
    Column(
        GlanceModifier.fillMaxSize().background(GlanceTheme.colors.surface).cornerRadius(20.dp).padding(8.dp)
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                GlanceModifier.defaultWeight().height(44.dp).padding(start = 8.dp).clickable(openApp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state[COLOR]?.let { c ->
                    Box(GlanceModifier.size(12.dp).cornerRadius(6.dp).background(ColorProvider(Color(c)))) {}
                    Spacer(GlanceModifier.width(8.dp))
                }
                Text(
                    state[TITLE] ?: "Priestor",
                    maxLines = 1,
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface),
                )
            }
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Obnoviť",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                modifier = GlanceModifier.size(44.dp).padding(10.dp).clickable(actionRunCallback<RefreshAction>()),
            )
        }
        if (items.isEmpty()) {
            Box(GlanceModifier.fillMaxSize().clickable(openApp), contentAlignment = Alignment.Center) {
                Text(
                    state[MESSAGE] ?: "Načítavam…",
                    style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurfaceVariant),
                )
            }
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(items, itemId = { it.taskId.hashCode().toLong() }) { item ->
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        CheckBox(
                            checked = false,
                            onCheckedChange = actionRunCallback<CheckAction>(
                                actionParametersOf(P_TASK to item.taskId, P_SPACE to item.spaceId)
                            ),
                        )
                        Column(GlanceModifier.defaultWeight().padding(vertical = 6.dp).clickable(openApp)) {
                            Text(
                                item.title, maxLines = 2,
                                style = TextStyle(fontSize = 15.sp, color = GlanceTheme.colors.onSurface),
                            )
                            if (item.meta.isNotEmpty()) {
                                Text(
                                    item.meta, maxLines = 1,
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        color = if (item.late) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Odškrtnutie priamo z plochy. */
class CheckAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val taskId = parameters[P_TASK] ?: return
        val spaceId = parameters[P_SPACE] ?: return
        if (Repo.user == null) return
        WidgetUpdater.hideItem(context, glanceId, taskId)
        runCatching { Repo.getTask(spaceId, taskId)?.takeIf { !it.done }?.let { Repo.completeTask(it) } }
        // Odošle zmenu na server, prepočíta pripomienky a obnoví aj ostatné widgety.
        Reminders.syncNow(context)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Reminders.syncNow(context)
    }
}

object WidgetUpdater {
    private const val MAX_ITEMS = 50

    /** Priradí widgetu oblasť ([Reminders.OPEN_TODAY] = Dnes) a naplní ho. */
    suspend fun bind(context: Context, id: GlanceId, spaceId: String) {
        updateAppWidgetState(context, id) { it.clear(); it[SPACE] = spaceId }
        PriestorWidget().update(context, id)
        runCatching { refresh(context, id, spaceId, Repo.mySpaces()) }
    }

    suspend fun refreshAll(context: Context) {
        val ids = GlanceAppWidgetManager(context).getGlanceIds(PriestorWidget::class.java)
        if (ids.isEmpty()) return
        val spaces = if (Repo.user == null) null else Repo.mySpaces()
        for (id in ids) {
            if (spaces == null) {
                // po odhlásení nesmú na ploche zostať žiadne úlohy
                updateAppWidgetState(context, id) { it.remove(ITEMS); it.remove(TITLE); it.remove(COLOR); it[MESSAGE] = "Prihláste sa v aplikácii" }
                PriestorWidget().update(context, id)
                continue
            }
            var spaceId: String? = null
            updateAppWidgetState(context, id) { spaceId = it[SPACE] }
            spaceId?.let { refresh(context, id, it, spaces) }
        }
    }

    private suspend fun refresh(context: Context, id: GlanceId, spaceId: String, spaces: List<Space>) {
        val today = spaceId == Reminders.OPEN_TODAY
        val space = spaces.firstOrNull { it.id == spaceId }
        val items = when {
            today -> todayItems(spaces.filter { it.isArea })
            space != null -> areaItems(space)
            else -> emptyList()
        }
        updateAppWidgetState(context, id) {
            it[TITLE] = if (today) "Dnes" else space?.name ?: "Priestor"
            if (space != null) it[COLOR] = colorInt(space.color) else it.remove(COLOR)
            it[ITEMS] = encode(items)
            it[MESSAGE] = when {
                today -> "Na dnes nič"
                space == null -> "Táto oblasť už nie je dostupná"
                else -> "Všetko hotové"
            }
        }
        PriestorWidget().update(context, id)
    }

    /** Odškrtnutý riadok zmizne hneď, nečaká na databázu. */
    suspend fun hideItem(context: Context, id: GlanceId, taskId: String) {
        updateAppWidgetState(context, id) { s -> s[ITEMS] = encode(decode(s[ITEMS]).filter { it.taskId != taskId }) }
        PriestorWidget().update(context, id)
    }

    /** Rovnaké poradie ako v aplikácii: po sekciách, potom ručné poradie. */
    private suspend fun areaItems(space: Space): List<WidgetItem> {
        val order = space.sections.withIndex().associate { (i, s) -> s.id to i }
        return Repo.openTasks(space.id)
            .sortedWith(compareBy<TaskItem> { order[it.sectionId] ?: Int.MAX_VALUE }.then(taskOrder))
            .take(MAX_ITEMS)
            .map { it.toWidget(space.sectionName(it.sectionId)) }
    }

    private suspend fun todayItems(areas: List<Space>): List<WidgetItem> {
        val me = Repo.uid
        val tomorrow = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return areas.flatMap { s -> Repo.openTasks(s.id).map { s to it } }
            .filter { (s, t) ->
                val due = t.dueAt
                val who = s.assigneeOf(t)
                due != null && due < tomorrow && (who == null || who == me)
            }
            .sortedBy { (_, t) -> t.dueAt }
            .take(MAX_ITEMS)
            .map { (s, t) -> t.toWidget(s.name) }
    }

    private fun TaskItem.toWidget(place: String?) = WidgetItem(
        id, spaceId, title,
        listOfNotNull(dueAt?.let { formatDue(it, hasTime) }, place).joinToString(" · "),
        late = dueAt != null && isOverdue(dueAt, hasTime),
    )

    private fun colorInt(index: Int): Int {
        val c = spaceColor(index)
        return android.graphics.Color.argb(1f, c.red, c.green, c.blue)
    }
}

private fun encode(items: List<WidgetItem>): String = JSONArray().apply {
    items.forEach {
        put(JSONObject().put("i", it.taskId).put("s", it.spaceId).put("t", it.title).put("m", it.meta).put("l", it.late))
    }
}.toString()

private fun decode(json: String?): List<WidgetItem> = runCatching {
    val a = JSONArray(json ?: return emptyList())
    (0 until a.length()).map { n ->
        val o = a.getJSONObject(n)
        WidgetItem(o.getString("i"), o.getString("s"), o.getString("t"), o.getString("m"), o.getBoolean("l"))
    }
}.getOrDefault(emptyList())
