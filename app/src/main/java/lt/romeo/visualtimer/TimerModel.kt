package lt.romeo.visualtimer

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max

data class TimerItem(
    val id: Long,
    val label: String,
    /** Absolute end (wall clock). Meaningless while paused. */
    val endAtMillis: Long,
    val totalMillis: Long,
    val createdAtMillis: Long,
    /** Non-null while paused: remaining time frozen. */
    val pausedRemainingMillis: Long? = null,
) {
    val isPaused: Boolean get() = pausedRemainingMillis != null

    fun remainingAt(nowMillis: Long): Long =
        if (pausedRemainingMillis != null) pausedRemainingMillis else max(0L, endAtMillis - nowMillis)

    fun fractionAt(nowMillis: Long): Float {
        if (totalMillis <= 0L) return 0f
        return (remainingAt(nowMillis).toFloat() / totalMillis.toFloat()).coerceIn(0f, 1f)
    }
}

object TimeCalc {
    fun durationMillis(days: Long, hours: Long, minutes: Long, seconds: Long): Long =
        days * 86_400_000L + hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L

    fun endFromDuration(nowMillis: Long, days: Long, hours: Long, minutes: Long, seconds: Long): Long =
        nowMillis + durationMillis(days, hours, minutes, seconds)

    /** Absolute epoch millis for a local date + time in the given zone. */
    fun atDateTime(date: LocalDate, time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()

    fun toLocalDateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime =
        java.time.Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime()

    fun isPast(epochMillis: Long, nowMillis: Long): Boolean = epochMillis <= nowMillis

    /**
     * "2 d. 3 val. 4 min. 5 sek." style, showing the most significant non-zero units (max 3).
     * With [showMillis] and under a minute, shows tenths-style milliseconds: "42,317 sek.".
     */
    fun formatRemaining(remainingMillis: Long, showMillis: Boolean = false): String {
        val totalMs = max(0L, remainingMillis)
        if (showMillis && totalMs < 60_000L) {
            return "%d,%03d sek.".format(Locale("lt"), totalMs / 1000, totalMs % 1000)
        }
        var rest = totalMs / 1000L
        val d = rest / 86_400L; rest %= 86_400L
        val h = rest / 3_600L; rest %= 3_600L
        val m = rest / 60L
        val s = rest % 60L
        val units = listOf("$d d.", "$h val.", "$m min.", "$s sek.")
        val values = longArrayOf(d, h, m, s)
        // Up to 3 most significant NON-ZERO units, skipping zero units in between.
        val parts = units.zip(values.asIterable()).filter { it.second > 0L }.take(3).map { it.first }
        return if (parts.isEmpty()) "0 sek." else parts.joinToString(" ")
    }

    /** Compact two-line target: relative day + clock time, e.g. "šiandien 15:23:00". */
    fun formatTarget(epochMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val target = toLocalDateTime(epochMillis, zone)
        val today = toLocalDateTime(nowMillis, zone).toLocalDate()
        val day = when (target.toLocalDate()) {
            today -> "šiandien"
            today.plusDays(1) -> "rytoj"
            today.minusDays(1) -> "vakar"
            else -> target.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale("lt")))
        }
        val time = target.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss", Locale("lt")))
        return "$day $time"
    }
}
