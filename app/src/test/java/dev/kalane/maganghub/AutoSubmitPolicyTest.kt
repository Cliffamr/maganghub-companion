package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Reflection RED milestone: this test compiles before AutoSubmitPolicy exists. */
class AutoSubmitPolicyTest {
    private val date = "2026-12-10"
    private val ownerId = "11111111-1111-4111-8111-111111111111"
    private val templateId = "22222222-2222-4222-8222-222222222222"
    private val activity = "a".repeat(100)
    private val lesson = "b".repeat(100)
    private val obstacles = "c".repeat(100)

    private fun policy(): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.AutoSubmitPolicy")
        } catch (_: ClassNotFoundException) {
            fail("AutoSubmitPolicy is not implemented")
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
            ?: error("$name must expose one public nonsynthetic constructor")
        return constructor.newInstance(*args)
    }

    private fun templateErrors(
        name: String = "Kerja nyata",
        activityText: String = activity,
        lessonText: String = lesson,
        obstaclesText: String = obstacles
    ): List<*> {
        val method = policy().javaClass.getMethod(
            "templateErrors",
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java
        )
        @Suppress("UNCHECKED_CAST")
        return method.invoke(policy(), name, activityText, lessonText, obstaclesText) as List<*>
    }

    private fun delay(clock: JSONObject?, requestedDate: String = date): Long? {
        val method = policy().javaClass.getMethod("delay", JSONObject::class.java, String::class.java)
        return method.invoke(policy(), clock, requestedDate) as Long?
    }

    private fun permits(
        report: Any = report(),
        snapshot: AttendanceSnapshot = snapshot(),
        clock: JSONObject? = clock(23, 0),
        currentVersion: Long = 7L
    ): Boolean {
        val method = policy().javaClass.getMethod(
            "permits",
            report.javaClass,
            AttendanceSnapshot::class.java,
            JSONObject::class.java,
            Long::class.javaPrimitiveType
        )
        return method.invoke(policy(), report, snapshot, clock, currentVersion) as Boolean
    }

    private fun report(
        reportDate: String = date,
        reportOwnerId: String = ownerId,
        version: Long = 7L,
        reportState: String = "ARMED"
    ): Any = model(
        "ScheduledReport",
        "33333333-3333-4333-8333-333333333333",
        reportDate,
        reportOwnerId,
        version,
        templateId,
        activity,
        lesson,
        obstacles,
        reportState,
        ""
    )

    private fun snapshot(
        snapshotDate: String = date,
        profile: JSONObject = JSONObject().put("id", ownerId),
        attendance: JSONObject? = null,
        log: JSONObject? = null,
        home: JSONObject? = home(),
        surveyBlocked: Boolean = false,
        editable: Boolean = true,
        sessionVersion: Long = 7L
    ) = AttendanceSnapshot(
        snapshotDate,
        profile,
        attendance,
        log,
        home,
        surveyBlocked,
        editable,
        "",
        sessionVersion
    )

    private fun home(
        homeDate: String = date,
        hasAttendance: Boolean = false,
        holiday: Boolean = false,
        offDay: Boolean = false
    ) = JSONObject()
        .put("date", homeDate)
        .put("has_attendance", hasAttendance)
        .put("is_holiday", holiday)
        .put("is_scheduled_off_day", offDay)

    private fun clock(hour: Int, minute: Int, second: Int = 0, zone: String = "Asia/Jakarta"): JSONObject {
        val zoned = ZonedDateTime.of(2026, 12, 10, hour, minute, second, 0, ZoneId.of(zone))
        return JSONObject()
            .put("epoch_ms", zoned.toInstant().toEpochMilli())
            .put("timezone", zone)
            .put("today", date)
    }

    @Test fun templateValidationRejectsMissingAndOutOfBoundsFields() {
        assertTrue(templateErrors(name = " ").isNotEmpty())
        assertTrue(templateErrors(activityText = "a".repeat(99)).isNotEmpty())
        assertTrue(templateErrors(lessonText = "b".repeat(5_001)).isNotEmpty())
        assertTrue(templateErrors(obstaclesText = "c".repeat(99)).isNotEmpty())
        assertTrue(templateErrors(name = "n".repeat(81)).isNotEmpty())
        assertTrue(templateErrors().isEmpty())
    }

    @Test fun delayAllowsOnlyBefore23UsingTrustedServerClockAndExactDate() {
        val before = delay(clock(22, 59, 59))
        assertNotNull(before)
        assertTrue(before!! >= 0L)
        assertFalse(delay(clock(23, 0)) != null)
        assertFalse(delay(clock(0, 1), requestedDate = "2026-12-11") != null)
    }

    @Test fun delayRejectsMalformedClockInvalidZoneAndClockDateMismatch() {
        assertFalse(delay(null) != null)
        assertFalse(delay(JSONObject().put("epoch_ms", 1L).put("timezone", "Asia/Jakarta").put("today", date)) != null)
        assertFalse(delay(clock(22, 0).put("timezone", "Mars/Unknown")) != null)
        assertFalse(delay(clock(22, 0).put("today", "2026-12-09")) != null)
        assertFalse(delay(clock(22, 0).put("epoch_ms", -1L)) != null)
    }

    @Test fun scheduledLeaveNeedsAReasonAndKeepsTheSameSendGuards() {
        val leave = (report() as ScheduledReport).copy(activity = "", lesson = "", obstacles = "", leaveReason = activity)
        assertTrue(permits(leave))
        assertFalse(permits(leave.copy(leaveReason = activity.drop(1))))
        assertFalse(permits(leave.copy(leaveReason = "x".repeat(5001))))
        assertFalse(permits(leave.copy(activity = activity)))
        assertFalse(permits(leave, snapshot(home = home(holiday = true))))
        assertFalse(permits(leave, snapshot(attendance = JSONObject())))
        assertFalse(permits(leave, currentVersion = 8L))
        assertFalse(permits(leave, clock = clock(23, 10)))
    }

    @Test fun permitsPendingOwnNewPresentOnlyWithinNineMinuteServerWindow() {
        assertTrue(permits(clock = clock(23, 0)))
        assertTrue(permits(clock = clock(23, 9, 59)))
        assertFalse(permits(clock = clock(22, 59, 59)))
        assertFalse(permits(clock = clock(23, 10)))
        assertFalse(permits(report = report(reportState = "CANCELLED")))
    }

    @Test fun permitsRejectsExistingUnknownOffdaySessionAndWrongDate() {
        assertFalse(permits(snapshot = snapshot(attendance = JSONObject().put("status", "PRESENT"))))
        assertFalse(permits(snapshot = snapshot(log = JSONObject().put("state", "DRAFT"))))
        assertFalse(permits(snapshot = snapshot(home = null)))
        assertFalse(permits(snapshot = snapshot(home = home(offDay = true))))
        assertFalse(permits(snapshot = snapshot(surveyBlocked = true)))
        assertFalse(permits(snapshot = snapshot(sessionVersion = 8L)))
        assertFalse(permits(currentVersion = 8L))
        assertFalse(permits(report = report(reportDate = "2026-12-09")))
        assertFalse(permits(snapshot = snapshot(snapshotDate = "2026-12-09")))
        assertFalse(permits(report = report(reportOwnerId = "44444444-4444-4444-8444-444444444444")))
        assertFalse(permits(snapshot = snapshot(profile = JSONObject().put("id", "44444444-4444-4444-8444-444444444444"))))
    }
}
