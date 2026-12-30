package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsReportTest {
    private fun format(values: Map<String, Any?>): String {
        val type = try { Class.forName("dev.kalane.maganghub.DiagnosticsReport") }
        catch (_: ClassNotFoundException) { fail("DiagnosticsReport formatter belum tersedia"); throw AssertionError() }
        return type.getMethod("format", Map::class.java).invoke(type.getField("INSTANCE").get(null), values) as String
    }

    @Test fun kelompokStatusMempertahankanSemuaNilaiTanpaDuplikasi() {
        val text = format(mapOf("sessionPresent" to true, "lastHttpStatus" to 403, "fine" to false))
        assertTrue(text, text.startsWith("Akun & server\n"))
        assertTrue(text, text.contains("\nPerangkat & izin\n"))
        assertTrue(text, text.indexOf("HTTP terakhir:") < text.indexOf("Perangkat & izin"))
        assertTrue(text, text.indexOf("Lokasi presisi:") > text.indexOf("Perangkat & izin"))
        assertTrue(text, text.contains("Lokasi presisi: Tidak diizinkan"))
        assertFalse(text, text.contains('—'))
        val labels = text.lines().filter { it.contains(":") }.map { it.substringBefore(":") }
        assertEquals(labels.toSet().size, labels.size)
    }

    @Test fun laporanHanyaMemuatStatusAmanDanTidakMengarangVerifikasi() {
        val secret = "eyJ-secret-password-profile-001-laporan-123-koordinat"
        val text = format(mapOf("appVersion" to "0.5.3", "versionCode" to 8,
            "sessionPresent" to true, "lastHttpStatus" to 403,
            "lastMessage" to secret, "token" to secret, "profileId" to secret,
            "report" to secret, "latitude" to secret, "zone" to secret,
            "networkTransport" to secret))
        assertTrue(text, text.contains("Versi aplikasi: 0.5.3 (8)"))
        assertTrue(text, text.contains("Sesi lokal: Ada"))
        assertTrue(text, text.contains("Verifikasi sesi: Belum diverifikasi"))
        assertTrue(text, text.contains("HTTP terakhir: 403: Akses ditolak; periksa sesi atau hak akun"))
        assertTrue(text, text.contains("Usia sinkronisasi status: Belum diketahui"))
        assertFalse(text, text.contains(secret))
        listOf("Jam penempatan", "Zona penempatan", "Jaringan internet", "Jaringan tervalidasi", "Transport jaringan",
            "Lokasi presisi", "Lokasi perkiraan", "Lokasi latar", "Provider GPS", "Lokasi Wi-Fi/seluler", "Izin notifikasi", "Notifikasi aplikasi",
            "Kanal pengingat", "Kanal alarm", "Kanal koneksi", "Kanal hasil laporan", "Kanal tinjauan", "Alarm tepat", "Optimasi baterai")
            .forEach { assertTrue("Label hilang: $it", text.contains("$it:")) }
    }

    @Test fun waktuTidakTersediaAtauMasaDepanTidakDianggapSinkron() {
        assertTrue(format(mapOf("checkedAt" to 100L)).contains("Usia sinkronisasi status: Belum diketahui"))
        assertTrue(format(mapOf("checkedAt" to 200L, "serverNow" to 100L)).contains("Usia sinkronisasi status: Belum diketahui"))
        val text = format(mapOf("checkedAt" to 1000L, "serverNow" to 121000L, "zone" to "Asia/Jakarta", "clockAvailable" to true))
        assertTrue(text, text.contains("Usia sinkronisasi status: 2 menit"))
        assertTrue(text, text.contains("Zona penempatan: Asia/Jakarta"))
        assertFalse(format(mapOf("lastHttpStatus" to 200, "sessionPresent" to true)).contains("Verifikasi sesi: Terverifikasi"))
    }

    @Test fun penyebabSesiHanyaMenampilkanKodeYangDikenal() {
        val text = format(mapOf("sessionPresent" to false, "sessionFailure" to "KEY_MISSING", "renewalFailure" to "REFRESH_REJECTED"))
        assertTrue(text, text.contains("Penyebab sesi tidak tersedia: kunci enkripsi perangkat tidak tersedia"))
        assertTrue(text, text.contains("Penyebab pembaruan token gagal: server menolak pembaruan token"))
        val secret = "eyJ-secret-token-123"
        val unknown = format(mapOf("sessionFailure" to secret, "renewalFailure" to 42))
        assertFalse(unknown, unknown.contains(secret))
        assertTrue(unknown, unknown.contains("Penyebab sesi tidak tersedia: Tidak tercatat"))
        assertTrue(unknown, unknown.contains("Penyebab pembaruan token gagal: Tidak tercatat"))
    }

    @Test fun uangSakuHanyaMenampilkanKodeBerbentukTetap() {
        val text = format(mapOf("allowanceFailure" to "kode milik.period_start, 5 menit lalu"))
        assertTrue(text, text.contains("Uang Saku, kegagalan terakhir: kode milik.period_start, 5 menit lalu"))
        for (bad in listOf("Rp 1.000.000 rek 1234567890", "kode A B", 7)) {
            val unknown = format(mapOf("allowanceFailure" to bad))
            assertTrue(unknown, unknown.contains("Uang Saku, kegagalan terakhir: Tidak tercatat"))
        }
        assertTrue(format(emptyMap()).contains("Uang Saku, kegagalan terakhir: Tidak tercatat"))
    }
}
