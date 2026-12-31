package dev.kalane.maganghub

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Home-screen widget: today's report status from the last official check, never a guess. Tap opens the app. */
class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, views(context))

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, StatusWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        internal fun views(context: Context): RemoteViews {
            val state = AppState(context)
            val signedIn = SessionVault(context).hasSession()
            val status = if (signedIn) state.evaluate().optString("status") else "signed_out"
            val checked = state.lastCheckedAt.takeIf { signedIn && it > 0 }?.let {
                runCatching { Instant.ofEpochMilli(it).atZone(state.zone()).format(DateTimeFormatter.ofPattern("HH.mm")) }.getOrNull()
            }
            val line = WidgetPresentation.of(status, checked, WidgetPresentation.zoneLabel(state.zoneId))
            val today = state.today()
            val auto = if (!signedIn || today.isEmpty()) null else WidgetPresentation.autoToday(context, today, status)
            val date = WidgetPresentation.dateLabel(today)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val clear = state.widgetClear
            return RemoteViews(context.packageName, if (clear) R.layout.widget_status_clear else R.layout.widget_status).apply {
                setTextViewText(R.id.widget_title, line.title)
                // Follows the "Monokrom" style; the transparent widget keeps its own look.
                if (!clear && AppTheme.style(context) == "mono") setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_background_mono)
                // The round badge carries the status colour; the title stays white in both styles.
                val badge = WidgetPresentation.badge(line.tone)
                setTextViewText(R.id.widget_badge, badge.glyph)
                setTextColor(R.id.widget_badge, badge.color)
                setInt(R.id.widget_badge, "setBackgroundResource", when (line.tone) {
                    "success" -> R.drawable.widget_badge_success
                    "info" -> R.drawable.widget_badge_info
                    "warning" -> R.drawable.widget_badge_warning
                    else -> R.drawable.widget_badge_neutral
                })
                setTextViewText(R.id.widget_detail, line.detail)
                setTextViewText(R.id.widget_date, date.ifEmpty { "Laporan hari ini" }.uppercase(java.util.Locale.forLanguageTag("id-ID")))
                setTextViewText(R.id.widget_auto, auto.orEmpty())
                setViewVisibility(R.id.widget_auto, if (auto == null) android.view.View.GONE else android.view.View.VISIBLE)
                setTextViewText(R.id.widget_reminder, WidgetPresentation.reminderLine(state.enabled, state.startMinute, state.endMinute, state.reminderSlots))
                setContentDescription(R.id.widget_root, "Laporan hari ini: ${line.title}. ${line.detail}. Buka aplikasi.")
                setOnClickPendingIntent(R.id.widget_root, open)
            }
        }
    }
}

/** Widget copy; Android-free so it is unit tested. Badge glyph colours keep >= 4.5:1 on their dark tints. */
object WidgetPresentation {
    data class Line(val title: String, val detail: String, val tone: String)
    data class Badge(val glyph: String, val color: Int)

    fun of(status: String, checkedAt: String?, zone: String): Line {
        val checked = checkedAt
        fun join(vararg parts: String?) = parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
        return when (status) {
            "complete" -> Line("Sudah diisi", join("Kehadiran tercatat", checked), "success")
            "pending" -> Line("Belum diisi", join("Batas 23.59 $zone".trim(), checked), "info")
            "off_day" -> Line("Hari libur", join("Tidak perlu mengisi", checked), "neutral")
            "signed_out" -> Line("Belum login", "Buka aplikasi untuk login resmi", "warning")
            else -> Line("Belum dapat diperiksa", "Buka aplikasi untuk memuat ulang", "warning")
        }
    }

    private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.forLanguageTag("id-ID"))

    /** Server-clock date as "Sel, 15 Des"; empty when the clock is not synced. */
    fun dateLabel(today: String): String = runCatching { java.time.LocalDate.parse(today).format(dayFormat) }.getOrDefault("")

    /** Today's scheduled send; null when none. Failure text is app-authored, never report content. */
    fun autoLine(state: String, sendMinute: Int, message: String): String? {
        val outcome = when (state) {
            "ARMED" -> "terjadwal"
            "CLAIMED" -> "sedang dikirim"
            "SENT" -> "terkirim"
            "FAILED", "UNCERTAIN" -> message.trim().ifEmpty { "periksa aplikasi" }.let { "gagal: $it" }
            "SKIPPED" -> "dilewati"
            "CANCELLED" -> "dibatalkan"
            else -> return null
        }
        return "Kirim ${AutoSubmitPolicy.timeLabel(sendMinute)} · $outcome"
    }

    /** Shared by the widget and the home page: today's send, or a report that needs approval or a permission first. */
    fun autoToday(context: Context, today: String, status: String): String? = runCatching {
        val store = AutoSubmitStore(context)
        val plan = store.scheduled()?.takeIf { it.date == today }
        val reports = store.dated()
        if (status == "pending" && DatedReportPolicy.awaitingApproval(reports, plan, AppState(context).serverClock(), AutoSubmitTime(context).get()))
            "Laporan hari ini perlu disetujui"
        else {
            // Approved beforehand, and not set for sending yet.
            val waiting = reports.firstOrNull { it.date == today && it.approved }?.takeIf { status == "pending" && plan?.state !in setOf("ARMED", "CLAIMED") }
            when {
                waiting == null -> plan?.let { autoLine(it.state, it.sendMinute, it.message) }
                waiting.leaveReason != null || AutoSubmitScheduler.backgroundLocationAllowed(context) -> autoLine("ARMED", waiting.sendMinute!!, "")
                else -> "Kirim otomatis perlu izin lokasi"
            }
        }
    }.getOrNull()

    fun reminderLine(enabled: Boolean, start: Int, end: Int, slots: List<Int> = emptyList()): String = when {
        !enabled -> "Pengingat mati"
        slots.isNotEmpty() -> "Pengingat ${slots.joinToString(" · ") { AutoSubmitPolicy.timeLabel(it) }}"
        else -> "Pengingat aktif ${AutoSubmitPolicy.timeLabel(start)}–${AutoSubmitPolicy.timeLabel(end)}"
    }

    fun zoneLabel(value: String) = when (value) { "Asia/Jakarta" -> "WIB"; "Asia/Makassar" -> "WITA"; "Asia/Jayapura" -> "WIT"; else -> value }

    fun badge(tone: String): Badge = when (tone) {
        "success" -> Badge("✓", 0xFF72D9A1.toInt())
        "info" -> Badge("•", 0xFF8AB8FF.toInt())
        "warning" -> Badge("!", 0xFFFFD18A.toInt())
        else -> Badge("–", 0xFFFFFFFF.toInt())
    }
}
