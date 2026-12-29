package lt.romeo.visualtimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TimeCalcTest {
    private val vilnius: ZoneId = ZoneId.of("Europe/Vilnius")

    @Test
    fun duration_7days1hour() {
        assertEquals(7 * 86_400_000L + 3_600_000L, TimeCalc.durationMillis(7, 1, 0, 0))
        val now = 1_000_000L
        assertEquals(now + 7 * 86_400_000L, TimeCalc.endFromDuration(now, 7, 0, 0, 0))
    }

    @Test
    fun sameDayFuture_andPast() {
        val date = LocalDate.of(2026, 12, 29)
        val target = TimeCalc.atDateTime(date, LocalTime.of(15, 23, 0), vilnius)
        val before = TimeCalc.atDateTime(date, LocalTime.of(10, 14, 0), vilnius)
        assertFalse(TimeCalc.isPast(target, before))
        // Scenario from the request: started at 10:15:40, still fires 15:23:00 sharp.
        val startedAt = TimeCalc.atDateTime(date, LocalTime.of(10, 15, 40), vilnius)
        assertEquals(target - startedAt, 5 * 3_600_000L + 7 * 60_000L + 20_000L)
    }

    @Test
    fun pastTodayFlagged() {
        val date = LocalDate.of(2026, 12, 29)
        val target = TimeCalc.atDateTime(date, LocalTime.of(9, 0, 0), vilnius)
        val now = TimeCalc.atDateTime(date, LocalTime.of(10, 0, 0), vilnius)
        assertTrue(TimeCalc.isPast(target, now))
        // Tomorrow same time is in the future.
        val tomorrow = TimeCalc.atDateTime(date.plusDays(1), LocalTime.of(9, 0, 0), vilnius)
        assertFalse(TimeCalc.isPast(tomorrow, now))
    }

    @Test
    fun plusTwoDaysAndMonthBoundary() {
        val jan31 = TimeCalc.atDateTime(LocalDate.of(2026, 1, 31), LocalTime.of(8, 0), vilnius)
        val feb2 = TimeCalc.atDateTime(LocalDate.of(2026, 2, 2), LocalTime.of(8, 0), vilnius)
        assertEquals(2 * 86_400_000L, feb2 - jan31)
    }

    @Test
    fun dstSpringForwardDayIs23Hours() {
        // 2026-03-29 Europe/Vilnius: clocks jump 03:00 -> 04:00.
        val start = TimeCalc.atDateTime(LocalDate.of(2026, 3, 29), LocalTime.MIDNIGHT, vilnius)
        val next = TimeCalc.atDateTime(LocalDate.of(2026, 3, 30), LocalTime.MIDNIGHT, vilnius)
        assertEquals(23 * 3_600_000L, next - start)
    }

    @Test
    fun dstFallBackDayIs25Hours() {
        // 2026-10-25 Europe/Vilnius: clocks fall back 04:00 -> 03:00.
        val start = TimeCalc.atDateTime(LocalDate.of(2026, 10, 25), LocalTime.MIDNIGHT, vilnius)
        val next = TimeCalc.atDateTime(LocalDate.of(2026, 10, 26), LocalTime.MIDNIGHT, vilnius)
        assertEquals(25 * 3_600_000L, next - start)
    }

    @Test
    fun formatRemainingWithMillis() {
        assertEquals("42,317 sek.", TimeCalc.formatRemaining(42_317L, showMillis = true))
        assertEquals("59,999 sek.", TimeCalc.formatRemaining(59_999L, showMillis = true))
        assertEquals("0,000 sek.", TimeCalc.formatRemaining(0L, showMillis = true))
        // At/above a minute the plain format is used even with showMillis.
        assertEquals("1 min.", TimeCalc.formatRemaining(60_000L, showMillis = true))
        // Default keeps seconds only (notification/widget).
        assertEquals("42 sek.", TimeCalc.formatRemaining(42_317L))
    }

    @Test
    fun formatRemaining() {
        assertEquals("5 val. 8 min. 12 sek.", TimeCalc.formatRemaining((5 * 3600 + 8 * 60 + 12) * 1000L))
        assertEquals("12 sek.", TimeCalc.formatRemaining(12_000L))
        assertEquals("1 d.", TimeCalc.formatRemaining(86_400_000L))
        assertEquals("0 sek.", TimeCalc.formatRemaining(0L))
        // Zero units in between are skipped; the smallest non-zero unit must not disappear.
        assertEquals(
            "1 d. 2 val. 5 sek.",
            TimeCalc.formatRemaining(((1 * 86_400) + (2 * 3_600) + 5) * 1000L),
        )
        assertEquals(
            "1 d. 30 min.",
            TimeCalc.formatRemaining((86_400 + 30 * 60) * 1000L),
        )
    }
}
