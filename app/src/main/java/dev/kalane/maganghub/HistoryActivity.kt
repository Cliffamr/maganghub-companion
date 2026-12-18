package dev.kalane.maganghub

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

class HistoryActivity : ThemedActivity() {
    companion object {
        const val ID_TITLE = 0x2401
        const val ID_STATE = 0x2402
        const val ID_ROWS = 0x2403
        const val ID_LOGIN = 0x2404
        private const val ID_RETRY = 0x2405
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val locale = Locale.forLanguageTag("id-ID")
    private var alive = true
    private var loading = false
    private var requestGeneration = 0
    private var periodIndex: Int? = null
    private var selectedDate: String? = null
    private var displayedVersion: Long? = null
    private var displayedCredentials: SessionVault.Credentials? = null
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
        if (themeRecreationPending) return
        val credentials = SessionVault(this).credentials()
        if (credentials == null) {
            showLogin()
        } else if (!loading || (displayedVersion != null &&
                (displayedVersion != AppState(this).sessionVersion || displayedCredentials != credentials))) {
            if (displayedVersion != AppState(this).sessionVersion || displayedCredentials != credentials) {
                periodIndex = null
                selectedDate = null
            }
            loadHistory(periodIndex)
        }
    }

    override fun onDestroy() {
        alive = false
        requestGeneration++
        displayedCredentials = null
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildUi() {
        // Mono: full-height scroll under a floating liquid glass dock; classic keeps the stacked layout.
        val frame: android.view.ViewGroup = (if (NativeUi.mono) android.widget.FrameLayout(this) else NativeUi.column(this)).apply {
            background = NativeUi.pageBackground()
            fitsSystemWindows = true
        }
        val root = ScrollView(this).apply { isFillViewport = true }
        val body = NativeUi.column(this).apply { setPadding(dp(4), dp(16), dp(4), dp(16)) }
        root.addView(body)
        body.addView(NativeUi.text(this, "Riwayat Kehadiran", NativeUi.TITLE_SIZE, NativeUi.INK, true).apply { id = ID_TITLE; setPadding(dp(12), 0, dp(12), 0) })
        body.addView(NativeUi.text(this, "Lihat catatan kehadiran dan laporan harian Anda.", 14, NativeUi.MUTED).apply {
            setPadding(dp(12), dp(6), dp(12), dp(12))
        })
        calendar = NativeUi.column(this).apply { visibility = View.GONE }
        body.addView(calendar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        stateView = NativeUi.text(this, "Memuat riwayat…", 14, NativeUi.MUTED).apply { id = ID_STATE }
        body.addView(stateView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        loginButton = NativeUi.button(this, "Login resmi", false) {
            startActivity(Intent(this, LoginActivity::class.java))
        }.apply { id = ID_LOGIN; visibility = View.GONE }
        body.addView(loginButton)
        retryButton = NativeUi.button(this, "Coba lagi", false) { loadHistory(periodIndex) }.apply {
            id = ID_RETRY
            visibility = View.GONE
        }
        body.addView(retryButton)
        rows = NativeUi.column(this).apply { id = ID_ROWS; setPadding(dp(12), 0, dp(12), 0) }
        body.addView(rows)
        // Same capsule as the home shell so Riwayat reads as a tab, not a separate screen.
        val nav = NativeUi.navigation(this, "Riwayat") { openTab(it) }
        if (NativeUi.mono) {
            frame.addView(root, android.widget.FrameLayout.LayoutParams(-1, -1))
            frame.addView(NativeUi.glassDock(this, root, nav))
        } else {
            frame.addView(root, LinearLayout.LayoutParams(-1, 0, 1f))
            frame.addView(nav, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(4), dp(16), dp(12)) })
        }
        setContentView(frame)
    }

    private fun openTab(label: String) {
        if (label == "Riwayat") return
        startActivity(Intent(this, MainActivity::class.java).putExtra("page", label)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    @Suppress("DEPRECATION")
    override fun finish() { super.finish(); overridePendingTransition(0, 0) }

    private fun loadHistory(index: Int? = null) {
        if (!alive) return
        val credentials = SessionVault(this).credentials() ?: return showLogin()
        val version = AppState(this).sessionVersion
        val generation = ++requestGeneration
        loading = true
        clearContent()
        stateView.text = "Memuat riwayat dari akun resmi…"
        stateView.setTextColor(NativeUi.MUTED)
        loginButton.visibility = View.GONE
        retryButton.visibility = View.GONE
        executor.execute {
            try {
                SessionRenewal.prepare(applicationContext)
                val renewedCredentials = SessionVault(this).credentials()
                val snapshot = AttendanceRepository(this).historySnapshot(index)
                runOnUiThread {
                    if (!alive || generation != requestGeneration) return@runOnUiThread
                    if (!SessionVault(this).matches(version) || snapshot.sessionVersion != version) {
                        showLogin()
                        return@runOnUiThread
                    }
                    renderHistorySnapshot(snapshot)
                    displayedCredentials = renewedCredentials
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!alive || generation != requestGeneration) return@runOnUiThread
                    if (!SessionVault(this).matches(version)) {
                        showLogin()
                    } else {
                        showUnavailable("Tidak dapat memuat riwayat. Data belum dapat diverifikasi; periksa koneksi atau login resmi.")
                    }
                }
            }
        }
    }

    private fun clearContent() {
        rows.removeAllViews()
        calendar.removeAllViews()
        calendar.visibility = View.GONE
        stateView.visibility = View.VISIBLE
    }

    private fun showLogin() {
        requestGeneration++
        loading = false
        displayedVersion = null
        displayedCredentials = null
        periodIndex = null
        selectedDate = null
        clearContent()
        stateView.text = "Login resmi diperlukan; riwayat belum dapat dimuat."
        stateView.setTextColor(NativeUi.MUTED)
        loginButton.visibility = View.VISIBLE
        retryButton.visibility = View.GONE
    }

    private fun showUnavailable(message: String) {
        loading = false
        clearContent()
        stateView.text = message
        stateView.setTextColor(NativeUi.DANGER)
        loginButton.visibility = View.GONE
        retryButton.visibility = View.VISIBLE
    }

    internal fun renderHistorySnapshot(snapshot: AttendanceHistorySnapshot) {
        if (!alive) return
        requestGeneration++
        loading = false
        if (snapshot.sessionVersion != AppState(this).sessionVersion) {
            showLogin()
            return
        }
        val expected = AttendanceHistoryPolicy.periods(
            snapshot.profile.optString("internship_start_date"), snapshot.profile.optString("internship_end_date")
        )
        val period = snapshot.periods.getOrNull(snapshot.periodIndex)
        val start = period?.start?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val end = period?.end?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val today = runCatching { LocalDate.parse(snapshot.today) }.getOrNull()
        if (period == null || expected.isEmpty() || snapshot.periods != expected || start == null || end == null || today == null) {
            showUnavailable("Periode magang belum dapat diverifikasi dari profil resmi.")
            return
        }
        clearContent()
        periodIndex = snapshot.periodIndex
        displayedVersion = snapshot.sessionVersion
        displayedCredentials = SessionVault(this).credentials()
        selectedDate = selectedDate?.takeIf { it >= period.start && it <= period.end }
            ?: if (today in start..end) snapshot.today else period.start
        stateView.text = ""
        stateView.visibility = View.GONE
        loginButton.visibility = View.GONE
        retryButton.visibility = View.GONE
        calendar.visibility = View.VISIBLE
        calendar.addView(periodSwitcher(snapshot, start, end))
        val panel = NativeUi.card(this).apply { setPadding(0, dp(6), 0, dp(10)) }
        calendar.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val byDate = snapshot.days.associateBy { it.date }
        val offDays = snapshot.profile.optJSONArray("off_days")
        val offDayNames = if (offDays == null) emptySet() else (0 until offDays.length())
            .mapNotNull { offDays.opt(it) as? String }.map { it.trim().uppercase(Locale.ROOT) }.toSet()
        fun status(date: LocalDate): ReportStatus {
            if (date.dayOfWeek.name in offDayNames || date.toString() in snapshot.holidays) return AttendancePresentation.holiday
            val day = byDate[date.toString()]
            return AttendancePresentation.status(day?.status.orEmpty(), day?.approvalStatus.orEmpty(), day?.logState.orEmpty())
        }
        val grid = NativeUi.column(this).apply {
            background = NativeUi.background(NativeUi.SURFACE, 14, this@HistoryActivity, NativeUi.BORDER)
            clipToOutline = true
            setPadding(dp(1), dp(1), dp(1), dp(1))
        }
        panel.addView(grid)
        val header = LinearLayout(this)
        listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min").forEach { label ->
            header.addView(NativeUi.text(this, label, 11, NativeUi.MUTED, true).apply { gravity = Gravity.CENTER; minimumHeight = dp(36) },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        grid.addView(header)
        val offset = start.dayOfWeek.value - 1
        var date: LocalDate = start
        var firstWeek = true
        while (date <= end) {
            grid.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
            val row = LinearLayout(this).apply { isBaselineAligned = false }
            for (column in 0..6) {
                val cell = if ((firstWeek && column < offset) || date > end) {
                    android.widget.Space(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                } else {
                    val day = date
                    date = date.plusDays(1)
                    calendarCell(day, today, status(day), snapshot.sessionVersion) {
                        selectedDate = day.toString()
                        renderHistorySnapshot(snapshot)
                    }
                }
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            grid.addView(row)
            firstWeek = false
        }
        addLegend(panel)
        val selected = LocalDate.parse(selectedDate)
        val selectedStatus = status(selected)
        val holiday = if (selectedStatus.key != "holiday") null else if (selected.toString() in snapshot.holidays) {
            "Hari libur resmi" to "Kalender hari libur resmi"
        } else {
            "Jadwal libur posisi (${selected.format(DateTimeFormatter.ofPattern("EEEE", locale))})" to "Jadwal libur posisi"
        }
        rows.addView(dayRow(selected, selectedStatus, snapshot.sessionVersion, holiday))
    }

    private fun periodSwitcher(snapshot: AttendanceHistorySnapshot, start: LocalDate, end: LocalDate): View {
        val switcher = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = NativeUi.glass(this@HistoryActivity, 16)
            elevation = if (AppTheme.dark) 0f else dp(2).toFloat()
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        fun arrow(previous: Boolean): View {
            val target = snapshot.periodIndex + if (previous) -1 else 1
            return android.widget.FrameLayout(this).apply {
                isEnabled = target in snapshot.periods.indices
                isClickable = isEnabled
                isFocusable = isEnabled
                alpha = if (isEnabled) 1f else 0.35f
                contentDescription = if (previous) "Periode sebelumnya" else "Periode berikutnya"
                NativeUi.interactive(this)
                isFocusable = isEnabled
                addView(NativeUi.icon(this@HistoryActivity, "chevron", NativeUi.INK, 20).apply {
                    if (previous) rotation = 180f
                }, android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                setOnClickListener {
                    if (target in snapshot.periods.indices && currentSession(snapshot.sessionVersion)) {
                        selectedDate = null
                        periodIndex = target
                        loadHistory(target)
                    }
                }
            }
        }
        switcher.addView(arrow(true), LinearLayout.LayoutParams(dp(48), dp(48)))
        val label = NativeUi.column(this)
        label.addView(NativeUi.text(this, "Periode ${snapshot.periodIndex + 1}", 16, NativeUi.INK, true).apply { gravity = Gravity.CENTER })
        val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        label.addView(NativeUi.text(this, "${start.format(formatter)} - ${end.format(formatter)}", 13, NativeUi.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        })
        switcher.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        switcher.addView(arrow(false), LinearLayout.LayoutParams(dp(48), dp(48)))
        return switcher
    }

    private fun calendarCell(date: LocalDate, today: LocalDate, status: ReportStatus, version: Long, selectHoliday: () -> Unit): View {
        val chosen = date.toString() == selectedDate
        val isToday = date == today
        val holiday = status.key == "holiday"
        return NativeUi.column(this).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            isSelected = chosen
            minimumHeight = dp(54)
            setPadding(0, dp(5), 0, dp(5))
            NativeUi.interactive(this, 0)
            background = NativeUi.background(
                if (chosen) NativeUi.BLUE_TINT else if (holiday) NativeUi.PAGE else NativeUi.SURFACE,
                0, this@HistoryActivity, if (chosen) NativeUi.BLUE else null
            )
            val label = date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale))
            contentDescription = "${date}, $label, ${status.label}${if (chosen) ", dipilih" else ""}${if (isToday) ", hari ini" else ""}. ${if (holiday) "Lihat keterangan hari libur." else "Buka detail laporan."}"
            addView(NativeUi.text(this@HistoryActivity, date.dayOfMonth.toString(), 14,
                if (chosen) NativeUi.ON_BLUE else if (date > today && !holiday) NativeUi.MUTED else NativeUi.INK, true).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(28)
                minimumWidth = dp(28)
                // Selected date is the focal point (filled circle); today is a ring so both stay distinguishable.
                if (chosen) background = NativeUi.background(NativeUi.BRAND, 24, this@HistoryActivity)
                else if (isToday) background = NativeUi.background(Color.TRANSPARENT, 24, this@HistoryActivity, NativeUi.BRAND)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(-2, -2))
            addView(StatusMark(this@HistoryActivity, status), LinearLayout.LayoutParams(dp(14), dp(14)).apply { topMargin = dp(3) })
            setOnClickListener {
                if (currentSession(version)) {
                    selectedDate = date.toString()
                    if (holiday) selectHoliday() else openDate(date.toString())
                }
            }
        }
    }

    private fun addLegend(panel: LinearLayout) {
        val action = AttendancePresentation.revision.copy(label = "Perlu Tindakan Anda")
        val waiting = AttendancePresentation.pending.copy(label = "Menunggu Tindakan Mentor")
        val groups = listOf(
            listOf(AttendancePresentation.approved, AttendancePresentation.approvedLeave, AttendancePresentation.absent),
            listOf(AttendancePresentation.rejected, action),
            listOf(waiting, AttendancePresentation.empty),
            listOf(AttendancePresentation.holiday)
        )
        groups.forEach { group ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            group.forEachIndexed { index, status ->
                val item = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                item.addView(StatusMark(this, status), LinearLayout.LayoutParams(dp(10), dp(12)).apply { rightMargin = dp(5) })
                item.addView(NativeUi.text(this, status.label, 12, NativeUi.INK), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(item, LinearLayout.LayoutParams(0, -2, status.label.length.toFloat()).apply {
                    if (index < group.lastIndex) rightMargin = dp(10)
                })
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); leftMargin = dp(8); rightMargin = dp(8) })
        }
    }

    private fun dayRow(date: LocalDate, status: ReportStatus, version: Long, holiday: Pair<String, String>? = null): View = NativeUi.card(this).apply {
        if (holiday == null) {
            isClickable = true
            isFocusable = true
            contentDescription = "$date, ${status.label}. Buka detail laporan."
            NativeUi.interactive(this, 16)
            setOnClickListener { if (currentSession(version)) openDate(date.toString()) }
        }
        val pattern = if (holiday == null) "EEEE, d MMMM yyyy" else "d MMMM yyyy"
        addView(NativeUi.text(this@HistoryActivity, date.format(DateTimeFormatter.ofPattern(pattern, locale)), 18, NativeUi.INK, true))
        addView(NativeUi.text(this@HistoryActivity, status.label, 13, NativeUi.statusColor(status), true).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            // Light tint of the status color keeps the label readable while reading as a status pill.
            background = NativeUi.background((NativeUi.statusColor(status) and 0x00FFFFFF) or 0x1A000000, 99, this@HistoryActivity, NativeUi.statusColor(status))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        if (holiday == null) {
            addView(NativeUi.text(this@HistoryActivity, "Buka detail", 14, NativeUi.BLUE, true).apply { setPadding(0, dp(12), 0, 0) })
        } else {
            for ((label, value) in listOf("Hari libur" to holiday.first, "Sumber" to holiday.second,
                "Pengisian" to "Kehadiran dan laporan harian tidak perlu diisi.")) {
                addView(NativeUi.text(this@HistoryActivity, label, 13, NativeUi.MUTED).apply { setPadding(0, dp(18), 0, dp(4)) })
                addView(NativeUi.text(this@HistoryActivity, value, 15, NativeUi.INK))
            }
        }
    }

    private fun currentSession(version: Long): Boolean {
        if (SessionVault(this).matches(version, displayedCredentials)) return true
        showLogin()
        return false
    }

    private fun openDate(date: String) {
        // Opening an empty cell never grants write permission; the repository rechecks the exact date.
        startActivity(Intent(this, AttendanceActivity::class.java).putExtra(AttendanceActivity.EXTRA_DATE, date))
    }

    /** Compatibility hook for offline instrumentation fixtures only; production always loads real periods. */
    internal fun renderHistory(items: List<AttendanceDay>) {
        val first = items.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.minOrNull()
        if (first == null) {
            requestGeneration++
            loading = false
            clearContent()
            stateView.text = "Belum ada catatan pada data pengujian."
            return
        }
        val month = YearMonth.from(first)
        val period = AttendancePeriod(month.atDay(1).toString(), month.atEndOfMonth().toString())
        val profile = JSONObject().put("internship_start_date", period.start).put("internship_end_date", period.end)
        selectedDate = first.toString()
        renderHistorySnapshot(AttendanceHistorySnapshot(listOf(period), 0, profile, first.toString(), items, emptySet(), AppState(this).sessionVersion))
    }

    private fun dp(value: Int) = NativeUi.dp(this, value)

    private class StatusMark(context: Context, private val status: ReportStatus) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = NativeUi.statusColor(status)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 2f
        }
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.save()
            canvas.scale(width / 16f, height / 16f)
            paint.style = Paint.Style.FILL
            fun shape(vararg points: Float) {
                val path = Path().apply {
                    moveTo(points[0], points[1])
                    for (index in 2 until points.size step 2) lineTo(points[index], points[index + 1])
                }
                canvas.drawPath(path, paint)
            }
            when (status.marker) {
                "check" -> { paint.style = Paint.Style.STROKE; shape(3f, 8f, 6f, 11f, 13f, 4f) }
                "minus" -> canvas.drawRoundRect(3f, 7f, 13f, 9f, 1f, 1f, paint)
                "circle" -> canvas.drawCircle(8f, 8f, 5f, paint)
                "cross" -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(4f, 4f, 12f, 12f, paint)
                    canvas.drawLine(12f, 4f, 4f, 12f, paint)
                }
                "triangle" -> shape(8f, 2f, 14f, 13f, 2f, 13f, 8f, 2f)
                "diamond" -> shape(8f, 2f, 14f, 8f, 8f, 14f, 2f, 8f, 8f, 2f)
                "square" -> canvas.drawRoundRect(3f, 3f, 13f, 13f, 1.5f, 1.5f, paint)
                else -> { paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; canvas.drawCircle(8f, 8f, 4f, paint) }
            }
            canvas.restore()
        }
    }
}
