package dev.kalane.maganghub

import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/** Trusted server instant plus a verified supplied zone; never the device wall clock. */
object ServerClockPolicy {
    fun resolve(raw: String, sampledElapsed: Long, elapsed: Long, sameBoot: Boolean): JSONObject? {
        if (!sameBoot || sampledElapsed < 0 || elapsed < sampledElapsed || elapsed - sampledElapsed > 86_400_000L || raw.length > 4096) return null
        return try {
            val data = JSONObject(raw).getJSONObject("data")
            val timestamp = data.get("datetime") as? String ?: return null
            val returnedZone = data.get("timezone") as? String ?: return null
            val zone = when (returnedZone.trim().uppercase()) {
                "WIB", "GMT+7", "UTC+7" -> ZoneId.of("Asia/Jakarta")
                "WITA", "GMT+8", "UTC+8" -> ZoneId.of("Asia/Makassar")
                "WIT", "GMT+9", "UTC+9" -> ZoneId.of("Asia/Jayapura")
                else -> ZoneId.of(returnedZone)
            }
            val epoch = OffsetDateTime.parse(timestamp).toInstant().toEpochMilli()
            if (epoch < 0) return null
            val currentEpoch = Math.addExact(epoch, elapsed - sampledElapsed)
            val current = Instant.ofEpochMilli(currentEpoch).atZone(zone)
            var alarm = current.toLocalDate().atTime(23, 29).atZone(zone)
            if (alarm.isBefore(current)) alarm = alarm.plusDays(1)
            JSONObject().put("epoch_ms", currentEpoch).put("timezone", zone.id)
                .put("today", current.toLocalDate().toString())
                .put("minute_of_day", current.hour * 60 + current.minute)
                .put("alarm_date", alarm.toLocalDate().toString())
                .put("alarm_delay_ms", alarm.toInstant().toEpochMilli() - currentEpoch)
        } catch (_: Exception) { null }
    }
}
