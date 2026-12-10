package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class AlarmPolicyTest {
    private fun allowed(today: String, triggerDate: String, minute: Int, dismissedDate: String = "", lastAlarmDate: String = "", snoozed: Boolean = false, snoozeFire: Boolean = false): Boolean {
        val type = try { Class.forName("dev.kalane.maganghub.AlarmDispatchPolicy") }
            catch (_: ClassNotFoundException) { fail("Date-scoped alarm dispatch policy is missing"); return false }
        val instance = type.getField("INSTANCE").get(null)
        return type.getMethod("allows", String::class.java, String::class.java, Int::class.javaPrimitiveType,
            String::class.java, String::class.java, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            .invoke(instance, today, triggerDate, minute, dismissedDate, lastAlarmDate, snoozed, snoozeFire) as Boolean
    }

    @Test fun dismissBeforeFirstAlarmSuppressesSameDay() {
        assertFalse(allowed("2026-12-10", "2026-12-10", 1409, dismissedDate = "2026-12-10"))
    }
    @Test fun delayedAlarmCannotRingAfterMidnightOrBeforeCriticalWindow() {
        assertFalse(allowed("2026-12-11", "2026-12-10", 10))
        assertFalse(allowed("2026-12-10", "2026-12-10", 1408))
        assertFalse(allowed("2026-12-10", "2026-12-10", 1439))
    }
    @Test fun aSnoozeWithinDeadlineMayRingOnceMoreButDuplicateNormalCannot() {
        assertTrue(allowed("2026-12-10", "2026-12-10", 1409))
        assertFalse(allowed("2026-12-10", "2026-12-10", 1410, lastAlarmDate = "2026-12-10"))
        assertTrue(allowed("2026-12-10", "2026-12-10", 1419, lastAlarmDate = "2026-12-10", snoozeFire = true))
        assertFalse(allowed("2026-12-10", "2026-12-10", 1419, snoozed = true, snoozeFire = true))
    }
}
