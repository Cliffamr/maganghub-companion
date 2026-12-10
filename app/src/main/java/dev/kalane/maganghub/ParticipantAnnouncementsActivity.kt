package dev.kalane.maganghub

class ParticipantAnnouncementsActivity : ParticipantScreenActivity() {
    override val screenTitle = "Pengumuman"
    override fun reload() = loadData({ ParticipantAnnouncementsRepository(this).load() }, ::renderAnnouncements)

    internal fun renderAnnouncements(rows: List<ParticipantAnnouncement>) {
        heading()
        if (rows.isEmpty()) message("Belum ada pengumuman untuk akun Anda.")
        rows.forEach { card(it.title.ifBlank { "Pengumuman" }, it.body) }
    }
}
