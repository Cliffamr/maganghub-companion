package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import java.security.MessageDigest

/** Local display preferences only; no credentials, report text or raw account IDs persisted. */
internal class ParticipantViewState(context: Context) {
    private val prefs = context.getSharedPreferences("participant_view_state", Context.MODE_PRIVATE)
    private fun digest(vararg values: Any) = MessageDigest.getInstance("SHA-256")
        .digest(JSONArray(values.toList()).toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun key(account: String, kind: String, id: String) = digest(account, kind, id)
    private fun fingerprint(warning: ParticipantWarning) = digest(warning.id, warning.start, warning.end, warning.absentDays)
    private fun fingerprint(notice: ParticipantAnnouncement) = digest(notice.title, notice.body, notice.type)

    fun warningDismissed(account: String, warning: ParticipantWarning) =
        prefs.getString(key(account, "warning", warning.rule), null) == fingerprint(warning)
    fun dismissWarning(account: String, warning: ParticipantWarning) {
        prefs.edit().putString(key(account, "warning", warning.rule), fingerprint(warning)).apply()
    }
    fun announcementRead(account: String, notice: ParticipantAnnouncement) =
        prefs.getString(key(account, "announcement", notice.id), null) == fingerprint(notice)
    fun markAnnouncementRead(account: String, notice: ParticipantAnnouncement) {
        prefs.edit().putString(key(account, "announcement", notice.id), fingerprint(notice)).apply()
    }
}
