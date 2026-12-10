package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResignationPolicyTest {
    @Test fun attendanceMovesMinimumEffectiveDateToFollowingServerDay() {
        val type = try { Class.forName("dev.kalane.maganghub.ResignationPolicy") }
        catch (_: ClassNotFoundException) { fail("ResignationPolicy belum diimplementasikan"); return }
        val policy = type.getField("INSTANCE").get(null)
        val minimum = type.getMethod("minimumDate", JSONObject::class.java, String::class.java)
        assertEquals("2027-01-01", minimum.invoke(policy,
            JSONObject("""{"date":"2026-12-31","has_attendance":true}"""), "2026-12-31"))
        assertEquals("2026-12-31", minimum.invoke(policy,
            JSONObject("""{"date":"2026-12-31","has_attendance":false}"""), "2026-12-31"))
    }
}
