package dev.kalane.maganghub

import android.Manifest
import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The real Android location service with silent test providers in place of the emulator's own.
 * Anything set through them is a mock fix, so it must be refused. No session, API call or attendance.
 */
@RunWith(AndroidJUnit4::class)
class LocationSearchInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(LocationManager::class.java)
    private val names = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    private var switchedOn = false

    @Before fun silentProviders() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        shell("appops set ${context.packageName} android:mock_location allow")
        if (Build.VERSION.SDK_INT >= 30 && !manager.isLocationEnabled) { shell("cmd location set-location-enabled true"); switchedOn = true }
        // A fix the emulator itself produced just now would answer the search; let it age first.
        val deadline = SystemClock.elapsedRealtime() + 50_000L
        while (SystemClock.elapsedRealtime() < deadline && names.any { recent(it) }) SystemClock.sleep(1_000)
        names.forEach {
            manager.addTestProvider(it, false, false, false, false, true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_FINE)
            manager.setTestProviderEnabled(it, true)
        }
    }

    @After fun restoreProviders() {
        names.forEach { try { manager.removeTestProvider(it) } catch (_: IllegalArgumentException) { } }
        shell("appops set ${context.packageName} android:mock_location default")
        if (switchedOn) shell("cmd location set-location-enabled false")
    }

    private fun recent(provider: String): Boolean = try {
        manager.getLastKnownLocation(provider)?.let { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 46_000_000_000L } == true
    } catch (_: RuntimeException) { false }

    @Test fun gpsAnswersAtOnceAndOnlyOnce() {
        val run = Run(headStartMs = 5_000L, timeoutMs = 8_000L)
        run.take(real(LocationManager.NETWORK_PROVIDER, 30f))
        assertNull("Wi-Fi waits for GPS", run.fix)
        run.take(real(LocationManager.GPS_PROVIDER, 9f))
        run.await()
        assertEquals(true, run.fix?.gps)
        assertEquals(9f, run.fix!!.accuracyM, 0.01f)
        run.take(real(LocationManager.GPS_PROVIDER, 5f))
        SystemClock.sleep(300)
        assertEquals("One result per search", 1, run.results)
        assertTrue("The result belongs on the main thread", run.onMain)
    }

    @Test fun wifiPositionIsUsedWhenGpsStaysSilent() {
        val run = Run(headStartMs = 700L, timeoutMs = 8_000L)
        val sent = real(LocationManager.NETWORK_PROVIDER, 35f)
        run.take(sent)
        run.await()
        assertNull(run.miss)
        assertEquals(false, run.fix?.gps)
        assertEquals(sent.latitude, run.fix!!.latitude, 0.0)
        assertEquals(sent.longitude, run.fix!!.longitude, 0.0)
    }

    @Test fun wifiPositionNeedsNoHeadStartWhenGpsIsOff() {
        manager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, false)
        assertEquals(listOf(LocationManager.NETWORK_PROVIDER), LocationSearch.providers(manager))
        val run = Run(headStartMs = 60_000L, timeoutMs = 60_000L)
        run.take(real(LocationManager.NETWORK_PROVIDER, 35f))
        run.await()
        assertEquals(false, run.fix?.gps)
    }

    @Test fun mockGpsFromAndroidIsRefusedAndBlocksWifiToo() {
        val run = Run(headStartMs = 200L, timeoutMs = 2_500L)
        manager.setTestProviderLocation(LocationManager.GPS_PROVIDER, real(LocationManager.GPS_PROVIDER, 12f))
        SystemClock.sleep(500)
        run.take(real(LocationManager.NETWORK_PROVIDER, 30f))
        run.await()
        assertNull("A mock GPS fix must never be used or worked around", run.fix)
        assertEquals(LocationMiss.MOCK, run.miss)
    }

    @Test fun mockWifiFromAndroidIsRefused() {
        val run = Run(headStartMs = 200L, timeoutMs = 2_500L)
        manager.setTestProviderLocation(LocationManager.NETWORK_PROVIDER, real(LocationManager.NETWORK_PROVIDER, 12f))
        run.await()
        assertNull("A mock network fix must never be used", run.fix)
        assertEquals(LocationMiss.MOCK, run.miss)
    }

    @Test fun silenceEndsWithoutALocation() {
        val run = Run(headStartMs = 200L, timeoutMs = 700L)
        run.await()
        assertNull(run.fix)
        assertEquals(LocationMiss.NO_FIX, run.miss)
    }

    @Test fun everythingOffIsReportedAsOff() {
        names.forEach { manager.setTestProviderEnabled(it, false) }
        assertTrue(LocationSearch.providers(manager).isEmpty())
        val run = Run(headStartMs = 200L, timeoutMs = 5_000L)
        run.await()
        assertEquals(LocationMiss.OFF, run.miss)
    }

    @Test fun cancelledSearchStaysSilent() {
        val run = Run(headStartMs = 100L, timeoutMs = 400L)
        run.search.cancel()
        run.take(real(LocationManager.GPS_PROVIDER, 9f))
        SystemClock.sleep(800)
        assertEquals(0, run.results)
    }

    /** Starts from the test thread, like the scheduled worker does. */
    private inner class Run(headStartMs: Long, timeoutMs: Long) {
        private val latch = CountDownLatch(1)
        @Volatile var fix: RealFix? = null
        @Volatile var miss: LocationMiss? = null
        @Volatile var results = 0
        @Volatile var onMain = false
        val search = LocationSearch(manager, headStartMs, timeoutMs) { found, why ->
            fix = found; miss = why; results++; onMain = Looper.myLooper() == Looper.getMainLooper(); latch.countDown()
        }
        init { search.start(); instrumentation.waitForIdleSync() }
        fun take(location: Location) = instrumentation.runOnMainSync { search.take(location) }
        fun await() = assertTrue("The search must end by itself", latch.await(12, TimeUnit.SECONDS))
    }

    private fun real(provider: String, accuracy: Float) = Location(provider).apply {
        latitude = -6.2; longitude = 106.8; this.accuracy = accuracy
        time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private fun shell(command: String) {
        val output: ParcelFileDescriptor? = instrumentation.uiAutomation.executeShellCommand(command)
        assertNotNull(output)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }
}
