package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain numbers only: no Android Location, provider or submission. */
class LocationChoiceTest {
    private val start = 1_000_000L
    private fun choice(headStart: Long = 30_000L) = LocationChoice(start, headStart)
    private fun gps(at: Long, accuracy: Float = 10f) = RealFix(-6.2, 106.8, accuracy, at, true)
    private fun network(at: Long, accuracy: Float = 40f) = RealFix(-6.21, 106.81, accuracy, at, false)

    @Test fun gpsIsUsedTheMomentItArrives() {
        val fix = gps(start + 2_000)
        assertEquals(fix, choice().offer(fix, start + 2_000))
        val late = choice()
        assertNull(late.offer(network(start + 1_000), start + 1_000))
        assertEquals(fix, late.offer(fix, start + 2_000))
    }

    @Test fun networkWaitsUntilGpsHadItsHeadStart() {
        val c = choice()
        val fix = network(start + 10_000)
        assertNull(c.offer(fix, start + 10_000))
        assertNull(c.due(start + 29_999, last = false))
        assertEquals(fix, c.due(start + 30_000, last = false))
    }

    @Test fun networkArrivingAfterTheHeadStartIsUsedAtOnce() {
        val fix = network(start + 40_000)
        assertEquals(fix, choice().offer(fix, start + 40_000))
        // GPS switched off: there is nothing to wait for.
        assertEquals(fix, choice(headStart = 0L).offer(fix, start + 40_000))
    }

    @Test fun roughNetworkFixIsOnlyTheLastResort() {
        val c = choice()
        val rough = network(start + 35_000, accuracy = 1_800f)
        assertNull(c.offer(rough, start + 35_000))
        assertEquals(rough, c.due(start + 60_000, last = true))
        val wifi = network(start + 50_000, accuracy = 25f)
        assertEquals("A precise Wi-Fi fix replaces the rough one", wifi, c.offer(wifi, start + 50_000))
    }

    @Test fun preciseFixIsKeptUntilItAges() {
        val c = choice()
        val precise = network(start + 1_000, accuracy = 20f)
        c.offer(precise, start + 1_000)
        c.offer(network(start + 5_000, accuracy = 900f), start + 5_000)
        assertEquals(precise, c.due(start + 30_000, last = false))
        val newer = network(start + 25_000, accuracy = 90f)
        c.offer(newer, start + 25_000)
        assertEquals("More than 20 seconds newer wins", newer, c.due(start + 30_000, last = false))
    }

    @Test fun mockLocationBlocksTheNetworkFallbackButNotRealGps() {
        val c = choice()
        c.offer(network(start + 1_000), start + 1_000)
        c.mock()
        assertTrue(c.sawMock)
        assertNull("A held network fix is dropped", c.due(start + 60_000, last = true))
        assertNull(c.offer(network(start + 40_000), start + 40_000))
        assertNull(c.due(start + 60_000, last = true))
        val real = gps(start + 41_000)
        assertEquals(real, c.offer(real, start + 41_000))
    }

    @Test fun staleOrFutureFixesAreNeverUsed() {
        val c = choice(headStart = 0L)
        assertNull("Too old to survive the send", c.offer(gps(start - 45_001), start))
        assertNull(c.offer(gps(start + 1), start))
        assertNull(c.offer(network(start - 45_001), start))
        val rough = network(start, accuracy = 500f)
        assertNull(c.offer(rough, start))
        assertNull("A held fix expires too", c.due(start + 45_001, last = true))
        assertEquals(rough, c.due(start + 45_000, last = true))
    }

    @Test fun nothingFoundMeansNoLocation() = assertNull(choice().due(start + 120_000, last = true))
}
