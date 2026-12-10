package dev.kalane.maganghub

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.Executors

class HistoryActivity : Activity() {
    companion object {
        const val ID_TITLE = 0x2401
        const val ID_STATE = 0x2402
        const val ID_ROWS = 0x2403
        const val ID_LOGIN = 0x2404
        private const val ID_RETRY = 0x2405
    }

    private val executor = Executors.newSingleThreadExecutor()
    private var alive = true
    private var loading = false
    private lateinit var stateView: TextView
    private lateinit var rows: LinearLayout
    private lateinit var calendar: LinearLayout
    private lateinit var loginButton: Button
    private lateinit var retryButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        loadHistory()
    }

    override fun onResume() {
        super.onResume()
        if (!loading && SessionVault(this).hasSession() && rows.childCount == 0) loadHistory()
    }

    override fun onDestroy() {
        alive = false
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildUi() {
        val root = ScrollView(this).apply {
            setBackgroundColor(NativeUi.PAGE)
            isFillViewport = true
            fitsSystemWindows = true
        }
        val body = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@HistoryActivity, 12), NativeUi.dp(this@HistoryActivity, 22), NativeUi.dp(this@HistoryActivity, 12), NativeUi.dp(this@HistoryActivity, 24))
        }
        root.addView(body)
        body.addView(NativeUi.text(this, "Riwayat Kehadiran", 30, NativeUi.INK, true).apply { id = ID_TITLE })
        body.addView(NativeUi.text(this, "Lihat catatan kehadiran dan laporan harian bulan berjalan.", 16, NativeUi.MUTED).apply { setPadding(0, NativeUi.dp(this@HistoryActivity, 8), 0, NativeUi.dp(this@HistoryActivity, 18)) })

        calendar = NativeUi.card(this).apply {
            visibility = View.GONE
            setPadding(NativeUi.dp(this@HistoryActivity, 14), NativeUi.dp(this@HistoryActivity, 14), NativeUi.dp(this@HistoryActivity, 14), NativeUi.dp(this@HistoryActivity, 14))
        }
        body.addView(calendar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = NativeUi.dp(this@HistoryActivity, 14) })

        stateView = NativeUi.text(this, "Memuat riwayat…", 14, NativeUi.MUTED).apply { id = ID_STATE }
        body.addView(stateView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = NativeUi.dp(this@HistoryActivity, 10) })
        loginButton = NativeUi.button(this, "Login resmi", false) { startActivity(Intent(this, LoginActivity::class.java)) }.apply { id = ID_LOGIN; visibility = View.GONE }
        body.addView(loginButton)
        retryButton = NativeUi.button(this, "Coba lagi", false) { loadHistory() }.apply { id = ID_RETRY; visibility = View.GONE }
        body.addView(retryButton)

        rows = NativeUi.column(this).apply { id = ID_ROWS }
        body.addView(rows)
        setContentView(root)
    }

    private fun loadHistory() {
        if (!alive || loading) return
        if (!SessionVault(this).hasSession()) {
            loading = false
            rows.removeAllViews()
            stateView.text = "Login resmi diperlukan; riwayat belum dapat dimuat."
            stateView.setTextColor(NativeUi.MUTED)
            loginButton.visibility = View.VISIBLE
            retryButton.visibility = View.GONE
            return
        }
        loading = true
        rows.removeAllViews()
        calendar.visibility = View.GONE
        stateView.text = "Memuat riwayat dari akun resmi…"
        stateView.setTextColor(NativeUi.MUTED)
        loginButton.visibility = View.GONE
        retryButton.visibility = View.GONE
        executor.execute {
            try {
                val result = AttendanceRepository(this).history()
                if (!alive) return@execute
                runOnUiThread { showHistory(result) }
            } catch (_: Exception) {
                if (!alive) return@execute
                runOnUiThread {
                    loading = false
                    stateView.text = "Tidak dapat memuat riwayat. Periksa koneksi atau login resmi."
                    stateView.setTextColor(NativeUi.DANGER)
                    retryButton.visibility = View.VISIBLE
                }
            }
        }
    }

    internal fun renderHistory(items: List<AttendanceDay>) = showHistory(items)

    private fun showHistory(items: List<AttendanceDay>) {
        if (!alive) return
        loading = false
        rows.removeAllViews()
        calendar.removeAllViews()
        if (items.isEmpty()) {
            stateView.text = "Belum ada catatan pada bulan berjalan."
            stateView.setTextColor(NativeUi.MUTED)
            calendar.visibility = View.GONE
            return
        }
        stateView.text = "${items.size} catatan dari akun resmi kamu"
        stateView.setTextColor(NativeUi.MUTED)
        renderCalendar(items)
        items.forEach { day -> rows.addView(dayRow(day)) }
    }

    private fun renderCalendar(items: List<AttendanceDay>) {
        val dated = items.mapNotNull { item ->
            try { LocalDate.parse(item.date) to item } catch (_: Exception) { null }
        }
        val first = dated.minByOrNull { it.first }?.first ?: return
        val month = YearMonth.from(first)
        val byDate = dated.associate { it.first to it.second }
        calendar.visibility = View.VISIBLE
        calendar.addView(NativeUi.text(this, month.atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.forLanguageTag("id-ID"))), 18, NativeUi.INK, true).apply { gravity = Gravity.CENTER })
        calendar.addView(NativeUi.text(this, "Catatan kehadiran dari akun resmi kamu", 14, NativeUi.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(this@HistoryActivity, 4), 0, NativeUi.dp(this@HistoryActivity, 12))
        })
        val weekdays = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
        val header = LinearLayout(this)
        weekdays.forEach { day ->
            header.addView(NativeUi.text(this, day, 13, NativeUi.MUTED, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, NativeUi.dp(this@HistoryActivity, 36), 1f))
        }
        calendar.addView(header)
        val offset = month.atDay(1).dayOfWeek.value - DayOfWeek.MONDAY.value
        val cells = offset + month.lengthOfMonth()
        val weekCount = (cells + 6) / 7
        for (week in 0 until weekCount) {
            val row = LinearLayout(this)
            for (column in 0..6) {
                val dayNumber = week * 7 + column - offset + 1
                val cell = NativeUi.column(this).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
                if (dayNumber in 1..month.lengthOfMonth()) {
                    val date = month.atDay(dayNumber)
                    val record = byDate[date]
                    val number = NativeUi.text(this, dayNumber.toString(), 14, if (record == null) NativeUi.MUTED else statusColor(record.status), true).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, NativeUi.dp(this@HistoryActivity, 5), 0, 0)
                    }
                    cell.addView(number, LinearLayout.LayoutParams(-1, NativeUi.dp(this@HistoryActivity, 27)))
                    val marker = View(this).apply {
                        background = NativeUi.background(record?.let { statusColor(it.status) } ?: NativeUi.BORDER, 6, this@HistoryActivity)
                    }
                    cell.addView(marker, LinearLayout.LayoutParams(NativeUi.dp(this@HistoryActivity, 8), NativeUi.dp(this@HistoryActivity, 8)).apply { topMargin = NativeUi.dp(this@HistoryActivity, 5) })
                    cell.setOnClickListener {
                        startActivity(Intent(this, AttendanceActivity::class.java).putExtra(AttendanceActivity.EXTRA_DATE, date.toString()))
                    }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, NativeUi.dp(this@HistoryActivity, 54), 1f))
            }
            row.setBackgroundColor(NativeUi.PAGE)
            calendar.addView(row)
        }
    }

    private fun openDay(day: AttendanceDay) {
        startActivity(Intent(this, AttendanceActivity::class.java).putExtra(AttendanceActivity.EXTRA_DATE, day.date))
    }

    private fun statusColor(status: String): Int = when (status.uppercase()) {
        "PRESENT", "HADIR", "APPROVED", "DISETUJUI" -> NativeUi.GREEN
        "ON_LEAVE", "IZIN", "LEAVE" -> NativeUi.BLUE
        "ABSENT", "TIDAK_HADIR", "REJECTED", "DITOLAK" -> NativeUi.DANGER
        else -> NativeUi.MUTED
    }

    private fun dayRow(day: AttendanceDay): View {
        val card = NativeUi.card(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { openDay(day) }
            contentDescription = "${day.date}, ${statusLabel(day.status)}. Buka detail laporan."
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val date = NativeUi.text(this, day.date, 18, NativeUi.INK, true)
        header.addView(date, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(statusBadge(day.status))
        card.addView(header)
        val state = day.logState.trim().ifBlank { "Status laporan belum tersedia" }
        card.addView(NativeUi.text(this, state, 14, NativeUi.MUTED).apply { setPadding(0, NativeUi.dp(this@HistoryActivity, 8), 0, 0) })
        val note = day.note.trim()
        if (note.isNotEmpty()) {
            card.addView(NativeUi.text(this, note, 14, NativeUi.INK).apply { setPadding(0, NativeUi.dp(this@HistoryActivity, 5), 0, 0) })
        }
        card.addView(NativeUi.text(this, "Buka detail", 14, NativeUi.BLUE, true).apply { setPadding(0, NativeUi.dp(this@HistoryActivity, 10), 0, 0) })
        card.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = NativeUi.dp(this@HistoryActivity, 10) }
        return card
    }

    private fun statusBadge(status: String): TextView {
        val text = statusLabel(status)
        val color = when (status.uppercase()) {
            "PRESENT", "HADIR", "APPROVED", "DISETUJUI" -> NativeUi.GREEN
            "ON_LEAVE", "IZIN", "LEAVE" -> NativeUi.BLUE
            "ABSENT", "TIDAK_HADIR", "REJECTED", "DITOLAK" -> NativeUi.DANGER
            else -> NativeUi.MUTED
        }
        return NativeUi.text(this, text, 14, color, true).apply {
            setPadding(NativeUi.dp(this@HistoryActivity, 10), NativeUi.dp(this@HistoryActivity, 7), NativeUi.dp(this@HistoryActivity, 10), NativeUi.dp(this@HistoryActivity, 7))
            background = NativeUi.background(NativeUi.SURFACE, 10, this@HistoryActivity, color)
            minHeight = NativeUi.dp(this@HistoryActivity, 38)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
    }

    private fun statusLabel(value: String): String = when (value.uppercase()) {
        "PRESENT", "HADIR" -> "Hadir"
        "ON_LEAVE", "IZIN", "LEAVE" -> "Izin"
        "ABSENT", "TIDAK_HADIR" -> "Tidak hadir"
        "APPROVED", "DISETUJUI" -> "Disetujui"
        "REJECTED", "DITOLAK" -> "Ditolak"
        else -> value.ifBlank { "Belum diisi" }
    }
}
