package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPresentationTest {
    @Test fun eachVerifiedStatusHasItsOwnCopy() {
        assertEquals(WidgetPresentation.Line("Sudah diisi", "Kehadiran tercatat · diperiksa 14.30", "success"), WidgetPresentation.of("complete", "14.30", "WIB"))
        assertEquals(WidgetPresentation.Line("Belum diisi", "Batas 23.59 WIB · diperiksa 09.05", "info"), WidgetPresentation.of("pending", "09.05", "WIB"))
        assertEquals("Hari libur", WidgetPresentation.of("off_day", null, "WIB").title)
    }

    @Test fun unverifiedOrSignedOutNeverClaimsAStatus() {
        assertEquals("Belum dapat diperiksa", WidgetPresentation.of("unknown", "10.00", "WIB").title)
        assertEquals("Belum dapat diperiksa", WidgetPresentation.of("", null, "").title)
        assertEquals("Belum login", WidgetPresentation.of("signed_out", null, "").title)
        assertEquals("No zone yet: no dangling separator", "Batas 23.59", WidgetPresentation.of("pending", null, "").detail)
    }

    @Test fun zoneLabelsMatchHome() {
        assertEquals("WIB", WidgetPresentation.zoneLabel("Asia/Jakarta"))
        assertEquals("WITA", WidgetPresentation.zoneLabel("Asia/Makassar"))
        assertEquals("WIT", WidgetPresentation.zoneLabel("Asia/Jayapura"))
    }
}
