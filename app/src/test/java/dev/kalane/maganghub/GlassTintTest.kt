package dev.kalane.maganghub

import org.junit.Assert.assertTrue
import org.junit.Test

/** "Kaca monokrom" contrast: nav text on the glass in the worst case, and the mono token pairs (hex mirrors NativeUi). */
class GlassTintTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private fun hex(v: String) = (0xFF000000 or v.removePrefix("#").toLong(16)).toInt()
    private fun atLeast(fg: Int, bg: Int, min: Double = 4.5) =
        assertTrue("contrast ${"%.2f".format(GlassTint.contrast(fg, bg))} < $min", GlassTint.contrast(fg, bg) >= min)

    @Test fun navTextStaysReadableOverAnyContent() {
        for (dark in listOf(true, false)) for (blurred in listOf(true, false)) for (content in listOf(white, black)) {
            val ink = if (dark) white else black
            atLeast(ink, GlassTint.over(GlassTint.tint(dark, blurred), content))
            atLeast(ink, GlassTint.over(GlassTint.sheen(dark), GlassTint.over(GlassTint.tint(dark, blurred), content)))
            atLeast(ink, GlassTint.pill(dark))
        }
    }

    @Test fun monoTokensKeepTextContrast() {
        listOf("#FFFFFF", "#F2F2F7", "#E5E5EA").forEach { atLeast(hex("#636366"), hex(it)) }
        listOf("#000000", "#1C1C1E", "#2C2C2E").forEach { atLeast(hex("#A1A1A6"), hex(it)) }
        atLeast(hex("#0759D8"), hex("#E5E5EA")); atLeast(hex("#8AB8FF"), hex("#2C2C2E"))
        atLeast(white, hex("#3A3A3C")); atLeast(white, hex("#1C1C1E"))
    }

    @Test fun blendMath() {
        assertTrue(GlassTint.over(0x00FFFFFF, black) == black)
        assertTrue(GlassTint.over(white, black) == white)
    }
}
