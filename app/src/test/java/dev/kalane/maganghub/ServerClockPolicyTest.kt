package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ServerClockPolicyTest {
    private fun resolve(raw: String, sampled: Long = 1_000, elapsed: Long = 61_000, sameBoot: Boolean = true): JSONObject? {
        val type = try { Class.forName("dev.kalane.maganghub.ServerClockPolicy") }
            catch (_: ClassNotFoundException) { fail("Authenticated server clock policy is not implemented"); return null }
        return type.getMethod("resolve", String::class.java, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            .invoke(type.getField("INSTANCE").get(null), raw, sampled, elapsed, sameBoot) as JSONObject?
    }
    private fun sample(datetime: String, zone: String) = """{"data":{"datetime":"$datetime","timezone":"$zone"}}"""

    @Test fun officialServerZoneDeterminesDeadlineNotDeviceZone() {
        val clock = resolve(sample("2026-12-10T15:28:00Z", "Asia/Makassar"))!!
        assertEquals("2026-12-10", clock.getString("today"))
        assertEquals(1409, clock.getInt("minute_of_day"))
        assertEquals("Asia/Makassar", clock.getString("timezone"))
        assertEquals(0L, clock.getLong("alarm_delay_ms"))
    }
    @Test fun monotonicElapsedAdvancesServerDateAcrossMidnight() {
        val clock = resolve(sample("2026-12-10T16:59:30Z", "Asia/Jakarta"))!!
        assertEquals("2026-12-11", clock.getString("today"))
        assertEquals(0, clock.getInt("minute_of_day"))
    }
    @Test fun rebootStaleFutureElapsedOrUntrustedTimezoneMustNotGuess() {
        val good = sample("2026-12-10T15:00:00Z", "Asia/Jakarta")
        assertNull(resolve(good, sameBoot = false))
        assertNull(resolve(good, sampled = 1000, elapsed = 999))
        assertNull(resolve(good, sampled = 1000, elapsed = 86_401_001))
        assertNull(resolve(sample("2026-12-10T15:00:00Z", "Mars/Unknown")))
        assertNull(resolve(sample("2026-12-10T22:00:00", "Asia/Jakarta")))
        assertNull(resolve("{}"))
    }
    @Test fun alarmDelayUsesServerTwentyThreeTwentyNine() {
        val clock = resolve(sample("2026-12-10T15:00:00Z", "Asia/Jakarta"), elapsed = 1000)!!
        assertEquals(89 * 60_000L, clock.getLong("alarm_delay_ms"))
    }
}
