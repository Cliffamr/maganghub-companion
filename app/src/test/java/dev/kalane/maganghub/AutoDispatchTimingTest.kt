package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AutoDispatchTimingTest {
    @Test fun scheduleUsesServerClockAndRejectsWrongDate() {
        val type = try { Class.forName("dev.kalane.maganghub.AutoSubmitPolicy") }
            catch (_: ClassNotFoundException) { fail("AutoSubmitPolicy is not implemented"); return }
        val policy = type.getField("INSTANCE").get(null)
        val clock = JSONObject().put("epoch_ms", java.time.Instant.parse("2026-12-10T15:00:00Z").toEpochMilli())
            .put("timezone", "Asia/Jakarta").put("today", "2026-12-10")
        val delay = type.getMethod("delay", JSONObject::class.java, String::class.java)
        assertEquals(3600000L, delay.invoke(policy, clock, "2026-12-10"))
        assertNull(delay.invoke(policy, clock, "2026-12-11"))
        assertNull(delay.invoke(policy, null, "2026-12-10"))
    }
}
