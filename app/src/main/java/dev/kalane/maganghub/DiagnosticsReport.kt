package dev.kalane.maganghub

import java.time.ZoneId

/** Allowlisted scalars only: never pass a response body, message, account ID or credentials. */
object DiagnosticsReport {
    fun format(values: Map<String, Any?>): String = sections(values).joinToString("\n\n") { (title, lines) ->
        title + "\n" + lines.joinToString("\n")
    }

    fun sections(values: Map<String, Any?>): List<Pair<String, List<String>>> {
        val unknown = "Belum diketahui"
        fun number(key: String) = (values[key] as? Number)?.toLong()
        fun flag(key: String, yes: String = "Diizinkan", no: String = "Tidak diizinkan") = when (values[key]) {
            true -> yes
            false -> no
            else -> unknown
        }
        // Only known codes are printed; anything else is treated as absent.
        fun failure(key: String) = (values[key] as? String)?.let { code -> SessionFailurePolicy.parse(code)?.label } ?: "Tidak tercatat"
        val version = (values["appVersion"] as? String)?.takeIf { it.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}(?:-[A-Za-z0-9.-]{1,24})?")) }
        val code = number("versionCode")?.takeIf { it > 0 }
        val http = number("lastHttpStatus")?.takeIf { it in 100..599 }
        val message = when (http) {
            200L -> "Respons diterima; bukan bukti profil atau sesi terverifikasi"
            401L -> "Sesi perlu diperiksa; login resmi mungkin diperlukan"
            403L -> "Akses ditolak; periksa sesi atau hak akun"
            429L -> "Terlalu banyak permintaan; coba nanti"
            in 500L..599L -> "Server bermasalah; coba nanti"
            null -> "Belum tersedia"
            else -> "Respons belum memastikan status akun"
        }
        val now = number("serverNow")
        val checked = number("checkedAt")
        val age = if (now != null && checked != null && checked > 0 && now >= checked) {
            val minutes = (now - checked) / 60_000
            if (minutes == 0L) "Kurang dari 1 menit" else "$minutes menit"
        } else unknown
        val zone = (values["zone"] as? String)?.takeIf { it in ZoneId.getAvailableZoneIds() } ?: unknown
        fun channel(key: String) = when (values[key]) { "enabled" -> "Aktif"; "blocked" -> "Diblokir"; "missing" -> "Belum dibuat"; else -> unknown }
        return listOf("Akun & server" to listOf(
            "Versi aplikasi: ${if (version != null && code != null) "$version ($code)" else unknown}",
            "Sesi lokal: ${flag("sessionPresent", "Ada", "Tidak ada")}",
            "Penyebab sesi tidak tersedia: ${failure("sessionFailure")}",
            "Penyebab pembaruan token gagal: ${failure("renewalFailure")}",
            "Uang Saku, kegagalan terakhir: ${(values["allowanceFailure"] as? String)?.takeIf { it.matches(Regex("kode [a-z0-9_.]{1,48}(, (baru saja|[0-9]{1,3} (menit|jam) lalu))?")) } ?: "Tidak tercatat"}",
            "Verifikasi sesi: ${if (values["sessionPresent"] == true && values["verified"] == true) "Terverifikasi pada pemeriksaan eksplisit terakhir" else "Belum diverifikasi"}",
            "HTTP terakhir: ${if (http == null) message else "$http: $message"}",
            "Jam penempatan: ${flag("clockAvailable", "Tersedia", "Tidak tersedia")}",
            "Zona penempatan: $zone",
            "Usia sinkronisasi status: $age"
        ), "Perangkat & izin" to listOf(
            "Jaringan internet: ${flag("internet", "Tersedia", "Tidak tersedia")}",
            "Jaringan tervalidasi: ${flag("validated", "Ya", "Tidak")}",
            "Transport jaringan: ${when(values["networkTransport"]) { "wifi" -> "Wi-Fi"; "cellular" -> "Seluler"; "ethernet" -> "Ethernet"; "vpn" -> "VPN"; "other" -> "Lainnya"; "none" -> "Tidak ada"; else -> unknown }}",
            "Lokasi presisi: ${flag("fine")}",
            "Lokasi perkiraan: ${flag("coarse")}",
            "Lokasi latar: ${flag("background")}",
            "Provider GPS: ${flag("gps", "Aktif", "Tidak aktif")}",
            "Lokasi Wi-Fi/seluler: ${flag("networkLocation", "Aktif", "Tidak aktif")}",
            "Izin notifikasi: ${flag("notificationPermission")}",
            "Notifikasi aplikasi: ${flag("notifications", "Aktif", "Diblokir")}",
            "Kanal pengingat: ${channel("reminderChannel")}",
            "Kanal alarm: ${channel("alarmChannel")}",
            "Kanal koneksi: ${channel("connectionChannel")}",
            "Kanal hasil laporan: ${channel("resultChannel")}",
            "Kanal tinjauan: ${channel("reviewChannel")}",
            "Alarm tepat: ${flag("exactAlarm")}",
            "Optimasi baterai: ${flag("batteryExempt", "Dikecualikan", "Tidak dikecualikan")}",
            "Catatan: Sesi lokal bukan bukti akun aktif. HTTP terakhir dapat berasal dari cache beranda, bukan permintaan profil terakhir. Profil gagal belum dapat dipastikan dari status ini. Jam penempatan tidak membuktikan lokasi siap. Tidak ada data akun atau isi laporan disalin."
        ))
    }
}
