package dev.kalane.maganghub

import android.content.Context
import java.security.MessageDigest

/**
 * Mentor evaluation and allowance status as fixed-id fingerprints for the review monitor.
 * A failed read reports "unknown" so the store keeps the old baseline instead of alerting later.
 */
object ReviewChanges {
    const val EVALUATION = "evaluation"
    const val ALLOWANCE = "allowance"

    fun read(context: Context, sessionVersion: Long): Changes {
        val evaluation = try {
            EvaluationRepository(context).load(null).takeIf { it.sessionVersion == sessionVersion }?.reports
                ?.map { listOf(it.yearMonth, it.start, it.end, it.statusLabel, it.gradeLabels, it.completion, it.focus, it.feedback).toString() }
        } catch (_: Exception) { null }
        val allowance = try {
            val today = AppState(context).today()
            val repository = AllowanceRepository(context)
            (if (today.isEmpty()) repository.load() else repository.load(today = today)).takeIf { it.sessionVersion == sessionVersion }?.message
        } catch (_: Exception) { null }
        return of(evaluation, allowance)
    }

    data class Changes(val states: Map<String, String>, val notices: Map<String, ReviewNotice>)

    fun of(evaluation: List<String>?, allowanceMessage: String?): Changes = Changes(
        mapOf(
            EVALUATION to (evaluation?.let { change(it.joinToString("\n")) } ?: "unknown"),
            ALLOWANCE to (allowanceMessage?.let { change(it) } ?: "unknown")
        ),
        buildMap {
            put(EVALUATION, ReviewNotice(EVALUATION, "Evaluasi bulanan diperbarui",
                "Mentor mengubah evaluasi bulanan. Buka Perkembangan > Evaluasi untuk detail."))
            if (allowanceMessage != null) put(ALLOWANCE, ReviewNotice(ALLOWANCE, "Status uang saku berubah", allowanceMessage))
        }
    )

    private fun change(value: String): String = "change:" + MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
