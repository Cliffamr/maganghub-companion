package dev.kalane.maganghub

import java.time.Instant
import java.time.ZoneId

/** Fixed reminder times (minute of day, placement zone); empty means the 30-minute interval mode. */
object ReminderSlots {
    const val MAX = 5

    fun parse(raw: String): List<Int> = raw.split(',').mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 0..1439 }.distinct().sorted().take(MAX)

    fun format(slots: List<Int>): String = parse(slots.joinToString(",")).joinToString(",")

    /** Milliseconds from [nowMs] to the next slot strictly after now, today or tomorrow. */
    fun delayToNext(nowMs: Long, zone: ZoneId, slots: List<Int>): Long? {
        if (slots.isEmpty()) return null
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate()
        return (0L..1L).asSequence().flatMap { day -> slots.asSequence().map { today.plusDays(day).atStartOfDay(zone).plusMinutes(it.toLong()) } }
            .firstOrNull { it.isAfter(now) }?.let { it.toInstant().toEpochMilli() - nowMs }
    }
}
