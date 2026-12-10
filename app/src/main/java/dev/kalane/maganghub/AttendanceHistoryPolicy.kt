package dev.kalane.maganghub

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime

data class AttendancePeriod(val start: String, val end: String)

/** Same original-start anchor as first-party BOi6Hzt3.js, without device time. */
object AttendanceHistoryPolicy {
    fun periods(start: String, end: String): List<AttendancePeriod> {
        val first = profileDate(start) ?: return emptyList()
        val last = profileDate(end) ?: return emptyList()
        if (last < first || last > first.plusYears(100)) return emptyList()
        return buildList {
            var index = 0L
            while (first.plusMonths(index) <= last) {
                val begin = first.plusMonths(index)
                val finish = minOf(first.plusMonths(index + 1).minusDays(1), last)
                add(AttendancePeriod(begin.toString(), finish.toString()))
                index++
            }
        }
    }

    fun profileDate(raw: String): LocalDate? = try {
        when {
            raw.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) -> LocalDate.parse(raw)
            else -> {
                try { OffsetDateTime.parse(raw) } catch (_: Exception) { LocalDateTime.parse(raw) }
                LocalDate.parse(raw.take(10))
            }
        }
    } catch (_: Exception) { null }

    fun index(periods: List<AttendancePeriod>, today: String): Int =
        periods.indexOfFirst { today >= it.start && today <= it.end }.takeIf { it >= 0 }
            ?: if (periods.isEmpty() || today < periods.first().start) 0 else periods.lastIndex
}
