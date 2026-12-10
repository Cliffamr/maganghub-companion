package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Reflection keeps the first RED milestone compilable before attendance production classes exist. */
class AttendancePolicyTest {
    private fun policy(): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.AttendancePolicy")
        } catch (_: ClassNotFoundException) {
            fail("AttendancePolicy is not implemented")
            error("unreachable")
        }
        return type.getField("INSTANCE").get(null)
    }

    private fun model(name: String, vararg args: Any?): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.$name")
        } catch (_: ClassNotFoundException) {
            fail("$name is not implemented")
            error("unreachable")
        }
        val constructor = type.constructors.singleOrNull { it.parameterCount == args.size && !it.isSynthetic }
            ?: error("$name must expose one public constructor")
        return constructor.newInstance(*args)
    }

    private fun snapshot(
        date: String = "2026-12-10",
        profile: JSONObject = activeProfile(),
        attendance: JSONObject? = null,
        log: JSONObject? = null,
        surveyBlocked: Boolean = false,
        editable: Boolean = true,
        blockReason: String = "",
        sessionVersion: Long = 7L
    ): Any = model(
        "AttendanceSnapshot", date, profile, attendance, log, null,
        surveyBlocked, editable, blockReason, sessionVersion
    )

    private fun input(
        status: String = "PRESENT",
        activity: String = "a".repeat(100),
        lesson: String = "b".repeat(100),
        obstacles: String = "c".repeat(100),
        leaveReason: String = "",
        confirmed: Boolean = true,
        latitude: Double? = -6.2,
        longitude: Double? = 106.8,
        locationElapsedMs: Long? = 1_000L
    ): Any = model(
        "AttendanceInput", status, activity, lesson, obstacles, leaveReason,
        confirmed, latitude, longitude, locationElapsedMs
    )

    private fun errors(snapshot: Any, input: Any, nowElapsedMs: Long = 2_000L): List<*> {
        val method = policy().javaClass.getMethod(
            "errors", snapshot.javaClass, input.javaClass, Long::class.javaPrimitiveType
        )
        @Suppress("UNCHECKED_CAST")
        return method.invoke(policy(), snapshot, input, nowElapsedMs) as List<*>
    }

    private fun editable(
        profile: JSONObject = activeProfile(),
        date: String = "2026-12-10",
        today: String = "2026-12-10",
        attendance: JSONObject? = null,
        log: JSONObject? = null,
        holiday: Boolean = false,
        surveyBlocked: Boolean = false
    ): Boolean {
        val method = policy().javaClass.getMethod(
            "isEditable", JSONObject::class.java, String::class.java, String::class.java,
            JSONObject::class.java, JSONObject::class.java,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
        )
        return method.invoke(policy(), profile, date, today, attendance, log, holiday, surveyBlocked) as Boolean
    }

    @Test fun presentRequiresThreeTrimmedMinimumLengthFields() {
        val errors = errors(snapshot(), input(activity = " ${"a".repeat(99)} "))
        assertTrue(errors.any { it.toString().contains("Uraian aktivitas", ignoreCase = true) })
    }

    @Test fun presentRequiresFreshFiniteInRangeLocation() {
        val stale = errors(snapshot(), input(locationElapsedMs = 60_001L))
        assertTrue(stale.any { it.toString().contains("Lokasi", ignoreCase = true) })
        val invalid = errors(snapshot(), input(latitude = 91.0, longitude = Double.NaN))
        assertTrue(invalid.any { it.toString().contains("Lokasi", ignoreCase = true) })
    }

    @Test fun revisionLogDoesNotRequireNewLocationOrPermitStatusChange() {
        val revision = snapshot(
            attendance = JSONObject().put("status", "PRESENT"),
            log = JSONObject().put("id", "log-1").put("state", "NEEDS_REVISION")
        )
        val errors = errors(revision, input(status = "ON_LEAVE", leaveReason = "x".repeat(100), latitude = null, longitude = null, locationElapsedMs = null))
        assertTrue(errors.any { it.toString().contains("Status kehadiran", ignoreCase = true) })
        assertFalse(errors.any { it.toString().contains("Lokasi", ignoreCase = true) })
    }

    @Test fun leaveAndAbsentNeedRequiredReasonAndExplicitConfirmation() {
        val leave = errors(snapshot(), input(status = "ON_LEAVE", leaveReason = "short"))
        assertTrue(leave.any { it.toString().contains("Alasan", ignoreCase = true) })
        val absent = errors(snapshot(), input(status = "ABSENT", confirmed = false))
        assertTrue(absent.isNotEmpty())
    }

    @Test fun editabilityFailsClosedForRoleStatusDatesSurveyAndExistingTerminalAttendance() {
        assertTrue(editable())
        assertFalse(editable(profile = activeProfile().put("user_type", "mentor")))
        assertFalse(editable(profile = activeProfile().put("participant_status", JSONObject().put("active_internship", false))))
        assertFalse(editable(profile = activeProfile().put("internship_end_date", "2026-12-09")))
        assertFalse(editable(surveyBlocked = true))
        assertFalse(editable(attendance = JSONObject().put("status", "PRESENT")))
        assertFalse(editable(holiday = true))
    }

    @Test fun onlyNeedsRevisionMayOpenHistoricalDate() {
        assertTrue(editable(date = "2026-12-09", log = JSONObject().put("id", "log-1").put("state", "NEEDS_REVISION")))
        assertFalse(editable(date = "2026-12-09", log = JSONObject().put("id", "log-1").put("state", "DRAFT")))
        assertFalse(editable(date = "2026-12-09"))
    }

    @Test fun draftLocksStatusAndDoesNotRequireNewLocation() {
        val draft = snapshot(
            attendance = JSONObject().put("status", "PRESENT"),
            log = JSONObject().put("id", "log-1").put("state", "DRAFT")
        )
        val errors = errors(draft, input(status = "ABSENT", latitude = null, longitude = null, locationElapsedMs = null))
        assertTrue(errors.any { it.toString().contains("Status kehadiran", ignoreCase = true) })
        assertFalse(errors.any { it.toString().contains("Lokasi", ignoreCase = true) })
    }

    @Test fun draftWithoutIdCannotBypassLocationOrOpenEditor() {
        val log = JSONObject().put("state", "DRAFT")
        assertFalse(editable(log = log))
        val issues = errors(snapshot(log = log), input(latitude = null, longitude = null, locationElapsedMs = null))
        assertTrue(issues.isNotEmpty())
    }

    @Test fun officialIsoInternshipDatesMustNotLockTodaysEmptyForm() {
        val profile = activeProfile().put("internship_start_date", "2026-12-01T00:00:00.000Z")
            .put("internship_end_date", "2026-12-31T00:00:00+00:00")
        assertTrue("Official frontend compares the date prefix, not a date-only JSON assumption", editable(profile = profile))
        assertFalse(editable(profile = profile.put("internship_start_date", "2026-12-01garbage")))
    }

    @Test fun optionalParticipantStatusMatchesOfficialActiveDateRuleButMalformedFlagFailsClosed() {
        val profile = activeProfile().apply { remove("participant_status") }
        assertTrue("Official participant_status is optional while internship dates remain required", editable(profile = profile))
        assertFalse(editable(profile = activeProfile().put("participant_status", JSONObject().put("active_internship", "true"))))
    }

    @Test fun existingAttendanceIncludingAbsentMustNotCreateDuplicate() {
        for (status in listOf("PRESENT", "ON_LEAVE", "ABSENT", "DAYOFF")) {
            assertFalse("Existing $status without revision is not a new report", editable(attendance = JSONObject().put("status", status)))
        }
    }

    private fun activeProfile() = JSONObject()
        .put("user_type", "peserta")
        .put("internship_start_date", "2026-12-01")
        .put("internship_end_date", "2026-12-31")
        .put("participant_status", JSONObject().put("active_internship", true))
}
