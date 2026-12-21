package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPresentationTest {
    @Test fun eachVerifiedStatusHasItsOwnCopy() {
        assertEquals(WidgetPresentation.Line("Sudah diisi", "Kehadiran tercatat · 14.30", "success"), WidgetPresentation.of("complete", "14.30", "WIB"))
        assertEquals(WidgetPresentation.Line("Belum diisi", "Batas 23.59 WIB · 09.05", "info"), WidgetPresentation.of("pending", "09.05", "WIB"))
        assertEquals("Hari libur", WidgetPresentation.of("off_day", null, "WIB").title)
    }

    @Test fun unverifiedOrSignedOutNeverClaimsAStatus() {
        assertEquals("Belum dapat diperiksa", WidgetPresentation.of("unknown", "10.00", "WIB").title)
        assertEquals("Belum dapat diperiksa", WidgetPresentation.of("", null, "").title)
        assertEquals("Belum login", WidgetPresentation.of("signed_out", null, "").title)
        assertEquals("No zone yet: no dangling separator", "Batas 23.59", WidgetPresentation.of("pending", null, "").detail)
    }

    @Test fun dateAutoSendAndReminderLines() {
        assertEquals("Sel, 15 Des", WidgetPresentation.dateLabel("2026-12-15"))
        assertEquals("Unsynced clock shows no date", "", WidgetPresentation.dateLabel(""))
        assertEquals("", WidgetPresentation.dateLabel("bukan-tanggal"))
        assertEquals("Kirim 23.00 · terjadwal", WidgetPresentation.autoLine("ARMED", 1380, ""))
        assertEquals("Kirim 10.21 · terkirim", WidgetPresentation.autoLine("SENT", 621, "ok"))
        assertEquals("Kirim 10.21 · gagal: GPS asli belum tersedia", WidgetPresentation.autoLine("FAILED", 621, "GPS asli belum tersedia"))
        assertEquals("Kirim 10.21 · gagal: periksa aplikasi", WidgetPresentation.autoLine("UNCERTAIN", 621, " "))
        assertEquals("Kirim 10.21 · dibatalkan", WidgetPresentation.autoLine("CANCELLED", 621, ""))
        assertEquals("Unknown state hides the line", null, WidgetPresentation.autoLine("", 621, ""))
        assertEquals("Pengingat aktif 08.00–23.59", WidgetPresentation.reminderLine(true, 480, 1439))
        assertEquals("Pengingat mati", WidgetPresentation.reminderLine(false, 480, 1439))
        assertEquals("Pengingat 16.00 · 21.30", WidgetPresentation.reminderLine(true, 480, 1439, listOf(960, 1290)))
    }

    @Test fun zoneLabelsMatchHome() {
        assertEquals("WIB", WidgetPresentation.zoneLabel("Asia/Jakarta"))
        assertEquals("WITA", WidgetPresentation.zoneLabel("Asia/Makassar"))
        assertEquals("WIT", WidgetPresentation.zoneLabel("Asia/Jayapura"))
    }

    @Test fun statusBadgeGlyphsAndColours() {
        assertEquals(WidgetPresentation.Badge("✓", 0xFF72D9A1.toInt()), WidgetPresentation.badge("success"))
        assertEquals(WidgetPresentation.Badge("•", 0xFF8AB8FF.toInt()), WidgetPresentation.badge("info"))
        assertEquals(WidgetPresentation.Badge("!", 0xFFFFD18A.toInt()), WidgetPresentation.badge("warning"))
        assertEquals("–", WidgetPresentation.badge("neutral").glyph)
    }
}
