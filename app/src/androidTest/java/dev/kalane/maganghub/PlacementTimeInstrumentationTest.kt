package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** Local Android state/KeyStore integration only; no API requests, GPS or scheduled dispatch. */
@RunWith(AndroidJUnit4::class)
class PlacementTimeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val state get() = AppState(context)
    private val store get() = AutoSubmitStore(context)
    private val raw = """{"data":{"datetime":"2026-12-10T16:30:00Z","timezone":"Asia/Jakarta"}}"""

    @Before fun setup() = resetFixture()
    @After fun cleanup() = resetFixture()

    private fun resetFixture() {
        SessionVault(context).clear()
        state.enabled = false
        AutoSubmitScheduler(context).cancel()
        ReminderScheduler(context).cancel()
        store.clear()
        assertTrue(context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit())
    }

    private fun profile(province: String) = JSONObject().put("internship_location_province_code", province)

    private fun record(profile: JSONObject, timestamp: String = raw): Boolean {
        val elapsed = SystemClock.elapsedRealtime()
        return state.recordPlacementClock(timestamp, elapsed, elapsed, profile)
    }

    private fun assertPlacementClock(province: String, zone: String) {
        val elapsed = SystemClock.elapsedRealtime()
        assertTrue(state.recordPlacementClock(raw, elapsed, elapsed, profile(province)))
        // A new AppState instance must read the converted, persisted clock, not a test-only value.
        val clock = state.serverClock()
        val observed = SystemClock.elapsedRealtime()
        assertNotNull(clock)
        assertEquals(zone, clock!!.getString("timezone"))
        assertEquals(zone, state.zoneId)
        assertEquals("2026-12-11", clock.getString("today"))
        val serverEpoch = Instant.parse("2026-12-10T16:30:00Z").toEpochMilli()
        assertTrue(clock.getLong("epoch_ms") in serverEpoch..(serverEpoch + observed - elapsed))
        assertEquals("2026-12-11", state.today(clock.getLong("epoch_ms")))
    }

    @Test fun jakartaServerZoneUsesBaliPlacementWithoutChangingInstant() {
        assertPlacementClock("51", "Asia/Makassar")
    }

    @Test fun jakartaServerZoneUsesMalukuPlacementWithoutChangingInstant() {
        assertPlacementClock("81", "Asia/Jayapura")
    }

    /** Official shape since 2026-12: no provider timezone. The old schedule must survive the sync. */
    @Test fun officialTimeWithoutTimezonePersistsPlacementClockAndKeepsArmedPlan() {
        val timeOnly = """{"data":{"datetime":"2026-12-10T15:00:00.292112881Z"}}"""
        assertTrue(record(profile("33"), timeOnly))
        val clock = state.serverClock()
        assertNotNull(clock)
        assertEquals("Asia/Jakarta", clock!!.getString("timezone"))
        assertEquals("2026-12-10", state.today())
        SessionVault(context).save("fixture-placement-token", "")
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture",
            "a".repeat(100), "b".repeat(100), "c".repeat(100))
        store.save(template)
        // Persist consent only: never enqueue a worker or register a dispatch alarm.
        store.arm(ScheduledReport("33333333-3333-4333-8333-333333333333", state.today(),
            "11111111-1111-4111-8111-111111111111", state.sessionVersion, template.id,
            template.activity, template.lesson, template.obstacles, "ARMED", ""))
        assertTrue(record(profile("33"), timeOnly))
        assertEquals("ARMED", store.scheduled()?.state)
    }

    @Test fun placementClockKeepsServerInstantAtReceptionNotRequestStart() {
        val received = SystemClock.elapsedRealtime()
        assertTrue(state.recordPlacementClock(raw, received - 3000L, received, profile("33")))
        val clock = state.serverClock()!!
        val observed = SystemClock.elapsedRealtime()
        val epoch = Instant.parse("2026-12-10T16:30:00Z").toEpochMilli()
        assertTrue(clock.getLong("epoch_ms") in epoch..(epoch + observed - received))
    }

    @Test fun unknownPlacementInvalidatesPreviouslyValidClockWithoutJakartaFallback() {
        assertTrue(record(profile("33")))
        assertNotNull(state.serverClock())
        assertFalse(record(profile("99")))
        assertNull(state.serverClock())
        assertNull(state.serverNow())
        assertEquals("", state.zoneId)
        assertEquals("", state.today())
    }

    @Test fun conflictingPlacementProvinceAndRegencyInvalidatePreviouslyValidClock() {
        assertTrue(record(profile("33")))
        assertNotNull(state.serverClock())
        val conflicting = profile("51").put("internship_location_regency_code", "8101")
        assertFalse(record(conflicting))
        assertNull(state.serverClock())
        assertNull(state.serverNow())
        assertEquals("", state.zoneId)
        assertEquals("", state.today())
    }

    @Test fun placementZoneChangeCancelsOldArmedPlanWithoutDispatch() {
        val beforeDeadline = """{"data":{"datetime":"2026-12-10T15:00:00Z","timezone":"Asia/Jakarta"}}"""
        assertTrue(record(profile("33"), beforeDeadline))
        SessionVault(context).save("fixture-placement-token", "")
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture",
            "a".repeat(100), "b".repeat(100), "c".repeat(100))
        store.save(template)
        val report = ScheduledReport("33333333-3333-4333-8333-333333333333", state.today(),
            "11111111-1111-4111-8111-111111111111", state.sessionVersion, template.id,
            template.activity, template.lesson, template.obstacles, "ARMED", "")
        // Persist consent only: never enqueue a worker or register a dispatch alarm.
        store.arm(report)
        assertEquals("ARMED", store.scheduled()?.state)

        assertTrue(record(profile("51"), beforeDeadline))

        assertEquals("Asia/Makassar", state.zoneId)
        assertEquals(report.id, store.scheduled()?.id)
        assertEquals("CANCELLED", store.scheduled()?.state)
        assertNull(store.claim(report.id, report.sessionVersion))
        assertEquals(template, store.templates().single())
    }
}
