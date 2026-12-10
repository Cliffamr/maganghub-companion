package dev.kalane.maganghub

import org.json.JSONObject
import java.time.LocalDate
import java.net.URI
import java.net.URLDecoder

object ResignationPolicy {
    const val MAX_LETTER_BYTES = 50L * 1024 * 1024
    val categories = linkedMapOf(
        "HIRED_BY_INTERNSHIP_COMPANY" to "Diangkat sebagai karyawan oleh penyelenggara pemagangan",
        "EMPLOYED_BY_OTHER_COMPANY" to "Mendapat pekerjaan di perusahaan lain",
        "CONTINUING_EDUCATION" to "Melanjutkan pendidikan",
        "OTHER_COMMITMENTS" to "Prioritas pada kesibukan lain",
        "INTERNSHIP_COMPANY_ISSUE" to "Masalah di pihak penyelenggara pemagangan",
        "LOCATION_OR_ACCESS_ISSUE" to "Kendala lokasi dan akses",
        "HEALTH_ISSUE" to "Masalah kesehatan",
        "PERSONAL_OR_FAMILY_ISSUE" to "Masalah pribadi/keluarga",
        "FORCE_MAJEURE" to "Force majeure (bencana/keadaan darurat)",
        "OTHER" to "Lainnya"
    )
    val mimeTypes = setOf("application/pdf", "image/jpeg", "image/png")

    fun active(profile: JSONObject, today: String): Boolean = try {
        val date = LocalDate.parse(today)
        val start = LocalDate.parse(profile.getString("internship_start_date").take(10))
        val end = LocalDate.parse(profile.getString("internship_end_date").take(10))
        val status = profile.opt("participant_status")
        val validStatus = status == null || status == JSONObject.NULL || (status is JSONObject &&
            (!status.has("active_internship") || status.isNull("active_internship") || status.opt("active_internship") == true) &&
            status.optString("reason") !in setOf("WITHDRAWAL", "DROPOUT", "TERMINATED", "ABSENCE_DEACTIVATION"))
        profile.opt("user_type") == "peserta" && validStatus && !date.isBefore(start) && !date.isAfter(end)
    } catch (_: Exception) { false }

    fun canCreate(snapshot: JSONObject): Boolean = active(snapshot.optJSONObject("profile") ?: JSONObject(), snapshot.optString("today")) &&
        (snapshot.isNull("current") || snapshot.opt("current") is JSONObject) &&
        (snapshot.optJSONObject("current")?.optString("status")?.uppercase()?.let { it in setOf("REJECTED", "CANCELLED") } ?: true) &&
        snapshot.optString("block_reason").isEmpty() && !snapshot.optBoolean("uncertain")

    fun errors(snapshot: JSONObject, input: JSONObject, confirmed: Boolean): List<String> = buildList {
        if (!confirmed) add("Konfirmasi akhir diperlukan.")
        if (!canCreate(snapshot)) add("Pengajuan baru tidak tersedia untuk status akun atau pengajuan ini.")
        if (input.opt("category") !in categories.keys) add("Kategori wajib dipilih.")
        val reason = (input.opt("reason") as? String)?.trim().orEmpty()
        if (reason.length !in 20..1000) add("Alasan wajib 20–1000 karakter.")
        try {
            val raw = input.getString("effective_date")
            val date = LocalDate.parse(raw)
            require(date.toString() == raw)
            val minimum = minimumDate(snapshot.getJSONObject("home"), snapshot.getString("today"))
            if (raw < minimum) add("Tanggal efektif minimal $minimum; kehadiran hari ini mengharuskan mulai besok.")
        } catch (_: Exception) { add("Tanggal efektif atau konteks waktu server belum valid.") }
        if (input.opt("mime") !in mimeTypes) add("Surat bertanda tangan wajib PDF/JPG/JPEG/PNG.")
        val size = (input.opt("size") as? Number)?.toLong() ?: -1
        if (size !in 1..MAX_LETTER_BYTES) add("Ukuran surat wajib 1 byte sampai 50 MiB.")
    }

    fun displayStatus(row: JSONObject, today: String): String {
        val status = row.optString("status").uppercase()
        if (status in setOf("REJECTED", "CANCELLED", "EFFECTIVE")) return status
        val effective = row.optString("effective_date").take(10)
        return if (runCatching { LocalDate.parse(effective) <= LocalDate.parse(today) }.getOrDefault(false)) "EFFECTIVE" else status
    }

    fun statusLabel(status: String): String = when (status) {
        "DRAFT" -> "Draf"
        "SUBMITTED" -> "Diajukan"
        "EFFECTIVE" -> "Berlaku"
        "CANCELLED" -> "Dibatalkan"
        "REJECTED" -> "Ditolak"
        else -> status.ifBlank { "Belum terverifikasi" }
    }

    fun cancellationSummary(row: JSONObject, today: String): String {
        val cancellation = row.optJSONObject("cancellation")
            ?: return "Belum ada permohonan pembatalan dari mentor. Hubungi mentor bila perlu."
        val status = cancellation.optString("status").uppercase()
        val deadline = row.optString("effective_date").take(10)
        val timing = runCatching {
            val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(today), LocalDate.parse(deadline))
            when { days <= 0 -> "Tanggal efektif sudah lewat; permohonan tidak lagi dapat diputuskan."
                days <= 3 -> "Tenggat dalam 3 hari; operator perlu memutuskan sebelum $deadline."
                else -> "Operator perlu memutuskan sebelum $deadline." }
        }.getOrDefault("Tenggat belum dapat diverifikasi dari waktu server.")
        return listOfNotNull(
            "Status pembatalan: " + when (status) { "PENDING" -> "Menunggu persetujuan operator"; "APPROVED" -> "Disetujui"; "REJECTED" -> "Ditolak"; "EXPIRED" -> "Kedaluwarsa"; else -> status },
            cancellation.optString("reason").takeIf { it.isNotBlank() }?.let { "Alasan: $it" },
            cancellation.optString("requested_at").takeIf { it.isNotBlank() }?.let { "Diajukan pada $it" },
            cancellation.optString("decision_notes").takeIf { status != "EXPIRED" && it.isNotBlank() }?.let { "Catatan operator: $it" },
            timing.takeIf { status in setOf("PENDING", "EXPIRED") }
        ).joinToString("\n")
    }

    /** Signed document URLs may use a public storage host; never attach app credentials. */
    fun safeLetterUrl(value: String): String? = try {
        val uri = URI(value)
        val host = uri.host?.lowercase().orEmpty()
        val labels = host.split('.')
        val queryKeys = uri.rawQuery.orEmpty().split('&').map { URLDecoder.decode(it.substringBefore('='), "UTF-8").lowercase() }
        if (value.length > 8192 || value.any { it.isISOControl() } || uri.scheme != "https" || uri.rawUserInfo != null ||
            uri.rawFragment != null || uri.port !in listOf(-1, 443) || labels.size < 2 ||
            labels.any { !Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?").matches(it) } ||
            labels.last().all { it.isDigit() } || labels.last() in setOf("localhost", "local", "internal", "lan", "test", "invalid") ||
            queryKeys.any { it in setOf("access_token", "refresh_token", "authorization", "bearer", "cookie") }) null else value
    } catch (_: Exception) { null }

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
