package dev.kalane.maganghub

import org.json.JSONObject
import java.time.LocalDate

object ResignationPolicy {
    fun minimumDate(home: JSONObject, serverDate: String): String {
        val fallback = LocalDate.parse(serverDate)
        val value = home.opt("date")
        val date = if (value == null || value == JSONObject.NULL || value == "") fallback
            else LocalDate.parse(value as? String ?: error("Tanggal resmi tidak valid."))
        require(date == fallback) { "Tanggal beranda tidak sesuai waktu server. Muat ulang." }
        val attended = home.opt("has_attendance") as? Boolean
            ?: error("Status kehadiran belum dapat diverifikasi.")
        return (if (attended) date.plusDays(1) else date).toString()
    }
}
