package sk.kvz.priestor.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.assigneeOf
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.widget.WidgetUpdater
import java.time.LocalDate
import java.time.ZoneId

/**
 * Kontrola na pozadí: zistí, čo pribudlo alebo sa zmenilo od ostatných, a podľa toho
 * naplánuje pripomienky, upozorní na nové úlohy a obnoví widgety.
 *
 * Nepotrebuje vlastný server. Spúšťa ju WorkManager každých 15 minút. Keď telefón dlho leží bez pohybu,
 * Android prácu na pozadí pozastaví – vtedy zaskočí budík [IdleCheck], ktorý smie zazvoniť aj v tomto režime.
 * Presný čas ani tak nie je zaručený; okamžité upozornenia by vyžadovali server (Firebase Cloud Functions).
 */
object BackgroundSync {
    private val mutex = Mutex()

    @Volatile private var lastRun = 0L

    /** Prebehla kontrola nedávno? (Aby budík nerobil to isté, čo pred chvíľou WorkManager.) */
    fun ranRecently(): Boolean = lastRun != 0L && SystemClock.elapsedRealtime() - lastRun < 10 * 60 * 1000

    suspend fun run(context: Context) = mutex.withLock {
        if (Repo.user == null) {
            Reminders.cancelAll(context)
            NewTaskAlerts.clear(context)
            IdleCheck.cancel(context)
            WidgetUpdater.refreshAll(context)
            return@withLock
        }
        val spaces = Repo.mySpaces()
        val areas = spaces.filter { it.isArea }
        val me = Repo.uid

        // Od včera: dnešné úlohy aj tie, ktorým pripomienka prišla krátko po polnoci.
        val from = LocalDate.now().minusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val triggers = areas.flatMap { space ->
            Repo.tasksDueFrom(space.id, from)
                .filter { val a = space.assigneeOf(it); a == null || a == me }
                .flatMap { Reminders.triggersFor(space, it) }
        } + spaces.filter { it.isLog && it.interval != null }.mapNotNull { a ->
            Repo.lastEntryDate(a.id)?.let { Reminders.triggerFor(a, it) }
        }
        Reminders.reschedule(context, triggers)

        NewTaskAlerts.check(context, areas)
        WidgetUpdater.refreshAll(context)
        lastRun = SystemClock.elapsedRealtime()
        IdleCheck.schedule(context)
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        BackgroundSync.run(applicationContext)
        // Odškrtnutie z widgetu: kým neodíde na server, nenecháme proces skončiť.
        if (Repo.user != null) withTimeoutOrNull(30_000) { Repo.flushWrites() }
        Result.success()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("SyncWorker", "Kontrola na pozadí zlyhala", e)
        Result.retry()
    }
}

/** Záložný budík pre čas, keď telefón spí a WorkManager stojí. */
object IdleCheck {
    private const val DELAY = 20 * 60 * 1000L

    private fun pending(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, IdleCheckReceiver::class.java), flags or PendingIntent.FLAG_IMMUTABLE
    )

    /** Každá úspešná kontrola budík odsunie, takže kým WorkManager beží, vôbec nezazvoní. */
    fun schedule(context: Context) {
        val pi = pending(context, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + DELAY, pi)
    }

    fun cancel(context: Context) {
        val pi = pending(context, PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }
}

class IdleCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Repo.user == null) return
        IdleCheck.schedule(context)
        if (BackgroundSync.ranRecently()) return
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                // Android dá spiacej aplikácii asi 10 sekúnd.
                withTimeoutOrNull(8_500) { BackgroundSync.run(app) }
            } catch (e: Exception) {
                Log.w("IdleCheck", "Kontrola zlyhala", e)
            } finally {
                result.finish()
            }
        }
    }
}
