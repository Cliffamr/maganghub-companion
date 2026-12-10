package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoSubmitRuntimeInstrumentationTest {
    @Test fun workerWithInvalidatedClockFailsWithoutNetworkOrGps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val store = AutoSubmitStore(context)
        store.clear()
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            SessionVault(context).save("fixture-auto-token", "")
            val state = AppState(context)
            val elapsed = android.os.SystemClock.elapsedRealtime()
            assertTrue(state.recordServerClock("{\"data\":{\"datetime\":\"2026-12-10T15:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}", elapsed, elapsed))
            val id = "33333333-3333-4333-8333-333333333333"
            val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
            store.save(template)
            store.arm(ScheduledReport(id, state.today(), "11111111-1111-4111-8111-111111111111", state.sessionVersion, template.id, template.activity, template.lesson, template.obstacles, "ARMED", ""))
            context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().remove("clock_json").commit()
            val worker = androidx.work.testing.TestWorkerBuilder<AutoSubmitWorker>(context, pool, androidx.work.workDataOf("report_id" to id)).build()
            worker.doWork()
            assertEquals("FAILED", store.scheduled()?.state)
            worker.doWork()
            assertEquals("FAILED", store.scheduled()?.state)
        } finally { store.clear(); SessionVault(context).clear(); pool.shutdownNow(); Notifications(context).cancelAll() }
    }

    @Test fun datedScheduleEnqueuesOneDelayedJobThenCancelsWithoutDispatch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = AppState(context)
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val store = AutoSubmitStore(context)
        store.clear()
        val scheduler = AutoSubmitScheduler(context)
        val ui = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        ui.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        ui.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_FINE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 29) ui.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        try {
            SessionVault(context).save("fixture-auto-token", "")
            val elapsed = android.os.SystemClock.elapsedRealtime()
            assertTrue(state.recordServerClock("{\"data\":{\"datetime\":\"2026-12-10T15:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}", elapsed, elapsed))
            val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
            store.save(template)
            val report = ScheduledReport("33333333-3333-4333-8333-333333333333", state.today(), "11111111-1111-4111-8111-111111111111", state.sessionVersion, template.id, template.activity, template.lesson, template.obstacles, "ARMED", "")
            store.arm(report)
            scheduler.schedule(report)
            val jobs = androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork(AutoSubmitScheduler.FALLBACK_WORK).get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(1, jobs.count { !it.state.isFinished })
            assertEquals("ARMED", store.scheduled()?.state)
            scheduler.cancel()
            store.cancel()
            assertEquals("CANCELLED", store.scheduled()?.state)
        } finally { scheduler.cancel(); store.clear(); SessionVault(context).clear() }
    }

    @Test fun schedulerIsOptInAndCannotExecuteWithoutSession() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val schedulerType = try { Class.forName("dev.kalane.maganghub.AutoSubmitScheduler") }
            catch (_: ClassNotFoundException) { fail("Scheduled runtime is not implemented"); return }
        val scheduler = schedulerType.getConstructor(Context::class.java).newInstance(context)
        schedulerType.getMethod("cancel").invoke(scheduler)
        val storeType = Class.forName("dev.kalane.maganghub.AutoSubmitStore")
        val store = storeType.getConstructor(Context::class.java).newInstance(context)
        storeType.getMethod("clear").invoke(store)
        assertNull(storeType.getMethod("scheduled").invoke(store))
        val state = AppState(context)
        assertFalse(state.enabled)
    }
}
