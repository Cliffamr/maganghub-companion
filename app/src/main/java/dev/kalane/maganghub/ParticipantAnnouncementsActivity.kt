package dev.kalane.maganghub

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView

class ParticipantAnnouncementsActivity : ParticipantScreenActivity() {
    override val screenTitle = "Pengumuman"
    private var account = ""
    private var version = -1L
    private var entries = emptyList<Pair<View, ParticipantAnnouncement>>()
    private var notices = emptyList<ParticipantAnnouncement>()
    private var count: TextView? = null
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { markVisible() }
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { markVisible() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        body.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        body.viewTreeObserver.addOnScrollChangedListener(scrollListener)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) body.post { markVisible() }
    }
    override fun onDestroy() {
        body.viewTreeObserver.takeIf { it.isAlive }?.let {
            it.removeOnGlobalLayoutListener(layoutListener)
            it.removeOnScrollChangedListener(scrollListener)
        }
        super.onDestroy()
    }
    override fun reload() = loadData({ ParticipantAnnouncementsRepository(this).loadAccount() }) {
        version = it.sessionVersion
        renderAccountAnnouncements(it.accountId, it.announcements)
    }

    internal fun renderAnnouncements(rows: List<ParticipantAnnouncement>) = renderAccountAnnouncements("", rows)

    internal fun renderAccountAnnouncements(accountId: String, rows: List<ParticipantAnnouncement>) {
        account = accountId
        version = AppState(this).sessionVersion
        entries = emptyList()
        notices = rows
        heading()
        if (rows.isEmpty()) { message("Belum ada pengumuman untuk akun Anda."); return }
        count = NativeUi.text(this, "", 14, NativeUi.MUTED).also { body.addView(it); body.addView(NativeUi.space(this, 14)) }
        val state = ParticipantViewState(this)
        entries = rows.map { notice ->
            val card = card(notice.title.ifBlank { "Pengumuman" }, notice.body)
            val label = when (notice.type.uppercase(java.util.Locale.ROOT)) {
                "ERROR" -> "Penting"
                "WARNING" -> "Peringatan"
                else -> "Informasi"
            }
            card.addView(NativeUi.text(this, label, 13,
                if (label == "Penting") NativeUi.DANGER else NativeUi.BLUE, true), 0)
            if (account.isNotEmpty() && !state.announcementRead(account, notice)) {
                card.addView(NativeUi.text(this, "Baru", 12, NativeUi.BLUE, true).apply { tag = "unread" }, 1)
            }
            card to notice
        }
        updateCount(state)
        body.post { markVisible() }
    }

    private fun updateCount(state: ParticipantViewState) {
        val unread = notices.count { account.isEmpty() || !state.announcementRead(account, it) }
        count?.text = "${notices.size} pengumuman · $unread belum dibaca"
    }
    private fun markVisible() {
        if (account.isEmpty() || isFinishing || isDestroyed || version != AppState(this).sessionVersion || !hasWindowFocus()) return
        val state = ParticipantViewState(this)
        var changed = false
        for ((view, notice) in entries) {
            if (state.announcementRead(account, notice) || !view.isShown || view.width == 0 || view.height == 0) continue
            val rect = Rect()
            if (view.getGlobalVisibleRect(rect) && rect.width().toLong() * rect.height() * 2 >= view.width.toLong() * view.height) {
                state.markAnnouncementRead(account, notice)
                view.findViewWithTag<View>("unread")?.visibility = View.GONE
                changed = true
            }
        }
        if (changed) updateCount(state)
    }
}
