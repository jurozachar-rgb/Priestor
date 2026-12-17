package sk.kvz.priestor.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import sk.kvz.priestor.MainActivity
import sk.kvz.priestor.R
import sk.kvz.priestor.data.Space
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.sync.SyncWorker
import sk.kvz.priestor.ui.formatDue
import sk.kvz.priestor.ui.longDate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Pripomienky termínov.
 *
 * Každý telefón si sám naplánuje lokálne upozornenia pre úlohy vo všetkých oblastiach, kde je členom
 * (úlohy priradené niekomu inému vynechá). Plán sa obnovuje pri otvorení a opustení aplikácie, po zmene úlohy,
 * po reštarte telefónu a približne každých 15 minút na pozadí – pozri sync/BackgroundSync.kt.
 *
 *  - úloha s časom:  hodinu pred termínom a v čase termínu
 *  - úloha bez času: deň vopred o 18:00 a v deň termínu o 8:00
 *  - činnosť s intervalom: o 8:00 v deň, keď od posledného záznamu ubehol zvolený čas
 */
object Reminders {
    const val CHANNEL_ID = "reminders"
    const val EXTRA_SPACE_ID = "spaceId"
    /** Namiesto ID oblasti: otvoriť obrazovku Dnes. */
    const val OPEN_TODAY = "today"
    private const val PREFS = "reminders"
    /** Naplánované a ešte nedoručené pripomienky. Doručenú odtiaľto vyradí ReminderReceiver. */
    private const val KEY_PENDING = "pending"
    private const val KEY_LAST_SYNC = "lastSync"
    private const val SYNC_ONCE = "reminder-sync-once"
    private const val SYNC_PERIODIC = "reminder-sync-periodic"
    /** Pripomienku, ktorú telefón nestihol doručiť (bol vypnutý, spal), pošleme dodatočne najviac takto neskoro. */
    private const val MAX_LATE = 12 * 60 * 60 * 1000L

    fun createChannel(context: Context) {
        val ch = NotificationChannel(CHANNEL_ID, "Pripomienky termínov", NotificationManager.IMPORTANCE_HIGH)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** Naplánuje pravidelnú kontrolu na pozadí (volá sa pri štarte aplikácie). 15 minút je najmenej, čo Android dovolí. */
    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(SYNC_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Okamžitá kontrola (po zmene úlohy, po otvorení aplikácie). */
    fun syncNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            SYNC_ONCE, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<SyncWorker>().build()
        )
    }

    data class Trigger(val key: String, val at: Long, val title: String, val text: String, val spaceId: String)

    fun triggersFor(space: Space, task: TaskItem): List<Trigger> {
        val due = task.dueAt ?: return emptyList()
        val text = listOfNotNull(space.name, space.sectionName(task.sectionId), formatDue(due, task.hasTime)).joinToString(" · ")
        fun t(kind: String, at: Long) = Trigger("${task.id}|$kind", at, task.title, text, space.id)
        return if (task.hasTime) {
            listOf(t("before", due - 60 * 60 * 1000), t("at", due))
        } else {
            val day = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).toLocalDate()
            listOf(t("eve", at(day.minusDays(1), 18)), t("day", at(day, 8)))
        }
    }

    /** Činnosť s intervalom: [last] = posledný záznam. */
    fun triggerFor(activity: Space, last: LocalDate): Trigger? {
        val days = activity.interval ?: return null
        val due = last.plusDays(days.toLong())
        return Trigger("${activity.id}|act|$due", at(due, 8), activity.name, "Naposledy ${longDate(last)}. Je čas znova.", activity.id)
    }

    private fun at(day: LocalDate, hour: Int): Long =
        day.atTime(LocalTime.of(hour, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Synchronized
    fun reschedule(context: Context, triggers: List<Trigger>) {
        val now = System.currentTimeMillis()
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty().toSet()
        val lastSync = prefs.getLong(KEY_LAST_SYNC, 0L)
        val new = mutableSetOf<String>()

        for (t in triggers) {
            if (t.at > now) {
                // Nepresný budík – nevyžaduje špeciálne povolenie, môže sa oneskoriť o pár minút.
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, t.at,
                    PendingIntent.getBroadcast(
                        context, 0, intentFor(context, t), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    ),
                )
                new += t.key
            } else if (now - t.at < MAX_LATE) {
                // Čas už prešiel. Pošleme hneď, ak budík ešte nezazvonil, alebo ak úlohu niekto pridal
                // tak neskoro, že jej čas uplynul medzi dvoma kontrolami.
                val undelivered = t.key in old
                val missed = lastSync in 1 until t.at
                if (undelivered || missed) show(context, t)
            }
        }
        (old - new).forEach { cancel(context, am, it) }
        prefs.edit().putStringSet(KEY_PENDING, new).putLong(KEY_LAST_SYNC, now).apply()
    }

    @Synchronized
    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty().forEach { cancel(context, am, it) }
        prefs.edit().clear().apply()
    }

    /** Budík zazvonil. Vráti false, ak táto pripomienka už bola doručená alebo zrušená. */
    @Synchronized
    internal fun markDelivered(context: Context, key: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty()
        if (key !in pending) return false
        prefs.edit().putStringSet(KEY_PENDING, pending - key).apply()
        return true
    }

    private fun intentFor(context: Context, t: Trigger) = Intent(context, ReminderReceiver::class.java)
        .setData(uri(t.key))
        .putExtra("key", t.key)
        .putExtra("title", t.title)
        .putExtra("text", t.text)
        .putExtra(EXTRA_SPACE_ID, t.spaceId)

    private fun uri(key: String): Uri = Uri.parse("priestor://reminder/$key")

    private fun cancel(context: Context, am: AlarmManager, key: String) {
        val intent = Intent(context, ReminderReceiver::class.java).setData(uri(key))
        val pi = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    internal fun show(context: Context, t: Trigger) =
        notify(context, CHANNEL_ID, t.key.hashCode(), t.title, t.text, "Blíži sa termín úlohy", t.spaceId)

    /** Zobrazí notifikáciu. Na zamknutej obrazovke iba [publicText], nie názov úlohy. */
    fun notify(context: Context, channel: String, id: Int, title: String, text: String, publicText: String, spaceId: String) {
        if (!canNotify(context)) return
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_SPACE_ID, spaceId)
        val contentPi = PendingIntent.getActivity(
            context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Priestor")
            .setContentText(publicText)
            .build()
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setPriority(if (channel == CHANNEL_ID) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val title = intent.getStringExtra("title") ?: return
        if (!Reminders.markDelivered(context, key)) return
        Reminders.show(
            context,
            Reminders.Trigger(
                key, 0L, title, intent.getStringExtra("text").orEmpty(),
                intent.getStringExtra(Reminders.EXTRA_SPACE_ID).orEmpty(),
            ),
        )
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Reminders.syncNow(context)
    }
}
