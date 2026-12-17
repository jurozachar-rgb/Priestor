package sk.kvz.priestor.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.ui.spaceColor
import sk.kvz.priestor.ui.theme.PriestorTheme

/** Pri pridaní widgetu na plochu: čo v ňom má byť. */
class WidgetConfigActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        // Kým si používateľ nevyberie, platí „zrušené“ – Android widget nepridá.
        setResult(Activity.RESULT_CANCELED, result)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        fun choose(spaceId: String) {
            lifecycleScope.launch {
                runCatching {
                    val glanceId = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(widgetId)
                    WidgetUpdater.bind(applicationContext, glanceId, spaceId)
                }.onSuccess { setResult(Activity.RESULT_OK, result) }
                finish()
            }
        }

        setContent {
            PriestorTheme {
                var busy by remember { mutableStateOf(false) }
                Scaffold(topBar = { TopAppBar(title = { Text("Čo má widget ukazovať?") }) }) { padding ->
                    if (Repo.user == null) {
                        Text("Najprv sa prihláste v aplikácii Priestor a potom widget pridajte znova.", Modifier.padding(padding).padding(20.dp))
                        return@Scaffold
                    }
                    val flow = remember { Repo.spacesFlow() }
                    val spaces by flow.collectAsStateWithLifecycle(initialValue = emptyList())
                    LazyColumn(Modifier.padding(padding)) {
                        item {
                            ListItem(
                                modifier = Modifier.clickable(enabled = !busy) { busy = true; choose(Reminders.OPEN_TODAY) },
                                leadingContent = { Icon(Icons.Rounded.Today, null) },
                                headlineContent = { Text("Dnes") },
                                supportingContent = { Text("Úlohy na dnes a po termíne zo všetkých oblastí") },
                            )
                            HorizontalDivider()
                        }
                        items(spaces, key = { it.id }) { s ->
                            ListItem(
                                modifier = Modifier.clickable(enabled = !busy) { busy = true; choose(s.id) },
                                leadingContent = { Box(Modifier.size(24.dp).background(spaceColor(s.color), CircleShape)) },
                                headlineContent = { Text(s.name) },
                            )
                        }
                    }
                }
            }
        }
    }
}
