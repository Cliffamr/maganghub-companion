package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParticipantHomePresentationTest {
    private fun call(name: String, vararg args: Any): Any? {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantHomePresentation") }
        catch (_: ClassNotFoundException) { fail("Home lifecycle/action policy is missing"); error("unreachable") }
        return type.methods.single { it.name == name }.invoke(type.getField("INSTANCE").get(null), *args)
    }
    private fun profile(active: Any = true, reason: String = "") = JSONObject().put("user_type", "peserta")
        .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-02-29")
        .put("participant_status", JSONObject().put("active_internship", active).put("reason", reason))

    @Test fun lifecycleUsesOnlyOfficialDateAndTerminalReasons() {
        assertEquals("UPCOMING", call("lifecycle", profile(), "2027-12-31"))
        assertEquals("ACTIVE", call("lifecycle", profile(), "2028-01-10"))
        assertEquals("INACTIVE", call("lifecycle", profile(), "2028-03-01"))
        for (reason in listOf("WITHDRAWAL", "DROPOUT", "TERMINATED", "ABSENCE_DEACTIVATION"))
            assertEquals("INACTIVE", call("lifecycle", profile(reason = reason), "2028-01-10"))
        assertEquals("UNKNOWN", call("lifecycle", profile(active = "true"), "2028-01-10"))
        assertEquals("UNKNOWN", call("lifecycle", profile(), ""))
    }
    @Test fun leaveDismissalFingerprintIsBoundToAccountAndAnchoredPeriod() {
        val a = call("leaveKey", "fixture-a", profile(), "2028-01-10")
        assertEquals(a, call("leaveKey", "fixture-a", profile(), "2028-01-31"))
        assertNotEquals(a, call("leaveKey", "fixture-b", profile(), "2028-01-10"))
        assertNotEquals(a, call("leaveKey", "fixture-a", profile(), "2028-02-01"))
        assertEquals("", call("leaveKey", "fixture-a", profile(active = false), "2028-01-10"))
    }
}
