package sk.kvz.priestor.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.security.SecureRandom
import java.time.LocalDate
import java.util.UUID

/**
 * Prístup k dátam vo Firestore.
 *
 * Štruktúra:
 *  spaces/{spaceId}                 – oblasť (name, ownerId, members[], memberNames{}, sections[], color)
 *  spaces/{spaceId}/tasks/{taskId}  – úloha; v checkliste položka (done = zaškrtnutá)
 *  spaces/{spaceId}/entries/{id}    – záznam v kalendári činností (iba pri kind = "log")
 *  invites/{kód}                    – pozvánka do oblasti (spaceId, spaceName, createdBy, expiresAt)
 *
 * Činnosť v kalendári (Kosenie…) je technicky oblasť s kind = "log" – zdieľa sa rovnako
 * (pozvánky, členovia), ale v zozname oblastí sa nezobrazuje. Rovnako checklist (kind = "checklist").
 *
 * Zápisy nečakajú na server – Firestore ich uloží lokálne a odošle, keď je sieť.
 */
object Repo {
    private const val TAG = "Repo"
    private val auth get() = Firebase.auth
    private val db get() = Firebase.firestore
    private val spaces get() = db.collection("spaces")
    private val invites get() = db.collection("invites")

    val user: FirebaseUser? get() = auth.currentUser
    val uid: String get() = user?.uid ?: error("Nie ste prihlásený")
    val myName: String get() = user?.displayName?.takeIf { it.isNotBlank() } ?: user?.email ?: "Ja"

    fun userFlow(): Flow<FirebaseUser?> = callbackFlow {
        val l = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(l)
        awaitClose { auth.removeAuthStateListener(l) }
    }

    // ---------- Oblasti ----------

    fun spacesFlow(): Flow<List<Space>> = callbackFlow {
        val reg = spaces.whereArrayContains("members", uid).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "spaces", e); return@addSnapshotListener }
            val list = snap?.documents?.mapNotNull { it.toSpace() }.orEmpty()
                .filter { it.isArea }
                .sortedBy { it.name.lowercase() }
            trySend(list)
        }
        awaitClose { reg.remove() }
    }

    /** Moje činnosti v kalendári činností. */
    fun activitiesFlow(): Flow<List<Space>> = callbackFlow {
        val reg = spaces.whereArrayContains("members", uid).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "activities", e); return@addSnapshotListener }
            val list = snap?.documents?.mapNotNull { it.toSpace() }.orEmpty()
                .filter { it.isLog }
                .sortedBy { it.name.lowercase() }
            trySend(list)
        }
        awaitClose { reg.remove() }
    }

    /** Moje checklisty. */
    fun checklistsFlow(): Flow<List<Space>> = callbackFlow {
        val reg = spaces.whereArrayContains("members", uid).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "checklists", e); return@addSnapshotListener }
            val list = snap?.documents?.mapNotNull { it.toSpace() }.orEmpty()
                .filter { it.isChecklist }
                .sortedBy { it.name.lowercase() }
            trySend(list)
        }
        awaitClose { reg.remove() }
    }

    fun spaceFlow(spaceId: String): Flow<Space?> = callbackFlow {
        val reg = spaces.document(spaceId).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "space", e); trySend(null); return@addSnapshotListener }
            trySend(snap?.toSpace())
        }
        awaitClose { reg.remove() }
    }

    fun createSpace(name: String, sectionNames: List<String>, color: Int, kind: String? = null): String {
        val ref = spaces.document()
        ref.set(
            listOfNotNull(
                "name" to name.trim(),
                "ownerId" to uid,
                "members" to listOf(uid),
                "memberNames" to mapOf(uid to myName),
                "sections" to sectionNames.map { it.trim() }.filter { it.isNotEmpty() }
                    .map { mapOf("id" to newId(), "name" to it) },
                "color" to color,
                "createdAt" to FieldValue.serverTimestamp(),
                kind?.let { "kind" to it },
            ).toMap()
        ).logFailure("createSpace")
        return ref.id
    }

    fun createActivity(name: String, color: Int): String = createSpace(name, emptyList(), color, KIND_LOG)

    fun createChecklist(name: String, color: Int): String = createSpace(name, emptyList(), color, KIND_CHECKLIST)

    fun renameSpace(spaceId: String, name: String) {
        spaces.document(spaceId).update("name", name.trim()).logFailure("renameSpace")
    }

    fun setColor(spaceId: String, color: Int) {
        spaces.document(spaceId).update("color", color).logFailure("setColor")
    }

    /** Činnosť: po koľkých dňoch od posledného záznamu pripomenúť. null = nepripomínať. */
    fun setInterval(spaceId: String, days: Int?) {
        spaces.document(spaceId).update("interval", days ?: FieldValue.delete()).logFailure("setInterval")
    }

    fun updateSections(spaceId: String, sections: List<Section>) {
        spaces.document(spaceId)
            .update("sections", sections.map { mapOf("id" to it.id, "name" to it.name.trim()) })
            .logFailure("updateSections")
    }

    /** Vlastník zmaže oblasť aj so všetkými úlohami a pozvánkami. */
    suspend fun deleteSpace(spaceId: String) {
        val ref = spaces.document(spaceId)
        for (sub in listOf("tasks", "entries")) {
            ref.collection(sub).get().await().documents.chunked(400).forEach { chunk ->
                val b = db.batch()
                chunk.forEach { b.delete(it.reference) }
                b.commit().await()
            }
        }
        invites.whereEqualTo("createdBy", uid).whereEqualTo("spaceId", spaceId).get().await()
            .documents.forEach { it.reference.delete().await() }
        ref.delete().await()
    }

    suspend fun leaveSpace(spaceId: String) {
        spaces.document(spaceId).update(
            mapOf(
                "members" to FieldValue.arrayRemove(uid),
                "memberNames.$uid" to FieldValue.delete(),
            )
        ).await()
    }

    /** Odoberie člena a zneplatní všetky doterajšie pozvánky, aby sa nevrátil starým kódom. */
    fun removeMember(spaceId: String, memberUid: String) {
        spaces.document(spaceId).update(
            mapOf(
                "members" to FieldValue.arrayRemove(memberUid),
                "memberNames.$memberUid" to FieldValue.delete(),
                "invitesValidFrom" to FieldValue.serverTimestamp(),
            )
        ).logFailure("removeMember")
    }

    // ---------- Pozvánky ----------

    /**
     * Vytvorí pozvánku platnú 7 dní a vráti jej kód. Vyžaduje pripojenie.
     * Pri chybe vyhodí výnimku so slovenskou správou pre používateľa (podľa skutočnej príčiny).
     */
    suspend fun createInvite(space: Space): String {
        val code = newInviteCode()
        try {
            // Bez internetu by zápis čakal donekonečna (offline fronta) – po 15 s to vzdáme.
            withTimeout(15_000) {
                invites.document(code).set(
                    mapOf(
                        "spaceId" to space.id,
                        "spaceName" to space.name,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "expiresAt" to (System.currentTimeMillis() + 7L * 24 * 3600 * 1000).toTimestamp(),
                    )
                ).await()
            }
        } catch (e: TimeoutCancellationException) {
            invites.document(code).delete() // zrušiť čakajúci zápis z offline fronty
            throw IllegalStateException("Pozvánku sa nepodarilo vytvoriť – server neodpovedá. Ste pripojený na internet?", e)
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "createInvite", e)
            throw IllegalStateException(
                when (e.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Server pozvánku odmietol. Skontrolujte, či máte najnovšiu verziu aplikácie a správny dátum a čas v telefóne."
                    FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                        "Pozvánku sa nepodarilo vytvoriť. Ste pripojený na internet?"
                    else -> "Pozvánku sa nepodarilo vytvoriť (${e.code})."
                }, e
            )
        }
        return code
    }

    /** Pripojí prihláseného používateľa do oblasti podľa kódu. Vráti ID oblasti. */
    suspend fun joinByCode(rawCode: String): Result<String> = runCatching {
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        require(code.length == INVITE_LEN) { "Kód má mať $INVITE_LEN znakov." }
        val invite = invites.document(code).get().await()
        require(invite.exists()) { "Pozvánka neexistuje." }
        val expires = invite.getTimestamp("expiresAt")
        require(expires == null || expires > Timestamp.now()) { "Platnosť pozvánky vypršala." }
        val spaceId = invite.getString("spaceId") ?: error("Neplatná pozvánka.")
        try {
            spaces.document(spaceId).update(
                mapOf(
                    "members" to FieldValue.arrayUnion(uid),
                    "memberNames.$uid" to myName,
                    "lastJoinCode" to code,
                )
            ).await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            throw IllegalStateException("Pozvánka už neplatí. Požiadajte o novú.", e)
        }
        spaceId
    }

    // ---------- Úlohy ----------

    fun tasksFlow(spaceId: String): Flow<List<TaskItem>> = callbackFlow {
        val reg = spaces.document(spaceId).collection("tasks").addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "tasks", e); return@addSnapshotListener }
            trySend(snap?.documents?.mapNotNull { it.toTask(spaceId) }.orEmpty())
        }
        awaitClose { reg.remove() }
    }

    /** Iba nesplnené úlohy – pre obrazovku Dnes. */
    fun openTasksFlow(spaceId: String): Flow<List<TaskItem>> = callbackFlow {
        val reg = spaces.document(spaceId).collection("tasks").whereEqualTo("done", false).addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "openTasks", e); trySend(emptyList()); return@addSnapshotListener }
            trySend(snap?.documents?.mapNotNull { it.toTask(spaceId) }.orEmpty())
        }
        awaitClose { reg.remove() }
    }

    /** [existing] == null → nová úloha. */
    fun saveTask(
        spaceId: String,
        existing: TaskItem?,
        title: String,
        note: String,
        sectionId: String?,
        dueAt: Long?,
        hasTime: Boolean,
        repeat: String?,
        assignee: String?,
    ) {
        // opakovať sa dá iba úloha s termínom
        val rep = if (repeat != null && dueAt != null) withAnchor(repeat, dueAt) else null
        val col = spaces.document(spaceId).collection("tasks")
        val data = mutableMapOf<String, Any?>(
            "title" to title.trim(),
            "note" to note.trim(),
            "sectionId" to sectionId,
            "dueAt" to dueAt?.toTimestamp(),
            "hasTime" to (dueAt != null && hasTime),
        )
        // Nové polia posielame, iba keď treba – bežné úlohy tak vyzerajú rovnako ako doteraz.
        if (rep != existing?.repeat) data["repeat"] = rep
        if (assignee != existing?.assignee) data["assignee"] = assignee
        if (existing == null) {
            data += mapOf(
                "done" to false,
                "doneAt" to null,
                "doneByName" to null,
                "createdBy" to uid,
                "createdByName" to myName,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            col.document().set(data).logFailure("addTask")
        } else {
            col.document(existing.id).update(data).logFailure("updateTask")
        }
    }

    fun setDone(task: TaskItem, done: Boolean) {
        spaces.document(task.spaceId).collection("tasks").document(task.id).update(
            mapOf(
                "done" to done,
                "doneAt" to if (done) FieldValue.serverTimestamp() else null,
                "doneByName" to if (done) myName else null,
            )
        ).logFailure("setDone")
    }

    /**
     * Odškrtne úlohu. Opakovanej zároveň vytvorí ďalší výskyt. Vráti funkciu, ktorá to celé vezme späť.
     * Ide o dva samostatné zápisy: ak ďalší výskyt už vytvoril niekto iný, server odmietne iba ten druhý.
     */
    fun completeTask(task: TaskItem): () -> Unit {
        val due = task.dueAt
        val repeat = task.repeat
        val nextDue = if (due != null && repeat != null) nextDue(due, repeat) else null
        if (due == null || repeat == null || nextDue == null) {
            setDone(task, true)
            return { setDone(task, false) }
        }
        val col = spaces.document(task.spaceId).collection("tasks")
        val ref = col.document(task.id)
        val nextRef = col.document(occurrenceId(task.id, nextDue))
        ref.update(
            mapOf("done" to true, "doneAt" to FieldValue.serverTimestamp(), "doneByName" to myName, "repeat" to null)
        ).logFailure("completeTask")
        val next = mutableMapOf<String, Any?>(
            "title" to task.title,
            "note" to task.note,
            "sectionId" to task.sectionId,
            "dueAt" to nextDue.toTimestamp(),
            "hasTime" to task.hasTime,
            "done" to false,
            "doneAt" to null,
            "doneByName" to null,
            "repeat" to withAnchor(repeat, due),
            "createdBy" to uid,
            "createdByName" to myName,
            "createdAt" to FieldValue.serverTimestamp(),
        )
        task.assignee?.let { next["assignee"] = it }
        task.order?.let { next["order"] = it }
        nextRef.set(next).logFailure("ďalší výskyt")
        return {
            ref.update(mapOf("done" to false, "doneAt" to null, "doneByName" to null, "repeat" to repeat))
                .logFailure("undoComplete")
            nextRef.delete().logFailure("undoComplete")
        }
    }

    suspend fun getTask(spaceId: String, taskId: String): TaskItem? =
        spaces.document(spaceId).collection("tasks").document(taskId).get().await().toTask(spaceId)

    suspend fun openTasks(spaceId: String): List<TaskItem> =
        spaces.document(spaceId).collection("tasks").whereEqualTo("done", false).get().await()
            .documents.mapNotNull { it.toTask(spaceId) }

    /** Počká, kým sa všetky lokálne zmeny odošlú na server (volá sa na pozadí). */
    suspend fun flushWrites() { db.waitForPendingWrites().await() }

    /**
     * Uloží ručné poradie úloh – [orderedIds] sú ID úloh zhora nadol.
     * Zapisuje iba tie, ktorým sa poradie naozaj zmenilo.
     */
    fun reorderTasks(spaceId: String, orderedIds: List<String>, current: Map<String, Double?>) {
        val col = spaces.document(spaceId).collection("tasks")
        val b = db.batch()
        var n = 0
        orderedIds.forEachIndexed { i, id ->
            if (current[id] != i.toDouble()) {
                b.update(col.document(id), "order", i.toDouble())
                n++
            }
        }
        if (n > 0) b.commit().logFailure("reorderTasks")
    }

    fun deleteTask(task: TaskItem) {
        spaces.document(task.spaceId).collection("tasks").document(task.id).delete()
            .logFailure("deleteTask")
    }

    // ---------- Údaje pre kontrolu na pozadí (pripomienky, upozornenia, widget) ----------

    suspend fun mySpaces(): List<Space> =
        spaces.whereArrayContains("members", uid).get().await().documents.mapNotNull { it.toSpace() }

    /**
     * Nesplnené úlohy s termínom od [from]. Staršie netreba – pripomienka im už prišla. Kontrola beží každú
     * štvrťhodinu, takže čítame naozaj iba to, čo treba (bezplatný limit databázy).
     */
    suspend fun tasksDueFrom(spaceId: String, from: Long): List<TaskItem> =
        spaces.document(spaceId).collection("tasks").whereGreaterThanOrEqualTo("dueAt", from.toTimestamp()).get().await()
            .documents.mapNotNull { it.toTask(spaceId) }.filter { !it.done }

    /** Úlohy pridané po čase [after] (najviac 30). */
    suspend fun tasksCreatedAfter(spaceId: String, after: Long): List<TaskItem> =
        spaces.document(spaceId).collection("tasks").whereGreaterThan("createdAt", after.toTimestamp())
            .orderBy("createdAt").limitToLast(30).get().await()
            .documents.mapNotNull { it.toTask(spaceId) }

    /** Posledný záznam činnosti, ktorý nie je v budúcnosti. */
    suspend fun lastEntryDate(spaceId: String, today: LocalDate = LocalDate.now()): LocalDate? =
        spaces.document(spaceId).collection("entries").whereLessThanOrEqualTo("date", today.toString())
            .orderBy("date", Query.Direction.DESCENDING).limit(1).get().await()
            .documents.firstOrNull()?.toLogEntry(spaceId)?.date

    // ---------- Checklisty ----------

    private fun newChecklistItem(title: String, order: Double) = mapOf(
        "title" to title.trim(),
        "note" to "",
        "sectionId" to null,
        "dueAt" to null,
        "hasTime" to false,
        "done" to false,
        "doneAt" to null,
        "doneByName" to null,
        "order" to order,
        "createdBy" to uid,
        "createdByName" to myName,
        "createdAt" to FieldValue.serverTimestamp(),
    )

    /** Vytvorí vlastnú kópiu checklistu: rovnaké položky a poradie, nič zaškrtnuté, zatiaľ bez členov. */
    fun copyChecklist(name: String, color: Int, items: List<TaskItem>): String {
        val id = createChecklist(name, color)
        val col = spaces.document(id).collection("tasks")
        items.withIndex().chunked(200).forEach { chunk ->
            val b = db.batch()
            chunk.forEach { (i, t) -> b.set(col.document(), newChecklistItem(t.title, i.toDouble())) }
            b.commit().logFailure("copyChecklist")
        }
        return id
    }

    fun addChecklistItem(spaceId: String, title: String, order: Double) {
        spaces.document(spaceId).collection("tasks").document().set(newChecklistItem(title, order))
            .logFailure("addChecklistItem")
    }

    fun renameChecklistItem(item: TaskItem, title: String) {
        spaces.document(item.spaceId).collection("tasks").document(item.id).update("title", title.trim())
            .logFailure("renameChecklistItem")
    }

    /** Vráti omylom zmazanú položku na pôvodné miesto. */
    fun restoreChecklistItem(item: TaskItem, order: Double) {
        spaces.document(item.spaceId).collection("tasks").document(item.id).set(newChecklistItem(item.title, order))
            .logFailure("restoreChecklistItem")
        if (item.done) setDone(item, true)
    }

    /** Naraz zaškrtne alebo odškrtne viac položiek. Položky zostávajú v zozname. */
    fun setAllDone(spaceId: String, itemIds: List<String>, done: Boolean) {
        val col = spaces.document(spaceId).collection("tasks")
        itemIds.chunked(400).forEach { chunk ->
            val b = db.batch()
            chunk.forEach { id ->
                b.update(
                    col.document(id),
                    mapOf(
                        "done" to done,
                        "doneAt" to if (done) FieldValue.serverTimestamp() else null,
                        "doneByName" to if (done) myName else null,
                    ),
                )
            }
            b.commit().logFailure("setAllDone")
        }
    }

    // ---------- Kalendár činností ----------

    fun entriesFlow(spaceId: String): Flow<List<LogEntry>> = callbackFlow {
        val reg = spaces.document(spaceId).collection("entries").addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "entries", e); return@addSnapshotListener }
            trySend(snap?.documents?.mapNotNull { it.toLogEntry(spaceId) }.orEmpty())
        }
        awaitClose { reg.remove() }
    }

    /** Zapíše činnosť a vráti funkciu, ktorá zápis zruší. */
    fun addEntry(spaceId: String, date: LocalDate, note: String): () -> Unit {
        val ref = spaces.document(spaceId).collection("entries").document()
        ref.set(
            mapOf(
                "date" to date.toString(),
                "note" to note.trim(),
                "createdBy" to uid,
                "createdByName" to myName,
                "createdAt" to FieldValue.serverTimestamp(),
            )
        ).logFailure("addEntry")
        return { ref.delete().logFailure("undoEntry") }
    }

    fun updateEntry(entry: LogEntry, date: LocalDate, note: String) {
        spaces.document(entry.spaceId).collection("entries").document(entry.id)
            .update(mapOf("date" to date.toString(), "note" to note.trim()))
            .logFailure("updateEntry")
    }

    fun deleteEntry(entry: LogEntry) {
        spaces.document(entry.spaceId).collection("entries").document(entry.id).delete()
            .logFailure("deleteEntry")
    }

    // ---------- Účet ----------

    /** Zmaže všetky moje dáta: vlastné oblasti zmaže, z cudzích odíde. Potom zmaže účet. */
    suspend fun deleteAllMyData() {
        val mySpaces = spaces.whereArrayContains("members", uid).get().await()
            .documents.mapNotNull { it.toSpace() }
        for (s in mySpaces) {
            if (s.ownerId == uid) deleteSpace(s.id) else leaveSpace(s.id)
        }
        invites.whereEqualTo("createdBy", uid).get().await()
            .documents.forEach { it.reference.delete().await() }
        clearLocalCache()
        user?.delete()?.await()
    }

    /**
     * Po odhlásení zmaže lokálnu kópiu databázy v telefóne,
     * aby po odhlásení nezostali v zariadení žiadne úlohy.
     */
    suspend fun clearLocalCache() {
        runCatching {
            val local = Firebase.firestore
            local.terminate().await()
            local.clearPersistence().await()
        }.onFailure { Log.w(TAG, "clearLocalCache", it) }
    }

    // ---------- Pomocné ----------

    fun newId(): String = UUID.randomUUID().toString().take(8)

    const val INVITE_LEN = 8
    private const val INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()
    private fun newInviteCode() = (1..INVITE_LEN).map { INVITE_ALPHABET[random.nextInt(INVITE_ALPHABET.length)] }
        .joinToString("")

    private fun <T> com.google.android.gms.tasks.Task<T>.logFailure(what: String) =
        addOnFailureListener { Log.e(TAG, "Zápis zlyhal: $what", it) }
}
