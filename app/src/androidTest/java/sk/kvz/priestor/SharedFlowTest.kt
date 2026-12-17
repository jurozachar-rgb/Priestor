package sk.kvz.priestor

import android.app.NotificationManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import sk.kvz.priestor.data.Repo
import sk.kvz.priestor.data.TaskItem
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.sync.BackgroundSync
import sk.kvz.priestor.sync.NewTaskAlerts
import sk.kvz.priestor.widget.PriestorWidgetReceiver
import sk.kvz.priestor.widget.WidgetUpdater
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * Dvaja ľudia v zdieľanej oblasti, proti emulátoru Firebase so skutočnými pravidlami databázy:
 * upozornenia, pripomienky, opakovanie a widget. Spúšťa ci/funkcie.sh.
 */
@RunWith(AndroidJUnit4::class)
class SharedFlowTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    companion object {
        @JvmStatic @BeforeClass fun emulators() {
            Firebase.firestore.useEmulator("10.0.2.2", 8080)
            Firebase.auth.useEmulator("10.0.2.2", 9099)
        }
    }

    private suspend fun signIn(who: String) {
        val token = """{"sub":"$who","email":"${who.lowercase()}@example.com","email_verified":true,"name":"$who"}"""
        Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
    }

    private suspend fun add(
        space: String, title: String, dueAt: Long? = null, hasTime: Boolean = false, repeat: String? = null, assignee: String? = null,
    ) {
        Repo.saveTask(space, null, title, "", null, dueAt, hasTime, repeat, assignee)
        Repo.flushWrites()
    }

    private suspend fun tasks(space: String): List<TaskItem> = Repo.tasksFlow(space).first { it.isNotEmpty() }
    private fun titles() = nm.activeNotifications.map { it.notification.extras.getString("android.title").orEmpty() }
    private fun pending() = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE).getStringSet("pending", emptySet()).orEmpty()
    private fun day(n: Long) = LocalDate.now().plusDays(n).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun shot(name: String, bitmap: Bitmap) {
        val f = File(ctx.getExternalFilesDir(null), "$name.png")
        f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** ActivityScenario sa nedá použiť – MainActivity si z bezpečnostných dôvodov mení intent. */
    private fun open(target: String?): MainActivity = instr.startActivitySync(
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(Reminders.EXTRA_SPACE_ID, target)
    ) as MainActivity

    private fun shell(cmd: String) =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instr.uiAutomation.executeShellCommand(cmd)).use { String(it.readBytes()) }

    private fun <T : View> find(root: View, type: Class<T>): List<T> {
        val here = if (type.isInstance(root)) listOf(type.cast(root)!!) else emptyList()
        return here + if (root is ViewGroup) (0 until root.childCount).flatMap { find(root.getChildAt(it), type) } else emptyList()
    }

    @Test fun zdielanaOblast() = runBlocking {
        // Juraj vytvorí oblasť a pozve Janu
        signIn("Jana"); val jana = Repo.uid
        signIn("Juraj"); val juraj = Repo.uid
        val id = Repo.createSpace("Nákup", emptyList(), 2)
        Repo.flushWrites()
        val space = Repo.spaceFlow(id).first { it != null }!!
        val code = Repo.createInvite(space)
        signIn("Jana")
        assertEquals(id, Repo.joinByCode(code).getOrThrow())

        // --- Upozornenia na nové úlohy ---
        signIn("Juraj")
        add(id, "Moja vlastná")
        NewTaskAlerts.setOn(ctx, id, true, tasks(id))
        BackgroundSync.run(ctx)
        assertTrue("na vlastné sa neupozorňuje: ${titles()}", titles().none { it.startsWith("Nákup") })

        signIn("Jana")
        add(id, "Mlieko")
        signIn("Juraj")
        BackgroundSync.run(ctx); delay(1000)
        assertTrue("${titles()}", "Nákup: Mlieko" in titles())

        signIn("Jana")
        add(id, "Chlieb")
        signIn("Juraj")
        BackgroundSync.run(ctx); delay(1000)
        assertTrue("${titles()}", "Nákup: 2 nové úlohy" in titles())
        NewTaskAlerts.markSeen(ctx, id, tasks(id)); delay(500)
        BackgroundSync.run(ctx); delay(1000)
        assertTrue("po otvorení oblasti zmizne a nevráti sa: ${titles()}", titles().none { it.startsWith("Nákup") })

        // --- Pripomienky: priradenie a neskoro pridaná úloha ---
        signIn("Jana")
        add(id, "Pre Janu", day(3), assignee = jana)
        add(id, "Pre Juraja", day(3), assignee = juraj)
        val soon = System.currentTimeMillis() + 3000
        add(id, "Neskoro pridaná", soon, hasTime = true)
        signIn("Juraj")
        NewTaskAlerts.markSeen(ctx, id, tasks(id))
        delay(6000) // čas úlohy uplynul medzi dvoma kontrolami
        BackgroundSync.run(ctx); delay(1000)
        val byTitle = tasks(id).associateBy { it.title }
        assertTrue("zmeškaná pripomienka príde dodatočne: ${titles()}", "Neskoro pridaná" in titles())
        assertTrue(pending().any { it.startsWith(byTitle.getValue("Pre Juraja").id) })
        assertFalse("cudzia úloha sa nepripomína", pending().any { it.startsWith(byTitle.getValue("Pre Janu").id) })
        nm.cancelAll()
        BackgroundSync.run(ctx); delay(1000)
        assertFalse("pripomienka nepríde dvakrát", "Neskoro pridaná" in titles())

        // --- Opakovanie ---
        add(id, "Smeti", day(-3), repeat = "1w")
        val undo = Repo.completeTask(tasks(id).first { it.title == "Smeti" })
        Repo.flushWrites()
        var smeti = tasks(id).filter { it.title == "Smeti" }
        assertEquals(listOf(true, false), smeti.sortedBy { it.dueAt }.map { it.done })
        assertEquals(day(4), smeti.first { !it.done }.dueAt)
        undo(); Repo.flushWrites()
        smeti = tasks(id).filter { it.title == "Smeti" }
        assertEquals(1, smeti.size); assertEquals("1w", smeti[0].repeat); assertFalse(smeti[0].done)

        // --- Činnosť s intervalom ---
        val act = Repo.createActivity("Kosenie", 11)
        Repo.addEntry(act, LocalDate.now().minusDays(10), "")
        Repo.setInterval(act, 14); Repo.flushWrites()
        BackgroundSync.run(ctx)
        assertTrue("${pending()}", pending().any { it == "$act|act|${LocalDate.now().plusDays(4)}" })

        // --- Kópia checklistu ---
        val list = Repo.createChecklist("Dovolenka", 12)
        listOf("Pas", "Plavky", "Krém").forEachIndexed { i, t -> Repo.addChecklistItem(list, t, i.toDouble()) }
        Repo.flushWrites()
        Repo.setDone(tasks(list).first { it.title == "Pas" }, true); Repo.flushWrites()
        val copy = Repo.copyChecklist("Lyžovačka", 13, tasks(list).sortedBy { it.order }); Repo.flushWrites()
        val copied = Repo.tasksFlow(copy).first { it.size == 3 }.sortedBy { it.order }
        assertEquals(listOf("Pas", "Plavky", "Krém"), copied.map { it.title }); assertTrue(copied.none { it.done })

        widget(id)
        screens(id)
    }

    /** Skutočný widget v skutočnom hostiteľovi: zobrazí úlohy a odškrtnutie sa dostane do databázy. */
    private suspend fun widget(spaceId: String) {
        shell("appwidget grantbind --package ${ctx.packageName} --user 0")
        val awm = AppWidgetManager.getInstance(ctx)
        lateinit var host: AppWidgetHost
        lateinit var view: AppWidgetHostView
        var widgetId = 0
        val dm = ctx.resources.displayMetrics
        val w = (260 * dm.density).toInt(); val h = (420 * dm.density).toInt()
        val activity = open(null)
        instr.runOnMainSync {
            val a = activity
            host = AppWidgetHost(a, 77)
            widgetId = host.allocateAppWidgetId()
            assertTrue("widget sa nedá pridať", awm.bindAppWidgetIdIfAllowed(widgetId, ComponentName(ctx, PriestorWidgetReceiver::class.java)))
            host.startListening()
            view = host.createView(a, widgetId, awm.getAppWidgetInfo(widgetId))
            a.addContentView(view, ViewGroup.LayoutParams(w, h))
        }
        WidgetUpdater.bind(ctx, GlanceAppWidgetManager(ctx).getGlanceIdBy(widgetId), spaceId)

        suspend fun texts(): List<String> { var r = emptyList<String>(); instr.runOnMainSync { r = find(view, TextView::class.java).map { it.text.toString() } }; return r }
        suspend fun waitFor(what: String, ok: (List<String>) -> Boolean): List<String> {
            repeat(40) { val t = texts(); if (ok(t)) return t; delay(500) }
            throw AssertionError("$what; widget ukazuje ${texts()}")
        }
        waitFor("úlohy sa neukázali") { "Mlieko" in it && "Nákup" in it }
        delay(1000)
        shot("widget", instr.uiAutomation.takeScreenshot())

        instr.runOnMainSync {
            val row = find(view, TextView::class.java).first { t -> t.text.toString() == "Mlieko" }
            var p = row.parent as ViewGroup
            while (find(p, CompoundButton::class.java).isEmpty()) p = p.parent as ViewGroup
            find(p, CompoundButton::class.java).first().performClick()
        }
        waitFor("riadok po odškrtnutí nezmizol") { "Mlieko" !in it && "Nákup" in it }
        delay(2000); Repo.flushWrites()
        val milk = tasks(spaceId).first { it.title == "Mlieko" }
        assertTrue("odškrtnutie sa nedostalo do databázy", milk.done)
        assertEquals("Juraj", milk.doneByName)
        instr.runOnMainSync { host.deleteAppWidgetId(widgetId); host.stopListening() }
        instr.runOnMainSync { activity.finish() }
    }

    private suspend fun screens(spaceId: String) {
        for ((name, target) in listOf("dnes" to Reminders.OPEN_TODAY, "oblast" to spaceId)) {
            val a = open(target)
            delay(5000)
            shot(name, instr.uiAutomation.takeScreenshot())
            instr.runOnMainSync { a.finish() }
            delay(1000)
        }
    }
}
