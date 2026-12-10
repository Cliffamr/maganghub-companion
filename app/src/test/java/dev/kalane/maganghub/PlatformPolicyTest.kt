package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformPolicyTest {
    @Test
    fun homePayloadKeepsOnlySafeAttendanceFields() {
        val result = JSONObject(HomePayloadParser.sanitize(
            """{"data":{"date":"2026-12-10","has_attendance":false,"is_scheduled_off_day":false,"is_holiday":false,"name":"private"},"user":{"email":"private"}}"""
        )!!)
        val data = result.getJSONObject("data")

        assertEquals(4, data.length())
        assertEquals("2026-12-10", data.getString("date"))
        assertFalse(data.getBoolean("has_attendance"))
        assertFalse(data.getBoolean("is_scheduled_off_day"))
        assertFalse(data.getBoolean("is_holiday"))
    }

    @Test
    fun homePayloadRejectsWrongMandatoryTypesAndImpossibleDates() {
        assertNull(HomePayloadParser.sanitize(
            """{"data":{"date":"2026-12-10","has_attendance":"false","is_scheduled_off_day":false,"is_holiday":false}}"""
        ))
        assertNull(HomePayloadParser.sanitize(
            """{"data":{"date":"2026-02-30","has_attendance":false,"is_scheduled_off_day":false,"is_holiday":false}}"""
        ))
    }

    @Test
    fun officialNavigationRequiresExactHttpsHost() {
        assertTrue(OfficialNavigationPolicy.isAllowed("https://monev.maganghub.kemnaker.go.id/dashboard"))
        assertTrue(OfficialNavigationPolicy.isAllowed("https://account.kemnaker.go.id/login"))
        assertTrue(OfficialNavigationPolicy.isAllowed("https://monev-api.maganghub.kemnaker.go.id/api/v1"))
    }

    @Test
    fun officialNavigationRejectsLookalikesAndCleartext() {
        assertFalse(OfficialNavigationPolicy.isAllowed("http://monev.maganghub.kemnaker.go.id/"))
        assertFalse(OfficialNavigationPolicy.isAllowed("https://monev.maganghub.kemnaker.go.id.evil.example/"))
        assertFalse(OfficialNavigationPolicy.isAllowed("https://monev.maganghub.kemnaker.go.id@evil.example/"))
        assertFalse(OfficialNavigationPolicy.isAllowed("https://evil.example/"))
    }

    @Test
    fun officialHttpRedirectIsUpgradedWithoutChangingPathOrQuery() {
        assertEquals(
            "https://account.kemnaker.go.id/auth?state=opaque%2Bvalue&next=%2Fdashboard",
            OfficialNavigationPolicy.upgradeOfficialHttp(
                "http://account.kemnaker.go.id/auth?state=opaque%2Bvalue&next=%2Fdashboard"
            )
        )
        assertNull(OfficialNavigationPolicy.upgradeOfficialHttp("http://evil.example/auth"))
        assertNull(OfficialNavigationPolicy.upgradeOfficialHttp("http://account.kemnaker.go.id:8080/auth"))
        assertFalse(OfficialNavigationPolicy.isDashboardUrl("https://monev.maganghub.kemnaker.go.id:443/dashboard"))
    }

    @Test
    fun credentialPolicyRejectsHeaderInjectionAndEmptyValues() {
        assertTrue(CredentialPolicy.validToken("token-value"))
        assertTrue(CredentialPolicy.validCookie("refresh=opaque"))
        assertFalse(CredentialPolicy.validToken(""))
        assertFalse(CredentialPolicy.validToken("token" + 10.toChar() + "forged"))
        assertFalse(CredentialPolicy.validCookie("refresh=opaque" + 13.toChar() + 10.toChar() + "X-Evil: 1"))
        assertTrue(CredentialPolicy.validCookie(""))
    }

    @Test
    fun dashboardCaptureRequiresExactOfficialDashboardPath() {
        assertTrue(OfficialNavigationPolicy.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/dashboard"))
        assertTrue(OfficialNavigationPolicy.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/dashboard?tab=home"))
        assertFalse(OfficialNavigationPolicy.isDashboardUrl("https://monev.maganghub.kemnaker.go.id/"))
        assertFalse(OfficialNavigationPolicy.isDashboardUrl("https://monev-api.maganghub.kemnaker.go.id/dashboard"))
    }

    @Test
    fun sameDayTerminalSnapshotSurvivesStaleAgeAndNetworkFailureButNotDateChange() {
        val record = HomePayloadParser.parse(
            """{"data":{"date":"2026-12-10","has_attendance":true,"is_scheduled_off_day":false,"is_holiday":false}}"""
        )
        assertTrue(StatusPreservationPolicy.isCurrentTerminal(record, "2026-12-10", 200, 1_000L, 10_000_000L))
        assertFalse(StatusPreservationPolicy.isCurrentTerminal(record, "2026-12-11", 200, 1_000L, 10_000_000L))
        assertFalse(StatusPreservationPolicy.isCurrentTerminal(record, "2026-12-10", 503, 1_000L, 10_000_000L))
        assertFalse(StatusPreservationPolicy.isCurrentTerminal(record, "2026-12-10", 200, 10_001L, 10_000L))
    }
}
