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
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return RemoteViews(context.packageName, R.layout.widget_status).apply {
                setTextViewText(R.id.widget_title, line.title)
                setTextColor(R.id.widget_title, WidgetPresentation.color(line.tone))
                setTextViewText(R.id.widget_detail, line.detail)
                setContentDescription(R.id.widget_root, "Laporan hari ini: ${line.title}. ${line.detail}. Buka aplikasi.")
                setOnClickPendingIntent(R.id.widget_root, open)
            }
        }
    }
}

/** Widget copy; Android-free so it is unit tested. Light card colours keep >= 4.5:1 on white. */
object WidgetPresentation {
    data class Line(val title: String, val detail: String, val tone: String)

    fun of(status: String, checkedAt: String?, zone: String): Line {
        val checked = checkedAt?.let { "diperiksa $it" }
        fun join(vararg parts: String?) = parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
        return when (status) {
            "complete" -> Line("Sudah diisi", join("Kehadiran tercatat", checked), "success")
            "pending" -> Line("Belum diisi", join("Batas 23.59 $zone".trim(), checked), "info")
            "off_day" -> Line("Hari libur", join("Tidak perlu mengisi", checked), "neutral")
            "signed_out" -> Line("Belum login", "Buka aplikasi untuk login resmi", "warning")
            else -> Line("Belum dapat diperiksa", "Buka aplikasi untuk memuat ulang", "warning")
        }
    }

    fun zoneLabel(value: String) = when (value) { "Asia/Jakarta" -> "WIB"; "Asia/Makassar" -> "WITA"; "Asia/Jayapura" -> "WIT"; else -> value }

    fun color(tone: String): Int = when (tone) {
        "success" -> 0xFF15803D.toInt()
        "info" -> 0xFF0759D8.toInt()
        "warning" -> 0xFFB44B0B.toInt()
        else -> 0xFF101828.toInt()
    }
}
