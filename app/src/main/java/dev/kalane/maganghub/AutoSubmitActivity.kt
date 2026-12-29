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
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Two pages: a list of schedules and templates, and an editor for one of them. A schedule is text with a date and a time;
 * sending it still needs the user's review and approval on that date.
 */
class AutoSubmitActivity : ThemedActivity() {
    companion object {
        internal const val EXTRA_DATED_TODAY = "dated_today"
        private const val KEY_EDITOR = "auto_submit.editor"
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
        private const val MAX_PREVIEW = 60
        private const val KEY_NAME = "auto_submit.name"
        private const val KEY_ACTIVITY = "auto_submit.activity"
        private const val KEY_LESSON = "auto_submit.lesson"
        private const val KEY_OBSTACLES = "auto_submit.obstacles"
        private const val KEY_TEMPLATE = "auto_submit.template"
        private const val KEY_WEEKDAYS = "auto_submit.weekdays"
        private val APPROVED = setOf("ARMED", "CLAIMED")
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var alive = true
    private var backupRequest = 0
    private var backupBusy = false
    private var loading = false
    private var templatesLoading = false
    /** A stored change or an account check is running; page actions wait for it. */
    private var busy = false
    /** False shows the list of schedules and templates, true the editor of one of them. */
    private var editorOpen = false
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
    private var accountMessage = "Memuat status akun…"
    private var accountColor = 0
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
    private lateinit var loginButton: Button
    private lateinit var homePage: LinearLayout
    private lateinit var permissionNote: TextView
    private lateinit var permissionButton: Button
    private lateinit var scheduleRows: LinearLayout
    private lateinit var templateRows: LinearLayout
    private lateinit var timeButton: Button
    private lateinit var editorPage: LinearLayout
    private lateinit var editorNote: TextView
    private lateinit var datedTimeButton: Button
    private lateinit var copyButton: Button
    private lateinit var templateIdentity: LinearLayout
    private lateinit var weekdayPanel: LinearLayout
    private lateinit var weekdayBoxes: List<CheckBox>
    private lateinit var nameText: EditText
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
        renderPermission()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_BACKUP_REQUEST, backupRequest)
        outState.putBoolean(KEY_EDITOR, editorOpen)
        outState.putString(KEY_NAME, nameText.text.toString())
        outState.putString(KEY_ACTIVITY, activityText.text.toString())
        outState.putString(KEY_LESSON, lessonText.text.toString())
        outState.putString(KEY_OBSTACLES, obstaclesText.text.toString())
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

    @Deprecated("Platform back; the editor returns to the list first.")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (editorOpen) leaveEditor() else super.onBackPressed()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            background = NativeUi.pageBackground()
            isFillViewport = true
        }
        val body = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 18), NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 28))
        }
        scrollView = scroll
        scroll.addView(body)
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val focused = currentFocus as? EditText ?: return@addOnLayoutChangeListener
            focused.post { if (alive && focused.hasFocus()) focused.requestRectangleOnScreen(android.graphics.Rect(0, 0, focused.width, focused.height), true) }
        }

        val header = NativeUi.card(this).apply { setPadding(NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 12)) }
        homeHeader = NativeUi.pageHeader(this, "Kegiatan & Kirim Otomatis") { finish() }
        header.addView(homeHeader)
        val editing = NativeUi.pageHeader(this, "", "editor-back") { leaveEditor() }
        editorTitle = editing.getChildAt(1) as TextView
        editorHeader = editing
        header.addView(editing)
        statusView = NativeUi.text(this, "", 14, NativeUi.MUTED).apply { setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 10), 0, 0) }
        header.addView(statusView)
        errorView = NativeUi.text(this, "", 14, NativeUi.DANGER).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
            visibility = View.GONE
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 10), 0, 0)
        }
        header.addView(errorView)
        loginButton = NativeUi.button(this, "Login resmi", false) { startActivity(Intent(this, LoginActivity::class.java)) }.apply { tag = "auto_submit_login" }
        header.addView(loginButton)
        body.addView(header)
        body.addView(NativeUi.space(this, 12))

        homePage = NativeUi.column(this)
        buildHome(homePage)
        body.addView(homePage)
        editorPage = NativeUi.column(this)
        buildEditor(editorPage)
        body.addView(editorPage)

        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun buildHome(page: LinearLayout) {
        val schedules = NativeUi.card(this)
        schedules.addView(NativeUi.text(this, "Jadwal kirim", 18, NativeUi.INK, true))
        schedules.addView(NativeUi.space(this, 7))
        schedules.addView(NativeUi.text(this, "Pada harinya Anda diminta menyetujui dulu. Tanpa persetujuan, laporan tidak dikirim.", 14, NativeUi.MUTED))
        permissionNote = NativeUi.text(this, "", 14, NativeUi.WARNING).apply { setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 12), 0, 0) }
        schedules.addView(permissionNote)
        permissionButton = NativeUi.button(this, "", false) { missingPermission()?.request?.invoke() }
        schedules.addView(permissionButton)
        scheduleRows = NativeUi.column(this)
        schedules.addView(scheduleRows)
        schedules.addView(NativeUi.button(this, "Tambah jadwal", true) { addSchedule() }.apply { tag = "schedule_add" })
        page.addView(schedules)
        page.addView(NativeUi.space(this, 12))

        val templates = NativeUi.card(this)
        templates.addView(NativeUi.text(this, "Template saya", 18, NativeUi.INK, true))
        templateRows = NativeUi.column(this)
        templates.addView(templateRows)
        templates.addView(NativeUi.button(this, "Buat template", false) { openTemplate(null) }.apply { tag = "template_add" })
        page.addView(templates)

        val more = NativeUi.column(this).apply { visibility = View.GONE }
        timeButton = NativeUi.button(this, "", false) { chooseSendTime() }
        more.addView(timeButton)
        more.addView(NativeUi.button(this, "Ekspor template", false) { confirmTemplateExport() }.apply { tag = "template_backup_export" })
        more.addView(NativeUi.button(this, "Impor template", false) { openTemplateDocument(REQUEST_TEMPLATE_IMPORT) }.apply { tag = "template_backup_import" })
        page.addView(NativeUi.button(this, "Pengaturan lain", false) {
            more.visibility = if (more.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (more.visibility == View.VISIBLE) scrollView.post { if (alive) scrollView.fullScroll(View.FOCUS_DOWN) }
        }.apply { tag = "more_toggle" })
        page.addView(more)
    }

    private fun buildEditor(page: LinearLayout) {
        val form = NativeUi.card(this)
        editorNote = NativeUi.text(this, "", 14, NativeUi.MUTED)
        form.addView(editorNote)
        datedTimeButton = actionButton("", false) { pickMinute(currentSendMinute()) { datedMinute = it; render() } }
        form.addView(datedTimeButton)
        copyButton = actionButton("Isi dari template", false) { chooseTemplate("Salin isi dari template mana?", null) { whenSaved { copyTemplate(it!!) } } }
        form.addView(copyButton)
        templateIdentity = NativeUi.column(this)
        nameText = singleLineField(templateIdentity, "Nama template", MAX_NAME, "Misalnya Rapat mingguan")
        form.addView(templateIdentity)
        activityText = multilineField(form, "Uraian aktivitas", "Jelaskan kegiatan nyata yang dilakukan")
        lessonText = multilineField(form, "Pembelajaran yang diperoleh", "Jelaskan pembelajaran nyata yang diperoleh")
        obstaclesText = multilineField(form, "Kendala yang dialami", "Jelaskan kendala nyata yang dialami")
        weekdayPanel = weekdayPicker().apply { visibility = View.GONE }
        form.addView(weekdayPanel)
        editorActions = NativeUi.column(this)
        form.addView(editorActions)
        page.addView(form)
    }

    private fun confirmTemplateExport() {
        if (backupBusy || backupRequest != 0) return
        AlertDialog.Builder(this).setTitle("Ekspor template lokal?")
            .setMessage("Berkas JSON tidak terenkripsi: nama, aktivitas, pembelajaran, kendala, dan ID template dapat dibaca siapa pun yang memiliki berkas. Simpan di perangkat, bukan cloud. Laporan khusus tanggal, token, akun, profil, jadwal, persetujuan, dan GPS tidak diekspor.")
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
                else showStatus("Template diekspor sebagai JSON tidak terenkripsi. Simpan berkas dengan aman.", NativeUi.GREEN)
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
            body.addView(NativeUi.text(this, "Aktivitas\n${item.activity}\n\nPembelajaran\n${item.lesson}\n\nKendala\n${item.obstacles}\n", 14, NativeUi.INK))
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
                                showStatus("${items.size} template diimpor. Jadwal dan persetujuan tetap tidak berubah.", NativeUi.GREEN)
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
            minHeight = NativeUi.dp(this@AutoSubmitActivity, 52)
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 14), NativeUi.dp(this@AutoSubmitActivity, 10), NativeUi.dp(this@AutoSubmitActivity, 14), NativeUi.dp(this@AutoSubmitActivity, 10))
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
            background = NativeUi.background(NativeUi.SURFACE, 12, this@AutoSubmitActivity, NativeUi.CONTROL_BORDER)
        }
        fieldLabel.labelFor = field.id
        parent.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AutoSubmitActivity, 4) })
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
            minHeight = NativeUi.dp(this@AutoSubmitActivity, 112)
            minLines = 3
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 14), NativeUi.dp(this@AutoSubmitActivity, 12), NativeUi.dp(this@AutoSubmitActivity, 14), NativeUi.dp(this@AutoSubmitActivity, 10))
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            background = NativeUi.background(NativeUi.SURFACE, 12, this@AutoSubmitActivity, NativeUi.CONTROL_BORDER)
        }
        fieldLabel.labelFor = field.id
        parent.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AutoSubmitActivity, 4) })
        attachHelper(parent, field, MIN_TEXT, MAX_TEXT)
        return field
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun attachHelper(parent: LinearLayout, field: EditText, minimum: Int, maximum: Int) {
        val helper = NativeUi.text(this, "", 13, NativeUi.MUTED).apply {
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 5), 0, NativeUi.dp(this@AutoSubmitActivity, 8))
        }
        NativeUi.interactive(field, role = EditText::class.java.name)
        fieldHelpers[field] = helper
        parent.addView(helper)
        fun refresh() {
            val length = field.text.toString().trim().length
            val invalid = length !in minimum..maximum && (validationAttempted || field in interactedFields)
            helper.text = "$length / $maximum karakter · Minimal $minimum karakter"
            helper.setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
            field.error = if (invalid) "Isian harus $minimum-$maximum karakter." else null
            field.background = NativeUi.background(NativeUi.SURFACE, 12, this, if (invalid) NativeUi.DANGER else if (field.hasFocus()) NativeUi.BLUE else NativeUi.CONTROL_BORDER)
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
                minHeight = NativeUi.dp(this@AutoSubmitActivity, 48)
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
        return group
    }

    private fun selectedWeekdays(): Set<Int> =
        if (!::weekdayBoxes.isInitialized) emptySet() else weekdayBoxes.mapIndexedNotNull { index, box -> if (box.isChecked) index + 1 else null }.toSet()

    private fun showWeekdays(days: Set<Int>) {
        if (::weekdayBoxes.isInitialized) weekdayBoxes.forEachIndexed { index, box -> box.isChecked = (index + 1) in days }
    }

    private fun label(value: String): TextView = NativeUi.text(this, value, 15, NativeUi.MUTED).apply {
        setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 12), 0, NativeUi.dp(this@AutoSubmitActivity, 3))
    }

    private fun actionButton(value: String, primary: Boolean, action: () -> Unit): Button = NativeUi.button(this, value, primary, action).apply {
        textSize = 16f
        minHeight = NativeUi.dp(this@AutoSubmitActivity, 48)
        minimumHeight = NativeUi.dp(this@AutoSubmitActivity, 48)
        setPadding(NativeUi.dp(this@AutoSubmitActivity, 4), NativeUi.dp(this@AutoSubmitActivity, 6), NativeUi.dp(this@AutoSubmitActivity, 4), NativeUi.dp(this@AutoSubmitActivity, 6))
    }
    private fun refreshAccountState() {
        if (!SessionVault(this).hasSession()) {
            snapshot = null
            clock = null
            showAccount("Login resmi diperlukan untuk memeriksa tanggal dan status akun. Presensi manual tetap tersedia.", NativeUi.MUTED, login = true)
            return
        }
        if (loading) return
        loading = true
        showAccount("Memuat waktu server dan status laporan…", NativeUi.MUTED, login = false)
        executor.execute {
            val result = try {
                val loaded = AttendanceRepository(this).load()
                loaded to AppState(this).serverClock()
            } catch (_: Exception) {
                null
            }
            if (!alive) return@execute
            runOnUiThread {
                loading = false
                snapshot = result?.first
                clock = result?.second
                if (result == null) showAccount("Status belum dapat diverifikasi. Periksa koneksi atau login resmi.", NativeUi.DANGER, login = true)
                else {
                    renderSnapshotStatus()
                    render()
                    openTodayIfRequested()
                }
            }
        }
    }

    private fun renderSnapshotStatus() {
        val current = snapshot
        if (current == null || clock == null) {
            showAccount("Waktu server atau zona lokasi magang belum terverifikasi. Kirim otomatis belum bisa dipakai.", NativeUi.DANGER, login = false)
            return
        }
        val recorded = current.attendance != null || current.log != null
        val ready = current.editable && !recorded && !current.surveyBlocked
        showAccount(if (ready) "Hari ini ${DatedReportPolicy.label(current.date)}. Presensi belum dikirim."
            else current.blockReason.ifBlank { if (recorded) "Presensi hari ini sudah tercatat." else "Hari ini tidak memenuhi syarat kirim otomatis." },
            if (ready || recorded) NativeUi.MUTED else NativeUi.DANGER, login = false)
    }

    /** Account state belongs to the list page; the editor only shows results of its own actions. */
    private fun showAccount(message: String, color: Int, login: Boolean) {
        accountMessage = message
        accountColor = color
        loginButton.visibility = if (login) View.VISIBLE else View.GONE
        if (!editorOpen) { statusView.text = message; statusView.setTextColor(color); statusView.visibility = View.VISIBLE }
    }

    private fun render() {
        homeHeader.visibility = if (editorOpen) View.GONE else View.VISIBLE
        homePage.visibility = homeHeader.visibility
        editorHeader.visibility = if (editorOpen) View.VISIBLE else View.GONE
        editorPage.visibility = editorHeader.visibility
        renderSchedules()
        renderTemplates()
        renderPermission()
        timeButton.text = "Jam kirim bawaan: ${AutoSubmitPolicy.timeLabel(AutoSubmitTime(this).get())}"
        renderEditor()
    }

    private fun renderSchedules() {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val minute = DatedReportPolicy.minuteOf(server)
        val default = AutoSubmitTime(this).get()
        val plan = scheduled
        scheduleRows.removeAllViews()
        // An approval without a stored report: already sent, or approved straight from a template in an older version.
        if (plan != null && plan.state != "CANCELLED" && (plan.date >= today || plan.state == "UNCERTAIN") &&
            datedList.none { it.id == plan.templateId && it.date == plan.date }) {
            val status = DatedReportPolicy.planStatus(plan.state) ?: plan.message
            scheduleRows.addView(listRow(whenLabel(plan.date, plan.sendMinute), status, true) { openPlan(plan) })
        }
        datedList.sortedWith(compareBy({ it.date < today }, { it.date })).forEach { report ->
            val status = DatedReportPolicy.status(report, today, plan, default, minute)
            val result = plan?.takeIf { it.templateId == report.id && it.date == report.date && it.state in setOf("FAILED", "UNCERTAIN", "SKIPPED") }?.message
            val detail = listOfNotNull(report.source, status.replaceFirstChar { it.uppercase() }, result).filter { it.isNotBlank() }.joinToString("\n")
            scheduleRows.addView(listRow(whenLabel(report.date, DatedReportPolicy.sendMinute(report, plan, default)), detail, report.date == today,
                DatedReportPolicy.NEEDS_APPROVAL.replaceFirstChar { it.uppercase() }) { openDated(report.date) })
        }
        if (scheduleRows.childCount == 0) scheduleRows.addView(emptyText("Belum ada jadwal. Ketuk Tambah jadwal, lalu pilih laporan, tanggal, dan jamnya."))
    }

    private fun renderTemplates() {
        templateRows.removeAllViews()
        templateList.forEach { template ->
            val text = template.activity.replace('\n', ' ')
            val preview = if (text.length > MAX_PREVIEW) text.take(MAX_PREVIEW).substringBeforeLast(' ').trimEnd(' ', ',', '.') + "…" else text
            val days = if (template.weekdays.isEmpty()) "" else AutoSubmitPolicy.weekdayLabel(template.weekdays) + "\n"
            templateRows.addView(listRow(template.name, days + preview, false) { openTemplate(template) })
        }
        if (templateList.isEmpty()) templateRows.addView(emptyText("Belum ada template. Buat satu untuk kegiatan yang sering Anda lakukan, lalu pakai berulang kali."))
    }

    private fun emptyText(value: String): TextView = NativeUi.text(this, value, 15, NativeUi.INK).apply { setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 14), 0, 0) }

    private fun whenLabel(date: String, minute: Int) = "${DatedReportPolicy.label(date)}, pukul ${AutoSubmitPolicy.timeLabel(minute)}"

    /** A tappable list entry: bold title, smaller detail below it. [strong] marks today's entry, [call] the words in it that ask for a tap. */
    private fun listRow(title: String, detail: String, strong: Boolean, call: String = "", action: () -> Unit): Button = NativeUi.button(this, "", false, action).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        val span = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        val end = title.length
        text = android.text.SpannableString("$title\n$detail").apply {
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, end, span)
            setSpan(android.text.style.ForegroundColorSpan(NativeUi.INK), 0, end, span)
            setSpan(android.text.style.RelativeSizeSpan(0.88f), end, length, span)
            setSpan(android.text.style.ForegroundColorSpan(if (strong) NativeUi.INK else NativeUi.MUTED), end, length, span)
            val at = if (strong && call.isNotEmpty()) indexOf(call, end) else -1
            if (at >= 0) {
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), at, at + call.length, span)
                if (!NativeUi.mono) setSpan(android.text.style.ForegroundColorSpan(NativeUi.BLUE), at, at + call.length, span)
            }
        }
    }

    /** Shows only what can be done with this template or date right now. */
    private fun renderEditor() {
        editorActions.removeAllViews()
        fun action(label: String, primary: Boolean, enabled: Boolean = true, run: () -> Unit) {
            editorActions.addView(actionButton(label, primary, run).apply { isEnabled = enabled && !busy; alpha = if (isEnabled) 1f else 0.52f })
        }
        val date = datedDate
        templateIdentity.visibility = if (date == null) View.VISIBLE else View.GONE
        datedTimeButton.visibility = if (date == null) View.GONE else View.VISIBLE
        copyButton.visibility = if (date == null || templateList.isEmpty()) View.GONE else View.VISIBLE
        val fields = listOf(activityText, lessonText, obstaclesText, datedTimeButton, copyButton)
        if (date == null) {
            fields.forEach { it.isEnabled = true }
            val saved = selectedTemplateId != null
            editorTitle.text = if (saved) "Edit template" else "Template baru"
            editorNote.text = "Isi sekali, lalu pakai untuk tanggal mana pun."
            action("Simpan template", true) { saveTemplate(false) }
            action("Simpan dan jadwalkan", false) { saveTemplate(true) }
            if (saved) {
                action("Gunakan di form presensi", false) { useInAttendanceForm() }
                action("Hapus template", false) { confirmDeleteTemplate() }
            }
            return
        }
        val today = AppState(this).today()
        val plan = scheduled?.takeIf { it.date == date && it.templateId == datedId }
        val approved = plan?.state in APPROVED
        val past = today.isNotEmpty() && date < today
        val saved = datedList.any { it.date == date }
        val time = AutoSubmitPolicy.timeLabel(if (approved) plan!!.sendMinute else currentSendMinute())
        val blocked = date == today && !approved && DatedReportPolicy.blocksNewPlan(scheduled, today)
        fields.forEach { it.isEnabled = !approved && !past }
        editorTitle.text = DatedReportPolicy.label(date)
        datedTimeButton.text = "Jam kirim: $time"
        editorNote.text = (if (datedSource.isEmpty()) "" else "Dari template $datedSource.\n") + when {
            approved -> "Sudah disetujui. Dikirim otomatis hari ini sekitar pukul $time. Batalkan dulu kalau ingin mengubah isinya."
            past -> "Tanggal ini sudah lewat. Laporan tidak dikirim."
            blocked -> "Hari ini sudah ada kiriman yang disetujui atau hasilnya belum pasti."
            date == today -> "Periksa isinya, sesuaikan dengan kegiatan hari ini, lalu setujui."
            else -> "Pada hari itu Anda diingatkan untuk menyetujui. Isinya masih bisa diubah sampai saat itu."
        }
        when {
            approved -> action("Batalkan pengiriman", false) { confirmCancelSchedule() }
            past -> Unit
            date == today -> {
                action(if (busy) "Memproses…" else "Setujui kirim pukul $time", true, !blocked) { beginSchedule() }
                action("Simpan, setujui nanti", false) { saveDated() }
                if (saved) action("Gunakan di form presensi", false) { useInAttendanceForm() }
            }
            else -> action("Simpan jadwal", true) { saveDated() }
        }
        if (saved && !approved) action("Hapus jadwal", false) { confirmDeleteDated() }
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

    /** What to send, then the date, then the time. */
    private fun addSchedule() {
        if (templateList.isEmpty()) chooseWhen(null) else chooseTemplate("Laporan mana yang dikirim?", "Tulis laporan baru") { chooseWhen(it) }
    }

    /** [other] adds a last entry that chooses no template. */
    private fun chooseTemplate(title: String, other: String?, chosen: (ReportTemplate?) -> Unit) {
        val items = templateList
        AlertDialog.Builder(this).setTitle(title)
            .setItems((items.map { it.name } + listOfNotNull(other)).toTypedArray()) { _, index -> chosen(items.getOrNull(index)) }
            .setNegativeButton("Batal", null).show()
    }

    private fun chooseWhen(template: ReportTemplate?) = pickDate { date ->
        pickMinute(AutoSubmitTime(this).get()) { minute ->
            if (template != null) placeTemplate(template, date, minute) else writeDated(date, minute)
        }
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
        val report = DatedReport(existing?.id ?: UUID.randomUUID().toString(), date, template.activity, template.lesson, template.obstacles, minute, template.name)
        val save = {
            changeDated({ AutoSubmitStore(this).saveDated(report) }) {
                if (date == AppState(this).today()) { openDated(date); beginSchedule() }
                else { showHome(); showStatus(savedMessage(report), NativeUi.GREEN) }
            }
        }
        if (existing == null) { save(); return }
        AlertDialog.Builder(this)
            .setTitle("Ganti jadwal ${DatedReportPolicy.label(date)}?")
            .setMessage("Tanggal ini sudah punya jadwal, dan satu tanggal hanya untuk satu laporan. Isinya diganti dengan ${template.name}, pukul ${AutoSubmitPolicy.timeLabel(minute)}.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ganti") { _, _ -> save() }
            .show()
    }

    private fun writeDated(date: String, minute: Int) {
        if (alreadyPassed(date, minute)) return
        val exists = datedList.any { it.date == date }
        openDated(date)
        if (exists) { showStatus("Tanggal ini sudah punya jadwal. Ubah isinya di sini.", NativeUi.MUTED); return }
        datedMinute = minute
        render()
    }

    private fun copyTemplate(template: ReportTemplate) {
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
        showPage(true, "", saved?.activity, saved?.lesson, saved?.obstacles, emptySet())
    }

    private fun openTemplate(template: ReportTemplate?) {
        clearDated()
        selectedTemplateId = template?.id
        showPage(true, template?.name, template?.activity, template?.lesson, template?.obstacles, template?.weekdays.orEmpty())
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

    private fun showPage(editor: Boolean, name: String?, activity: String?, lesson: String?, obstacles: String?, weekdays: Set<Int>) {
        currentFocus?.let {
            it.clearFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
        }
        editorOpen = editor
        validationAttempted = false
        interactedFields.clear()
        touchedFields.clear()
        nameText.setText(name.orEmpty())
        activityText.setText(activity.orEmpty())
        lessonText.setText(lesson.orEmpty())
        obstaclesText.setText(obstacles.orEmpty())
        showWeekdays(weekdays)
        weekdayPanel.visibility = if (weekdays.isEmpty()) View.GONE else View.VISIBLE
        errorView.visibility = View.GONE
        statusView.text = accountMessage
        statusView.setTextColor(accountColor)
        statusView.visibility = if (editor) View.GONE else View.VISIBLE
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
            report != null -> text == listOf(report.activity, report.lesson, report.obstacles) && datedMinute == report.sendMinute
            datedDate != null -> text.all { it.isEmpty() }
            else -> text == listOf(template?.activity.orEmpty(), template?.lesson.orEmpty(), template?.obstacles.orEmpty()) &&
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
        return DatedReport(id, date, activityText.text.toString().trim(), lessonText.text.toString().trim(), obstaclesText.text.toString().trim(),
            datedMinute, datedSource)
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
            showStatus(savedMessage(report), NativeUi.GREEN)
        }
    }

    private fun savedMessage(report: DatedReport): String {
        val minute = report.sendMinute ?: AutoSubmitTime(this).get()
        val saved = "Tersimpan: ${whenLabel(report.date, minute)}."
        return if (report.date == AppState(this).today()) "$saved Belum disetujui; ketuk jadwalnya untuk menyetujui."
            else "$saved Sekitar pukul ${AutoSubmitPolicy.timeLabel(DatedReportPolicy.remindFrom(minute))} pada hari itu Anda diingatkan untuk menyetujui."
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
                    showStatus("Jadwal ${DatedReportPolicy.label(report.date)} dihapus.", NativeUi.MUTED)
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
        if (editorOpen) statusView.visibility = View.GONE
    }

    /** Updates the opened template, or creates one; [schedule] continues with its date and time. */
    private fun saveTemplate(schedule: Boolean) {
        if (!requireSession()) return
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        val value = ReportTemplate(selectedTemplateId ?: UUID.randomUUID().toString(), nameText.text.toString().trim(), activityText.text.toString().trim(),
            lessonText.text.toString().trim(), obstaclesText.text.toString().trim(), selectedWeekdays())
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
                if (!schedule) showHome()
                showStatus("Template tersimpan.", NativeUi.GREEN)
                if (schedule) chooseWhen(value)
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
                    showStatus("Template dihapus.", NativeUi.MUTED)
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
            showError("Laporan ini hanya dapat disetujui pada ${DatedReportPolicy.label(date)}.")
            return
        }
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        if (!AutoSubmitScheduler.backgroundLocationAllowed(this)) {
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
        if (home.opt("has_attendance") != false || home.opt("is_holiday") != false || home.opt("is_scheduled_off_day") != false) return "Hari ini bukan tanggal baru PRESENT yang dapat dijadwalkan."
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
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 4), 0, NativeUi.dp(this@AutoSubmitActivity, 4), 0)
        }
        review.addView(NativeUi.text(this, "$date, $time", 16, NativeUi.INK, true))
        review.addView(NativeUi.space(this, 12))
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
            minHeight = NativeUi.dp(this@AutoSubmitActivity, 60)
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 12), 0, NativeUi.dp(this@AutoSubmitActivity, 6))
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
            pendingSendMinute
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
                    showStatus("Disetujui. Laporan dikirim otomatis hari ini sekitar pukul ${AutoSubmitPolicy.timeLabel(report.sendMinute)}. Pastikan GPS menyala saat itu.", NativeUi.GREEN)
                    refreshDated()
                }
            }
        }
    }

    private fun openPlan(plan: ScheduledReport) {
        if (plan.state in APPROVED) { confirmCancelSchedule(); return }
        AlertDialog.Builder(this).setTitle(whenLabel(plan.date, plan.sendMinute)).setMessage(plan.message).setPositiveButton("Tutup", null).show()
    }

    private fun confirmCancelSchedule() {
        if (scheduled?.state !in APPROVED) return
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
                AutoSubmitStore(this).cancel()
                AutoSubmitScheduler(this).cancel()
                null
            } catch (_: Exception) {
                "Jadwal tidak dapat dibatalkan; periksa status sebelum mencoba lagi."
            }
            if (!alive) return@execute
            runOnUiThread {
                setBusy(false)
                if (failure != null) showError(failure) else {
                    showStatus("Pengiriman hari ini dibatalkan.", NativeUi.MUTED)
                    refreshScheduled()
                }
            }
        }
    }

    private fun requestForegroundLocation() {
        if (hasForegroundLocation()) {
            showStatus("Izin lokasi presisi sudah tersedia.", NativeUi.GREEN)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi presisi?")
            .setMessage("Izin lokasi presisi diperlukan untuk memeriksa GPS asli saat jadwal diproses. Penolakan tidak mengubah presensi manual.")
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
            showStatus("Izin lokasi latar sudah tersedia.", NativeUi.GREEN)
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
            showStatus("Versi Android ini tidak memerlukan izin alarm khusus.", NativeUi.MUTED)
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
            REQUEST_FOREGROUND_LOCATION -> if (hasForegroundLocation()) showStatus("Izin lokasi presisi tersedia. Berikutnya, izinkan lokasi sepanjang waktu.", NativeUi.GREEN) else showError("Izin lokasi presisi ditolak. Presensi manual tetap tersedia.")
            REQUEST_BACKGROUND_LOCATION -> if (AutoSubmitScheduler.backgroundLocationAllowed(this)) showStatus("Izin lokasi latar tersedia.", NativeUi.GREEN) else showError("Izin lokasi latar ditolak. Presensi manual tetap tersedia.")
            REQUEST_NOTIFICATIONS -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) showStatus("Izin notifikasi tersedia.", NativeUi.GREEN) else showError("Notifikasi ditolak; jadwal tetap tidak boleh dianggap tepat waktu.")
        }
    }

    private class MissingPermission(val note: String, val button: String, val request: () -> Unit)

    /** The next permission automatic sending still needs, one at a time. */
    private fun missingPermission(): MissingPermission? = when {
        !hasForegroundLocation() -> MissingPermission("Izin lokasi belum aktif, jadi kirim otomatis belum bisa berjalan.", "Izinkan lokasi") { requestForegroundLocation() }
        !AutoSubmitScheduler.backgroundLocationAllowed(this) ->
            MissingPermission("Lokasi belum diizinkan sepanjang waktu, jadi kirim otomatis belum bisa berjalan.", "Izinkan lokasi sepanjang waktu") { requestBackgroundLocation() }
        !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() ->
            MissingPermission("Notifikasi belum aktif, jadi Anda tidak akan diingatkan untuk menyetujui.", "Izinkan notifikasi") { requestNotificationPermission() }
        Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms() ->
            MissingPermission("Alarm tepat waktu belum aktif, jadi pengiriman bisa terlambat.", "Izinkan alarm tepat waktu") { openExactAlarmSettings() }
        else -> null
    }

    private fun renderPermission() {
        val missing = missingPermission()
        permissionNote.visibility = if (missing == null) View.GONE else View.VISIBLE
        permissionButton.visibility = permissionNote.visibility
        permissionNote.text = missing?.note.orEmpty()
        permissionButton.text = missing?.button.orEmpty()
    }

    private fun hasForegroundLocation(): Boolean = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requireSession(): Boolean {
        if (SessionVault(this).hasSession()) return true
        showError("Login resmi diperlukan sebelum menyimpan atau menjadwalkan.")
        return false
    }

    private fun templateErrors(): List<String> {
        val errors = try {
            AutoSubmitPolicy.templateErrors(if (datedDate == null) nameText.text.toString() else "Laporan", activityText.text.toString(), lessonText.text.toString(), obstaclesText.text.toString())
        } catch (_: Exception) {
            listOf("Validasi template belum tersedia; data tidak disimpan.")
        }
        validationAttempted = true
        fieldHelpers.filterKeys { datedDate == null || it !== nameText }.forEach { (field, helper) ->
            val minimum = if (field === nameText) 1 else MIN_TEXT
            val maximum = if (field === nameText) MAX_NAME else MAX_TEXT
            val length = field.text.toString().trim().length
            val invalid = length !in minimum..maximum
            field.error = if (invalid) "Isian harus $minimum-$maximum karakter." else null
            helper.text = "$length / $maximum karakter · Minimal $minimum karakter"
            helper.setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
        }
        fieldHelpers.keys.firstOrNull { it.error != null }?.apply {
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
            showStatus("Jam kirim bawaan sekarang ${AutoSubmitPolicy.timeLabel(chosen)}. Jadwal yang sudah punya jam sendiri tidak berubah.", NativeUi.MUTED)
        }
    }

    private fun showError(message: String) {
        if (!::errorView.isInitialized) return
        errorView.text = message.take(512)
        errorView.visibility = View.VISIBLE
        errorView.announceForAccessibility(errorView.text)
        if (fieldHelpers.keys.none { it.hasFocus() && it.error != null }) errorView.post { errorView.requestRectangleOnScreen(android.graphics.Rect(0, 0, errorView.width, errorView.height), false) }
    }

    private fun showStatus(message: String, color: Int) {
        errorView.visibility = View.GONE
        statusView.text = message
        statusView.setTextColor(color)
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
