package dev.kalane.maganghub

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

object RustCore {
    init { System.loadLibrary("maganghub_core") }
    external fun evaluate(input: String): String
}

/** Native views follow the official participant dashboard's CSS and public manual screenshots. */
class MainActivity : ThemedActivity(), SharedPreferences.OnSharedPreferenceChangeListener {
    companion object {
        const val STATUS_ID = 0x1001
        const val PRESENCE_ID = 0x1002
        const val ENABLED_ID = 0x1003
        private const val REQUEST_ONBOARDING = 31
        private const val REQUEST_ONBOARDING_BACKGROUND = 32
        /** Tests set this: other suites grant the real permissions earlier, which would hide the guide. */
        internal var onboardingMissingForTest: List<String>? = null
    }
    private lateinit var state: AppState
    private lateinit var content: LinearLayout
    private lateinit var navigation: LinearLayout
    /** Server clock in the "Hari Ini" header; null on the other tabs. */
    private var clockView: TextView? = null
    /** State line of the automatic sending menu; null where that menu is not shown. */
    private var autoView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val locale = Locale.forLanguageTag("id-ID")
    private var page = "Beranda"
    private var profile: JSONObject? = null
    private var profileVersion = -1L
    private var accountGeneration = -1L
    private var accountError = ""
    private var summary: AttendanceSummary? = null
    private var summaryVersion = -1L
    private var summaryLoading = false
    private var summaryError = ""
    private var photo: android.graphics.Bitmap? = null
    private var photoKey = ""
    private var participantHome: ParticipantHome? = null
    private var loading = false
    /** This refresh has delivered today's status; warnings and counts may still be on their way. */
    private var statusReady = false
    /** The last refresh was refused rather than interrupted, so nothing remembered may be shown as valid. */
    private var accountRejected = false
    private var statusCheckedAt = 0L
    private var rebuilding = false
    private var statusView: TextView? = null
    private var supportView: TextView? = null
    private var checkedView: TextView? = null
    private var dayView: TextView? = null
    private var deadlineView: TextView? = null
    private var primaryButton: android.widget.Button? = null
    private var illustration: LinearLayout? = null
    private val tick = object : Runnable {
        override fun run() { refreshStatus(); handler.postDelayed(this, 1000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("review_session_version") && intent.getLongExtra("review_session_version", -1L) != AppState(this).sessionVersion) {
            finish()
            return
        }
        state = AppState(this)
        accountGeneration = state.sessionVersion
        page = savedInstanceState?.getString("page") ?: tab(intent) ?: "Beranda"
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        content = NativeUi.column(this).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        scroll.addView(content)
        navigation = LinearLayout(this)
        val root = NativeUi.tabbedPage(this, scroll, navigation)
        setContentView(root)
        render()
        if (savedInstanceState == null) shortcut(intent)
        if (savedInstanceState == null) maybeOnboardPermissions()
    }

    /** The open first-launch guide dialog, read by instrumentation tests. */
    internal var onboardingDialog: AlertDialog? = null

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    private fun onboardingMissing() = onboardingMissingForTest ?: PermissionOnboarding.missing(Build.VERSION.SDK_INT, ::granted, ReminderScheduler(this).exactAlarmAllowed())

    /** First launch: one guided pass over every permission, in the order Android allows. Shown once; each screen still asks later. */
    private fun maybeOnboardPermissions() {
        if (PermissionOnboarding.done(this)) return
        val missing = onboardingMissing()
        if (missing.isEmpty()) { PermissionOnboarding.markDone(this); return }
        onboardingDialog = AlertDialog.Builder(this)
            .setTitle("Izin aplikasi")
            .setMessage("Agar pengingat, presensi dan kirim otomatis berjalan, izinkan:\n\n" + missing.joinToString("\n") { "• $it" } +
                "\n\nSemua bisa diubah nanti di Pengaturan Android. Lokasi hanya dibaca saat presensi atau kirim otomatis.")
            .setCancelable(false)
            .setNegativeButton("Nanti") { _, _ -> PermissionOnboarding.markDone(this) }
            .setPositiveButton("Izinkan") { _, _ ->
                PermissionOnboarding.markDone(this)
                val request = buildList {
                    if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
                    if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) { add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION) }
                }
                if (request.isEmpty()) onboardBackground() else requestPermissions(request.toTypedArray(), REQUEST_ONBOARDING)
            }.show()
    }

    private fun onboardBackground() {
        if (Build.VERSION.SDK_INT < 29 || !granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) { onboardExactAlarm(); return }
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi sepanjang waktu")
            .setMessage("Untuk kirim otomatis, pilih \"Izinkan sepanjang waktu\" di layar berikut. Tanpa izin ini, presensi manual tetap bisa dipakai.")
            .setCancelable(false)
            .setNegativeButton("Lewati") { _, _ -> onboardExactAlarm() }
            .setPositiveButton("Lanjut") { _, _ -> requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQUEST_ONBOARDING_BACKGROUND) }
            .show()
    }

    private fun onboardExactAlarm() {
        if (Build.VERSION.SDK_INT < 31 || ReminderScheduler(this).exactAlarmAllowed()) return
        AlertDialog.Builder(this)
            .setTitle("Izinkan alarm tepat waktu")
            .setMessage("Agar pengingat jam tertentu dan kirim otomatis tidak tertunda, aktifkan \"Alarm & pengingat\" untuk aplikasi ini.")
            .setNegativeButton("Lewati", null)
            .setPositiveButton("Buka pengaturan") { _, _ -> openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (isFinishing || isDestroyed) return
        when (requestCode) {
            REQUEST_ONBOARDING -> onboardBackground()
            REQUEST_ONBOARDING_BACKGROUND -> onboardExactAlarm()
        }
    }

    /** Riwayat's capsule returns here with the chosen tab. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tab(intent)?.let { if (::state.isInitialized) select(it) }
        if (::state.isInitialized) shortcut(intent)
    }
    /** Launcher shortcuts and the reminder's "Isi sekarang" land here; consumed so a recreate never reopens. */
    private fun shortcut(intent: Intent) {
        val target = intent.getStringExtra("shortcut") ?: return
        intent.removeExtra("shortcut")
        when (target) {
            "attendance" -> startActivity(Intent(this, AttendanceActivity::class.java))
            "ai" -> startActivity(Intent(this, AttendanceActivity::class.java).putExtra(AttendanceActivity.EXTRA_AI, true))
            "history" -> openHistory()
            "dated" -> startActivity(Intent(this, AutoSubmitActivity::class.java).putExtra(AutoSubmitActivity.EXTRA_DATED_TODAY, true))
            "update" -> { select("Akun"); checkUpdate() }
        }
    }
    private fun tab(intent: Intent?) = intent?.getStringExtra("page")?.takeIf { it in setOf("Beranda", "Perkembangan", "Akun") }
    /** History keeps the same capsule, so open it without a screen transition to read as a tab. */
    @Suppress("DEPRECATION")
    private fun openHistory() { startActivity(Intent(this, HistoryActivity::class.java)); overridePendingTransition(0, 0) }

    override fun onResume() {
        super.onResume()
        if (themeRecreationPending || !::state.isInitialized) return
        getSharedPreferences(APP_STATE_PREFERENCES, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(this)
        getSharedPreferences(AutoSubmitStore.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(this)
        refreshAuto()
        handler.post(tick)
        synchronizeAccountSession()
        executor.execute {
            try { SessionHealthScheduler(this).schedule() } catch (_: Exception) { /* Best effort; foreground use still renews. */ }
            try { DatedReportReminder(this).schedule() } catch (_: Exception) { /* Best effort; the app still shows what needs approval. */ }
        }
        try { UpdateScheduler(this).schedule() } catch (_: Exception) { /* Best effort; the button still checks. */ }
        if (SessionVault(this).hasSession()) {
            loadAccount()
            ReviewMonitorScheduler(this).schedule()
            ReviewMonitorScheduler(this).checkNow()
        }
    }
    override fun onPause() {
        if (!::state.isInitialized) { super.onPause(); return }
        handler.removeCallbacks(tick)
        getSharedPreferences(APP_STATE_PREFERENCES, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(this)
        getSharedPreferences(AutoSubmitStore.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
    override fun onSaveInstanceState(out: Bundle) { out.putString("page", page); super.onSaveInstanceState(out) }
    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        handler.post {
            if (!isFinishing && !isDestroyed) {
                if (synchronizeAccountSession() && SessionVault(this).hasSession()) loadAccount()
                else refreshStatus()
                refreshAuto()
            }
        }
    }

    /** Same source and copy as the home-screen widget, so this line never shows a state the widget would not. */
    private fun refreshAuto() {
        val view = autoView ?: return
        val today = state.today()
        val status = if (SessionVault(this).hasSession()) runCatching { state.evaluate().optString("status") }.getOrDefault("") else ""
        val auto = if (status.isEmpty() || today.isEmpty()) null else WidgetPresentation.autoToday(this, today, status)
        view.text = auto ?: "Jadwal dan template laporan."
        view.setTextColor(if (auto == null) NativeUi.MUTED else NativeUi.INK)
        (view.parent?.parent?.parent as? View)?.contentDescription = "Kirim Otomatis. ${view.text}"
    }

    private fun openAutoSubmit() = startActivity(Intent(this, AutoSubmitActivity::class.java))

    internal fun renderProfile(value: JSONObject) { profile = value; profileVersion = state.sessionVersion; render() }

    private fun synchronizeAccountSession(): Boolean {
        val generation = state.sessionVersion
        if (accountGeneration == generation) return false
        accountGeneration = generation
        loading = false; statusReady = false; accountRejected = false; statusCheckedAt = 0L
        profile = null
        profileVersion = -1L
        participantHome = null
        accountError = ""
        summary = null; summaryVersion = -1L; summaryError = ""
        photo = null; photoKey = ""
        render()
        return true
    }

    internal fun applyAccountFailure(error: Exception, version: Long) {
        if (isFinishing || isDestroyed) return
        synchronizeAccountSession()
        if (state.sessionVersion != version) return
        loading = false
        accountRejected = error !is AttendanceRepositoryException || !error.retryable
        if (profileVersion != version || accountRejected) profile = null
        participantHome = null
        profileVersion = version
        accountError = if (error is AttendanceRepositoryException) error.message.orEmpty()
            else "Data akun belum dapat dimuat. Periksa koneksi dan coba sinkronkan lagi."
        render()
    }

    internal fun renderParticipantHome(value: ParticipantHome) {
        if (value.sessionVersion != state.sessionVersion) return
        val own = profile?.optString("id").orEmpty()
        if (own.isNotEmpty() && own != value.accountId) return
        participantHome = value
        render()
    }

    private fun render() {
        rebuilding = true
        content.removeAllViews()
        clockView = null; autoView = null; statusView = null; supportView = null; checkedView = null; dayView = null; deadlineView = null; primaryButton = null; illustration = null
        when (page) {
            "Pengingat" -> renderReminders()
            "Akun" -> renderAccount()
            "Perkembangan" -> renderProgress()
            else -> renderHome()
        }
        val footer = NativeUi.text(this, "Pendamping tidak resmi · Bukan aplikasi Kemnaker", 12, NativeUi.MUTED)
        footer.setPadding(0, dp(12), 0, 0)
        content.addView(footer)
        buildNavigation()
        rebuilding = false
        refreshAuto()
        refreshStatus()
    }

    private fun renderHome() {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val copy = NativeUi.column(this)
        copy.addView(NativeUi.text(this, profile?.optString("name")?.takeIf { it.isNotBlank() }?.let { "Halo, $it" } ?: "Halo, Peserta", 24, NativeUi.INK, true))
        val company = profile?.optString("internship_company")?.takeIf { it.isNotBlank() }
            ?: profile?.optString("company")?.takeIf { it.isNotBlank() }
            ?: if (loading) "Memuat data akun Anda…" else "Masuk untuk melihat aktivitas magang Anda."
        copy.addView(NativeUi.space(this, 6))
        copy.addView(NativeUi.text(this, company, 16, NativeUi.MUTED))
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val avatar = NativeUi.text(this, profile?.optString("name")?.trim()?.take(1)?.uppercase() ?: "M", 18, NativeUi.ON_BLUE, true).apply {
            gravity = Gravity.CENTER; background = NativeUi.background(NativeUi.BRAND, 99, this@MainActivity)
            contentDescription = "Buka akun"; setOnClickListener { select("Akun") }
            NativeUi.interactive(this, 22)
        }
        row.addView(withPhoto(avatar), LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(12) })
        content.addView(row)
        val todayIndex = content.childCount
        content.addView(NativeUi.space(this, 16))
        participantHome?.takeIf { it.sessionVersion == state.sessionVersion }?.let { home ->
            if (home.underSupervision) {
                val notice = NativeUi.card(this)
                notice.addView(NativeUi.text(this, "Anda sedang dalam pengawasan", 17, NativeUi.DANGER, true))
                notice.addView(NativeUi.space(this, 8))
                notice.addView(NativeUi.text(this, "Ikuti arahan mentor dan penyelenggara. Informasi ini tidak mengubah hak pengisian laporan.", 14, NativeUi.MUTED))
                content.addView(notice); content.addView(NativeUi.space(this, 14))
            }
            if (!home.warningsKnown && !home.detailsPending) {
                content.addView(NativeUi.text(this, "Peringatan ketidakhadiran belum dapat diverifikasi.", 14, NativeUi.MUTED))
                content.addView(NativeUi.space(this, 14))
            }
            val viewState = ParticipantViewState(this)
            home.warnings.filterNot { viewState.warningDismissed(home.accountId, it) }.forEach { warning ->
                val notice = NativeUi.card(this)
                val consecutive = warning.rule == "CONSECUTIVE_ABSENCE"
                notice.addView(NativeUi.text(this, "Peringatan ketidakhadiran", 17, NativeUi.DANGER, true))
                notice.addView(NativeUi.space(this, 8))
                val amount = if (consecutive) "${warning.absentDays} hari berturut-turut" else "${warning.absentDays} hari dalam periode"
                notice.addView(NativeUi.text(this, "Ketidakhadiran tercatat $amount.", 15))
                notice.addView(NativeUi.space(this, 6))
                notice.addView(NativeUi.text(this, "Periode ${warning.start}–${warning.end}. Periksa catatan bersama mentor.", 13, NativeUi.MUTED))
                notice.addView(NativeUi.button(this, "Tutup peringatan", false) {
                    if (home.sessionVersion == state.sessionVersion) {
                        viewState.dismissWarning(home.accountId, warning)
                        render()
                    }
                })
                content.addView(notice); content.addView(NativeUi.space(this, 14))
            }
        }
        val leaveKey = ParticipantHomePresentation.leaveKey(profile?.opt("id")?.toString().orEmpty(), profile, homeDate())
        val dismissals = getSharedPreferences("participant_home_policy", MODE_PRIVATE)
        if (leaveKey.isNotEmpty() && !dismissals.getBoolean(leaveKey, false)) {
            val policy = NativeUi.column(this).apply {
                background = NativeUi.background(NativeUi.BLUE_TINT, NativeUi.CARD_RADIUS, this@MainActivity)
                setPadding(dp(16), dp(15), dp(16), dp(15))
            }
            policy.addView(NativeUi.text(this, ParticipantHomePresentation.LEAVE_POLICY, 14, NativeUi.BLUE))
            val generation = state.sessionVersion
            policy.addView(NativeUi.button(this, "Tutup informasi izin", false) {
                if (generation == state.sessionVersion) { dismissals.edit().putBoolean(leaveKey, true).apply(); render() }
            })
            content.addView(policy); content.addView(NativeUi.space(this, 16))
        }
        // Hero: brand header (date/period) over a calm body (status, support, action, deadline).
        val card = NativeUi.card(this).apply {
            setPadding(0, 0, 0, 0)
            clipToOutline = true
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16)
        }
        val header = NativeUi.column(this).apply {
            background = NativeUi.heroBackground(this@MainActivity, 0)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = if (ScheduleViews.compact(context)) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        val wide = top.orientation == LinearLayout.HORIZONTAL
        top.addView(NativeUi.text(this, "Hari Ini", 20, NativeUi.ON_BLUE, true), if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
        clockView = NativeUi.text(this, "", 15, NativeUi.ON_BLUE).apply { fontFeatureSettings = "tnum" }
        top.addView(clockView, LinearLayout.LayoutParams(if (wide) -2 else -1, -2))
        header.addView(top)
        dayView = NativeUi.text(this, "Tanggal server belum tersedia", 15, NativeUi.ON_BLUE)
        header.addView(NativeUi.space(this, 6)); header.addView(dayView)
        profile?.let {
            val start = it.optString("internship_start_date").take(10)
            val end = it.optString("internship_end_date").take(10)
            if (start.isNotBlank() && end.isNotBlank()) { header.addView(NativeUi.space(this, 4)); header.addView(NativeUi.text(this, "Periode magang ${shortDate(start)}–${shortDate(end)}", 13, NativeUi.ON_BLUE)) }
        }
        header.addView(NativeUi.space(this, 4)); header.addView(NativeUi.text(this, ParticipantHomePresentation.label(profile, homeDate()), 13, NativeUi.ON_BLUE, true))
        card.addView(header)
        val center = NativeUi.column(this).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(16), dp(20), dp(16), dp(16)) }
        illustration = NativeUi.column(this).apply { gravity = Gravity.CENTER; background = NativeUi.background(NativeUi.BLUE_TINT, 99, this@MainActivity) }
        center.addView(illustration, LinearLayout.LayoutParams(dp(72), dp(72)))
        center.addView(NativeUi.space(this, 12))
        statusView = NativeUi.text(this, "Status laporan belum dapat dimuat", 20, NativeUi.INK, true).apply { id = STATUS_ID; gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        center.addView(statusView)
        center.addView(NativeUi.space(this, 8))
        supportView = NativeUi.text(this, "Masuk ke akun resmi, lalu periksa status laporan hari ini.", 16, NativeUi.MUTED).apply { gravity = Gravity.CENTER }
        center.addView(supportView)
        checkedView = NativeUi.text(this, "", 13, NativeUi.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); visibility = View.GONE }
        center.addView(checkedView)
        primaryButton = NativeUi.button(this, "Isi Laporan Hari Ini", true) { startActivity(Intent(this, AttendanceActivity::class.java)) }.apply {
            id = PRESENCE_ID; minHeight = dp(56); minimumHeight = dp(56); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
        }
        center.addView(primaryButton)
        card.addView(center)
        val deadline = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
            background = NativeUi.background(NativeUi.BLUE_TINT, 0, this@MainActivity)
        }
        deadline.addView(NativeUi.icon(this, "clock", NativeUi.BLUE, 20))
        deadlineView = NativeUi.text(this, "Batas pengisian mengikuti waktu server, zona lokasi magang", 14, NativeUi.BLUE).apply { setPadding(dp(10), 0, 0, 0) }
        deadline.addView(deadlineView, LinearLayout.LayoutParams(0, -2, 1f)); card.addView(deadline)
        content.addView(card, todayIndex)
        content.addView(NativeUi.space(this, 12))
        autoView = addMenu(content, "Kirim Otomatis", "Jadwal dan template laporan.", "send") { openAutoSubmit() }
        content.addView(NativeUi.space(this, 24))
        content.addView(NativeUi.sectionTitle(this, "Informasi Aktivitas"))
        content.addView(NativeUi.space(this, 12))
        participantHome?.takeIf { it.sessionVersion == state.sessionVersion }?.let { home ->
            if (home.detailsPending) {
                content.addView(NativeUi.text(this, "Memuat informasi aktivitas…", 14, NativeUi.MUTED))
                content.addView(NativeUi.space(this, 12))
            } else if (home.revisionCount == null || home.pendingCount == null) {
                content.addView(NativeUi.text(this, "Informasi aktivitas belum dapat diverifikasi. Muat ulang untuk mencoba lagi.", 14, NativeUi.MUTED))
            } else {
                if (home.revisionCount > 0 && home.oldestRevision != null) {
                    addMenu(content, "Uraian aktivitas perlu diperbaiki", "${home.revisionCount} laporan perlu revisi. Tertua ${home.oldestRevision}. Kehadiran tidak perlu diubah.", "document", 3) {
                        if (home.sessionVersion == state.sessionVersion) startActivity(Intent(this, AttendanceActivity::class.java)
                            .putExtra(AttendanceActivity.EXTRA_DATE, home.oldestRevision).putExtra("review_session_version", home.sessionVersion))
                    }
                    content.addView(NativeUi.space(this, 12))
                }
                if (home.pendingCount > 0) {
                    addMenu(content, "Menunggu peninjauan Mentor", "${home.pendingCount} kehadiran dan laporan telah dikirim. Tidak ada tindakan yang perlu Anda lakukan.", "history") {
                        openHistory()
                    }
                    content.addView(NativeUi.space(this, 12))
                }
            }
        }
        addMenu(content, "Pengumuman", "Informasi resmi untuk akun Anda.", "bell", 3) {
            startActivity(Intent(this, ParticipantAnnouncementsActivity::class.java))
        }
        content.addView(NativeUi.space(this, 12))
        addMenu(content, "Riwayat kehadiran", "Lihat catatan kehadiran dan laporan harian Anda.", "history", 1) { openHistory() }
        content.addView(NativeUi.space(this, 12))
        val reminders = NativeUi.card(this)
        val toggle = Switch(this).apply {
            id = ENABLED_ID; text = "Pengingat presensi"; textSize = 16f; setTextColor(NativeUi.INK); minHeight = dp(48)
            isChecked = state.enabled; setOnCheckedChangeListener { _, value -> if (!rebuilding) setReminders(value) }
        }
        reminders.addView(toggle)
        reminders.addView(NativeUi.text(this, "Setiap 30 menit · Alarm 23.29 waktu server", 13, NativeUi.MUTED))
        reminders.addView(NativeUi.button(this, "Atur pengingat", false) { select("Pengingat") })
        content.addView(reminders)
        content.addView(NativeUi.button(this, if (loading) "Menyinkronkan…" else "Muat ulang status", false) { loadAccount() })
    }

    private fun renderReminders() {
        title("Pengingat", "Pengingat dan laporan yang sudah Anda jadwalkan.")
        autoView = addMenu(content, "Kirim Otomatis", "Jadwal dan template laporan.", "send") { openAutoSubmit() }
        // Some launcher pickers (HyperOS) may not list the widget; pinning asks the launcher directly, with its own confirmation.
        val widgets = android.appwidget.AppWidgetManager.getInstance(this)
        if (widgets?.isRequestPinAppWidgetSupported == true) content.addView(NativeUi.button(this, "Tambahkan widget ke layar utama", false) {
            if (!widgets.requestPinAppWidget(android.content.ComponentName(this, StatusWidget::class.java), null, null)) toast("Launcher menolak permintaan widget.")
        })
        content.addView(Switch(this).apply {
            text = "Widget transparan"; textSize = 16f; minHeight = dp(52); isChecked = state.widgetClear
            setOnCheckedChangeListener { _, value -> if (!rebuilding) state.widgetClear = value } // Prefs listener refreshes the widget.
        })
        // MIUI/HyperOS silently drops pin requests until "Home screen shortcuts" is allowed for sideloaded apps.
        if (Build.MANUFACTURER.equals("Xiaomi", true)) {
            content.addView(NativeUi.text(this, "Di Xiaomi/POCO/Redmi, izinkan 'Pintasan layar utama' di Izin lainnya agar widget bisa ditambahkan.", 14, NativeUi.MUTED).apply { setPadding(0, dp(8), 0, 0) })
            content.addView(NativeUi.button(this, "Buka izin aplikasi", false) {
                try { startActivity(Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", packageName)) }
                catch (_: RuntimeException) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
            })
        }
        content.addView(NativeUi.space(this, 14))
        val card = NativeUi.card(this)
        card.addView(Switch(this).apply {
            id = ENABLED_ID; text = "Ingatkan jika belum presensi"; textSize = 16f; minHeight = dp(52); isChecked = state.enabled
            setOnCheckedChangeListener { _, value -> if (!rebuilding) setReminders(value) }
        })
        val slots = state.reminderSlots
        card.addView(NativeUi.button(this, "Tiap 30 menit", slots.isEmpty()) {
            if (slots.isNotEmpty()) { state.reminderSlots = emptyList(); ReminderScheduler(this).reschedule(); render() }
        })
        card.addView(NativeUi.button(this, "Jam tertentu", slots.isNotEmpty()) { if (slots.isEmpty()) addSlot() })
        if (slots.isEmpty()) {
            card.addView(NativeUi.text(this, "Pemeriksaan mengikuti rentang jam berikut dalam waktu server, zona lokasi magang. Android dapat menunda pekerjaan latar.", 14, NativeUi.MUTED))
            card.addView(NativeUi.button(this, "Mulai ${clock(state.startMinute)}", false) { chooseTime(true) })
            card.addView(NativeUi.button(this, "Sampai ${clock(state.endMinute)}", false) { chooseTime(false) })
        } else {
            card.addView(NativeUi.text(this, "Diingatkan pada jam ini (waktu server, zona lokasi magang) bila presensi belum diisi. Ketuk jam untuk menghapus. Notifikasi bisa ditunda 10 menit.", 14, NativeUi.MUTED))
            for (minute in slots) card.addView(NativeUi.button(this, "${clock(minute)}  ·  hapus", false) {
                AlertDialog.Builder(this).setTitle("Hapus jam ${clock(minute)}?")
                    .setMessage(if (slots.size == 1) "Ini jam terakhir; pengingat kembali ke mode tiap 30 menit." else "Jam lain tetap berjalan.")
                    .setNegativeButton("Batal", null).setPositiveButton("Hapus") { _, _ ->
                        state.reminderSlots = slots - minute; ReminderScheduler(this).reschedule(); render()
                    }.show()
            })
            if (slots.size < ReminderSlots.MAX) card.addView(NativeUi.button(this, "Tambah jam (${slots.size}/${ReminderSlots.MAX})", false) { addSlot() })
        }
        content.addView(card); content.addView(NativeUi.space(this, 16))
        val updates = NativeUi.card(this)
        val monitorPrefs = getSharedPreferences("maganghub_review_monitor", MODE_PRIVATE)
        updates.addView(Switch(this).apply {
            text = "Notifikasi laporan & pengumuman"; textSize = 16f; minHeight = dp(52)
            isChecked = monitorPrefs.getBoolean("enabled", false)
            setOnCheckedChangeListener { _, enabled ->
                if (!rebuilding) {
                    ReviewMonitorScheduler(this@MainActivity).enabled = enabled
                    if (enabled) {
                        notificationPermission(false)
                        ReviewMonitorScheduler(this@MainActivity).schedule()
                        ReviewMonitorScheduler(this@MainActivity).checkNow()
                        toast("Pemeriksaan awal membentuk riwayat; perubahan berikutnya akan diberi notifikasi.")
                    } else ReviewMonitorScheduler(this@MainActivity).cancel()
                }
            }
        })
        updates.addView(NativeUi.text(this, "Persetujuan, revisi, penolakan dan pengumuman resmi diperiksa setiap 30 menit; bukan push real-time. Pemeriksaan awal tidak mengirim seluruh riwayat lama. Tetap berjalan saat pengingat presensi dimatikan. Android, sesi kedaluwarsa, izin dan jaringan dapat menunda atau mencegah notifikasi.", 14, NativeUi.MUTED))
        updates.addView(NativeUi.button(this, "Periksa notifikasi sekarang", false) {
            if (!SessionVault(this).hasSession()) toast("Login resmi diperlukan.")
            else { ReviewMonitorScheduler(this).checkNow(); toast("Pemeriksaan notifikasi dijadwalkan.") }
        })
        updates.addView(NativeUi.button(this, "Tes notifikasi perangkat", false) {
            notificationPermission(false)
            if (!ReviewNotifications(this).show("device-delivery-test", "Tes notifikasi Magang Pengingat", "Notifikasi perangkat, bukan persetujuan laporan dari server.", null)) {
                toast("Notifikasi belum diizinkan atau kanal diblokir. Periksa pengaturan notifikasi.")
            }
        })
        updates.addView(NativeUi.button(this, "Atur kanal notifikasi laporan", false) {
            ReviewNotifications(this)
            openSettings(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "review_updates"))
        })
        content.addView(updates); content.addView(NativeUi.space(this, 16))
        val alarm = NativeUi.card(this)
        alarm.addView(Switch(this).apply {
            text = "Alarm 23.29"; textSize = 18f; minHeight = dp(52); isChecked = state.alarmEnabled
            setOnCheckedChangeListener { _, value -> if (!rebuilding) { state.alarmEnabled = value; ReminderScheduler(this@MainActivity).reschedule() } }
        })
        alarm.addView(NativeUi.text(this, "30 menit sebelum 23.59 menurut server akun yang login. Berhenti setelah presensi atau hari libur terkonfirmasi.", 14, NativeUi.MUTED))
        alarm.addView(NativeUi.button(this, "Tes bunyi alarm", false) { testAlarm() })
        alarm.addView(NativeUi.button(this, "Tunda 10 menit", false) {
            if (state.serverClock() == null) { toast("Waktu server belum tersinkron."); return@button }
            state.snooze(); stopService(Intent(this, AlarmService::class.java)); Notifications(this).cancelAll(); ReminderScheduler(this).scheduleSnooze(); toast("Ditunda 10 menit; tidak mengubah presensi.")
        })
        alarm.addView(NativeUi.button(this, "Matikan alarm hari ini", false) {
            AlertDialog.Builder(this).setTitle("Matikan alarm hari ini?").setMessage("Ini tidak mencatat presensi. Pengingat esok tetap berjalan.")
                .setNegativeButton("Batal", null).setPositiveButton("Matikan") { _, _ ->
                    state.dismissedDate = state.today(); state.cancelSnooze(); ReminderScheduler(this).cancelSnooze()
                    stopService(Intent(this, AlarmService::class.java)); Notifications(this).cancelAll()
                }.show()
        })
        content.addView(alarm); content.addView(NativeUi.space(this, 16))
        val permissions = NativeUi.card(this)
        permissions.addView(NativeUi.text(this, "Izin perangkat", 18, NativeUi.INK, true))
        permissions.addView(NativeUi.space(this, 8))
        permissions.addView(NativeUi.text(this, "Notifikasi: ${if (NotificationManagerCompat.from(this).areNotificationsEnabled()) "diizinkan" else "belum diizinkan"}\nAlarm tepat waktu: ${if (ReminderScheduler(this).exactAlarmAllowed()) "diizinkan" else "belum diizinkan"}", 14, NativeUi.MUTED))
        permissions.addView(NativeUi.button(this, "Izin notifikasi", false) { notificationPermission(true) })
        permissions.addView(NativeUi.button(this, "Izin alarm tepat waktu", false) {
            if (Build.VERSION.SDK_INT >= 31) openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            else toast("Tidak memerlukan izin khusus pada versi Android ini.")
        })
        content.addView(permissions)
    }

    private fun renderAccount() {
        title("Akun Peserta", "Profil, penempatan dan koneksi SIAPKerja.")
        val card = NativeUi.card(this)
        val avatar = NativeUi.text(this, profile?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.take(1)?.uppercase() ?: "M", 20, NativeUi.ON_BLUE, true).apply {
            gravity = Gravity.CENTER; background = NativeUi.background(NativeUi.BRAND, 99, this@MainActivity)
            contentDescription = "Avatar peserta"
        }
        card.addView(withPhoto(avatar), LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(NativeUi.space(this, 14))
        val identity = profile?.optString("name")?.takeIf { it.isNotBlank() } ?: when {
            loading -> "Memuat profil…"
            accountError.isNotBlank() -> "Profil belum berhasil dimuat"
            SessionVault(this).hasSession() -> "Profil belum disinkronkan"
            else -> "Belum masuk"
        }
        card.addView(NativeUi.text(this, identity, 22, NativeUi.INK, true))
        card.addView(NativeUi.text(this, "Peserta Magang", 13, NativeUi.BLUE, true))
        profile?.optString("email")?.takeIf { it.isNotBlank() && it != "null" }?.let { card.addView(NativeUi.space(this, 6)); card.addView(NativeUi.text(this, it, 14, NativeUi.MUTED)) }
        val phone = profile?.optString("phone_number")?.takeIf { it.isNotBlank() } ?: profile?.optString("phone")
        if (!phone.isNullOrBlank() && phone != "null") {
            card.addView(NativeUi.space(this, 14))
            card.addView(NativeUi.text(this, "Telepon", 12, NativeUi.MUTED))
            card.addView(NativeUi.space(this, 4))
            card.addView(NativeUi.text(this, phone, 15))
        }
        content.addView(card); content.addView(NativeUi.space(this, 16))
        addSummary()

        val placement = NativeUi.card(this)
        placement.addView(NativeUi.text(this, "Informasi Magang", 18, NativeUi.INK, true))
        placement.addView(NativeUi.space(this, 14))
        placement.addView(NativeUi.text(this, "Status", 12, NativeUi.MUTED))
        placement.addView(NativeUi.space(this, 4))
        placement.addView(NativeUi.text(this, ParticipantHomePresentation.label(profile, homeDate()), 15, NativeUi.BLUE, true))
        if (ParticipantHomePresentation.lifecycle(profile, homeDate()) == "INACTIVE") {
            placement.addView(NativeUi.space(this, 6))
            placement.addView(NativeUi.text(this, ParticipantHomePresentation.reason(profile), 14, NativeUi.MUTED))
        }
        val accountFields = listOf(
            "Perusahaan" to profile?.optString("internship_company"),
            "Posisi" to profile?.optString("job_role"),
            "Lokasi Posisi" to profile?.optString("internship_location_regency_name"),
            "Mulai magang" to profile?.optString("internship_start_date")?.take(10),
            "Selesai magang" to profile?.optString("internship_end_date")?.take(10)
        )
        for ((label, value) in accountFields) if (!value.isNullOrBlank() && value != "null") {
            placement.addView(NativeUi.space(this, 14))
            placement.addView(NativeUi.text(this, label, 12, NativeUi.MUTED))
            placement.addView(NativeUi.space(this, 4))
            placement.addView(NativeUi.text(this, value, 15))
        }
        content.addView(placement); content.addView(NativeUi.space(this, 16))

        val connection = NativeUi.card(this)
        connection.addView(NativeUi.text(this, "Koneksi akun", 18, NativeUi.INK, true))
        connection.addView(NativeUi.space(this, 12))
        if (accountError.isNotBlank()) {
            connection.addView(NativeUi.text(this, accountError, 14, NativeUi.DANGER).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            connection.addView(NativeUi.space(this, 12))
        }
        val vault = SessionVault(this)
        connection.addView(NativeUi.text(this, when {
            vault.renewalEnabled() -> "Sesi lokal terenkripsi. Token diperbarui memakai cookie API resmi selama masih berlaku. Sesi yang dicabut server tetap memerlukan masuk resmi."
            vault.hasSession() -> "Sesi lama tetap tersimpan. Izinkan pembaruan token sekali agar tidak perlu Simpan sesi setiap kali token kedaluwarsa."
            SessionRestoreConsent(this).granted() -> "Sesi lokal tidak tersedia. Buka Masuk ke SIAPKerja; sesi akun yang sama disimpan otomatis setelah dashboard resmi terbuka."
            else -> "Masuk pada halaman resmi, lalu pilih Simpan sesi resmi untuk menghubungkan aplikasi."
        }, 14, NativeUi.MUTED))
        SessionFailureLog(this).last("session").takeIf { !vault.hasSession() }?.let {
            connection.addView(NativeUi.text(this, "Penyebab terakhir: $it", 13, NativeUi.MUTED))
        }
        SessionFailureLog(this).last("renewal")?.let {
            connection.addView(NativeUi.text(this, "Pembaruan token terakhir gagal: $it", 13, NativeUi.MUTED))
        }
        if (vault.hasSession() && !vault.renewalEnabled()) connection.addView(NativeUi.button(this, "Izinkan pembaruan sesi", false) { promptSessionRenewal() })
        connection.addView(NativeUi.button(this, "Masuk ke SIAPKerja") { startActivity(Intent(this, LoginActivity::class.java)) })
        connection.addView(NativeUi.button(this, "Sinkronkan akun", false) { loadAccount() })
        content.addView(connection); content.addView(NativeUi.space(this, 16))
        addMenu(content, "Panduan Pengguna", "Panduan resmi untuk peserta magang.", "document") {
            startActivity(Intent().setClassName(this, "$packageName.ParticipantGuideActivity"))
        }
        content.addView(NativeUi.space(this, 12))
        addMenu(content, "Pengunduran Diri", "Status dan pengajuan pengunduran diri akun sendiri.", "warning", 5) {
            startActivity(Intent().setClassName(this, "$packageName.ResignationActivity"))
        }
        content.addView(NativeUi.space(this, 12))
        addMenu(content, "Pengingat perangkat", "Tiap 30 menit atau jam tertentu, alarm dan izin Android.", "bell", 3) { select("Pengingat") }
        content.addView(NativeUi.space(this, 12))
        val themeModes = listOf("system", "light", "dark")
        val themeLabels = arrayOf("Sistem", "Terang", "Gelap")
        val themeIndex = themeModes.indexOf(AppTheme.mode(this)).coerceAtLeast(0)
        addMenu(content, "Tema aplikasi", themeLabels[themeIndex], "account", 2) {
            AlertDialog.Builder(this).setTitle("Tema aplikasi")
                .setSingleChoiceItems(themeLabels, themeIndex) { dialog, choice ->
                    dialog.dismiss()
                    if (AppTheme.setMode(this, themeModes[choice])) { if (!refreshTheme()) render() }
                    else toast("Tema belum tersimpan. Coba lagi.")
                }.setNegativeButton("Batal", null).show()
        }
        content.addView(NativeUi.space(this, 12))
        val styles = listOf("classic", "mono")
        val styleLabels = arrayOf("Klasik", "Monokrom")
        val styleIndex = styles.indexOf(AppTheme.style(this)).coerceAtLeast(0)
        addMenu(content, "Gaya tampilan", styleLabels[styleIndex], "progress", 2) {
            AlertDialog.Builder(this).setTitle("Gaya tampilan")
                .setSingleChoiceItems(styleLabels, styleIndex) { dialog, choice ->
                    dialog.dismiss()
                    if (AppTheme.setStyle(this, styles[choice])) { if (!refreshTheme()) render() }
                    else toast("Gaya belum tersimpan. Coba lagi.")
                }.setNegativeButton("Batal", null).show()
        }
        content.addView(NativeUi.space(this, 12))
        val update = NativeUi.card(this)
        update.addView(NativeUi.text(this, "Pembaruan aplikasi", 18, NativeUi.INK, true))
        update.addView(NativeUi.space(this, 6))
        update.addView(NativeUi.text(this, "Versi terpasang ${UpdateRepository(this).currentVersion()}. Dicek otomatis sekali sehari dari rilis GitHub aplikasi ini. APK diperiksa SHA-256 dan tanda tangannya; Android tetap meminta konfirmasi sebelum memasang.", 14, NativeUi.MUTED))
        update.addView(Switch(this).apply {
            text = "Termasuk pre-release (versi uji)"; textSize = 16f; minHeight = dp(52)
            isChecked = UpdateScheduler(this@MainActivity).includePrerelease
            setOnCheckedChangeListener { _, on -> if (!rebuilding) UpdateScheduler(this@MainActivity).includePrerelease = on }
        })
        update.addView(NativeUi.button(this, "Cek update", false) { checkUpdate() })
        content.addView(update)
        content.addView(NativeUi.space(this, 12))
        addMenu(content, "Diagnosis aplikasi", "Periksa sesi, API, waktu server, GPS dan notifikasi tanpa data pribadi.", "document") {
            startActivity(Intent().setClassName(this, "$packageName.DiagnosticsActivity"))
        }
        content.addView(NativeUi.space(this, 12))
        addMenu(content, "Privasi & tentang aplikasi", "Pendamping tidak resmi; tidak berafiliasi dengan Kemnaker.", "warning", 5) { privacy() }
        content.addView(NativeUi.button(this, "Keluar akun resmi", false) {
            startActivity(Intent(this, OfficialLogoutActivity::class.java))
        })
        content.addView(NativeUi.button(this, "Putus tautan akun", false) {
            AlertDialog.Builder(this).setTitle("Hapus sesi lokal?").setMessage("Sesi lokal, draft pribadi dan data login WebView dibersihkan; jadwal kirim dicabut. Template lokal tetap tersimpan. Akun, laporan dan data MagangHub tidak dihapus.")
                .setNegativeButton("Batal", null).setPositiveButton("Putus tautan") { _, _ ->
                    toast("Memutus sesi; menunggu pengiriman aktif selesai bila ada.")
                    executor.execute { OfficialApi(this).disconnect(); runOnUiThread { if (!isDestroyed) { profile = null; participantHome = null; render() } } }
                }.show()
        })
    }

    private var updateBusy = false

    /** Read-only check; downloading starts only from the explicit "Unduh & pasang" choice. */
    internal fun checkUpdate() {
        if (updateBusy) return
        updateBusy = true
        val include = UpdateScheduler(this).includePrerelease
        val waiting = AlertDialog.Builder(this).setTitle("Cek update").setMessage("Memeriksa rilis di GitHub…").setCancelable(false).show()
        Thread {
            val result = runCatching { UpdateRepository(this).latest(include) }
            runOnUiThread {
                updateBusy = false
                if (isDestroyed) return@runOnUiThread
                waiting.dismiss()
                result.onFailure { AlertDialog.Builder(this).setTitle("Cek update gagal").setMessage(UpdateRepository.describe(it)).setPositiveButton("OK", null).show() }
                result.onSuccess { release ->
                    if (release == null) AlertDialog.Builder(this).setTitle("Sudah versi terbaru")
                        .setMessage("Versi ${UpdateRepository(this).currentVersion()} adalah yang terbaru${if (include) "" else " di kanal stabil"}.").setPositiveButton("OK", null).show()
                    else offerUpdate(release)
                }
            }
        }.start()
    }

    private fun offerUpdate(release: UpdateRelease) {
        val size = if (release.apkSize > 0) " · %.1f MB".format(release.apkSize / 1_048_576.0) else ""
        val warning = if (release.prerelease) "Versi uji (pre-release): bisa berisi bug.\n\n" else ""
        AlertDialog.Builder(this).setTitle("Versi ${release.version} tersedia")
            .setMessage("$warning${release.notes.ifBlank { "Tanpa catatan rilis." }}\n\nUnduhan dari GitHub$size. Data dan login di perangkat tetap.")
            .setNegativeButton("Nanti", null).setPositiveButton("Unduh & pasang") { _, _ -> downloadUpdate(release) }.show()
    }

    private fun downloadUpdate(release: UpdateRelease) {
        if (!packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this).setTitle("Izinkan pemasangan pembaruan")
                .setMessage("Android perlu izin \"Instal aplikasi tak dikenal\" untuk Magang Pengingat. Setelah mengizinkan, kembali lalu ketuk Cek update lagi.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Buka pengaturan") { _, _ -> openSettings(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }.show()
            return
        }
        if (updateBusy) return
        updateBusy = true
        val waiting = AlertDialog.Builder(this).setTitle("Mengunduh ${release.version}").setMessage("0%").setCancelable(false).show()
        Thread {
            val result = runCatching {
                val file = UpdateRepository(this).download(release) { percent -> runOnUiThread { if (waiting.isShowing) waiting.setMessage("$percent%") } }
                UpdateInstaller.install(this, file)
            }
            runOnUiThread {
                updateBusy = false
                if (isDestroyed) return@runOnUiThread
                waiting.dismiss()
                result.onFailure { AlertDialog.Builder(this).setTitle("Pembaruan dibatalkan").setMessage(UpdateRepository.describe(it)).setPositiveButton("OK", null).show() }
            }
        }.start()
    }

    private fun promptSessionRenewal() {
        val vault = SessionVault(this)
        val version = state.sessionVersion
        val expected = vault.credentials() ?: return
        AlertDialog.Builder(this).setTitle("Izinkan pembaruan sesi?")
            .setMessage("Gunakan cookie API resmi yang dikelola WebView untuk memperbarui token akun yang sama. Password tidak dibaca; cookie tidak disalin ke vault. Tidak mengirim ulang laporan atau mengizinkan transaksi baru. Jika sesi resmi dicabut atau akun tidak dapat dicocokkan, buka halaman resmi dan Simpan sesi sekali lagi. Membatalkan tidak menghapus sesi lama.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Izinkan") { _, _ ->
                try {
                    if (vault.allowRenewal(version, expected)) {
                        vault.ownerId()?.let { SessionRestoreConsent(this).grant(it) }
                        render(); loadAccount()
                    }
                    else toast("Sesi berubah; tinjau akun aktif dahulu.")
                } catch (_: Exception) { toast("Persetujuan belum tersimpan; sesi lama tidak dihapus.") }
            }.show()
    }

    private fun renderProgress() {
        title("Perkembangan Magang", "Kurikulum, evaluasi bulanan, uang saku, dan survei program.")
        addSummary()
        addMenu(content, "Kurikulum", "Kurikulum Magang dan Fokus Pembelajaran", "document") {
            startActivity(Intent().setClassName(this, "$packageName.CurriculumActivity"))
        }
        content.addView(NativeUi.space(this, 14))
        addMenu(content, "Evaluasi Bulanan", "Penilaian Mentor per periode", "progress", 2) {
            startActivity(Intent().setClassName(this, "$packageName.EvaluationActivity"))
        }
        content.addView(NativeUi.space(this, 14))
        addMenu(content, "Uang Saku", "Simulasi dan rincian pembayaran per periode", "document", 4) {
            startActivity(Intent().setClassName(this, "$packageName.AllowanceActivity"))
        }
        content.addView(NativeUi.space(this, 14))
        addMenu(content, "Survei", "Isi survei akhir program pada halaman survei", "check", 4) {
            startActivity(Intent().setClassName(this, "$packageName.SurveyActivity"))
        }
    }

    private fun loadAccount() {
        synchronizeAccountSession()
        if (loading) return
        val generation = state.sessionVersion
        if (!SessionVault(this).hasSession()) {
            applyAccountFailure(AttendanceRepositoryException("Masuk ke SIAPKerja lalu pilih Simpan sesi resmi untuk menghubungkan aplikasi."), generation)
            return
        }
        if (profileVersion != generation) { profile = null; participantHome = null; accountError = "" }
        loading = true
        statusReady = false
        render()
        executor.execute {
            try {
                SessionRenewal.prepare(applicationContext)
                val account = ParticipantAccountRepository(this).load { today -> runOnUiThread { showAccount(today, generation, false) } }
                runOnUiThread { showAccount(account, generation, true) }
                // Clock/reminder synchronization is optional; it must not block or erase the verified profile.
                if (!account.recorded) try { OfficialApi(this).check() } catch (_: Exception) { /* Keep verified account data. */ }
            } catch (error: Exception) {
                runOnUiThread { applyAccountFailure(error, generation) }
            }
        }
    }

    /** Called twice per refresh: first with today's status, then with the warnings and counts added. */
    internal fun showAccount(account: ParticipantAccount, generation: Long, done: Boolean) {
        if (isFinishing || isDestroyed) return
        synchronizeAccountSession()
        if (generation != state.sessionVersion) return
        accountRejected = false
        profile = account.profile
        profileVersion = generation
        participantHome = account.home?.let { if (it.detailsPending) it.withDetailsOf(participantHome) else it }
        accountError = account.homeError
        if (account.home != null) statusCheckedAt = state.serverNow() ?: 0L
        statusReady = true
        if (done) {
            loading = false
            if (page == "Akun" || page == "Perkembangan") startSummary(true)
            loadPhoto()
        }
        render()
    }

    private fun refreshStatus() {
        val clock = state.serverClock()
        clockView?.text = if (clock == null) "" else {
            val time = Instant.ofEpochMilli(clock.getLong("epoch_ms")).atZone(state.zone()).format(DateTimeFormatter.ofPattern("HH.mm.ss"))
            "$time ${zoneLabel(state.zoneId)}"
        }
        clockView?.let { it.contentDescription = if (it.text.isEmpty()) null else "Waktu server ${it.text}" }
        if (page != "Beranda") return
        val home = participantHome?.takeIf { it.sessionVersion == state.sessionVersion }
        val date = homeDate()
        val lifecycle = ParticipantHomePresentation.lifecycle(profile, date)
        val refreshing = loading && (!statusReady || clock == null)
        // Only for the account this screen has asked about, and never after the server refused it.
        val remembered = !accountRejected && (refreshing || (home == null && profileVersion == state.sessionVersion))
        val cached = if (remembered) state.evaluate().optString("status") else ""
        val status = HomeStatusPolicy.resolve(refreshing, cached, lifecycle, home, date, clock != null)
        statusView?.text = when (status) {
            "loading" -> "Mengecek laporan hari ini"
            "upcoming" -> "Program magang belum dimulai"
            "inactive" -> "Pengisian laporan dinonaktifkan"
            "complete" -> "Laporan hari ini sudah diisi"
            "pending" -> "Laporan hari ini belum diisi"
            "off_day" -> "Hari ini adalah hari libur"
            "survey" -> "Laporan hari ini menunggu survei akhir program"
            else -> "Status laporan belum dapat dimuat"
        }
        supportView?.text = when (status) {
            "loading" -> "Mohon tunggu, status sedang disinkronkan."
            "upcoming" -> "Program magang Anda dimulai pada ${profile?.optString("internship_start_date")?.take(10)}."
            "inactive" -> ParticipantHomePresentation.reason(profile)
            "complete" -> "Laporan dan kehadiran Anda sudah tercatat."
            "pending" -> "Silakan isi laporan harian Anda hari ini. Kehadiran akan tercatat bersamaan."
            "off_day" -> (home?.holidayName?.takeIf { it.isNotBlank() } ?: if (home == null) "Hari libur atau jadwal libur resmi" else "Jadwal libur posisi Anda") + ". Laporan harian dan kehadiran tidak perlu diisi."
            "survey" -> "Isi survei akhir program terlebih dahulu agar presensi dan laporan dapat dikirim."
            else -> "Status akun, waktu server atau laporan belum terverifikasi. Muat ulang atau masuk kembali."
        }
        checkedView?.let {
            val time = maxOf(statusCheckedAt, state.lastCheckedAt).takeIf { at -> clock != null && at > 0 }
                ?.let { at -> Instant.ofEpochMilli(at).atZone(state.zone()).format(DateTimeFormatter.ofPattern("HH.mm")) }
            it.text = HomeStatusPolicy.checkedLine(status, time, refreshing, home != null)
            it.visibility = if (it.text.isEmpty()) View.GONE else View.VISIBLE
        }
        dayView?.text = try { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)) } catch (_: Exception) { "Tanggal server belum tersedia" }
        (deadlineView?.parent as? View)?.visibility = if (clock != null && status in setOf("pending", "survey")) View.VISIBLE else View.GONE
        deadlineView?.text = "Batas pengisian laporan hari ini pukul\n23.59 ${zoneLabel(state.zoneId)}"
        primaryButton?.visibility = if (status in setOf("inactive", "upcoming", "off_day", "loading")) View.GONE else View.VISIBLE
        primaryButton?.text = when (status) { "complete" -> "Lihat Laporan Hari Ini"; "survey" -> "Isi Survei Akhir Program"; "pending" -> "Isi Laporan Hari Ini"; else -> "Coba Lagi" }
        primaryButton?.setOnClickListener {
            when (status) {
                "survey" -> startActivity(Intent(this, SurveyActivity::class.java))
                "complete", "pending" -> startActivity(Intent(this, AttendanceActivity::class.java).putExtra(AttendanceActivity.EXTRA_DATE, date))
                else -> loadAccount()
            }
        }
        primaryButton?.background = if (status == "complete") NativeUi.background(NativeUi.GREEN_TINT, NativeUi.CONTROL_RADIUS, this) else NativeUi.primaryBackground(this)
        primaryButton?.setTextColor(if (status == "complete") NativeUi.GREEN else NativeUi.ON_BLUE)
        illustration?.let {
            val tone = if (status == "complete") NativeUi.GREEN else if (status == "off_day") NativeUi.MUTED else if (status == "unknown") NativeUi.WARNING else NativeUi.BLUE
            val bg = if (status == "complete") NativeUi.GREEN_TINT else if (status == "off_day") NativeUi.BORDER else if (status == "unknown") NativeUi.WARNING_TINT else NativeUi.BLUE_TINT
            val glyph = when (status) {
                "complete" -> "check-circle"; "off_day", "upcoming" -> "calendar-check"; "pending" -> "edit"
                "loading" -> "clock"; "inactive" -> "alert"; "survey" -> "document"; else -> "refresh"
            }
            if (it.tag != status) { it.tag = status; it.background = NativeUi.background(bg, 99, this); it.removeAllViews(); it.addView(NativeUi.icon(this, glyph, tone, 36)) }
        }
    }

    private fun homeDate(): String = state.today().ifBlank {
        participantHome?.takeIf { it.sessionVersion == state.sessionVersion }?.date.orEmpty()
    }

    private fun buildNavigation() {
        navigation.removeAllViews()
        navigation.addView(NativeUi.navigation(this, page) { if (it == "Riwayat") openHistory() else select(it) }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun select(value: String) {
        page = value
        if (value == "Akun" || value == "Perkembangan") startSummary(false)
        render()
        if (NativeUi.motion) { content.alpha = 0f; content.animate().alpha(1f).setDuration(150).start() }
    }

    /** Counts come only from the verified official history of the current period; failure shows no numbers. */
    private fun startSummary(force: Boolean) {
        val version = state.sessionVersion
        if (summaryLoading || !SessionVault(this).hasSession()) return
        if (!force && summary != null && summaryVersion == version) return
        summaryLoading = true
        summaryError = ""
        executor.execute {
            var computed: AttendanceSummary? = null
            try {
                SessionRenewal.prepare(applicationContext)
                val history = AttendanceRepository(this).historySnapshot(null)
                if (history.sessionVersion == version) computed = AttendanceSummaryPolicy.fromSnapshot(history)
            } catch (_: Exception) { computed = null }
            val result = computed
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                summaryLoading = false
                if (state.sessionVersion != version) return@runOnUiThread
                if (result != null) { summary = result; summaryVersion = version; summaryError = "" }
                else summaryError = "Ringkasan belum dapat diverifikasi dari data resmi. Periksa koneksi atau masuk ulang."
                if (page == "Akun" || page == "Perkembangan") render()
            }
        }
    }

    private fun addSummary() {
        val card = NativeUi.card(this)
        card.addView(NativeUi.sectionTitle(this, "Ringkasan periode ini"))
        card.addView(NativeUi.space(this, 6))
        val data = summary?.takeIf { summaryVersion == state.sessionVersion }
        when {
            data != null -> {
                card.addView(NativeUi.text(this, "${shortDate(data.start)}–${shortDate(data.end)} · dihitung dari data resmi sampai hari ini", 13, NativeUi.MUTED))
                if (data.streak > 0) {
                    card.addView(NativeUi.space(this, 8))
                    card.addView(NativeUi.chip(this, "Disetujui beruntun: ${data.streak} hari kerja (periode ini)", "success", "check-circle"))
                }
                card.addView(NativeUi.space(this, 8))
                card.addView(NativeUi.statGrid(this, listOf(
                    Triple("Hadir disetujui", data.approved, "success"), Triple("Izin disetujui", data.approvedLeave, "success"),
                    Triple("Menunggu peninjauan", data.waiting, "info"), Triple("Perlu revisi", data.needsRevision, "warning"),
                    Triple("Ditolak", data.rejected, "danger"), Triple("Tidak hadir", data.absent, "danger"),
                    Triple("Belum diisi", data.notFilled, "neutral"), Triple("Hari libur", data.dayOff, "neutral")
                )))
            }
            summaryLoading -> card.addView(NativeUi.text(this, "Memuat ringkasan dari data resmi…", 14, NativeUi.MUTED))
            summaryError.isNotBlank() -> {
                card.addView(NativeUi.text(this, summaryError, 14, NativeUi.DANGER))
                card.addView(NativeUi.button(this, "Coba lagi", false) { startSummary(true); render() })
            }
            !SessionVault(this).hasSession() -> card.addView(NativeUi.text(this, "Masuk ke akun resmi untuk melihat ringkasan kehadiran.", 14, NativeUi.MUTED))
            else -> card.addView(NativeUi.text(this, "Ringkasan belum dimuat.", 14, NativeUi.MUTED))
        }
        content.addView(card)
        content.addView(NativeUi.space(this, 14))
    }

    /** Official photo only when the profile carries an allowlisted HTTPS URL; otherwise the initial avatar stays. */
    private fun loadPhoto() {
        val url = ProfilePhotoPolicy.safeUrl(profile)
        if (url == null) { photo = null; photoKey = ""; return }
        val version = state.sessionVersion
        val key = "$version:$url"
        if (photoKey == key) return
        photoKey = key
        executor.execute {
            val bitmap = ProfilePhotoLoader.fetch(url)
            runOnUiThread {
                if (isFinishing || isDestroyed || state.sessionVersion != version || photoKey != key) return@runOnUiThread
                photo = bitmap
                if (bitmap != null) render()
            }
        }
    }

    private fun withPhoto(view: TextView): TextView {
        val bitmap = photo ?: return view
        view.text = ""
        view.background = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(resources, bitmap).apply { isCircular = true }
        return view
    }
    private fun title(value: String, subtitle: String) {
        content.addView(NativeUi.text(this, value, 30, NativeUi.INK, true)); content.addView(NativeUi.space(this, 6)); content.addView(NativeUi.text(this, subtitle, 16, NativeUi.MUTED)); content.addView(NativeUi.space(this, 22))
    }
    private fun addMenu(parent: LinearLayout, title: String, subtitle: String, glyph: String, accent: Int = 0, action: () -> Unit): TextView {
        val card = NativeUi.card(this)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44) }
        val (fg, tint) = NativeUi.accent(accent)
        row.addView(iconTile(glyph, fg, tint, 44))
        val copy = NativeUi.column(this).apply { setPadding(dp(13), 0, dp(8), 0) }
        copy.addView(NativeUi.text(this, title, 16, NativeUi.INK, true)); copy.addView(NativeUi.space(this, 4)); val line = NativeUi.text(this, subtitle, 14, NativeUi.MUTED); copy.addView(line)
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(NativeUi.icon(this, "chevron", NativeUi.MUTED, 18)); card.addView(row)
        card.isClickable = true; card.isFocusable = true; card.contentDescription = "$title. $subtitle"; card.setOnClickListener { action() }; parent.addView(card)
        NativeUi.interactive(card, NativeUi.CARD_RADIUS)
        return line
    }
    private fun iconTile(kind: String, color: Int, bg: Int, size: Int): LinearLayout = NativeUi.column(this).apply {
        gravity = Gravity.CENTER; background = NativeUi.background(bg, NativeUi.CONTROL_RADIUS, this@MainActivity); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); addView(NativeUi.icon(this@MainActivity, kind, color, 24))
    }
    private fun setReminders(value: Boolean) { state.enabled = value; if (value) { notificationPermission(false); ReminderScheduler(this).reschedule(); ReminderScheduler(this).checkNow() } else ReminderScheduler(this).cancel() }
    private fun addSlot() {
        TimePickerDialog(this, { _, hour, minute ->
            val chosen = hour * 60 + minute
            if (chosen in state.reminderSlots) toast("Jam ${clock(chosen)} sudah ada.")
            else { state.reminderSlots = state.reminderSlots + chosen; ReminderScheduler(this).reschedule(); render() }
        }, 16, 0, true).show()
    }
    private fun chooseTime(start: Boolean) {
        val value = if (start) state.startMinute else state.endMinute
        TimePickerDialog(this, { _, hour, minute ->
            val chosen = hour * 60 + minute
            if ((start && chosen > state.endMinute) || (!start && chosen < state.startMinute)) toast("Jam akhir tidak boleh lebih awal dari jam mulai.")
            else { if (start) state.startMinute = chosen else state.endMinute = chosen; ReminderScheduler(this).reschedule(); render() }
        }, value / 60, value % 60, true).show()
    }
    private fun testAlarm() {
        AlertDialog.Builder(this).setTitle("Tes alarm sekarang?").setMessage("Tes mengikuti pengaturan suara perangkat, maksimal 60 detik. Tidak mengubah presensi.")
            .setNegativeButton("Batal", null).setPositiveButton("Tes") { _, _ ->
                notificationPermission(false)
                try { startForegroundService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_TEST_ALARM).putExtra(AlarmService.EXTRA_TEST, true).putExtra(AlarmService.EXTRA_MESSAGE, "Tes alarm. Tidak mengubah presensi.")) }
                catch (_: RuntimeException) { toast("Alarm tidak dapat dijalankan. Periksa izin dan suara perangkat.") }
            }.show()
    }
    private fun notificationPermission(open: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        else if (open) openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }
    private fun privacy() { AlertDialog.Builder(this).setTitle("Pendamping tidak resmi").setMessage("Tampilan mengikuti web MagangHub, tetapi aplikasi ini tidak berafiliasi dengan Kemnaker. Login tetap di situs SIAPKerja. Token disimpan terenkripsi hanya setelah persetujuan. Kirim otomatis opsional hanya mengirim laporan yang Anda tulis dan jadwalkan sendiri. Tidak ada koordinat palsu.\n\nPresensi native dikirim manual setelah tinjauan, atau terjadwal pada jam yang Anda pilih (bawaan 23.00). Menyimpan jadwal untuk tanggal lain berarti Anda menyetujuinya; jadwal untuk hari yang sedang berjalan tetap meminta persetujuan. Server tetap memvalidasi data. Jangan mengulang otomatis ketika hasil pengiriman belum pasti.\n\nPengingat 30 menit dapat tertunda oleh Android. Alarm 23.29 mengikuti waktu server, zona lokasi magang, bukan jam HP. Token kedaluwarsa memerlukan login ulang. Putus tautan menghapus sesi lokal, bukan akun resmi.").setPositiveButton("Tutup", null).show() }
    private fun shortDate(value: String): String = try { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("d MMM yyyy", locale)) } catch (_: Exception) { value }
    private fun clock(value: Int): String = "%02d.%02d".format(value / 60, value % 60)
    private fun zoneLabel(value: String) = when (value) { "Asia/Jakarta" -> "WIB"; "Asia/Makassar" -> "WITA"; "Asia/Jayapura" -> "WIT"; else -> value }
    private fun dp(value: Int) = NativeUi.dp(this, value)
    private fun openSettings(intent: Intent) {
        try { startActivity(intent) } catch (_: android.content.ActivityNotFoundException) { toast("Pengaturan ini tidak tersedia pada perangkat.") }
    }
    private fun toast(message: String) { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
}
