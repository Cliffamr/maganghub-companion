package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlacementTimePolicyTest {
    private fun policy(): Any {
        val type = try { Class.forName("dev.kalane.maganghub.PlacementTimePolicy") }
            catch (_: ClassNotFoundException) { fail("Internship placement timezone is not implemented"); error("missing") }
        return type.getField("INSTANCE").get(null)
    }
    private fun zone(profile: JSONObject): String? {
        val target = policy()
        return target.javaClass.getMethod("zone", JSONObject::class.java).invoke(target, profile) as String?
    }
    private fun convert(profile: JSONObject): JSONObject? {
        val target = policy()
        val raw = "{\"data\":{\"datetime\":\"2026-12-10T16:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}"
        return (target.javaClass.getMethod("convert", String::class.java, JSONObject::class.java).invoke(target, raw, profile) as String?)?.let { JSONObject(it) }
    }

    @Test fun placementProvinceDeterminesWibWitaWitNotServerZone() {
        assertEquals("Asia/Jakarta", zone(JSONObject().put("internship_location_province_code", "33")))
        assertEquals("Asia/Makassar", zone(JSONObject().put("internship_location_province_code", "51")))
        assertEquals("Asia/Jayapura", zone(JSONObject().put("internship_location_province_code", "82")))
        assertEquals("Asia/Jakarta", zone(JSONObject().put("internship_location_province_code", "61")))
        assertEquals("Asia/Jakarta", zone(JSONObject().put("internship_location_province_code", "62")))
        for (code in listOf("63", "64", "65", "71", "76")) assertEquals("Asia/Makassar", zone(JSONObject().put("internship_location_province_code", code)))
        for (code in listOf("91", "92", "93", "94", "95", "96")) assertEquals("Asia/Jayapura", zone(JSONObject().put("internship_location_province_code", code)))
    }

    @Test fun officialRegencyPrefixCanResolvePlacementButMalformedAndConflictingFieldsCannot() {
        assertEquals("Asia/Makassar", zone(JSONObject().put("internship_location_regency_code", "64.71")))
        assertEquals("Asia/Jakarta", zone(JSONObject().put("internship_location_regency_code", "3319")))
        assertNull(zone(JSONObject().put("internship_location_province_code", "33oops")))
        assertNull(zone(JSONObject().put("internship_location_province_code", "99")))
        assertNull(zone(JSONObject().put("internship_location_province_code", "33").put("internship_location_regency_code", "64.71")))
        assertNull(zone(JSONObject().put("province_code", "33").put("timezone", "Asia/Jakarta")))
        assertNull(zone(JSONObject()))
    }

    @Test fun conversionPreservesServerInstantWhileChangingLocalDateAndDeadline() {
        val converted = convert(JSONObject().put("internship_location_province_code", "81"))!!
        assertEquals("2026-12-10T16:00:00Z", converted.getJSONObject("data").getString("datetime"))
        assertEquals("Asia/Jayapura", converted.getJSONObject("data").getString("timezone"))
        val clock = ServerClockPolicy.resolve(converted.toString(), 1000, 1000, true)!!
        assertEquals("2026-12-11", clock.getString("today"))
        assertEquals(60, clock.getInt("minute_of_day"))
        assertNull(convert(JSONObject()))
    }
}
