package dev.kalane.maganghub

import org.json.JSONObject

/** Zone from official internship placement only, never domicile, GPS or device timezone. */
object PlacementTimePolicy {
    private val wib = setOf("11", "12", "13", "14", "15", "16", "17", "18", "19", "21", "31", "32", "33", "34", "35", "36", "61", "62")
    private val wita = setOf("51", "52", "53", "63", "64", "65", "71", "72", "73", "74", "75", "76")
    private val wit = setOf("81", "82", "91", "92", "93", "94", "95", "96")

    fun zone(profile: JSONObject): String? {
        val province = profile.opt("internship_location_province_code")
        val regency = profile.opt("internship_location_regency_code")
        val hasProvince = province != null && province != JSONObject.NULL && province != ""
        val hasRegency = regency != null && regency != JSONObject.NULL && regency != ""
        if (!hasProvince && !hasRegency) return null
        if (hasProvince && (province !is String || !Regex("[0-9]{2}").matches(province))) return null
        if (hasRegency && (regency !is String || !Regex("[0-9]{2}(?:\\.[0-9]{2}|[0-9]{2})").matches(regency))) return null
        val provinceCode = if (hasProvince) province as String else (regency as String).take(2)
        if (hasRegency && (regency as String).take(2) != provinceCode) return null
        return when (provinceCode) {
            in wib -> "Asia/Jakarta"
            in wita -> "Asia/Makassar"
            in wit -> "Asia/Jayapura"
            else -> null
        }
    }

    fun convert(raw: String, profile: JSONObject): String? {
        val placementZone = zone(profile) ?: return null
        // Validate provider time/zone before changing its display zone. The instant is untouched.
        if (ServerClockPolicy.resolve(raw, 0, 0, true) == null) return null
        return try {
            val data = JSONObject(raw).getJSONObject("data")
            JSONObject().put("data", JSONObject().put("datetime", data.getString("datetime"))
                .put("timezone", placementZone)).toString()
        } catch (_: Exception) { null }
    }
}
