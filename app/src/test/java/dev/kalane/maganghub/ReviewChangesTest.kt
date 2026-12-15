package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewChangesTest {
    @Test fun failedReadsKeepTheStoredBaselineInsteadOfAlertingLater() {
        val failed = ReviewChanges.of(null, null)
        assertEquals("unknown", failed.states[ReviewChanges.EVALUATION])
        assertEquals("unknown", failed.states[ReviewChanges.ALLOWANCE])
    }

    @Test fun mentorEvaluationAndAllowanceMessageChangesAlertOnlyAfterABaseline() {
        val before = ReviewChanges.of(listOf("2026-11 Draf"), "Belum siap menurut data resmi.")
        val after = ReviewChanges.of(listOf("2026-11 Selesai"), "Pembayaran uang saku telah diajukan")
        assertTrue(before.states.values.all { it.startsWith("change:") })
        assertNotEquals(before.states, after.states)
        assertEquals(emptyList<String>(), ReviewNotificationPolicy.events(emptyMap(), before.states))
        assertEquals(emptyList<String>(), ReviewNotificationPolicy.events(before.states, before.states))
        assertEquals(listOf(ReviewChanges.EVALUATION, ReviewChanges.ALLOWANCE), ReviewNotificationPolicy.events(before.states, after.states))
        assertEquals("Pembayaran uang saku telah diajukan", after.notices.getValue(ReviewChanges.ALLOWANCE).body)
    }
}
