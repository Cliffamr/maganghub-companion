package dev.kalane.maganghub

/** Pure snapshot diff; persistence and successful-delivery tracking belong to the store. */
object ReviewNotificationPolicy {
    private val finalStatuses = setOf("approved", "approvedLeave", "revision", "rejected")

    fun events(previous: Map<String, String>?, current: Map<String, String>): List<String> {
        if (previous == null) return emptyList()
        return current.filter { (id, status) ->
            previous[id] != status && (status in finalStatuses ||
                (status.startsWith("announcement:") && status.removePrefix("announcement:").isNotBlank()) ||
                // A tracked status (evaluation, allowance) alerts on change, never on its first appearance.
                (status.startsWith("change:") && previous.containsKey(id)))
        }.keys.toList()
    }
}
