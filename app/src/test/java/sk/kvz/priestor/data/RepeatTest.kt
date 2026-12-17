package sk.kvz.priestor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Rovnaké prípady ako web/test/repeat.test.ts – obe aplikácie musia počítať rovnako. */
class RepeatTest {
    private val zone = ZoneId.of("Europe/Bratislava")
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test fun vcasAleboSkor() {
        assertEquals(at(2026, 12, 25), nextDue(at(2026, 12, 18), "1w", at(2026, 12, 18, 10), zone))
        assertEquals(at(2026, 12, 25), nextDue(at(2026, 12, 18), "1w", at(2026, 12, 16), zone))
        assertEquals(at(2026, 12, 19, 14, 30), nextDue(at(2026, 12, 18, 14, 30), "1d", at(2026, 12, 18, 20), zone))
    }

    @Test fun poTermine() {
        assertEquals(at(2026, 12, 22), nextDue(at(2026, 12, 1), "1w", at(2026, 12, 17), zone))
        assertEquals(at(2026, 12, 15), nextDue(at(2026, 12, 1), "1w", at(2026, 12, 8), zone))
    }

    @Test fun koniecMesiaca() {
        val code = withAnchor("1m", at(2027, 1, 31), zone)
        assertEquals("1m@31", code)
        assertEquals(at(2027, 2, 28), nextDue(at(2027, 1, 31), code, at(2027, 1, 31), zone))
        assertEquals(at(2027, 3, 31), nextDue(at(2027, 2, 28), code, at(2027, 2, 28), zone))
        assertEquals(at(2029, 2, 28), nextDue(at(2028, 2, 29), "1y@29", at(2028, 2, 29), zone))
    }

    @Test fun zmenaCasu() =
        assertEquals(at(2027, 3, 28, 8), nextDue(at(2027, 3, 27, 8), "1d", at(2027, 3, 27, 9), zone))

    @Test fun idVyskytu() {
        assertEquals("abc_20270105", occurrenceId("abc", at(2027, 1, 5), zone))
        assertEquals("abc_20270112", occurrenceId("abc_20270105", at(2027, 1, 12), zone))
    }

    @Test fun texty() {
        assertEquals("každý týždeň", repeatLabel("1w"))
        assertEquals("každé 2 týždne", repeatLabel("2w"))
        assertEquals("každých 6 mesiacov", repeatLabel("6m"))
        listOf("0d", "1x", "", "100d", "1m@28").forEach { assertNull(parseRepeat(it)) }
    }
}
