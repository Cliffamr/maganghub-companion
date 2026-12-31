package dev.kalane.maganghub

import android.Manifest
import android.app.AlertDialog
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Three pages: today with the lists of schedules and templates, a planner that picks report, date and time, and an editor.
 * Saving a schedule for a later date approves it; a schedule for today is sent only after the user reviews and approves it.
 */
class AutoSubmitActivity : ThemedActivity() {
    companion object {
        internal const val EXTRA_DATED_TODAY = "dated_today"
        private const val KEY_EDITOR = "auto_submit.editor"
        private const val KEY_PLAN = "auto_submit.plan"
        private const val KEY_PLAN_REPORT = "auto_submit.plan_report"
        private const val KEY_PLAN_DATE = "auto_submit.plan_date"
        private const val KEY_PLAN_MINUTE = "auto_submit.plan_minute"
        /** Planner choice for a report that is still to be written. */
        private const val WRITE_NEW = ""
        private const val KEY_DATED_DATE = "auto_submit.dated_date"
        private const val KEY_DATED_ID = "auto_submit.dated_id"
        private const val KEY_DATED_MINUTE = "auto_submit.dated_minute"
        private const val KEY_DATED_SOURCE = "auto_submit.dated_source"
        private const val REQUEST_FOREGROUND_LOCATION = 2401
        private const val REQUEST_BACKGROUND_LOCATION = 2402
        private const val REQUEST_NOTIFICATIONS = 2403
        private const val REQUEST_TEMPLATE_EXPORT = 2410
        private const val REQUEST_TEMPLATE_IMPORT = 2411
        private const val KEY_BACKUP_REQUEST = "template_backup.request"
        private const val MAX_NAME = 80
        private const val MAX_TEXT = 5_000
        private const val MIN_TEXT = 100
        private const val MAX_TITLE = 40
        private const val KEY_NAME = "auto_submit.name"
        private const val KEY_ACTIVITY = "auto_submit.activity"
        private const val KEY_LESSON = "auto_submit.lesson"
        private const val KEY_OBSTACLES = "auto_submit.obstacles"
        private const val KEY_TEMPLATE = "auto_submit.template"
        private const val KEY_WEEKDAYS = "auto_submit.weekdays"
        private val APPROVED = setOf("ARMED", "CLAIMED")
        /** Shown wherever saving a schedule for a later date also approves it. */
        private const val CONSENT = "Dengan menyimpan, Anda menyetujui laporan ini dikirim otomatis pada tanggal itu. Masih bisa diubah atau dihapus."
        /** Usual ends of a working day; the default send time joins them. */
        private val USUAL_TIMES = listOf(16, 17, 18, 19, 20, 21, 22).map { it * 60 }
        private val dayFormat = DateTimeFormatter.ofPattern("EEE", Locale.forLanguageTag("id-ID"))
        private val shortFormat = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.forLanguageTag("id-ID"))
    }

    private enum class Account { LOADING, LOGIN, PROBLEM, READY, CLOSED }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var alive = true
    private var backupRequest = 0
    private var backupBusy = false
    private var loading = false
    private var templatesLoading = false
    /** A stored change or an account check is running; page actions wait for it. */
    private var busy = false
    /** True shows the editor of one template or schedule. */
    private var editorOpen = false
    /** True shows the planner: which report, which date, what time. */
    private var planOpen = false
    /** Template id, [WRITE_NEW], or null while nothing is chosen. */
    private var planReport: String? = null
    private var planDate = ""
    private var planMinute = 0
    /** The template being edited; null in the editor means a new template, or a dated report when [datedDate] is set. */
    private var selectedTemplateId: String? = null
    private var templateList: List<ReportTemplate> = emptyList()
    /** Non-null while the editor holds the report for exactly this date instead of a reusable template. */
    private var datedDate: String? = null
    private var datedId: String? = null
    /** This report's own send time; null follows the default setting. */
    private var datedMinute: Int? = null
    private var datedSource = ""
    private var datedList: List<DatedReport> = emptyList()
    private var openTodayRequested = false
    private var scheduled: ScheduledReport? = null
    private var snapshot: AttendanceSnapshot? = null
    private var clock: JSONObject? = null
    private var account = Account.LOADING
    private var accountMessage = "Memuat status akun…"
    private val fieldHelpers = mutableMapOf<EditText, TextView>()
    private val interactedFields = mutableSetOf<EditText>()
    private val touchedFields = mutableSetOf<EditText>()
    private var validationAttempted = false
    /** Send minute captured when approval starts, so review, consent text and the armed record all show the same time. */
    private var pendingSendMinute = AutoSubmitPolicy.DEFAULT_SEND_MINUTE

    private lateinit var scrollView: ScrollView
    private lateinit var homeHeader: View
    private lateinit var editorHeader: View
    private lateinit var editorTitle: TextView
    private lateinit var statusView: TextView
    private lateinit var errorView: TextView
    private lateinit var homePage: LinearLayout
    private lateinit var todayPanel: LinearLayout
    private lateinit var scheduleRows: LinearLayout
    private lateinit var templateRows: LinearLayout
    private lateinit var settingRows: LinearLayout
    private lateinit var planPage: LinearLayout
    private lateinit var editorPage: LinearLayout
    private lateinit var editorNote: LinearLayout
    private lateinit var editorSettings: LinearLayout
    private lateinit var templateIdentity: LinearLayout
    private lateinit var weekdayPanel: LinearLayout
    private lateinit var weekdayBoxes: List<CheckBox>
    private lateinit var nameText: EditText
    private lateinit var typeButtons: LinearLayout
    private lateinit var presentFields: LinearLayout
    private lateinit var leaveFields: LinearLayout
    private lateinit var reasonText: EditText
    private var leaveMode = false
    private lateinit var activityText: EditText
    private lateinit var lessonText: EditText
    private lateinit var obstaclesText: EditText
    private lateinit var editorActions: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        backupRequest = savedInstanceState?.getInt(KEY_BACKUP_REQUEST, 0) ?: 0
        restoreDraft(savedInstanceState)
        openTodayRequested = intent.getBooleanExtra(EXTRA_DATED_TODAY, false)
        render()
        refreshTemplates()
        refreshAccountState()
    }

    override fun onResume() {
        super.onResume()
        if (themeRecreationPending) return
        if (!loading && SessionVault(this).hasSession() && snapshot == null) refreshAccountState()
        // A schedule can be sent or fail while this screen is in the background.
        refreshDated()
        refreshScheduled()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_BACKUP_REQUEST, backupRequest)
        outState.putBoolean(KEY_EDITOR, editorOpen)
        outState.putBoolean(KEY_PLAN, planOpen)
        outState.putString(KEY_PLAN_REPORT, planReport)
        outState.putString(KEY_PLAN_DATE, planDate)
        outState.putInt(KEY_PLAN_MINUTE, planMinute)
        outState.putString(KEY_NAME, nameText.text.toString())
        outState.putString(KEY_ACTIVITY, activityText.text.toString())
        outState.putString(KEY_LESSON, lessonText.text.toString())
        outState.putString(KEY_OBSTACLES, obstaclesText.text.toString())
        outState.putBoolean("template.leave", leaveMode)
        outState.putString("template.reason", reasonText.text.toString())
        outState.putString(KEY_TEMPLATE, selectedTemplateId)
        outState.putString(KEY_WEEKDAYS, AutoSubmitPolicy.weekdayCodes(selectedWeekdays()))
        outState.putString(KEY_DATED_DATE, datedDate)
        outState.putString(KEY_DATED_ID, datedId)
        outState.putInt(KEY_DATED_MINUTE, datedMinute ?: -1)
        outState.putString(KEY_DATED_SOURCE, datedSource)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        alive = false
        executor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Platform back; the editor and the planner return to the list first.")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (editorOpen || planOpen) leaveEditor() else super.onBackPressed()
    }

    private fun dp(value: Int) = NativeUi.dp(this, value)

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            background = NativeUi.pageBackground()
            isFillViewport = true
        }
        val body = NativeUi.column(this).apply { setPadding(dp(16), dp(12), dp(16), dp(32)); clipToPadding = false }
        scrollView = scroll
        scroll.addView(body)
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val focused = currentFocus as? EditText ?: return@addOnLayoutChangeListener
            focused.post { if (alive && focused.hasFocus()) focused.requestRectangleOnScreen(android.graphics.Rect(0, 0, focused.width, focused.height), true) }
        }

        homeHeader = NativeUi.pageHeader(this, "Kirim Otomatis") { finish() }
        // The 48dp back target starts outside the margin so its arrow lines up with the cards.
        body.addView(homeHeader, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = -dp(12) })
        val editing = NativeUi.pageHeader(this, "", "editor-back") { leaveEditor() }
        editorTitle = editing.getChildAt(1) as TextView
        editorHeader = editing
        body.addView(editing, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = -dp(12) })
        fun message() = NativeUi.text(this, "", 15, NativeUi.INK).apply {
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        statusView = message()
        body.addView(statusView)
        errorView = message().apply {
            setTextColor(NativeUi.DANGER)
            background = ScheduleViews.message(this@AutoSubmitActivity, "danger")
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
        }
        body.addView(errorView)

        homePage = NativeUi.column(this)
        buildHome(homePage)
        body.addView(homePage)
        planPage = NativeUi.column(this)
        body.addView(planPage)
        editorPage = NativeUi.column(this)
        buildEditor(editorPage)
        body.addView(editorPage)

        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun buildHome(page: LinearLayout) {
        todayPanel = NativeUi.column(this)
        page.addView(todayPanel)
        page.addView(ScheduleViews.section(this, "Jadwal kirim", "Tambah jadwal", "schedule_add") { addSchedule() })
        scheduleRows = ScheduleViews.list(this)
        page.addView(scheduleRows)
        page.addView(ScheduleViews.section(this, "Template saya", "Buat template", "template_add") { openTemplate(null) })
        templateRows = ScheduleViews.list(this)
        page.addView(templateRows)
        page.addView(ScheduleViews.section(this, "Pengaturan"))
        settingRows = ScheduleViews.list(this)
        page.addView(settingRows)
    }

    private fun buildEditor(page: LinearLayout) {
        editorNote = NativeUi.column(this)
        page.addView(editorNote)
        editorSettings = ScheduleViews.list(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) }
        page.addView(editorSettings)
        val form = ScheduleViews.card(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) }
        // The last field's helper line already ends with its own space.
        form.setPadding(dp(16), dp(16), dp(16), 0)
        templateIdentity = NativeUi.column(this)
        nameText = singleLineField(templateIdentity, "Nama template", MAX_NAME, "Misalnya Rapat mingguan")
        form.addView(templateIdentity)
        typeButtons = LinearLayout(this).apply { setPadding(0, 0, 0, dp(16)) }
        form.addView(typeButtons)
        presentFields = NativeUi.column(this)
        form.addView(presentFields)
        activityText = multilineField(presentFields, "Uraian aktivitas", "Kegiatan nyata yang dilakukan")
        lessonText = multilineField(presentFields, "Pembelajaran yang diperoleh", "Pembelajaran nyata yang diperoleh")
        obstaclesText = multilineField(presentFields, "Kendala yang dialami", "Kendala nyata yang dialami")
        leaveFields = NativeUi.column(this)
        reasonText = multilineField(leaveFields, "Keterangan izin", "Tuliskan alasan tidak hadir")
        form.addView(leaveFields)
        weekdayPanel = weekdayPicker().apply { visibility = View.GONE }
        form.addView(weekdayPanel)
        page.addView(form)
        editorActions = NativeUi.column(this)
        page.addView(editorActions)
    }

    private fun confirmTemplateExport() {
        if (backupBusy || backupRequest != 0) return
        AlertDialog.Builder(this).setTitle("Ekspor template lokal?")
            .setMessage("Berkas JSON tidak terenkripsi: nama, aktivitas, pembelajaran, kendala, keterangan izin, dan ID template dapat dibaca siapa pun yang memiliki berkas. Simpan di perangkat, bukan cloud. Laporan khusus tanggal, token, akun, profil, jadwal, persetujuan, dan GPS tidak diekspor.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Pilih berkas") { _, _ -> openTemplateDocument(REQUEST_TEMPLATE_EXPORT) }.show()
    }

    private fun openTemplateDocument(request: Int) {
        if (backupBusy || backupRequest != 0) return
        val action = if (request == REQUEST_TEMPLATE_EXPORT) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        if (request == REQUEST_TEMPLATE_EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "maganghub-templates.json")
        backupRequest = request
        try { startActivityForResult(intent, request) }
        catch (_: Exception) { backupRequest = 0; showError("Pemilih berkas tidak tersedia; template dan jadwal tidak berubah.") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode !in setOf(REQUEST_TEMPLATE_EXPORT, REQUEST_TEMPLATE_IMPORT) || backupRequest != requestCode) return
        backupRequest = 0
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (uri.scheme != "content" || backupBusy) { showError("Berkas tidak dapat diakses."); return }
        backupBusy = true
        executor.execute {
            var preview: List<ReportTemplate>? = null
            val failure = try {
                if (requestCode == REQUEST_TEMPLATE_EXPORT) {
                    val bytes = TemplateBackup.encode(AutoSubmitStore(this).templates())
                    (contentResolver.openOutputStream(uri, "wt") ?: error("Tidak ada stream")).use { it.write(bytes); it.flush() }
                } else {
                    preview = (contentResolver.openInputStream(uri) ?: error("Tidak ada stream")).use { TemplateBackup.read(it) }
                }
                null
            } catch (_: Exception) { "Berkas gagal dibaca atau disimpan. Periksa format dan batas 1 MiB; template dan jadwal tidak berubah. Ekspor gagal dapat meninggalkan berkas tidak lengkap." }
            if (!alive) return@execute
            runOnUiThread {
                backupBusy = false
                if (failure != null) showError(failure)
                else if (preview != null) previewTemplateImport(preview!!)
                else showStatus("Template diekspor sebagai JSON tidak terenkripsi. Simpan berkas dengan aman.", "success")
            }
        }
    }

    private fun previewTemplateImport(items: List<ReportTemplate>) {
        if (backupBusy || items.isEmpty()) { showError("Tidak ada template untuk diimpor."); return }
        val body = NativeUi.column(this)
        body.setPadding(NativeUi.dp(this, 16), 0, NativeUi.dp(this, 16), 0)
        body.addView(NativeUi.text(this, "${items.size} template akan ditambahkan, tanpa menimpa template lama. ID bentrok diganti. Jadwal dan persetujuan tidak diimpor atau diubah. Tinjau isi sebelum konfirmasi.", 14, NativeUi.MUTED))
        items.forEach { item ->
            body.addView(NativeUi.text(this, item.name, 17, NativeUi.INK, true))
            body.addView(NativeUi.text(this, item.leaveReason?.let { "Keterangan izin\n$it" } ?: "Aktivitas\n${item.activity}\n\nPembelajaran\n${item.lesson}\n\nKendala\n${item.obstacles}\n", 14, NativeUi.INK))
        }
        val dialog = AlertDialog.Builder(this).setTitle("Pratinjau impor template")
            .setView(ScrollView(this).apply { addView(body) }).setNegativeButton("Batal", null)
            .setPositiveButton("Impor template") { _, _ ->
                if (!backupBusy) {
                    backupBusy = true
                    executor.execute {
                        val failure = try { AutoSubmitStore(this).importTemplates(items); null }
                        catch (_: Exception) { "Impor ditolak; periksa batas gabungan 20 template. Template dan jadwal tidak berubah." }
                        if (!alive) return@execute
                        runOnUiThread {
                            backupBusy = false
                            if (failure != null) showError(failure) else {
                                showStatus("${items.size} template diimpor. Jadwal dan persetujuan tetap tidak berubah.", "success")
                                refreshTemplates()
                            }
                        }
                    }
                }
            }.create()
        dialog.show()
    }

    private fun singleLineField(parent: LinearLayout, labelText: String, maxLength: Int, hintText: String): EditText {
        val fieldLabel = label(labelText)
        parent.addView(fieldLabel)
        val field = EditText(this).apply {
            id = View.generateViewId()
            hint = hintText
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(NativeUi.INK)
            setHintTextColor(NativeUi.MUTED)
            textSize = 16f
            minHeight = dp(52)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
            background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this@AutoSubmitActivity, NativeUi.CONTROL_BORDER)
        }
        fieldLabel.labelFor = field.id
        parent.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        attachHelper(parent, field, 1, maxLength)
        return field
    }

    private fun multilineField(parent: LinearLayout, labelText: String, hintText: String): EditText {
        val fieldLabel = label(labelText)
        parent.addView(fieldLabel)
        val field = EditText(this).apply {
            id = View.generateViewId()
            hint = hintText
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            setTextColor(NativeUi.INK)
            setHintTextColor(NativeUi.MUTED)
            textSize = 16f
            minHeight = dp(112)
            minLines = 3
            setPadding(dp(12), dp(12), dp(12), dp(12))
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this@AutoSubmitActivity, NativeUi.CONTROL_BORDER)
        }
        fieldLabel.labelFor = field.id
        parent.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        attachHelper(parent, field, MIN_TEXT, MAX_TEXT)
        return field
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun attachHelper(parent: LinearLayout, field: EditText, minimum: Int, maximum: Int) {
        val helper = NativeUi.text(this, "", 13, NativeUi.MUTED).apply {
            setPadding(0, dp(6), 0, dp(16))
        }
        NativeUi.interactive(field, role = EditText::class.java.name)
        fieldHelpers[field] = helper
        parent.addView(helper)
        fun refresh() {
            val length = field.text.toString().trim().length
            val invalid = length !in minimum..maximum && (validationAttempted || field in interactedFields)
            helper.text = lengthLabel(length, minimum, maximum)
            helper.setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
            field.error = if (invalid) "Isian harus $minimum-$maximum karakter." else null
            field.background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this, if (invalid) NativeUi.DANGER else if (field.hasFocus()) ScheduleViews.link else NativeUi.CONTROL_BORDER)
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (field.hasFocus()) interactedFields += field; refresh() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        field.setOnTouchListener { _, event -> if (event.actionMasked == android.view.MotionEvent.ACTION_UP) touchedFields += field; false }
        field.setOnFocusChangeListener { view, focused ->
            if (!focused && FieldValidationPolicy.countsAsInteraction(field in touchedFields, view.isEnabled, view.isShown)) interactedFields += field
            refresh()
        }
        refresh()
    }

    /** What is still missing first; the count alone once the text is long enough. */
    private fun lengthLabel(length: Int, minimum: Int, maximum: Int) = when {
        length >= minimum -> "$length / $maximum karakter"
        minimum == 1 -> "Wajib diisi"
        else -> "$length karakter, minimal $minimum"
    }

    /** Seven day toggles; two rows keep every target 48dp tall and readable at 320dp. */
    private fun weekdayPicker(): LinearLayout {
        val group = NativeUi.column(this)
        group.addView(label("Berlaku pada hari"))
        group.addView(NativeUi.text(this, "Hanya penanda pada daftar template; tidak menjadwalkan pengiriman.", 13, NativeUi.MUTED))
        val short = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
        val full = listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")
        val boxes = short.mapIndexed { index, name ->
            CheckBox(this).apply {
                text = name; textSize = 15f; setTextColor(NativeUi.INK)
                minHeight = dp(48)
                contentDescription = "Berlaku hari ${full[index]}"
            }
        }
        weekdayBoxes = boxes
        listOf(boxes.subList(0, 4), boxes.subList(4, 7)).forEach { chunk ->
            val row = LinearLayout(this)
            chunk.forEach { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
            if (chunk.size < 4) row.addView(View(this), LinearLayout.LayoutParams(0, 1, (4 - chunk.size).toFloat()))
            group.addView(row)
        }
        group.setPadding(0, 0, 0, dp(12))
        return group
    }

    private fun selectedWeekdays(): Set<Int> =
        if (!::weekdayBoxes.isInitialized) emptySet() else weekdayBoxes.mapIndexedNotNull { index, box -> if (box.isChecked) index + 1 else null }.toSet()

    private fun showWeekdays(days: Set<Int>) {
        if (::weekdayBoxes.isInitialized) weekdayBoxes.forEachIndexed { index, box -> box.isChecked = (index + 1) in days }
    }

    private fun label(value: String): TextView = NativeUi.text(this, value, 15, NativeUi.INK, true)

    private fun refreshAccountState() {
        if (!SessionVault(this).hasSession()) {
            snapshot = null
            clock = null
            showAccount(Account.LOGIN, "Login resmi diperlukan untuk memeriksa tanggal dan status akun.")
            return
        }
        if (loading) return
        loading = true
        showAccount(Account.LOADING, "Memeriksa waktu server dan status laporan…")
        executor.execute {
            val result = try {
                val loaded = AttendanceRepository(this).load()
                loaded to AppState(this).serverClock()
            } catch (_: Exception) {
                null
            }
            if (!alive) return@execute
            // The account and the server clock are fresh now, so today's approved schedule can be set.
            if (result != null) refreshScheduled()
            runOnUiThread {
                loading = false
                snapshot = result?.first
                clock = result?.second
                if (result == null) showAccount(Account.PROBLEM, "Periksa koneksi, atau login resmi lagi.")
                else {
                    renderSnapshotStatus()
                    openTodayIfRequested()
                }
            }
        }
    }

    private fun renderSnapshotStatus() {
        val current = snapshot
        if (current == null || clock == null) {
            showAccount(Account.PROBLEM, "Waktu server atau zona lokasi magang belum terverifikasi.")
            return
        }
        val recorded = current.attendance != null || current.log != null
        if (current.editable && !recorded && !current.surveyBlocked) showAccount(Account.READY, "")
        else showAccount(Account.CLOSED, current.blockReason.ifBlank { if (recorded) "Presensi hari ini sudah tercatat." else "Hari ini tidak memenuhi syarat kirim otomatis." })
    }

    private fun showAccount(value: Account, message: String) {
        account = value
        accountMessage = message
        render()
    }

    private fun render() {
        val home = !editorOpen && !planOpen
        fun show(view: View, visible: Boolean) { view.visibility = if (visible) View.VISIBLE else View.GONE }
        show(homeHeader, home); show(homePage, home)
        show(editorHeader, !home); show(planPage, planOpen); show(editorPage, editorOpen)
        renderToday()
        renderSchedules()
        renderTemplates()
        renderSettings()
        renderPlanner()
        renderEditor()
    }

    /** Today's schedule belongs to the panel on top while the account can be read; otherwise the list shows it. */
    private fun todayReport(today: String): DatedReport? =
        if (account == Account.LOGIN || account == Account.PROBLEM) null else datedList.firstOrNull { it.date == today }

    /** An approval without a stored report: already sent, or approved straight from a template in an older version. */
    private fun loosePlan(today: String): ScheduledReport? = scheduled?.takeIf { plan ->
        plan.state != "CANCELLED" && (plan.date >= today || plan.state == "UNCERTAIN") && datedList.none { it.id == plan.templateId && it.date == plan.date }
    }

    private fun renderToday() {
        todayPanel.removeAllViews()
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val report = todayReport(today)
        val plan = scheduled
        fun panel(label: String, state: DatedState?, title: String, time: String, note: String, button: String = "", primary: Boolean = true, tag: String = "today_action", action: () -> Unit = {}) {
            todayPanel.addView(ScheduleViews.today(this, label, state, title, time, note).apply {
                if (button.isNotEmpty()) addView(NativeUi.button(this@AutoSubmitActivity, button, primary, action).apply { this.tag = tag; isEnabled = !busy; (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16) })
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12)
            })
        }
        val label = if (today.isEmpty()) "Hari ini" else "Hari ini, ${LocalDate.parse(today).format(shortFormat)}"
        when {
            account == Account.LOGIN || account == Account.PROBLEM && !SessionVault(this).hasSession() ->
                panel("Akun", null, "Masuk dulu untuk kirim otomatis", "", accountMessage, "Login resmi", tag = "auto_submit_login") { startActivity(Intent(this, LoginActivity::class.java)) }
            account == Account.PROBLEM -> {
                panel("Akun", null, "Status akun belum terbaca", "", accountMessage, "Coba lagi") { refreshAccountState() }
                (todayPanel.getChildAt(0) as LinearLayout).addView(NativeUi.button(this, "Login resmi", false) { startActivity(Intent(this, LoginActivity::class.java)) }.apply { tag = "auto_submit_login" })
            }
            report != null -> {
                val state = DatedReportPolicy.state(report, today, plan, AutoSubmitTime(this).get(), DatedReportPolicy.minuteOf(server))
                val time = AutoSubmitPolicy.timeLabel(DatedReportPolicy.sendMinute(report, plan, AutoSubmitTime(this).get()))
                val result = plan?.takeIf { it.templateId == report.id && it.date == report.date && it.state in setOf("FAILED", "UNCERTAIN", "SKIPPED") }?.message
                val closed = if (account == Account.CLOSED) accountMessage else null
                when (state) {
                    DatedState.PENDING -> panel(label, state, titleOf(report), "Dikirim pukul $time setelah disetujui", result ?: closed ?: "Tanpa persetujuan, laporan tidak dikirim.", "Periksa dan setujui", closed == null) { openDated(today) }
                    DatedState.APPROVED -> panel(label, state, titleOf(report), "Dikirim otomatis sekitar pukul $time", closed ?: if (report.leaveReason != null) "Pastikan internet tersambung saat itu." else "Pastikan lokasi HP dan internet menyala saat itu.", "Lihat laporan", false) { openDated(today) }
                    DatedState.TOO_LATE -> panel(label, state, titleOf(report), "Jam kirimnya pukul $time", result ?: closed ?: "Ubah jam kirimnya, atau isi presensi sendiri.", "Ubah jam kirim", closed == null) { openDated(today) }
                    else -> panel(label, state, titleOf(report), "Pukul $time", result ?: closed.orEmpty(), "Lihat laporan", false) { openDated(today) }
                }
            }
            loosePlan(today)?.date == today && today.isNotEmpty() -> loosePlan(today)!!.let { own ->
                panel(label, DatedReportPolicy.planState(own.state), if (own.state == "SENT") "Laporan hari ini" else "Kiriman hari ini", "Pukul ${AutoSubmitPolicy.timeLabel(own.sendMinute)}", own.message,
                    if (own.state in APPROVED) "Batalkan pengiriman" else "", false) { confirmCancelSchedule() }
            }
            account == Account.LOADING -> panel(label, null, "Memeriksa akun…", "", accountMessage)
            account == Account.CLOSED -> panel(label, null, accountMessage, "", "")
            else -> panel(label, null, "Belum ada jadwal hari ini", "", "Jadwal untuk hari lain langsung disetujui saat disimpan. Jadwal hari ini perlu Anda setujui dulu.")
        }
        missingPermission(report?.leaveReason == null)?.let { missing -> todayPanel.addView(ScheduleViews.banner(this, "warning", "alert", missing.button, missing.note, missing.request).apply { tag = "permission" }) }
    }

    /** The template's name, else the first words of the text. */
    private fun titleOf(report: DatedReport): String = if (report.leaveReason != null) {
        if (report.source.isBlank()) "Izin dengan keterangan" else "Izin: ${report.source}"
    } else report.source.ifBlank {
        val text = report.activity.replace('\n', ' ')
        if (text.length > MAX_TITLE) text.take(MAX_TITLE).substringBeforeLast(' ').trimEnd(' ', ',', '.') + "…" else text
    }

    private fun renderSchedules() {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val minute = DatedReportPolicy.minuteOf(server)
        val default = AutoSubmitTime(this).get()
        val plan = scheduled
        val rows = mutableListOf<View>()
        val readable = account != Account.LOGIN && account != Account.PROBLEM
        loosePlan(today)?.takeIf { !readable || it.date != today }?.let { own ->
            rows += ScheduleViews.row(this, ScheduleViews.dateTile(this, LocalDate.parse(own.date)), "Laporan terkirim otomatis", whenLabel(own.date, own.sendMinute), DatedReportPolicy.planState(own.state)) { openPlan(own) }
        }
        val shownAbove = todayReport(today)
        datedList.filter { it !== shownAbove }.sortedWith(compareBy({ it.date < today }, { it.date })).forEach { report ->
            rows += ScheduleViews.row(this, ScheduleViews.dateTile(this, LocalDate.parse(report.date)), titleOf(report),
                whenLabel(report.date, DatedReportPolicy.sendMinute(report, plan, default)), DatedReportPolicy.state(report, today, plan, default, minute)) { openDated(report.date) }
        }
        if (rows.isEmpty()) rows += ScheduleViews.hint(this, if (shownAbove == null) "Belum ada jadwal." else "Belum ada jadwal lain.")
        ScheduleViews.rows(scheduleRows, rows)
    }

    private fun renderTemplates() {
        val rows: List<View> = templateList.map { template ->
            val days = if (template.weekdays.isEmpty()) "" else AutoSubmitPolicy.weekdayLabel(template.weekdays)
            ScheduleViews.row(this, ScheduleViews.glyph(this, "document"), template.name, if (template.isLeave) "Izin dengan keterangan" else days) { openTemplate(template) }
        }
        ScheduleViews.rows(templateRows, rows.ifEmpty { listOf(ScheduleViews.hint(this, "Belum ada template. Buat untuk kegiatan yang sering Anda lakukan.")) })
    }

    private fun renderSettings() = ScheduleViews.rows(settingRows, listOf(
        ScheduleViews.row(this, ScheduleViews.glyph(this, "clock"), "Jam kirim bawaan", trail = AutoSubmitPolicy.timeLabel(AutoSubmitTime(this).get())) { chooseSendTime() }.apply { tag = "default_time" },
        ScheduleViews.row(this, ScheduleViews.glyph(this, "upload"), "Ekspor template") { confirmTemplateExport() }.apply { tag = "template_backup_export" },
        ScheduleViews.row(this, ScheduleViews.glyph(this, "download"), "Impor template") { openTemplateDocument(REQUEST_TEMPLATE_IMPORT) }.apply { tag = "template_backup_import" }))

    private fun whenLabel(date: String, minute: Int) = "${LocalDate.parse(date).format(shortFormat)}, pukul ${AutoSubmitPolicy.timeLabel(minute)}"

    /** Report, date and time on one page, in the order they are decided. */
    private fun renderPlanner() {
        planPage.removeAllViews()
        if (!planOpen) return
        editorTitle.text = "Jadwal baru"
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        if (!AutoSubmitPolicy.validDate(today)) { planPage.addView(ScheduleViews.banner(this, "warning", "alert", "Tanggal server belum tersedia", "Periksa koneksi atau login resmi, lalu coba lagi.")); return }
        // Rebuilding would drop the focus of the choice just made, so it returns to the same tag.
        fun choose(tag: Any?, change: () -> Unit) {
            change(); render()
            planPage.findViewWithTag<View>(tag)?.let {
                if (getSystemService(android.view.accessibility.AccessibilityManager::class.java).isTouchExplorationEnabled) it.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
                else if (!it.isInTouchMode) it.requestFocus()
            }
        }
        val available = templateList
        val template = available.firstOrNull { it.id == planReport }
        if (planReport != WRITE_NEW && template == null) planReport = null
        if (available.isEmpty()) planReport = WRITE_NEW
        else {
            planPage.addView(ScheduleViews.section(this, "Laporan"))
            val choices = available.map { it.id to if (it.isLeave) "Izin: ${it.name}" else it.name } + (WRITE_NEW to "Tulis laporan baru")
            planPage.addView(ScheduleViews.list(this).also { list ->
                ScheduleViews.rows(list, choices.map { (id, name) ->
                    ScheduleViews.row(this, null, name, selected = planReport == id) { choose("plan_report_$id") { planReport = id } }.apply { tag = "plan_report_$id" }
                })
            })
        }
        val first = LocalDate.parse(today)
        val days = (0L..6L).map { first.plusDays(it) }
        val date = LocalDate.parse(planDate)
        planPage.addView(ScheduleViews.section(this, "Tanggal"))
        planPage.addView(NativeUi.column(this).also { grid ->
            ScheduleViews.grid(grid, days.map { day ->
                val spoken = DatedReportPolicy.label(day.toString())
                ScheduleViews.cell(this, if (day == first) "Hari ini" else day.format(dayFormat), day.dayOfMonth.toString(), day == date, true, spoken) { choose(spoken) { planDate = day.toString() } }
            } + date.takeIf { it !in days }.let { far ->
                ScheduleViews.cell(this, if (far == null) "Tanggal" else far.format(DateTimeFormatter.ofPattern("MMM", Locale.forLanguageTag("id-ID"))), far?.dayOfMonth?.toString() ?: "Lain", far != null, true, "Pilih tanggal lain") { pickDate { choose("Pilih tanggal lain") { planDate = it } } }
            })
        })
        val now = if (planDate == today) DatedReportPolicy.minuteOf(server) ?: 0 else -1
        val times = (listOf(AutoSubmitTime(this).get()) + USUAL_TIMES).distinct().take(7).sorted()
        planPage.addView(ScheduleViews.section(this, "Jam kirim"))
        planPage.addView(NativeUi.column(this).also { grid ->
            ScheduleViews.grid(grid, times.map { minute ->
                val name = AutoSubmitPolicy.timeLabel(minute)
                ScheduleViews.cell(this, "", name, minute == planMinute, minute > now, "Pukul $name") { choose("Pukul $name") { planMinute = minute } }
            } + ScheduleViews.cell(this, "", if (planMinute in times) "Lain" else AutoSubmitPolicy.timeLabel(planMinute), planMinute !in times, true, "Pilih jam lain") {
                pickMinute(planMinute) { choose("Pilih jam lain") { planMinute = it } }
            })
        })
        val replaced = datedList.firstOrNull { it.date == planDate }
        val late = planMinute <= now
        planPage.addView(NativeUi.text(this, whenLabel(planDate, planMinute), 18, NativeUi.INK, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        planPage.addView(NativeUi.text(this, when {
            late -> "Jam ini sudah lewat hari ini. Pilih jam lain."
            planReport == null -> "Pilih laporan yang akan dikirim."
            replaced != null -> "Tanggal ini sudah punya jadwal: ${titleOf(replaced)}."
            planDate == today -> "Setelah ini Anda diminta memeriksa dan menyetujuinya."
            approver() == null -> "Masuk dulu supaya jadwal ini bisa disetujui. Tanpa persetujuan, laporan tidak dikirim."
            planReport == WRITE_NEW -> "Berikutnya, tulis isi laporannya."
            else -> CONSENT
        }, 14, if (late) NativeUi.DANGER else NativeUi.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        planPage.addView(NativeUi.button(this, if (planReport == WRITE_NEW) "Lanjut tulis laporan" else "Simpan jadwal", true) {
            if (template != null) placeTemplate(template, planDate, planMinute) else writeDated(planDate, planMinute)
        }.apply { tag = "plan_save"; isEnabled = !busy && !late && planReport != null; alpha = if (isEnabled) 1f else .5f; (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16) })
    }

    /** Shows only what can be done with this template or date right now. */
    private fun renderEditor() {
        editorActions.removeAllViews()
        editorNote.removeAllViews()
        if (!editorOpen) return
        fun action(label: String, primary: Boolean, enabled: Boolean = true, run: () -> Unit) {
            editorActions.addView(NativeUi.button(this, label, primary, run).apply { isEnabled = enabled && !busy; alpha = if (isEnabled) 1f else 0.52f })
        }
        fun remove(label: String, run: () -> Unit) {
            editorActions.addView(ScheduleViews.textButton(this, label, NativeUi.DANGER, run).apply { isEnabled = !busy; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) } })
        }
        val date = datedDate
        presentFields.visibility = if (leaveMode) View.GONE else View.VISIBLE
        leaveFields.visibility = if (leaveMode) View.VISIBLE else View.GONE
        templateIdentity.visibility = if (date == null) View.VISIBLE else View.GONE
        editorSettings.visibility = if (date == null) View.GONE else View.VISIBLE
        val fields = listOf(activityText, lessonText, obstaclesText, reasonText)
        val today = AppState(this).today()
        val plan = scheduled?.takeIf { it.date == date && it.templateId == datedId }
        val approved = plan?.state in APPROVED || date == today && todaysApproval()
        val past = date != null && today.isNotEmpty() && date < today
        val editable = !approved && !past
        typeButtons.removeAllViews()
        typeButtons.orientation = if (ScheduleViews.compact(this)) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        listOf("Hadir", "Izin").forEachIndexed { index, label ->
            val leave = index == 1
            val button = NativeUi.button(this, label, leaveMode == leave) {
                if (leaveMode != leave) {
                    if (date != null) datedSource = ""
                    leaveMode = leave
                    validationAttempted = false
                    errorView.visibility = View.GONE
                    renderEditor()
                }
            }.apply {
                isSelected = leaveMode == leave
                isEnabled = !busy && editable
                contentDescription = if (leave) "Izin dengan keterangan" else label
            }
            if (typeButtons.orientation == LinearLayout.HORIZONTAL) {
                button.layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { if (leave) marginStart = dp(8) }
            }
            typeButtons.addView(button)
        }
        if (date == null) {
            fields.forEach { it.isEnabled = true }
            val saved = selectedTemplateId != null
            editorTitle.text = if (saved) "Edit template" else "Template baru"
            action("Simpan template", true) { saveTemplate(false) }
            action("Simpan dan jadwalkan", false) { saveTemplate(true) }
            if (saved) {
                action("Gunakan di form presensi", false) { useInAttendanceForm() }
                remove("Hapus template") { confirmDeleteTemplate() }
            }
            return
        }
        val stored = datedList.firstOrNull { it.date == date }
        val saved = stored != null
        val time = AutoSubmitPolicy.timeLabel(plan?.takeIf { it.state in APPROVED }?.sendMinute ?: currentSendMinute())
        val blocked = date == today && !approved && DatedReportPolicy.blocksNewPlan(scheduled, today)
        fields.forEach { it.isEnabled = editable }
        editorTitle.text = DatedReportPolicy.label(date)
        fun note(tone: String, icon: String, title: String, detail: String) = editorNote.addView(ScheduleViews.banner(this, tone, icon, title, detail))
        when {
            approved -> note("success", "check-circle", "Sudah disetujui", "Dikirim otomatis sekitar pukul $time. Batalkan dulu kalau ingin mengubah isinya.")
            past -> note("neutral", "calendar", "Tanggal ini sudah lewat", "Laporan ini tidak dikirim lagi. Hasil pengiriman ada di riwayat.")
            blocked -> note("warning", "alert", "Belum bisa disetujui", "Hari ini sudah ada kiriman yang disetujui atau hasilnya belum pasti.")
            date == today -> note("warning", "edit", "Perlu disetujui", if (leaveMode) "Periksa keterangan izin dan jam kirim." else "Sesuaikan isinya dengan kegiatan hari ini, lalu setujui.")
            approver() == null -> note("warning", "alert", "Belum bisa disetujui", "Masuk dulu, lalu simpan jadwal ini. Tanpa persetujuan, laporan tidak dikirim.")
            stored?.approved == true -> note("success", "check-circle", "Sudah disetujui", "Dikirim otomatis pada tanggal ini sekitar pukul $time. Perubahan yang Anda simpan ikut disetujui.")
            saved -> note("warning", "alert", "Belum disetujui", CONSENT)
            else -> note("info", "clock", "Dikirim otomatis pukul $time", CONSENT)
        }
        val settings = mutableListOf<View>(ScheduleViews.row(this, ScheduleViews.glyph(this, "clock"), "Jam kirim", trail = time) { pickMinute(currentSendMinute()) { datedMinute = it; render() } }.apply { tag = "dated_time" })
        if (templateList.isNotEmpty() || datedSource.isNotEmpty()) settings += ScheduleViews.row(this, ScheduleViews.glyph(this, "document"), "Isi dari template", datedSource) {
            if (templateList.isEmpty()) showError("Belum ada template.") else chooseTemplate { whenSaved { copyTemplate(it) } }
        }.apply { tag = "dated_template" }
        settings.forEach { it.isEnabled = editable && !busy }
        ScheduleViews.rows(editorSettings, settings)
        when {
            approved -> action("Batalkan pengiriman", false) { confirmCancelSchedule() }
            past -> Unit
            date == today -> {
                action(if (busy) "Memproses…" else "Setujui kirim pukul $time", true, !blocked) { beginSchedule() }
                action("Simpan, setujui nanti", false) { saveDated() }
                if (saved) action("Gunakan di form presensi", false) { useInAttendanceForm() }
            }
            else -> action(if (leaveMode) "Simpan dan setujui izin" else "Simpan jadwal", true) { saveDated() }
        }
        if (saved && !approved) remove("Hapus jadwal") { confirmDeleteDated() }
    }

    private fun refreshDated() {
        executor.execute {
            val result = try { AutoSubmitStore(this).dated() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                if (result == null) { showError("Jadwal kirim belum dapat dibuka."); return@runOnUiThread }
                datedList = result
                result.firstOrNull { it.date == datedDate }?.let { datedId = it.id }
                render()
                openTodayIfRequested()
            }
        }
    }

    /** The approval notification lands here; waits until both the stored report and the server date are known. */
    private fun openTodayIfRequested() {
        val today = AppState(this).today()
        if (!openTodayRequested || datedDate != null || datedList.none { it.date == today }) return
        openTodayRequested = false
        intent.removeExtra(EXTRA_DATED_TODAY)
        whenSaved { openDated(today) }
    }

    private fun addSchedule() = openPlanner(null)

    /** Starts on the first date without a schedule whose usual time has not passed. */
    private fun openPlanner(report: String?) {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        if (!AutoSubmitPolicy.validDate(today)) {
            showError("Tanggal server belum tersedia. Periksa koneksi atau login resmi, lalu coba lagi.")
            refreshAccountState()
            return
        }
        planReport = report
        planMinute = AutoSubmitTime(this).get()
        val late = (DatedReportPolicy.minuteOf(server) ?: 0) >= planMinute
        val first = LocalDate.parse(today)
        val free = (0L..DatedReportPolicy.MAX_DAYS_AHEAD).map { first.plusDays(it).toString() }
            .firstOrNull { day -> datedList.none { it.date == day } && !(day == today && (late || account == Account.CLOSED || loosePlan(today)?.date == today)) }
        planDate = free ?: today
        clearDated()
        selectedTemplateId = null
        showPage(false, "", "", "", "", emptySet(), planner = true)
    }

    private fun chooseTemplate(chosen: (ReportTemplate) -> Unit) {
        val items = templateList
        AlertDialog.Builder(this).setTitle("Salin isi dari template mana?")
            .setItems(items.map { if (it.isLeave) "Izin: ${it.name}" else it.name }.toTypedArray()) { _, index -> chosen(items[index]) }
            .setNegativeButton("Batal", null).show()
    }

    /** Server dates only: today through the limit. */
    private fun pickDate(chosen: (String) -> Unit) {
        val today = AppState(this).today()
        if (!AutoSubmitPolicy.validDate(today)) {
            showError("Tanggal server belum tersedia. Periksa koneksi atau login resmi, lalu coba lagi.")
            refreshAccountState()
            return
        }
        val first = LocalDate.parse(today)
        // The phone's zone only positions the picker; the choice is checked against the server date.
        fun millis(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        android.app.DatePickerDialog(this, { _, year, month, day ->
            val date = LocalDate.of(year, month + 1, day).toString()
            if (DatedReportPolicy.selectable(date, AppState(this).today())) chosen(date)
            else showError("Pilih tanggal hari ini sampai ${DatedReportPolicy.MAX_DAYS_AHEAD} hari ke depan menurut waktu server.")
        }, first.year, first.monthValue - 1, first.dayOfMonth).apply {
            datePicker.minDate = millis(first)
            datePicker.maxDate = millis(first.plusDays(DatedReportPolicy.MAX_DAYS_AHEAD))
        }.show()
    }

    private fun alreadyPassed(date: String, minute: Int): Boolean {
        val server = AppState(this).serverClock()
        if (date != server?.optString("today") || (DatedReportPolicy.minuteOf(server) ?: 0) < minute) return false
        showError("Pukul ${AutoSubmitPolicy.timeLabel(minute)} hari ini sudah lewat menurut waktu server. Pilih jam atau tanggal lain.")
        return true
    }

    /** Copies the template into that date's report, so later template edits do not change what was scheduled. */
    private fun placeTemplate(template: ReportTemplate, date: String, minute: Int) {
        if (alreadyPassed(date, minute)) return
        val existing = datedList.firstOrNull { it.date == date }
        val report = DatedReport(existing?.id ?: UUID.randomUUID().toString(), date, template.activity, template.lesson, template.obstacles, minute, template.name, approvalFor(date), template.leaveReason)
        val save = {
            changeDated({ AutoSubmitStore(this).saveDated(report) }) {
                if (date == AppState(this).today()) { openDated(date); beginSchedule() }
                else { showHome(); showStatus(savedMessage(report), "success") }
            }
        }
        if (report.leaveReason != null && date != AppState(this).today()) {
            val title = if (existing == null) "Jadwalkan izin?" else "Ganti jadwal dengan izin?"
            AlertDialog.Builder(this).setTitle(title)
                .setMessage("${whenLabel(date, minute)}\n\n${report.leaveReason}\n\n$CONSENT")
                .setNegativeButton("Batal", null).setPositiveButton("Simpan jadwal") { _, _ -> save() }.show()
            return
        }
        if (existing == null) { save(); return }
        AlertDialog.Builder(this)
            .setTitle("Ganti jadwal ${DatedReportPolicy.label(date)}?")
            .setMessage("Tanggal ini sudah punya jadwal, dan satu tanggal hanya untuk satu laporan. Isinya diganti dengan ${template.name}, pukul ${AutoSubmitPolicy.timeLabel(minute)}.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ganti") { _, _ -> save() }
            .show()
    }

    /** The signed-in account that can approve, or null. */
    private fun approver(): String? = SessionVault(this).ownerId()?.takeIf(AutoSubmitPolicy::validUuid)

    /** Saving approves a later date only; today always asks separately. */
    private fun approvalFor(date: String): String {
        val today = AppState(this).today()
        return if (today.isEmpty() || date <= today) "" else approver().orEmpty()
    }

    private fun writeDated(date: String, minute: Int) {
        if (alreadyPassed(date, minute)) return
        val exists = datedList.any { it.date == date }
        openDated(date)
        if (exists) { showStatus("Tanggal ini sudah punya jadwal. Ubah isinya di sini.", "neutral"); return }
        datedMinute = minute
        render()
    }

    private fun copyTemplate(template: ReportTemplate) {
        leaveMode = template.isLeave
        reasonText.setText(template.leaveReason.orEmpty())
        activityText.setText(template.activity)
        lessonText.setText(template.lesson)
        obstaclesText.setText(template.obstacles)
        datedSource = template.name
        render()
    }

    /** The time the editor is about: the dated report's own time, else the default setting. */
    private fun currentSendMinute(): Int = datedMinute?.takeIf { datedDate != null } ?: AutoSubmitTime(this).get()

    private fun openDated(date: String) {
        val saved = datedList.firstOrNull { it.date == date }
        datedDate = date
        datedId = saved?.id ?: UUID.randomUUID().toString()
        selectedTemplateId = null
        datedMinute = saved?.sendMinute
        datedSource = saved?.source.orEmpty()
        showPage(true, "", saved?.activity, saved?.lesson, saved?.obstacles, emptySet(), reason = saved?.leaveReason)
    }

    private fun openTemplate(template: ReportTemplate?) {
        clearDated()
        selectedTemplateId = template?.id
        showPage(true, template?.name, template?.activity, template?.lesson, template?.obstacles, template?.weekdays.orEmpty(), reason = template?.leaveReason)
    }

    private fun showHome() {
        clearDated()
        selectedTemplateId = null
        showPage(false, "", "", "", "", emptySet())
    }

    private fun clearDated() {
        datedDate = null
        datedId = null
        datedMinute = null
        datedSource = ""
    }

    private fun showPage(editor: Boolean, name: String?, activity: String?, lesson: String?, obstacles: String?, weekdays: Set<Int>, planner: Boolean = false, reason: String? = null) {
        currentFocus?.let {
            it.clearFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
        }
        editorOpen = editor
        planOpen = planner
        validationAttempted = false
        interactedFields.clear()
        touchedFields.clear()
        leaveMode = reason != null
        reasonText.setText(reason.orEmpty())
        nameText.setText(name.orEmpty())
        activityText.setText(activity.orEmpty())
        lessonText.setText(lesson.orEmpty())
        obstaclesText.setText(obstacles.orEmpty())
        showWeekdays(weekdays)
        weekdayPanel.visibility = if (weekdays.isEmpty()) View.GONE else View.VISIBLE
        errorView.visibility = View.GONE
        statusView.visibility = View.GONE
        render()
        scrollView.post { if (alive) scrollView.scrollTo(0, 0) }
    }

    private fun leaveEditor() = whenSaved { showHome() }

    /** Asks before unsaved text in the editor would be replaced. */
    private fun whenSaved(action: () -> Unit) {
        val text = listOf(activityText, lessonText, obstaclesText).map { it.text.toString().trim() }
        val template = templateList.firstOrNull { it.id == selectedTemplateId }
        val report = datedList.firstOrNull { it.date == datedDate }
        val clean = when {
            !editorOpen -> true
            datedDate != null && leaveMode -> report != null && report.leaveReason == reasonText.text.toString().trim() && datedMinute == report.sendMinute
            report != null -> report.leaveReason == null && text == listOf(report.activity, report.lesson, report.obstacles) && datedMinute == report.sendMinute
            datedDate != null -> text.all { it.isEmpty() }
            leaveMode -> template?.leaveReason == reasonText.text.toString().trim() &&
                nameText.text.toString().trim() == template.name && selectedWeekdays() == template.weekdays
            else -> template?.isLeave != true && text == listOf(template?.activity.orEmpty(), template?.lesson.orEmpty(), template?.obstacles.orEmpty()) &&
                nameText.text.toString().trim() == template?.name.orEmpty() && selectedWeekdays() == template?.weekdays.orEmpty()
        }
        if (clean) { action(); return }
        AlertDialog.Builder(this)
            .setTitle("Perubahan belum disimpan")
            .setMessage("Isi yang belum disimpan akan hilang.")
            .setNegativeButton("Tetap di sini", null)
            .setPositiveButton("Buang perubahan") { _, _ -> action() }
            .show()
    }

    private fun editedReport(): DatedReport? {
        val date = datedDate ?: return null
        val id = datedId ?: return null
        val approval = approvalFor(date)
        // What is approved is this time, not whatever the default becomes later.
        val minute = if (approval.isEmpty()) datedMinute else currentSendMinute()
        if (leaveMode) return DatedReport(id, date, "", "", "", minute, datedSource, approval, reasonText.text.toString().trim())
        return DatedReport(id, date, activityText.text.toString().trim(), lessonText.text.toString().trim(), obstaclesText.text.toString().trim(),
            minute, datedSource, approval)
    }

    private fun saveDated() {
        val report = editedReport() ?: return
        val today = AppState(this).today()
        if (!DatedReportPolicy.selectable(report.date, today)) {
            showError(if (today.isEmpty()) "Tanggal server belum tersedia. Periksa koneksi atau login resmi, lalu coba lagi."
                else "Tanggal laporan ini sudah lewat; perubahan tidak disimpan.")
            return
        }
        val errors = templateErrors()
        if (errors.isNotEmpty()) { showError(errors.joinToString("\n")); return }
        changeDated({ AutoSubmitStore(this).saveDated(report) }) {
            showHome()
            showStatus(savedMessage(report), "success")
        }
    }

    private fun savedMessage(report: DatedReport): String {
        val minute = report.sendMinute ?: AutoSubmitTime(this).get()
        val at = whenLabel(report.date, minute)
        return when {
            report.approved -> "Dijadwalkan: $at. Laporan dikirim otomatis saat itu; Anda diberi tahu pada harinya."
            report.date == AppState(this).today() -> "Tersimpan: $at. Belum disetujui; setujui sebelum jam itu."
            else -> "Tersimpan: $at. Belum disetujui; masuk dulu, lalu simpan lagi jadwal ini."
        }
    }

    private fun confirmDeleteDated() {
        val report = datedList.firstOrNull { it.date == datedDate } ?: return
        AlertDialog.Builder(this)
            .setTitle("Hapus jadwal ${DatedReportPolicy.label(report.date)}?")
            .setMessage("Laporan untuk tanggal ini dihapus dari perangkat. Template tidak ikut terhapus.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                changeDated({
                    val store = AutoSubmitStore(this)
                    store.deleteDated(report.id)
                    if (store.scheduled()?.state !in APPROVED) AutoSubmitScheduler(this).cancel()
                }) {
                    showHome()
                    refreshScheduled()
                    showStatus("Jadwal ${DatedReportPolicy.label(report.date)} dihapus.", "neutral")
                }
            }
            .show()
    }

    /** One stored change, then the reminder follows whatever reports are left. */
    private fun changeDated(change: () -> Unit, done: () -> Unit) {
        setBusy(true)
        executor.execute {
            val failure = try { change(); null }
                catch (error: IllegalArgumentException) { safeUiMessage(error) }
                catch (_: Exception) { "Jadwal tidak dapat diubah. Coba lagi." }
            if (failure == null) try {
                DatedReportReminder(this).schedule()
                SessionHealthScheduler(this).schedule()
            } catch (_: Exception) { /* Best effort; opening the app schedules again. */ }
            val stored = try { AutoSubmitStore(this).dated() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                if (stored != null) datedList = stored
                setBusy(false)
                if (failure != null) showError(failure) else done()
            }
        }
    }

    private fun useInAttendanceForm() {
        val date = datedDate
        val id = if (date == null) selectedTemplateId else datedList.firstOrNull { it.date == date }?.id
        if (id == null || (date != null && date != AppState(this).today())) return
        whenSaved { startActivity(Intent(this, AttendanceActivity::class.java).putExtra("template_id", id)) }
    }

    private fun refreshTemplates() {
        if (templatesLoading) return
        templatesLoading = true
        executor.execute {
            val result = try { AutoSubmitStore(this).templates() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                templatesLoading = false
                templateList = result.orEmpty()
                render()
                if (result == null) showError("Template belum dapat dibuka; buat ulang setelah sesi siap.")
            }
        }
    }

    private fun refreshScheduled() {
        executor.execute {
            // Sets today's schedule when it was approved beforehand, for example right after a permission was given.
            try { DatedReportReminder(this).schedule() } catch (_: Exception) { /* Best effort; the 30 minute check tries again. */ }
            val value = try { AutoSubmitStore(this).scheduled() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                scheduled = value
                render()
            }
        }
    }

    private fun restoreDraft(state: Bundle?) {
        if (state == null) return
        editorOpen = state.getBoolean(KEY_EDITOR)
        selectedTemplateId = state.getString(KEY_TEMPLATE)
        leaveMode = state.getBoolean("template.leave")
        reasonText.setText(state.getString("template.reason", ""))
        nameText.setText(state.getString(KEY_NAME, ""))
        activityText.setText(state.getString(KEY_ACTIVITY, ""))
        lessonText.setText(state.getString(KEY_LESSON, ""))
        obstaclesText.setText(state.getString(KEY_OBSTACLES, ""))
        showWeekdays(AutoSubmitPolicy.parseWeekdays(state.getString(KEY_WEEKDAYS, "") ?: "") ?: emptySet())
        weekdayPanel.visibility = if (selectedWeekdays().isEmpty()) View.GONE else View.VISIBLE
        datedDate = state.getString(KEY_DATED_DATE)
        datedId = state.getString(KEY_DATED_ID)
        datedMinute = state.getInt(KEY_DATED_MINUTE, -1).takeIf(AutoSubmitPolicy::validSendMinute)
        datedSource = state.getString(KEY_DATED_SOURCE).orEmpty()
        planReport = state.getString(KEY_PLAN_REPORT)
        planDate = state.getString(KEY_PLAN_DATE).orEmpty()
        planMinute = state.getInt(KEY_PLAN_MINUTE)
        planOpen = state.getBoolean(KEY_PLAN) && AutoSubmitPolicy.validDate(planDate) && AutoSubmitPolicy.validSendMinute(planMinute)
    }

    /** Updates the opened template, or creates one; [schedule] continues with its date and time. */
    private fun saveTemplate(schedule: Boolean) {
        if (!requireSession()) return
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        val id = selectedTemplateId ?: UUID.randomUUID().toString()
        val name = nameText.text.toString().trim()
        val value = if (leaveMode) ReportTemplate(id, name, "", "", "", selectedWeekdays(), reasonText.text.toString().trim())
            else ReportTemplate(id, name, activityText.text.toString().trim(), lessonText.text.toString().trim(),
                obstaclesText.text.toString().trim(), selectedWeekdays())
        val version = AppState(this).sessionVersion
        setBusy(true)
        executor.execute {
            val failure = try {
                synchronized(SessionVault.SESSION_LOCK) {
                    check(SessionVault(this).hasSession() && AppState(this).sessionVersion == version) { "Sesi berubah." }
                    AutoSubmitStore(this).save(value)
                }
                null
            } catch (_: Exception) {
                "Template tidak dapat disimpan. Periksa sesi atau isian."
            }
            val stored = try { AutoSubmitStore(this).templates() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                if (stored != null) templateList = stored
                if (failure == null) selectedTemplateId = value.id
                setBusy(false)
                if (failure != null) { showError(failure); return@runOnUiThread }
                if (schedule) openPlanner(value.id) else showHome()
                showStatus("Template tersimpan.", "success")
            }
        }
    }

    private fun confirmDeleteTemplate() {
        val id = selectedTemplateId ?: return
        AlertDialog.Builder(this)
            .setTitle("Hapus template?")
            .setMessage(if (scheduled?.let { it.templateId == id && it.state in APPROVED } == true) "Template ini dihapus dari perangkat, dan pengiriman hari ini yang memakainya ikut dibatalkan."
                else "Template ini dihapus dari perangkat. Jadwal kirim yang sudah dibuat dari template ini tetap ada.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ -> deleteTemplate(id) }
            .show()
    }

    private fun deleteTemplate(id: String) {
        setBusy(true)
        executor.execute {
            val failure = try {
                val store = AutoSubmitStore(this)
                store.delete(id)
                if (store.scheduled()?.state !in APPROVED) AutoSubmitScheduler(this).cancel()
                null
            } catch (_: Exception) {
                "Template tidak dapat dihapus. Jadwal yang tidak pasti tidak diubah."
            }
            if (!alive) return@execute
            runOnUiThread {
                setBusy(false)
                if (failure != null) showError(failure) else {
                    showHome()
                    showStatus("Template dihapus.", "neutral")
                    refreshTemplates()
                    refreshScheduled()
                }
            }
        }
    }

    private fun beginSchedule() {
        if (!requireSession()) return
        val date = datedDate ?: return
        val currentClock = AppState(this).serverClock()
        val today = currentClock?.optString("today").orEmpty()
        if (today.isEmpty()) {
            showError("Waktu server belum tersedia. Periksa koneksi atau login resmi, lalu coba lagi.")
            return
        }
        if (date != today) {
            showError("Simpan jadwal ini untuk menyetujuinya.")
            return
        }
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        if (!leaveMode && !AutoSubmitScheduler.backgroundLocationAllowed(this)) {
            if (!hasForegroundLocation()) requestForegroundLocation() else requestBackgroundLocation()
            return
        }
        if (DatedReportPolicy.blocksNewPlan(scheduled, today)) {
            showError("Hari ini sudah ada kiriman yang disetujui atau hasilnya belum pasti.")
            return
        }
        pendingSendMinute = currentSendMinute()
        val delay = try { AutoSubmitPolicy.delay(currentClock, today, pendingSendMinute) } catch (_: Exception) { null }
        if (delay == null) {
            showError(tooLate())
            return
        }
        setBusy(true)
        executor.execute {
            val result = try {
                val loaded = AttendanceRepository(this).load()
                val freshClock = AppState(this).serverClock()
                val reason = armabilityError(loaded, freshClock)
                if (reason != null) ScheduleAttempt.Failure(reason)
                else ScheduleAttempt.Ready(loaded, freshClock!!)
            } catch (_: Exception) {
                ScheduleAttempt.Failure("Status akun belum dapat diverifikasi; laporan belum disetujui.")
            }
            if (!alive) return@execute
            runOnUiThread {
                setBusy(false)
                when (result) {
                    is ScheduleAttempt.Failure -> showError(result.message)
                    is ScheduleAttempt.Ready -> showReview(result.snapshot, result.clock)
                }
            }
        }
    }

    private fun tooLate() = "Pukul ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} sudah lewat menurut waktu server. Ubah jam kirimnya, lalu setujui lagi."

    private fun armabilityError(value: AttendanceSnapshot, server: JSONObject?): String? {
        if (server == null) return "Waktu server belum terverifikasi."
        val date = server.optString("today")
        if (date.isBlank() || value.date != date) return "Tanggal laporan tidak sama dengan tanggal server."
        datedDate?.let { if (it != date) return "Laporan ini hanya dapat disetujui pada ${DatedReportPolicy.label(it)}." }
        if (value.profile.optString("id").trim().isBlank()) return "ID akun resmi belum dapat diverifikasi."
        if (!value.editable) return value.blockReason.ifBlank { "Laporan ini tidak dapat diubah." }
        if (value.attendance != null || value.log != null) return "Catatan kehadiran atau laporan sudah ada; kirim otomatis ditutup."
        if (value.surveyBlocked) return "Pengisian dibatasi karena survei akhir program belum selesai."
        val home = value.home ?: return "Status beranda belum lengkap; jadwal tidak dibuat."
        if (home.optString("date") != date) return "Status beranda belum cocok dengan tanggal server."
        if (home.opt("has_attendance") != false || home.opt("is_holiday") != false || home.opt("is_scheduled_off_day") != false) return "Presensi hari ini tidak dapat dijadwalkan."
        val before = try { AutoSubmitPolicy.delay(server, date, pendingSendMinute) } catch (_: Exception) { null }
        if (before == null) return tooLate()
        return null
    }

    private fun showReview(value: AttendanceSnapshot, server: JSONObject) {
        val zone = server.optString("timezone").ifBlank {
            showError("Zona waktu server belum terverifikasi.")
            return
        }
        val date = DatedReportPolicy.label(value.date)
        val time = "pukul ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} ${zoneLabel(zone)}"
        val review = NativeUi.column(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        review.addView(NativeUi.text(this, "$date, $time", 16, NativeUi.INK, true))
        review.addView(NativeUi.space(this, 12))
        if (leaveMode) {
            val prepared = editedReport() ?: return
            review.addView(NativeUi.text(this, "Izin dengan keterangan", 13, NativeUi.MUTED, true))
            review.addView(NativeUi.text(this, prepared.leaveReason.orEmpty(), 15, NativeUi.INK))
            val dialog = AlertDialog.Builder(this).setTitle("Jadwalkan izin ini?")
                .setView(ScrollView(this).apply { addView(review) }).setNegativeButton("Batal", null).create()
            review.addView(NativeUi.button(this, "Setujui kirim otomatis", true) {
                dialog.dismiss()
                if (prepared == editedReport() && prepared.date == value.date && currentSendMinute() == pendingSendMinute) armReport(value, server)
                else showError("Jadwal berubah. Tinjau kembali izin Anda.")
            })
            dialog.show()
            return
        }
        review.addView(NativeUi.text(this, "Uraian aktivitas", 13, NativeUi.MUTED, true))
        review.addView(NativeUi.text(this, activityText.text.toString().trim(), 15, NativeUi.INK))
        review.addView(NativeUi.space(this, 9))
        review.addView(NativeUi.text(this, "Pembelajaran yang diperoleh", 13, NativeUi.MUTED, true))
        review.addView(NativeUi.text(this, lessonText.text.toString().trim(), 15, NativeUi.INK))
        review.addView(NativeUi.space(this, 9))
        review.addView(NativeUi.text(this, "Kendala yang dialami", 13, NativeUi.MUTED, true))
        review.addView(NativeUi.text(this, obstaclesText.text.toString().trim(), 15, NativeUi.INK))
        val consent = CheckBox(this).apply {
            text = "Kegiatan ini benar untuk $date. Saya mengizinkan laporan ini dikirim otomatis $time."
            textSize = 15f
            setTextColor(NativeUi.INK)
            minHeight = dp(60)
            setPadding(0, dp(12), 0, dp(6))
        }
        review.addView(consent)
        val reviewScroll = ScrollView(this).apply { addView(review) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Setujui laporan ini?")
            .setView(reviewScroll)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Setujui", null)
            .create()
        dialog.setOnShowListener {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positive.isEnabled = false
            positive.setOnClickListener {
                if (consent.isChecked) {
                    dialog.dismiss()
                    armReport(value, server)
                }
            }
            consent.setOnCheckedChangeListener { _, checked -> positive.isEnabled = checked }
        }
        dialog.show()
    }

    private fun armReport(value: AttendanceSnapshot, server: JSONObject) {
        val prepared = editedReport() ?: return
        val report = ScheduledReport(
            UUID.randomUUID().toString(),
            value.date,
            value.profile.optString("id").trim(),
            value.sessionVersion,
            prepared.id,
            prepared.activity,
            prepared.lesson,
            prepared.obstacles,
            "ARMED",
            "",
            pendingSendMinute,
            prepared.leaveReason
        )
        setBusy(true)
        executor.execute {
            val failure = try {
                val store = AutoSubmitStore(this)
                // The text just reviewed becomes the saved text, so the approval can never cover something else.
                store.saveDated(prepared)
                store.arm(report)
                try {
                    AutoSubmitScheduler(this).schedule(report)
                    DatedReportReminder(this).mark(report.date)
                    try { SessionHealthScheduler(this).schedule() } catch (_: Exception) { /* Best effort. */ }
                    null
                } catch (error: Exception) {
                    try { store.cancel() } catch (_: Exception) { }
                    try { AutoSubmitScheduler(this).cancel() } catch (_: Exception) { }
                    "Laporan belum disetujui: ${safeUiMessage(error)}"
                }
            } catch (error: Exception) {
                "Laporan belum disetujui: ${safeUiMessage(error)}"
            }
            if (!alive) return@execute
            runOnUiThread {
                setBusy(false)
                if (failure != null) showError(failure) else {
                    scheduled = report
                    showHome()
                    if (report.leaveReason != null) showStatus("Izin dijadwalkan pukul ${AutoSubmitPolicy.timeLabel(report.sendMinute)}.", "success")
                    else showStatus("Disetujui. Laporan dikirim otomatis hari ini sekitar pukul ${AutoSubmitPolicy.timeLabel(report.sendMinute)}. Pastikan lokasi HP menyala saat itu.", "success")
                    refreshDated()
                }
            }
        }
    }

    private fun openPlan(plan: ScheduledReport) {
        if (plan.state in APPROVED) { confirmCancelSchedule(); return }
        AlertDialog.Builder(this).setTitle(whenLabel(plan.date, plan.sendMinute)).setMessage(plan.message).setPositiveButton("Tutup", null).show()
    }

    /** Today's report was approved beforehand and is not set for sending yet, for example while a permission is missing. */
    private fun todaysApproval(): Boolean {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val report = datedList.firstOrNull { it.date == today } ?: return false
        return DatedReportPolicy.state(report, today, scheduled, AutoSubmitTime(this).get(), DatedReportPolicy.minuteOf(server)) == DatedState.APPROVED
    }

    private fun confirmCancelSchedule() {
        if (scheduled?.state !in APPROVED && !todaysApproval()) return
        AlertDialog.Builder(this)
            .setTitle("Batalkan pengiriman?")
            .setMessage("Laporan tidak akan dikirim otomatis hari ini. Permintaan yang sudah terkirim tidak bisa dibatalkan.")
            .setNegativeButton("Pertahankan", null)
            .setPositiveButton("Batalkan") { _, _ -> cancelSchedule() }
            .show()
    }

    private fun cancelSchedule() {
        setBusy(true)
        executor.execute {
            val failure = try {
                val store = AutoSubmitStore(this)
                val today = AppState(this).today()
                store.dated().firstOrNull { it.date == today }?.let { store.withdraw(it.id) }
                store.cancel()
                AutoSubmitScheduler(this).cancel()
                DatedReportReminder(this).mark(today)
                Notifications(this).cancelDatedReport()
                null
            } catch (_: Exception) {
                "Jadwal tidak dapat dibatalkan; periksa status sebelum mencoba lagi."
            }
            if (!alive) return@execute
            runOnUiThread {
                setBusy(false)
                if (failure != null) showError(failure) else {
                    showStatus("Pengiriman hari ini dibatalkan.", "neutral")
                    refreshDated()
                    refreshScheduled()
                }
            }
        }
    }

    private fun requestForegroundLocation() {
        if (hasForegroundLocation()) {
            showStatus("Izin lokasi presisi sudah tersedia.", "success")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi presisi?")
            .setMessage("Izin lokasi presisi diperlukan untuk mengambil lokasi asli HP saat jadwal diproses. Penolakan tidak mengubah presensi manual.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Lanjut") { _, _ ->
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_FOREGROUND_LOCATION)
            }
            .show()
    }

    private fun requestBackgroundLocation() {
        if (!hasForegroundLocation()) {
            showError("Izinkan lokasi presisi terlebih dahulu.")
            return
        }
        if (Build.VERSION.SDK_INT < 29 || AutoSubmitScheduler.backgroundLocationAllowed(this)) {
            showStatus("Izin lokasi latar sudah tersedia.", "success")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi sepanjang waktu?")
            .setMessage("Untuk jadwal kirim otomatis, pilih izin lokasi sepanjang waktu pada layar Android berikut. Tanpa izin ini, gunakan presensi manual.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buka izin") { _, _ ->
                if (Build.VERSION.SDK_INT == 29) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQUEST_BACKGROUND_LOCATION)
                else openAppSettings()
            }
            .show()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < 31) {
            showStatus("Versi Android ini tidak memerlukan izin alarm khusus.", "neutral")
            return
        }
        openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
    }

    private fun openAppSettings() = openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun openNotificationSettings() = openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun openSettings(intent: Intent) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { showError("Pengaturan izin tidak tersedia pada perangkat ini.") }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (!alive) return
        when (requestCode) {
            REQUEST_FOREGROUND_LOCATION -> if (hasForegroundLocation()) showStatus("Izin lokasi presisi tersedia. Berikutnya, izinkan lokasi sepanjang waktu.", "success") else showError("Izin lokasi presisi ditolak. Presensi manual tetap tersedia.")
            REQUEST_BACKGROUND_LOCATION -> if (AutoSubmitScheduler.backgroundLocationAllowed(this)) showStatus("Izin lokasi latar tersedia.", "success") else showError("Izin lokasi latar ditolak. Presensi manual tetap tersedia.")
            REQUEST_NOTIFICATIONS -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) showStatus("Izin notifikasi tersedia.", "success") else showError("Notifikasi ditolak; jadwal tetap tidak boleh dianggap tepat waktu.")
        }
    }

    private class MissingPermission(val note: String, val button: String, val request: () -> Unit)

    /** The next permission automatic sending still needs, one at a time. */
    private fun missingPermission(needsLocation: Boolean): MissingPermission? = when {
        needsLocation && !hasForegroundLocation() -> MissingPermission("Izin lokasi belum aktif, jadi kirim otomatis belum bisa berjalan.", "Izinkan lokasi") { requestForegroundLocation() }
        needsLocation && !AutoSubmitScheduler.backgroundLocationAllowed(this) ->
            MissingPermission("Lokasi belum diizinkan sepanjang waktu, jadi kirim otomatis belum bisa berjalan.", "Izinkan lokasi sepanjang waktu") { requestBackgroundLocation() }
        !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() ->
            MissingPermission("Notifikasi belum aktif, jadi pengingat dan hasil kiriman tidak muncul.", "Izinkan notifikasi") { requestNotificationPermission() }
        Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms() ->
            MissingPermission("Alarm tepat waktu belum aktif, jadi pengiriman bisa terlambat.", "Izinkan alarm tepat waktu") { openExactAlarmSettings() }
        else -> null
    }

    private fun hasForegroundLocation(): Boolean = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requireSession(): Boolean {
        if (SessionVault(this).hasSession()) return true
        showError("Login resmi diperlukan sebelum menyimpan atau menjadwalkan.")
        return false
    }

    private fun templateErrors(): List<String> {
        val errors = try {
            if (leaveMode) AutoSubmitPolicy.leaveErrors(if (datedDate == null) nameText.text.toString() else "Izin", reasonText.text.toString())
            else AutoSubmitPolicy.templateErrors(if (datedDate == null) nameText.text.toString() else "Laporan", activityText.text.toString(), lessonText.text.toString(), obstaclesText.text.toString())
        } catch (_: Exception) {
            listOf("Validasi template belum tersedia; data tidak disimpan.")
        }
        validationAttempted = true
        val activeFields = fieldHelpers.filterKeys { it.isShown }
        activeFields.forEach { (field, helper) ->
            val minimum = if (field === nameText) 1 else MIN_TEXT
            val maximum = if (field === nameText) MAX_NAME else MAX_TEXT
            val length = field.text.toString().trim().length
            val invalid = length !in minimum..maximum
            field.error = if (invalid) "Isian harus $minimum-$maximum karakter." else null
            helper.text = lengthLabel(length, minimum, maximum)
            helper.setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
        }
        activeFields.keys.firstOrNull { it.error != null }?.apply {
            requestFocus()
            post { requestRectangleOnScreen(android.graphics.Rect(0, 0, width, height), false) }
        }
        return errors
    }

    private fun setBusy(value: Boolean) {
        busy = value
        render()
    }

    /** 24-hour picker; 23.51 and later is refused because the 10 minute window must end by 23.59. */
    private fun pickMinute(current: Int, chosen: (Int) -> Unit) {
        android.app.TimePickerDialog(this, { _, hour, minute ->
            val value = hour * 60 + minute
            if (AutoSubmitPolicy.validSendMinute(value)) chosen(value)
            else showError("Jam kirim paling lambat 23.50 agar jendela 10 menit selesai sebelum 23.59.")
        }, current / 60, current % 60, true).show()
    }

    /** The starting time of the picker, and the time of reports without their own. */
    private fun chooseSendTime() = pickMinute(AutoSubmitTime(this).get()) { chosen ->
        if (!AutoSubmitTime(this).set(chosen)) showError("Jam kirim belum tersimpan. Coba lagi.")
        else {
            render()
            showStatus("Jam kirim bawaan sekarang ${AutoSubmitPolicy.timeLabel(chosen)}. Jadwal yang sudah punya jam sendiri tidak berubah.", "neutral")
        }
    }

    private fun showError(message: String) {
        if (!::errorView.isInitialized) return
        statusView.visibility = View.GONE
        errorView.text = message.take(512)
        errorView.visibility = View.VISIBLE
        errorView.announceForAccessibility(errorView.text)
        if (fieldHelpers.keys.none { it.hasFocus() && it.error != null }) errorView.post { errorView.requestRectangleOnScreen(android.graphics.Rect(0, 0, errorView.width, errorView.height), false) }
    }

    /** [tone] is success or neutral. */
    private fun showStatus(message: String, tone: String) {
        errorView.visibility = View.GONE
        statusView.text = message
        statusView.setTextColor(if (tone == "success") NativeUi.GREEN else NativeUi.INK)
        statusView.background = ScheduleViews.message(this, tone)
        statusView.visibility = View.VISIBLE
        statusView.announceForAccessibility(message)
        // Editor actions sit at the bottom of the page, the message at the top.
        statusView.post { statusView.requestRectangleOnScreen(android.graphics.Rect(0, 0, statusView.width, statusView.height), false) }
    }

    private fun safeUiMessage(error: Throwable): String = error.message?.trim()?.takeIf { it.isNotEmpty() }?.take(160)
        ?: "status tidak dapat dipastikan"

    private fun zoneLabel(value: String): String = try {
        when (ZoneId.of(value).id) {
            "Asia/Jakarta" -> "WIB"
            "Asia/Makassar" -> "WITA"
            "Asia/Jayapura" -> "WIT"
            else -> value
        }
    } catch (_: Exception) { value }

    private sealed class ScheduleAttempt {
        data class Ready(val snapshot: AttendanceSnapshot, val clock: JSONObject) : ScheduleAttempt()
        data class Failure(val message: String) : ScheduleAttempt()
    }
}
