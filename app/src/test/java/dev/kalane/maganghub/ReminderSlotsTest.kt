package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderSlotsTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(hour: Int, minute: Int) = ZonedDateTime.of(2026, 12, 15, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun storedSlotsAreBoundedSortedAndUnique() {
        assertEquals(listOf(0, 960, 1140), ReminderSlots.parse("1140, 960,x,960,0,1440,-1"))
        assertEquals(listOf(1, 2, 3, 4, 5), ReminderSlots.parse("6,5,4,3,2,1"))
        assertEquals("", ReminderSlots.format(emptyList()))
    }

    @Test fun nextSlotIsLaterTodayOrTheFirstSlotTomorrow() {
        val slots = listOf(960, 1260)
        assertEquals(60 * 60_000L, ReminderSlots.delayToNext(at(15, 0), zone, slots))
        assertEquals(5 * 60 * 60_000L, ReminderSlots.delayToNext(at(16, 0), zone, slots))
        assertEquals(19 * 60 * 60_000L, ReminderSlots.delayToNext(at(21, 0), zone, slots))
        assertNull(ReminderSlots.delayToNext(at(21, 0), zone, emptyList()))
    }
}
