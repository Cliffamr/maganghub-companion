package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

/** Final presentation keys only; account/session persistence belongs to the integration store. */
class ReviewNotificationPolicyTest {
    private val eligible = listOf("approved", "approvedLeave", "revision", "rejected", "announcement:abc123")

    // Reflection keeps the missing implementation a domain assertion, not a compilation error.
    @Suppress("UNCHECKED_CAST")
    private fun events(previous: Map<String, String>?, current: Map<String, String>): List<String> {
        val type = try { Class.forName("dev.kalane.maganghub.ReviewNotificationPolicy") }
        catch (missing: ClassNotFoundException) {
            throw AssertionError("ReviewNotificationPolicy is not implemented", missing)
        }
        return type.getMethod("events", Map::class.java, Map::class.java)
            .invoke(type.getField("INSTANCE").get(null), previous, current) as List<String>
    }

    @Test fun firstSnapshotIsSilentEvenWithExistingReviewsAndAnnouncements() {
        val current = eligible.mapIndexed { index, status -> "existing:$index" to status }.toMap()
        assertEquals(emptyList<String>(), events(null, current))
        assertEquals(emptyList<String>(), events(null, emptyMap()))
    }

    @Test fun emptyKnownBaselineAlertsEachNewEligibleId() {
        for (status in eligible) {
            assertEquals(status, listOf("new-item"), events(emptyMap(), mapOf("new-item" to status)))
        }
    }

    @Test fun existingPendingItemAlertsWhenItChangesToAnEligibleKey() {
        for (status in eligible) {
            assertEquals(status, listOf("report:2026-12-10"), events(
                mapOf("report:2026-12-10" to "pending"), mapOf("report:2026-12-10" to status)
            ))
        }
    }

    @Test fun identicalSnapshotDoesNotAlertAgain() {
        val previous = eligible.mapIndexed { index, status -> "item:$index" to status }.toMap()
        assertEquals(emptyList<String>(), events(previous, previous.toMap()))
    }

    @Test fun removedItemsDoNotAlert() {
        assertEquals(emptyList<String>(), events(mapOf("removed" to "approved"), emptyMap()))
    }

    @Test fun unknownEmptyPendingAndNonFinalKeysDoNotAlert() {
        for (status in listOf("", "unknown", "pending", "revisionSubmitted", "empty", "holiday", "absent", "APPROVED", "REJECTED", "announcement")) {
            assertEquals(status, emptyList<String>(), events(emptyMap(), mapOf("new-item" to status)))
            assertEquals(status, emptyList<String>(), events(mapOf("existing" to "approved"), mapOf("existing" to status)))
        }
    }

    @Test fun approvedRevisionApprovedAlertsBothTransitionsThenStopsWhenUnchanged() {
        val approved = mapOf("report:2026-12-10" to "approved")
        val revision = mapOf("report:2026-12-10" to "revision")
        assertEquals(listOf("report:2026-12-10"), events(approved, revision))
        assertEquals(listOf("report:2026-12-10"), events(revision, approved))
        assertEquals(emptyList<String>(), events(approved, approved))
    }

    @Test fun officialAnnouncementContentChangeAlertsWithoutInventingAReadState() {
        val before = mapOf("announcement:official-1" to "announcement:abc123")
        val after = mapOf("announcement:official-1" to "announcement:def456")
        assertEquals(listOf("announcement:official-1"), events(before, after))
        assertEquals(emptyList<String>(), events(after, after.toMap()))
    }

    @Test fun differentIdsWithTheSameEligibleStatusAreNotCollapsed() {
        val current = mapOf("report:2026-12-10" to "approved", "report:2026-12-11" to "approved")
        val result = events(emptyMap(), current)
        assertEquals(current.keys, result.toSet())
        assertEquals(2, result.size)
    }

    @Test fun mixedSnapshotReturnsOnlyChangedOrNewCurrentEligibleIdsOnce() {
        val previous = linkedMapOf(
            "changed" to "pending", "unchanged" to "approved", "removed" to "rejected",
            "became-pending" to "revision", "announcement:official-1" to "announcement:abc123"
        )
        val current = linkedMapOf(
            "changed" to "rejected", "unchanged" to "approved", "new-review" to "approvedLeave",
            "became-pending" to "pending", "unknown" to "unknown",
            "announcement:official-1" to "announcement:def456", "announcement:new" to "announcement:123abc"
        )
        val savedPrevious = previous.toMap()
        val savedCurrent = current.toMap()
        val result = events(previous, current)
        assertEquals(setOf("changed", "new-review", "announcement:official-1", "announcement:new"), result.toSet())
        assertEquals("Each eligible ID must be emitted once", 4, result.size)
        assertEquals("Policy must not consume/mutate the stored baseline", savedPrevious, previous)
        assertEquals("Policy must not mutate the fetched snapshot", savedCurrent, current)
    }
}
