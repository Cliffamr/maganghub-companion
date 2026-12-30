package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSubmitGpsBudgetTest {
    private val send = 10 * 60 + 21 // 10.21; window closes at 10.31:00

    @Test fun windowStartCapsAtTwoMinutes() = assertEquals(120_000L, AutoSubmitPolicy.gpsBudgetMs(send * 60, send))

    @Test fun lateInWindowKeepsSendMargin() =
        assertEquals(30_000L, AutoSubmitPolicy.gpsBudgetMs((send + 8) * 60 + 30, send)) // 90 s left minus 60 s margin

    @Test fun gpsAloneNeverUsesTheWholeBudget() {
        assertEquals(30_000L, AutoSubmitPolicy.gpsHeadStartMs(120_000L))
        assertEquals(15_000L, AutoSubmitPolicy.gpsHeadStartMs(30_000L))
    }

    @Test fun tooLateReturnsZero() {
        assertEquals(0L, AutoSubmitPolicy.gpsBudgetMs((send + 9) * 60 + 10, send))
        assertEquals(0L, AutoSubmitPolicy.gpsBudgetMs((send + 12) * 60, send))
    }
}
