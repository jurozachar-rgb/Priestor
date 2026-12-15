package sk.kvz.priestor.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot

/** Podsekcia v rámci oblasti, napr. Chata → „Nakúpiť“, „Urobiť“. */
data class Section(val id: String, val name: String)

/** Oblasť (Domov, Nákup, Dovolenka…). Vidia ju iba jej členovia. */
data class Space(
    val id: String,
    val name: String,
    val ownerId: String,
    val members: List<String>,
    val memberNames: Map<String, String>,
    val sections: List<Section>,
    val color: Int,
    /** „log“ = činnosť v kalendári činností (Kosenie…), „checklist“ = checklist, null = bežná oblasť s úlohami. */
    val kind: String? = null,
) {
    val isLog: Boolean get() = kind == KIND_LOG
    val isChecklist: Boolean get() = kind == KIND_CHECKLIST
    /** Bežná oblasť s úlohami. */
    val isArea: Boolean get() = kind == null
    fun sectionName(sectionId: String?): String? = sections.firstOrNull { it.id == sectionId }?.name
}

data class TaskItem(
    val id: String,
    val spaceId: String,
    val title: String,
    val note: String,
    val sectionId: String?,
    /** Termín v ms. Ak [hasTime] je false, je to polnoc daného dňa (lokálny čas). */
    val dueAt: Long?,
    val hasTime: Boolean,
    val done: Boolean,
    val doneAt: Long?,
    val doneByName: String?,
    val createdByName: String?,
    val createdAt: Long,
    /** Ručné poradie (ťahanie prstom). null = úloha ešte nebola presúvaná. */
    val order: Double? = null,
)

// Údaje oblasti píšu aj iní členovia – nesprávny typ ani zdvojené ID nesmú zhodiť aplikáciu.
internal fun DocumentSnapshot.toSpace(): Space? {
    val name = get("name") as? String ?: return null
    val sections = (get("sections") as? List<*>).orEmpty().mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        val id = m["id"] as? String ?: return@mapNotNull null
        Section(id, m["name"] as? String ?: "")
    }.distinctBy { it.id }
    return Space(
        id = id,
        name = name,
        ownerId = getString("ownerId") ?: "",
        members = (get("members") as? List<*>).orEmpty().filterIsInstance<String>().distinct(),
        memberNames = (get("memberNames") as? Map<*, *>).orEmpty().entries
            .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap(),
        sections = sections,
        color = (getLong("color") ?: 0L).toInt(),
        kind = getString("kind"),
    )
}

const val KIND_LOG = "log"
const val KIND_CHECKLIST = "checklist"

/** Jeden záznam v kalendári činností – kedy sa činnosť robila. */
data class LogEntry(
    val id: String,
    val spaceId: String,
    val date: java.time.LocalDate,
    val note: String,
    val createdByName: String?,
)

internal fun DocumentSnapshot.toLogEntry(spaceId: String): LogEntry? {
    val date = getString("date")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
    return LogEntry(
        id = id,
        spaceId = spaceId,
        date = date,
        note = getString("note") ?: "",
        createdByName = getString("createdByName"),
    )
}

internal fun DocumentSnapshot.toTask(spaceId: String): TaskItem? {
    val title = getString("title") ?: return null
    return TaskItem(
        id = id,
        spaceId = spaceId,
        title = title,
        note = getString("note") ?: "",
        sectionId = getString("sectionId"),
        dueAt = getTimestamp("dueAt")?.toMillis(),
        hasTime = getBoolean("hasTime") ?: false,
        done = getBoolean("done") ?: false,
        doneAt = getTimestamp("doneAt")?.toMillis(),
        doneByName = getString("doneByName"),
        createdByName = getString("createdByName"),
        createdAt = getTimestamp("createdAt")?.toMillis() ?: Long.MAX_VALUE, // ešte nepotvrdená = najnovšia
        order = (get("order") as? Number)?.toDouble(),
    )
}

internal fun Timestamp.toMillis(): Long = seconds * 1000 + nanoseconds / 1_000_000
internal fun Long.toTimestamp(): Timestamp = Timestamp(this / 1000, ((this % 1000) * 1_000_000).toInt())
