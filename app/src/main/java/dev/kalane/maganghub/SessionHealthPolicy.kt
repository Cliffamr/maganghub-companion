package dev.kalane.maganghub

/** Decides when the app must tell the user the official session needs attention. Never claims absence from work. */
internal object SessionHealthPolicy {
    /** Background renewal starts this early so a reminder or the 23.00 send never meets an expired token. */
    const val PROACTIVE_MARGIN_SECONDS = 1_800L
    const val WARN_INTERVAL_MS = 6L * 60L * 60L * 1000L

    enum class Verdict { NONE, HEALTHY, RETRY_LATER, WARN }

    /** Background checking runs only for features that already depend on the session. */
    fun wanted(remindersEnabled: Boolean, reviewEnabled: Boolean, scheduledArmed: Boolean): Boolean =
        remindersEnabled || reviewEnabled || scheduledArmed

    /**
     * [renewed] is the renewal result (true also when no renewal was needed); [tokenExpired] is whether the stored token is
     * past or within the standard one-minute margin afterwards. A failed early attempt on a still-valid token only retries.
     */
    fun verdict(hasSession: Boolean, renewed: Boolean, tokenExpired: Boolean): Verdict = when {
        !hasSession -> Verdict.NONE
        renewed -> Verdict.HEALTHY
        tokenExpired -> Verdict.WARN
        else -> Verdict.RETRY_LATER
    }

    fun shouldPost(lastPostedAt: Long, now: Long): Boolean =
        lastPostedAt <= 0L || now < lastPostedAt || now - lastPostedAt >= WARN_INTERVAL_MS
}
