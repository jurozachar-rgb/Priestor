package sk.kvz.priestor.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.data.isOccurrence
import sk.kvz.priestor.reminders.Reminders

/**
 * „Manželka pridala niečo do Nákupu.“ Zapína sa pre každú oblasť zvlášť a nastavenie platí iba v tomto telefóne.
 * Čas poslednej videnej úlohy je čas servera, takže nezáleží na tom, či má telefón presné hodiny.
 */
object NewTaskAlerts {
    const val CHANNEL_ID = "new_tasks"
    private const val KEY_ON = "on"

    private fun prefs(context: Context) = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private fun notificationId(spaceId: String) = "new|$spaceId".hashCode()

    fun createChannel(context: Context) {
        val ch = NotificationChannel(CHANNEL_ID, "Nové úlohy od ostatných", NotificationManager.IMPORTANCE_DEFAULT)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun isOn(context: Context, spaceId: String): Boolean =
        spaceId in prefs(context).getStringSet(KEY_ON, emptySet()).orEmpty()

    /** [tasks] = úlohy, ktoré používateľ práve vidí. Na tie už neupozorníme. */
    fun setOn(context: Context, spaceId: String, on: Boolean, tasks: List<TaskItem>) {
        val set = prefs(context).getStringSet(KEY_ON, emptySet()).orEmpty()
        prefs(context).edit().putStringSet(KEY_ON, if (on) set + spaceId else set - spaceId).apply()
        if (on) markSeen(context, spaceId, tasks)
    }

    /** Používateľ má oblasť otvorenú – všetko v nej videl. */
    fun markSeen(context: Context, spaceId: String, tasks: List<TaskItem>) {
        if (!isOn(context, spaceId)) return
        val newest = newestOf(tasks) ?: if (seen(context, spaceId) == 0L) System.currentTimeMillis() else return
        if (newest > seen(context, spaceId)) prefs(context).edit().putLong("seen_$spaceId", newest).apply()
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(spaceId))
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()

    private fun seen(context: Context, spaceId: String) = prefs(context).getLong("seen_$spaceId", 0L)

    /** Úloha, ktorú server ešte nepotvrdil, má createdAt = MAX_VALUE. */
    private fun newestOf(tasks: List<TaskItem>): Long? =
        tasks.map { it.createdAt }.filter { it != Long.MAX_VALUE }.maxOrNull()

    suspend fun check(context: Context, areas: List<Space>) {
        val me = Repo.uid
        for (space in areas.filter { it.members.size > 1 && isOn(context, it.id) }) {
            // +1 ms: databáza ukladá aj mikrosekundy, inak by sa posledná videná úloha vracala stále dokola
            val all = Repo.tasksCreatedAfter(space.id, seen(context, space.id) + 1)
            val newest = newestOf(all) ?: continue
            val fresh = all.filter { it.createdBy != me && !it.done && !isOccurrence(it.id) && it.createdAt != Long.MAX_VALUE }
            if (fresh.isEmpty()) {
                prefs(context).edit().putLong("seen_${space.id}", newest).apply()
                continue
            }
            val freshNewest = newestOf(fresh) ?: continue
            if (freshNewest <= prefs(context).getLong("notified_${space.id}", 0L)) continue
            show(context, space, fresh)
            prefs(context).edit().putLong("notified_${space.id}", freshNewest).apply()
        }
    }

    private fun show(context: Context, space: Space, tasks: List<TaskItem>) {
        val who = tasks.mapNotNull { it.createdByName }.distinct().joinToString(", ")
        val n = tasks.size
        val title = when {
            n == 1 -> "${space.name}: ${tasks.first().title}"
            n <= 4 -> "${space.name}: $n nové úlohy"
            else -> "${space.name}: $n nových úloh"
        }
        val text = if (n == 1) "Pridal(a) $who" else "$who: " + tasks.sortedByDescending { it.createdAt }.joinToString(", ") { it.title }
        Reminders.notify(context, CHANNEL_ID, notificationId(space.id), title, text, "Nové úlohy v zdieľanej oblasti", space.id)
    }
}
