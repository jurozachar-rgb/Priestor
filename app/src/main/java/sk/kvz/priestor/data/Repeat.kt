package sk.kvz.priestor.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Opakovanie úloh – rovnaké pravidlá ako na webe (web/src/repeat.ts).
 *
 * Uložené ako krátky text: počet + jednotka, napr. „1d“, „2w“, „1m“, „1y“.
 * Pri mesiacoch a rokoch môže nasledovať pôvodný deň v mesiaci („1m@31“), aby úloha z 31. januára
 * po februári (28.) pokračovala zase 31. marca.
 */
data class Repeat(val every: Int, val unit: Char, val anchor: Int?) {
    val isMonthly: Boolean get() = unit == 'm' || unit == 'y'
}

private val REPEAT = Regex("([1-9][0-9]?)([dwmy])(?:@(29|30|31))?")

val REPEAT_PRESETS = listOf("1d", "1w", "2w", "1m", "3m", "6m", "1y")

fun parseRepeat(code: String?): Repeat? {
    val m = code?.let { REPEAT.matchEntire(it) } ?: return null
    return Repeat(m.groupValues[1].toInt(), m.groupValues[2][0], m.groupValues[3].toIntOrNull())
}

/** Kód bez pôvodného dňa – na porovnanie s voľbami vo formulári. */
fun baseRepeat(code: String?): String? = code?.substringBefore('@')

/** Kód aj s pôvodným dňom v mesiaci, ak je to 29. – 31. */
fun withAnchor(code: String, dueAt: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val r = parseRepeat(code) ?: return code
    if (!r.isMonthly || r.anchor != null) return code
    val day = Instant.ofEpochMilli(dueAt).atZone(zone).dayOfMonth
    return if (day > 28) "$code@$day" else code
}

/** Najbližší termín po [dueAt], ktorý je neskôr ako dnešný deň. Čas dňa ostáva rovnaký. */
fun nextDue(
    dueAt: Long,
    code: String,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): Long? {
    val r = parseRepeat(code) ?: return null
    val due = Instant.ofEpochMilli(dueAt).atZone(zone)
    val start = due.toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    for (k in 1L..100_000L) {
        val step = r.every * k
        val date: LocalDate = when (r.unit) {
            'd' -> start.plusDays(step)
            'w' -> start.plusWeeks(step)
            else -> {
                val first = start.withDayOfMonth(1).plusMonths(if (r.unit == 'y') step * 12 else step)
                first.withDayOfMonth(minOf(r.anchor ?: start.dayOfMonth, first.lengthOfMonth()))
            }
        }
        if (date.isAfter(today)) return date.atTime(due.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
    }
    return null
}

/**
 * ID ďalšieho výskytu. Je dané úlohou a dátumom, takže keď ju dvaja ľudia odškrtnú naraz,
 * nevzniknú dve – druhý zápis databáza odmietne.
 */
fun occurrenceId(taskId: String, due: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val d = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
    return taskId.substringBefore('_') + "_" + d.toString().replace("-", "")
}

/** Vznikla úloha opakovaním (nie ručným pridaním)? */
fun isOccurrence(taskId: String): Boolean = '_' in taskId

/** „každý týždeň“, „každé 2 týždne“, „každých 6 mesiacov“ */
fun repeatLabel(code: String?): String? {
    val r = parseRepeat(code) ?: return null
    val (one, few, many) = when (r.unit) {
        'd' -> Triple("deň", "dni", "dní")
        'w' -> Triple("týždeň", "týždne", "týždňov")
        'm' -> Triple("mesiac", "mesiace", "mesiacov")
        else -> Triple("rok", "roky", "rokov")
    }
    return when (r.every) {
        1 -> "každý $one"
        in 2..4 -> "každé ${r.every} $few"
        else -> "každých ${r.every} $many"
    }
}
