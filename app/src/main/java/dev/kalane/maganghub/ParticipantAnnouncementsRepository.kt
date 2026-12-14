package dev.kalane.maganghub

import android.content.Context

/** Announcements are delivered by the own-user endpoint, not the operator management list. */
data class ParticipantAnnouncement(val id: String, val title: String, val body: String, val type: String)
data class ParticipantAnnouncementSnapshot(val accountId: String, val sessionVersion: Long, val announcements: List<ParticipantAnnouncement>)

class ParticipantAnnouncementsRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(): List<ParticipantAnnouncement> = loadAccount().announcements

    fun loadAccount(): ParticipantAnnouncementSnapshot {
        val api = ParticipantApi(context, transport)
        api.profile
        val seen = mutableSetOf<String>()
        val result = api.list("/users/announcements").mapNotNull { row ->
            val id = when (val raw = row.opt("id")) {
                is String -> raw
                is Number -> runCatching { raw.toString().toBigDecimal().toBigIntegerExact().toString() }.getOrElse { api.invalid() }
                else -> api.invalid()
            }
            if (id.isBlank() || id.length > 256 || !seen.add(id)) api.invalid()
            val title = api.string(row, "title")
            val body = api.string(row, "content")
            val type = api.string(row, "type")
            val enabled = row.opt("enabled") as? Boolean ?: api.invalid()
            if (enabled) ParticipantAnnouncement(id, OfficialText.plain(title), OfficialText.plain(body), type) else null
        }
        api.guard()
        return ParticipantAnnouncementSnapshot(api.participantId, api.sessionVersion, result)
    }
}
