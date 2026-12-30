package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Reflection makes the missing policy an assertion RED, not a compilation failure. */
class AttendanceLocationPolicyTest {
    private fun policy(): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.AttendanceLocationPolicy")
        } catch (_: ClassNotFoundException) {
            fail("AttendanceLocationPolicy is not implemented: location heading still hardcodes denied permission")
            error("unreachable")
        }
        return type.getField("INSTANCE").get(null)
    }

    private fun heading(
        preciseGranted: Boolean = true,
        coarseGranted: Boolean = true,
        permissionRequested: Boolean = true,
        providerEnabled: Boolean = true,
        requesting: Boolean = false,
        fixElapsedMs: Long? = null,
        nowElapsedMs: Long = 100_000L
    ): String {
        val target = policy()
        return target.javaClass.getMethod(
            "heading", Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, java.lang.Long::class.java, Long::class.javaPrimitiveType
        ).invoke(target, preciseGranted, coarseGranted, permissionRequested, providerEnabled,
            requesting, fixElapsedMs, nowElapsedMs) as String
    }

    private fun precisePermissionGranted(permissions: Array<String>, results: IntArray): Boolean {
        val target = policy()
        return target.javaClass.getMethod("precisePermissionGranted", Array<String>::class.java, IntArray::class.java)
            .invoke(target, permissions, results) as Boolean
    }

    private fun validFix(
        latitude: Double = -6.2,
        longitude: Double = 106.8,
        hasAccuracy: Boolean = true,
        mock: Boolean = false,
        fixElapsedMs: Long = 40_000L,
        nowElapsedMs: Long = 100_000L
    ): Boolean {
        val target = policy()
        return target.javaClass.getMethod(
            "validFix", Double::class.javaPrimitiveType, Double::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
        ).invoke(target, latitude, longitude, hasAccuracy, mock, fixElapsedMs, nowElapsedMs) as Boolean
    }

    @Test fun unrequestedPermissionDoesNotClaimTheUserDeniedIt() {
        assertEquals("Akses lokasi diperlukan", heading(false, false, false))
        assertEquals("Akses lokasi belum diizinkan", heading(false, false, true))
    }

    @Test fun approximatePermissionRequestsPreciseLocationInsteadOfClaimingAllAccessDenied() {
        assertEquals("Lokasi presisi diperlukan", heading(preciseGranted = false))
    }

    @Test fun permissionCallbackLooksUpFinePermissionInsteadOfUsingTheFirstResult() {
        val fine = "android.permission.ACCESS_FINE_LOCATION"
        val coarse = "android.permission.ACCESS_COARSE_LOCATION"
        assertFalse(precisePermissionGranted(arrayOf(coarse, fine), intArrayOf(0, -1)))
        assertTrue(precisePermissionGranted(arrayOf(coarse, fine), intArrayOf(-1, 0)))
        assertFalse(precisePermissionGranted(arrayOf(coarse), intArrayOf(0)))
        assertFalse(precisePermissionGranted(arrayOf(fine), intArrayOf()))
        assertFalse(precisePermissionGranted(emptyArray(), intArrayOf()))
    }

    @Test fun providerOffOverridesPreviouslyAcquiredFix() {
        assertEquals("Lokasi HP belum aktif", heading(providerEnabled = false, fixElapsedMs = 99_000L))
    }

    @Test fun permissionRevokedOverridesPreviouslyAcquiredFix() {
        assertEquals("Akses lokasi belum diizinkan", heading(false, false, fixElapsedMs = 99_000L))
    }

    @Test fun activeRequestHasSearchingHeadingRatherThanDeniedHeading() {
        assertEquals("Mencari lokasi asli…", heading(requesting = true))
    }

    @Test fun nullCurrentLocationOrFinishedTimeoutHasNoFixHeading() {
        assertEquals("Lokasi belum tersedia", heading(requesting = false, fixElapsedMs = null))
    }

    @Test fun acquiredFixUpdatesHeadingUntilTheInclusiveSixtySecondBoundary() {
        assertEquals("Lokasi siap", heading(fixElapsedMs = 40_000L))
        assertEquals("Lokasi kedaluwarsa", heading(fixElapsedMs = 40_000L, nowElapsedMs = 100_001L))
    }

    @Test fun invalidFutureOrZeroTimestampNeverShowsReady() {
        assertEquals("Lokasi belum tersedia", heading(fixElapsedMs = 100_001L))
        assertEquals("Lokasi belum tersedia", heading(fixElapsedMs = 0L))
    }

    @Test fun sourceNamesWhereThePositionCameFromAndHowPreciseItIs() {
        assertEquals("GPS, akurasi sekitar 8 m", AttendanceLocationPolicy.source(RealFix(-6.2, 106.8, 7.6f, 1L, true)))
        assertEquals("Wi-Fi atau jaringan seluler, akurasi sekitar 40 m", AttendanceLocationPolicy.source(RealFix(-6.2, 106.8, 40f, 1L, false)))
        assertEquals("Wi-Fi atau jaringan seluler, akurasi sekitar 1,8 km", AttendanceLocationPolicy.source(RealFix(-6.2, 106.8, 1_800f, 1L, false)))
        assertEquals("GPS, akurasi sekitar 1 m", AttendanceLocationPolicy.source(RealFix(-6.2, 106.8, 0f, 1L, true)))
    }

    @Test fun onlyFreshNonmockFiniteInRangeGpsWithAccuracyIsAccepted() {
        // Pure trust-boundary inputs only: no Android Location, provider injection or submission.
        assertTrue(validFix())
        assertFalse(validFix(nowElapsedMs = 100_001L))
        assertFalse(validFix(fixElapsedMs = 100_001L))
        assertFalse(validFix(fixElapsedMs = 0L))
        assertFalse(validFix(mock = true))
        assertFalse(validFix(hasAccuracy = false))
        assertFalse(validFix(latitude = Double.NaN))
        assertFalse(validFix(longitude = Double.POSITIVE_INFINITY))
        assertFalse(validFix(latitude = 90.1))
        assertFalse(validFix(longitude = -180.1))
    }
}
