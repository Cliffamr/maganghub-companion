package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

class NavIndexTest {
    @Test fun fingerPositionMapsToTabAndClampsAtEdges() {
        assertEquals(0, navIndex(0f, 400, 4))
        assertEquals(0, navIndex(99f, 400, 4))
        assertEquals(1, navIndex(100f, 400, 4))
        assertEquals(3, navIndex(399f, 400, 4))
        assertEquals("Past the right edge stays on the last tab", 3, navIndex(520f, 400, 4))
        assertEquals("Past the left edge stays on the first tab", 0, navIndex(-40f, 400, 4))
        assertEquals("Unmeasured capsule never crashes", 0, navIndex(50f, 0, 4))
    }
}
