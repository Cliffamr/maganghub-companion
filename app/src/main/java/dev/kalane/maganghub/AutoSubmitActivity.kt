package dev.kalane.maganghub

import android.Manifest
import android.app.AlertDialog
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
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
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** One explicit, dated authorization for a user-authored PRESENT report, from a template or a report written for one date. */
class AutoSubmitActivity : ThemedActivity() {
    companion object {
        internal const val EXTRA_DATED_TODAY = "dated_today"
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
        private const val KEY_NAME = "auto_submit.name"
        private const val KEY_ACTIVITY = "auto_submit.activity"
        private const val KEY_LESSON = "auto_submit.lesson"
        private const val KEY_OBSTACLES = "auto_submit.obstacles"
        private const val KEY_TEMPLATE = "auto_submit.template"
        private const val KEY_WEEKDAYS = "auto_submit.weekdays"
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var alive = true
    private var backupRequest = 0
    private var backupBusy = false
    private var loading = false
    private var templatesLoading = false
    private var suppressTemplateSelection = false
    private var restoredDraft = false
    private var restoredTemplateId: String? = null
    private var selectedTemplateId: String? = null
    private var templateList: List<ReportTemplate> = emptyList()
    private lateinit var weekdayBoxes: List<CheckBox>
    /** Non-null while the editor holds a report for exactly this date instead of a reusable template. */
    private var datedDate: String? = null
    private var datedId: String? = null
    /** This report's own send time; null follows the default setting. */
    private var datedMinute: Int? = null
    private var datedSource = ""
    private var datedList: List<DatedReport> = emptyList()
    private var openTodayRequested = false
    private lateinit var scrollView: ScrollView
    private lateinit var datedRows: LinearLayout
    private lateinit var formCard: LinearLayout
    private lateinit var formTitle: TextView
    private lateinit var formNote: TextView
    private lateinit var datedActions: LinearLayout
    private lateinit var templateNote: TextView
    private lateinit var datedTimeButton: Button
    private lateinit var datedSaveButton: Button
    private lateinit var datedDeleteButton: Button
    private lateinit var datedCloseButton: Button
    private lateinit var templateOnly: List<View>
    private var scheduled: ScheduledReport? = null
    private var snapshot: AttendanceSnapshot? = null
    private var clock: JSONObject? = null
    private val fieldHelpers = mutableMapOf<EditText, TextView>()
    private val interactedFields = mutableSetOf<EditText>()
    private val touchedFields = mutableSetOf<EditText>()
    private var validationAttempted = false

    private lateinit var statusView: TextView
    private lateinit var errorView: TextView
    private lateinit var templateSpinner: Spinner
    private lateinit var nameText: EditText
    private lateinit var activityText: EditText
    private lateinit var lessonText: EditText
    private lateinit var obstaclesText: EditText
    private lateinit var saveButton: Button
    private lateinit var editButton: Button
    private lateinit var deleteButton: Button
    private lateinit var scheduleButton: Button
    private lateinit var timeButton: Button
    /** Send minute captured when scheduling starts, so review, consent text and the armed record all show the same time. */
    private var pendingSendMinute = AutoSubmitPolicy.DEFAULT_SEND_MINUTE
    private lateinit var foregroundButton: Button
    private lateinit var backgroundButton: Button
    private lateinit var cancelButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        backupRequest = savedInstanceState?.getInt(KEY_BACKUP_REQUEST, 0) ?: 0
        restoreDraft(savedInstanceState)
        openTodayRequested = intent.getBooleanExtra(EXTRA_DATED_TODAY, false)
        renderMode()
        refreshTemplates()
        refreshDated()
        refreshScheduled()
        refreshAccountState()
    }

    override fun onResume() {
        super.onResume()
        if (themeRecreationPending) return
        if (!loading && SessionVault(this).hasSession() && snapshot == null) refreshAccountState()
        updatePermissionCopy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_BACKUP_REQUEST, backupRequest)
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
        header.addView(NativeUi.text(this, "Kegiatan & Kirim Otomatis", NativeUi.TITLE_SIZE, NativeUi.INK, true))
        header.addView(NativeUi.space(this, 7))
        header.addView(NativeUi.text(this, "Template kegiatan. Jadwal perlu tinjauan dan persetujuan per tanggal.", 15, NativeUi.MUTED))
        statusView = NativeUi.text(this, "Memuat status akun…", 14, NativeUi.MUTED).apply {
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 14), 0, 0)
        }
        header.addView(statusView)
        errorView = NativeUi.text(this, "", 14, NativeUi.DANGER).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
            visibility = View.GONE
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 10), 0, 0)
        }
        header.addView(errorView)
        body.addView(header)

        val login = NativeUi.button(this, "Login resmi", false) {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        login.tag = "auto_submit_login"
        body.addView(login)
        body.addView(NativeUi.space(this, 12))

        val datedCard = NativeUi.card(this)
        datedCard.addView(NativeUi.text(this, "Laporan khusus tanggal", 18, NativeUi.INK, true))
        datedCard.addView(NativeUi.space(this, 7))
        datedCard.addView(NativeUi.text(this, "Satu laporan per tanggal, ditulis langsung atau disalin dari template, dengan jam kirim sendiri. Pada harinya Anda diminta meninjau dan menyetujui; tanpa persetujuan, laporan tidak dikirim.", 14, NativeUi.MUTED))
        datedRows = NativeUi.column(this)
        datedCard.addView(datedRows)
        datedCard.addView(NativeUi.button(this, "Pilih tanggal laporan", false) { pickDate(datedDate) { openPicked(it) } }.apply { tag = "dated_pick" })
        body.addView(datedCard)
        body.addView(NativeUi.space(this, 12))

        val templateCard = NativeUi.card(this)
        templateCard.addView(NativeUi.text(this, "Template laporan", 18, NativeUi.INK, true))
        templateCard.addView(NativeUi.space(this, 7))
        templateSpinner = Spinner(this).apply {
            id = View.generateViewId()
            minimumHeight = NativeUi.dp(this@AutoSubmitActivity, 52)
            background = NativeUi.background(NativeUi.SURFACE, 12, this@AutoSubmitActivity, NativeUi.CONTROL_BORDER)
            contentDescription = "Template laporan"
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (suppressTemplateSelection || position <= 0) return
                    val template = templateList.getOrNull(position - 1) ?: return
                    if (datedDate != null) {
                        // In a dated report a template is a source to copy from, so the list returns to its prompt.
                        resetTemplateChoice()
                        whenSaved { copyTemplate(template) }
                        return
                    }
                    val changed = selectedTemplateId != template.id
                    selectedTemplateId = template.id
                    if (changed && !restoredDraft) applyTemplate(template)
                    updateTemplateButtons()
                }
            }
        }
        (templateCard.getChildAt(0) as TextView).labelFor = templateSpinner.id
        templateCard.addView(templateSpinner, LinearLayout.LayoutParams(-1, -2))
        templateNote = NativeUi.text(this, "", 13, NativeUi.MUTED).apply {
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 4), NativeUi.dp(this@AutoSubmitActivity, 8), 0, 0)
        }
        templateCard.addView(templateNote)
        body.addView(templateCard)
        body.addView(NativeUi.space(this, 12))

        val form = NativeUi.card(this)
        formCard = form
        formTitle = NativeUi.text(this, "Isi template", 18, NativeUi.INK, true)
        form.addView(formTitle)
        formNote = NativeUi.text(this, "", 14, NativeUi.MUTED).apply { setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 7), 0, 0) }
        form.addView(formNote)
        val templateIdentity = NativeUi.column(this)
        nameText = singleLineField(templateIdentity, "Nama template", MAX_NAME, "Nama template")
        templateIdentity.addView(weekdayPicker())
        form.addView(templateIdentity)
        activityText = multilineField(form, "Uraian aktivitas", "Jelaskan kegiatan nyata yang dilakukan")
        lessonText = multilineField(form, "Pembelajaran yang diperoleh", "Jelaskan pembelajaran nyata yang diperoleh")
        obstaclesText = multilineField(form, "Kendala yang dialami", "Jelaskan kendala nyata yang dialami")

        val templateActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        saveButton = actionButton("Simpan template", true) { saveTemplate() }
        editButton = actionButton("Edit template", false) { editTemplate() }
        deleteButton = actionButton("Hapus template", false) { confirmDeleteTemplate() }
        templateActions.addView(saveButton)
        templateActions.addView(editButton)
        templateActions.addView(deleteButton)
        form.addView(templateActions)
        val templateSchedule = actionButton("Kirim template pada tanggal dan jam", false) { scheduleTemplate() }
        form.addView(templateSchedule)
        datedActions = NativeUi.column(this)
        datedTimeButton = actionButton("", false) {
            pickMinute(currentSendMinute()) { datedMinute = it; renderMode() }
        }
        datedActions.addView(datedTimeButton)
        datedSaveButton = actionButton("Simpan laporan tanggal ini", true) { saveDated() }
        datedDeleteButton = actionButton("Hapus laporan tanggal ini", false) { confirmDeleteDated() }
        datedCloseButton = actionButton("Kembali ke template", false) { whenSaved { closeDated() } }
        datedActions.addView(datedSaveButton)
        datedActions.addView(datedDeleteButton)
        datedActions.addView(datedCloseButton)
        form.addView(datedActions)
        form.addView(NativeUi.button(this, "Gunakan di form presensi", false) { useInAttendanceForm() })
        body.addView(form)
        body.addView(NativeUi.space(this, 12))
        val backupCard = NativeUi.card(this)
        backupCard.addView(NativeUi.text(this, "Cadangan template", 18, NativeUi.INK, true))
        backupCard.addView(NativeUi.button(this, "Ekspor template", false) { confirmTemplateExport() }.apply { tag = "template_backup_export" })
        backupCard.addView(NativeUi.button(this, "Impor template", false) { openTemplateDocument(REQUEST_TEMPLATE_IMPORT) }.apply { tag = "template_backup_import" })
        body.addView(backupCard)
        body.addView(NativeUi.space(this, 12))
        templateOnly = listOf(templateIdentity, templateActions, templateSchedule)

        val permissionCard = NativeUi.card(this)
        permissionCard.addView(NativeUi.text(this, "Izin lokasi untuk jadwal otomatis", 18, NativeUi.INK, true))
        permissionCard.addView(NativeUi.space(this, 6))
        permissionCard.addView(NativeUi.text(this, "Jadwal otomatis memerlukan GPS asli, izin lokasi presisi, lalu izin lokasi latar terpisah. Jika izin ditolak, presensi manual tetap tersedia.", 14, NativeUi.MUTED))
        foregroundButton = NativeUi.button(this, "Izin lokasi presisi", false) { requestForegroundLocation() }
        backgroundButton = NativeUi.button(this, "Izin lokasi latar", false) { requestBackgroundLocation() }
        permissionCard.addView(foregroundButton)
        permissionCard.addView(backgroundButton)
        permissionCard.addView(NativeUi.button(this, "Izin notifikasi", false) { requestNotificationPermission() })
        permissionCard.addView(NativeUi.button(this, "Izin alarm tepat waktu", false) { openExactAlarmSettings() })
        body.addView(permissionCard)
        body.addView(NativeUi.space(this, 12))

        val scheduleCard = NativeUi.card(this)
        scheduleCard.addView(NativeUi.text(this, "Kirim terjadwal", 18, NativeUi.INK, true))
        scheduleCard.addView(NativeUi.text(this, "Hanya laporan PRESENT baru untuk tanggal hari ini. Android dapat menunda pekerjaan latar; aplikasi tidak menjanjikan pengiriman tepat detik pada jam yang dipilih. Jam kirim berlaku untuk jadwal berikutnya; setiap jadwal tetap perlu persetujuan per tanggal.", 14, NativeUi.MUTED).apply {
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 6), 0, 0)
        })
        timeButton = NativeUi.button(this, "Jam kirim: ${AutoSubmitPolicy.timeLabel(AutoSubmitTime(this).get())}", false) { chooseSendTime() }
        scheduleCard.addView(timeButton)
        scheduleButton = NativeUi.button(this, scheduleLabel(), true) { beginSchedule() }
        scheduleCard.addView(scheduleButton)
        cancelButton = NativeUi.button(this, "Batalkan jadwal hari ini", false) { confirmCancelSchedule() }
        scheduleCard.addView(cancelButton)
        body.addView(scheduleCard)

        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
        updateTemplateButtons()
        updatePermissionCopy()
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
                                refreshTemplates(preserveEditor = true)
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
        group.addView(NativeUi.text(this, "Kosongkan untuk setiap hari. Hanya penanda template; tidak mengaktifkan kirim otomatis.", 13, NativeUi.MUTED))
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
            statusView.text = "Login resmi diperlukan untuk memeriksa tanggal dan status akun. Presensi manual tetap tersedia."
            statusView.setTextColor(NativeUi.MUTED)
            return
        }
        if (loading) return
        loading = true
        statusView.text = "Memuat waktu server dan status laporan…"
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
                if (result == null) {
                    snapshot = null
                    clock = null
                    statusView.text = "Status belum dapat diverifikasi. Periksa koneksi atau login resmi."
                    statusView.setTextColor(NativeUi.DANGER)
                } else {
                    snapshot = result.first
                    clock = result.second
                    renderSnapshotStatus()
                    renderMode()
                    openTodayIfRequested()
                }
            }
        }
    }

    private fun renderSnapshotStatus() {
        val current = snapshot
        val server = clock
        if (current == null || server == null) {
            statusView.text = "Waktu server atau zona lokasi magang belum terverifikasi. Jadwal otomatis ditutup."
            statusView.setTextColor(NativeUi.DANGER)
            return
        }
        val date = current.date
        val reason = current.blockReason
        statusView.text = if (current.editable && current.attendance == null && current.log == null && !current.surveyBlocked) {
            "Tanggal server $date siap ditinjau."
        } else {
            reason.ifBlank { "Tanggal ini tidak memenuhi syarat kirim otomatis." }
        }
        statusView.setTextColor(if (current.editable && current.attendance == null && current.log == null && !current.surveyBlocked) NativeUi.MUTED else NativeUi.DANGER)
        updateScheduleButton()
    }

    /** Shows either the template editor or the editor of one dated report; the schedule card follows it. */
    private fun renderMode() {
        val date = datedDate
        templateOnly.forEach { it.visibility = if (date == null) View.VISIBLE else View.GONE }
        timeButton.visibility = if (date == null) View.VISIBLE else View.GONE
        templateNote.text = if (date == null) "Pilih template tersimpan, lalu sesuaikan isian dengan kegiatan yang benar-benar dilakukan hari ini."
            else "Pilih template untuk menyalin isinya ke laporan tanggal ini. Template aslinya tidak berubah."
        datedTimeButton.text = "Jam kirim laporan ini: ${AutoSubmitPolicy.timeLabel(currentSendMinute())}"
        datedActions.visibility = if (date == null) View.GONE else View.VISIBLE
        formNote.visibility = datedActions.visibility
        formTitle.text = if (date == null) "Isi template" else "Laporan ${DatedReportPolicy.label(date)}"
        formNote.text = (if (datedSource.isEmpty()) "" else "Disalin dari template $datedSource. ") + "Hanya untuk tanggal ini. Isi dengan kegiatan yang benar-benar dilakukan; bisa diubah sampai Anda menyetujuinya."
        val saved = datedList.any { it.date == date }
        datedDeleteButton.isEnabled = saved
        datedDeleteButton.alpha = if (saved) 1f else 0.5f
        renderDatedRows()
        scheduleButton.text = scheduleLabel()
        updateScheduleButton()
    }

    private fun renderDatedRows() {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val minute = DatedReportPolicy.minuteOf(server)
        val sendMinute = AutoSubmitTime(this).get()
        datedRows.removeAllViews()
        datedList.sortedWith(compareBy({ it.date < today }, { it.date })).forEach { report ->
            val status = DatedReportPolicy.status(report, today, scheduled, sendMinute, minute)
            val time = AutoSubmitPolicy.timeLabel(DatedReportPolicy.sendMinute(report, scheduled, sendMinute))
            val detail = listOf(report.source, status).filter { it.isNotEmpty() }.joinToString(" · ")
            datedRows.addView(NativeUi.button(this, "${DatedReportPolicy.label(report.date)}, $time\n$detail", false) {
                if (datedDate != report.date) whenSaved { openDated(report.date) } else showEditor()
            })
        }
    }

    private fun refreshDated() {
        executor.execute {
            val result = try { AutoSubmitStore(this).dated() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                if (result == null) { showError("Laporan khusus tanggal belum dapat dibuka."); return@runOnUiThread }
                datedList = result
                result.firstOrNull { it.date == datedDate }?.let { datedId = it.id }
                renderMode()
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

    private fun openPicked(date: String) = if (date == datedDate) showEditor() else whenSaved { openDated(date) }

    /** Server dates only: today through the limit. */
    private fun pickDate(current: String?, chosen: (String) -> Unit) {
        val today = AppState(this).today()
        if (!AutoSubmitPolicy.validDate(today)) {
            showError("Tanggal server belum tersedia. Periksa koneksi atau login resmi, lalu coba lagi.")
            refreshAccountState()
            return
        }
        val first = LocalDate.parse(today)
        val start = current?.takeIf { DatedReportPolicy.selectable(it, today) }?.let(LocalDate::parse) ?: first
        // The phone's zone only positions the picker; the choice is checked against the server date.
        fun millis(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        android.app.DatePickerDialog(this, { _, year, month, day ->
            val date = LocalDate.of(year, month + 1, day).toString()
            if (DatedReportPolicy.selectable(date, AppState(this).today())) chosen(date)
            else showError("Pilih tanggal hari ini sampai ${DatedReportPolicy.MAX_DAYS_AHEAD} hari ke depan menurut waktu server.")
        }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
            datePicker.minDate = millis(first)
            datePicker.maxDate = millis(first.plusDays(DatedReportPolicy.MAX_DAYS_AHEAD))
        }.show()
    }

    /** Gives the selected template its own send date and time by copying it into that date's report. */
    private fun scheduleTemplate() {
        if (selectedTemplateId == null) { showError("Pilih atau simpan template sebelum menjadwalkan."); return }
        val errors = templateErrors()
        if (errors.isNotEmpty()) { showError(errors.joinToString("\n")); return }
        pickDate(null) { date -> pickMinute(AutoSubmitTime(this).get()) { minute -> placeTemplate(date, minute) } }
    }

    private fun placeTemplate(date: String, minute: Int) {
        val server = AppState(this).serverClock()
        val today = server?.optString("today").orEmpty()
        val label = DatedReportPolicy.label(date)
        val time = AutoSubmitPolicy.timeLabel(minute)
        if (date == today && (DatedReportPolicy.minuteOf(server) ?: 0) >= minute) {
            showError("Pukul $time hari ini sudah lewat menurut waktu server. Pilih jam atau tanggal lain.")
            return
        }
        val existing = datedList.firstOrNull { it.date == date }
        val name = nameText.text.toString().trim()
        val report = DatedReport(existing?.id ?: UUID.randomUUID().toString(), date, activityText.text.toString().trim(),
            lessonText.text.toString().trim(), obstaclesText.text.toString().trim(), minute, name)
        val save = {
            changeDated({ AutoSubmitStore(this).saveDated(report) }) {
                if (date == today) { openDated(date); beginSchedule() } else showStatus(savedMessage(report, today), NativeUi.GREEN)
            }
        }
        if (existing == null) { save(); return }
        AlertDialog.Builder(this)
            .setTitle("Ganti laporan $label?")
            .setMessage("Sudah ada laporan untuk tanggal ini, dan setiap tanggal hanya memuat satu laporan. Isi dan jamnya diganti dengan template $name, pukul $time.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ganti") { _, _ -> save() }
            .show()
    }

    private fun copyTemplate(template: ReportTemplate) {
        activityText.setText(template.activity)
        lessonText.setText(template.lesson)
        obstaclesText.setText(template.obstacles)
        datedSource = template.name
        renderMode()
    }

    private fun resetTemplateChoice() {
        suppressTemplateSelection = true
        templateSpinner.setSelection(0, false)
        suppressTemplateSelection = false
    }

    /** The time the editor is about: the dated report's own time, else the default setting. */
    private fun currentSendMinute(): Int = datedMinute?.takeIf { datedDate != null } ?: AutoSubmitTime(this).get()

    private fun openDated(date: String) {
        val saved = datedList.firstOrNull { it.date == date }
        datedDate = date
        datedId = saved?.id ?: UUID.randomUUID().toString()
        selectedTemplateId = null
        resetTemplateChoice()
        fillEditor(saved)
        updateTemplateButtons()
        renderMode()
        showEditor()
    }

    private fun closeDated() {
        datedDate = null
        datedId = null
        fillEditor(null)
        renderMode()
    }

    private fun showEditor() { scrollView.post { if (alive) scrollView.smoothScrollTo(0, formCard.top) } }

    private fun fillEditor(report: DatedReport?) {
        currentFocus?.clearFocus()
        validationAttempted = false
        interactedFields.clear()
        touchedFields.clear()
        nameText.setText("")
        activityText.setText(report?.activity.orEmpty())
        lessonText.setText(report?.lesson.orEmpty())
        obstaclesText.setText(report?.obstacles.orEmpty())
        datedMinute = report?.sendMinute
        datedSource = report?.source.orEmpty()
        showWeekdays(emptySet())
    }

    /** Asks before unsaved text in the shared editor would be replaced. */
    private fun whenSaved(action: () -> Unit) {
        val current = listOf(nameText, activityText, lessonText, obstaclesText).map { it.text.toString().trim() } +
            AutoSubmitPolicy.weekdayCodes(selectedWeekdays()) + datedMinute?.toString().orEmpty()
        val template = templateList.firstOrNull { datedDate == null && it.id == selectedTemplateId }
        val report = datedList.firstOrNull { it.date == datedDate }
        val saved = when {
            template != null -> listOf(template.name, template.activity, template.lesson, template.obstacles, AutoSubmitPolicy.weekdayCodes(template.weekdays), "")
            report != null -> listOf("", report.activity, report.lesson, report.obstacles, "", report.sendMinute?.toString().orEmpty())
            else -> List(6) { "" }
        }
        if (current == saved) { action(); return }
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
            showStatus(savedMessage(report, today), NativeUi.GREEN)
        }
    }

    private fun savedMessage(report: DatedReport, today: String): String {
        val minute = report.sendMinute ?: AutoSubmitTime(this).get()
        val label = DatedReportPolicy.label(report.date)
        if (report.date == today) return "Laporan $label tersimpan. Tekan ${scheduleLabel()} untuk meninjau dan menyetujui."
        val missing = listOfNotNull(
            "izin notifikasi".takeIf { !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() },
            "izin lokasi latar".takeIf { !AutoSubmitScheduler.backgroundLocationAllowed(this) })
        return "Tersimpan untuk $label, kirim pukul ${AutoSubmitPolicy.timeLabel(minute)}. Mulai sekitar pukul ${AutoSubmitPolicy.timeLabel(DatedReportPolicy.remindFrom(minute))} pada hari itu Anda diingatkan untuk menyetujui; tanpa persetujuan, laporan tidak dikirim." +
            if (missing.isEmpty()) "" else " Lengkapi ${missing.joinToString(" dan ")} sebelum tanggalnya."
    }

    private fun confirmDeleteDated() {
        val report = datedList.firstOrNull { it.date == datedDate } ?: return
        AlertDialog.Builder(this)
            .setTitle("Hapus laporan ${DatedReportPolicy.label(report.date)}?")
            .setMessage("Laporan ini dihapus dari penyimpanan terenkripsi perangkat. Jadwal aktif yang memakai laporan ini ikut dibatalkan.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                changeDated({
                    val store = AutoSubmitStore(this)
                    store.deleteDated(report.id)
                    if (store.scheduled()?.state !in setOf("ARMED", "CLAIMED")) AutoSubmitScheduler(this).cancel()
                }) {
                    closeDated()
                    refreshScheduled()
                    showStatus("Laporan ${DatedReportPolicy.label(report.date)} dihapus.", NativeUi.MUTED)
                }
            }
            .show()
    }

    /** One stored change, then the reminder follows whatever reports are left. */
    private fun changeDated(change: () -> Unit, done: () -> Unit) {
        val buttons = listOf(datedSaveButton, datedDeleteButton, datedCloseButton)
        buttons.forEach { it.isEnabled = false }
        executor.execute {
            val failure = try { change(); null }
                catch (error: IllegalArgumentException) { safeUiMessage(error) }
                catch (_: Exception) { "Laporan khusus tanggal tidak dapat diubah. Coba lagi." }
            if (failure == null) try {
                DatedReportReminder(this).schedule()
                SessionHealthScheduler(this).schedule()
            } catch (_: Exception) { /* Best effort; opening the app schedules again. */ }
            val stored = try { AutoSubmitStore(this).dated() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                buttons.forEach { it.isEnabled = true }
                if (stored != null) datedList = stored
                renderMode()
                if (failure != null) showError(failure) else done()
            }
        }
    }

    private fun useInAttendanceForm() {
        val date = datedDate
        val id = if (date == null) selectedTemplateId else datedList.firstOrNull { it.date == date }?.id
        when {
            id == null -> showError(if (date == null) "Pilih template tersimpan terlebih dahulu." else "Simpan laporan tanggal ini terlebih dahulu.")
            date != null && date != AppState(this).today() -> showError("Form presensi hanya untuk hari ini; laporan ini untuk ${DatedReportPolicy.label(date)}.")
            else -> startActivity(Intent(this, AttendanceActivity::class.java).putExtra("template_id", id))
        }
    }

    private fun refreshTemplates(preserveEditor: Boolean = false) {
        if (templatesLoading) return
        templatesLoading = true
        executor.execute {
            val result = try { AutoSubmitStore(this).templates() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                templatesLoading = false
                if (result == null) {
                    templateList = emptyList()
                    showError("Template belum dapat dibuka; buat ulang setelah sesi siap.")
                } else {
                    templateList = result
                    renderTemplateSpinner(preserveEditor)
                }
            }
        }
    }

    private fun renderTemplateSpinner(preserveEditor: Boolean = false) {
        val labels = buildList {
            add(if (templateList.isEmpty()) "Belum ada template tersimpan" else "Pilih template tersimpan")
            addAll(templateList.map { it.name + if (it.weekdays.isEmpty()) "" else " · ${AutoSubmitPolicy.weekdayLabel(it.weekdays)}" })
        }
        suppressTemplateSelection = true
        templateSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val wanted = restoredTemplateId ?: selectedTemplateId
        val position = templateList.indexOfFirst { it.id == wanted }.let { if (it < 0) 0 else it + 1 }
        templateSpinner.setSelection(position, false)
        suppressTemplateSelection = false
        if (position > 0) {
            selectedTemplateId = templateList[position - 1].id
            if (!restoredDraft && !preserveEditor) applyTemplate(templateList[position - 1])
        }
        restoredTemplateId = null
        restoredDraft = false
        updateTemplateButtons()
    }

    private fun refreshScheduled() {
        executor.execute {
            val value = try { AutoSubmitStore(this).scheduled() } catch (_: Exception) { null }
            if (!alive) return@execute
            runOnUiThread {
                scheduled = value
                renderMode()
            }
        }
    }

    private fun applyTemplate(template: ReportTemplate) {
        selectedTemplateId = template.id
        nameText.setText(template.name)
        activityText.setText(template.activity)
        lessonText.setText(template.lesson)
        obstaclesText.setText(template.obstacles)
        showWeekdays(template.weekdays)
        updateTemplateButtons()
    }

    private fun restoreDraft(state: Bundle?) {
        if (state == null) return
        restoredDraft = true
        restoredTemplateId = state.getString(KEY_TEMPLATE)
        selectedTemplateId = restoredTemplateId
        nameText.setText(state.getString(KEY_NAME, ""))
        activityText.setText(state.getString(KEY_ACTIVITY, ""))
        lessonText.setText(state.getString(KEY_LESSON, ""))
        obstaclesText.setText(state.getString(KEY_OBSTACLES, ""))
        showWeekdays(AutoSubmitPolicy.parseWeekdays(state.getString(KEY_WEEKDAYS, "") ?: "") ?: emptySet())
        datedDate = state.getString(KEY_DATED_DATE)
        datedId = state.getString(KEY_DATED_ID)
        datedMinute = state.getInt(KEY_DATED_MINUTE, -1).takeIf(AutoSubmitPolicy::validSendMinute)
        datedSource = state.getString(KEY_DATED_SOURCE).orEmpty()
    }

    private fun updateTemplateButtons() {
        if (!::editButton.isInitialized) return
        val selected = selectedTemplateId != null
        editButton.isEnabled = selected
        deleteButton.isEnabled = selected
        editButton.alpha = if (selected) 1f else 0.5f
        deleteButton.alpha = if (selected) 1f else 0.5f
    }

    private fun updateScheduleButton() {
        if (!::scheduleButton.isInitialized) return
        val current = scheduled
        scheduleButton.isEnabled = scheduleAllowed()
        scheduleButton.alpha = if (scheduleButton.isEnabled) 1f else 0.52f
        cancelButton.isEnabled = current?.state in setOf("ARMED", "CLAIMED")
        cancelButton.alpha = if (cancelButton.isEnabled) 1f else 0.52f
        if (current != null) {
            val zone = clock?.optString("timezone").orEmpty().ifBlank { "waktu server" }
            statusView.text = "Jadwal ${current.date} · ${current.state} · ${AutoSubmitPolicy.timeLabel(current.sendMinute)} $zone\n${current.message}"
            statusView.setTextColor(if (current.state == "SENT") NativeUi.GREEN else if (current.state == "ARMED") NativeUi.BLUE else NativeUi.MUTED)
        }
    }

    private fun saveTemplate() {
        if (!requireSession()) return
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        val value = ReportTemplate(UUID.randomUUID().toString(), nameText.text.toString().trim(), activityText.text.toString().trim(), lessonText.text.toString().trim(), obstaclesText.text.toString().trim(), selectedWeekdays())
        persistTemplate(value, "Template tersimpan.")
    }

    private fun editTemplate() {
        if (!requireSession()) return
        val id = selectedTemplateId
        if (id == null) {
            showError("Pilih template tersimpan terlebih dahulu.")
            return
        }
        val errors = templateErrors()
        if (errors.isNotEmpty()) {
            showError(errors.joinToString("\n"))
            return
        }
        val value = ReportTemplate(id, nameText.text.toString().trim(), activityText.text.toString().trim(), lessonText.text.toString().trim(), obstaclesText.text.toString().trim(), selectedWeekdays())
        persistTemplate(value, "Template diperbarui.")
    }

    private fun persistTemplate(value: ReportTemplate, message: String) {
        val version = AppState(this).sessionVersion
        setTemplateActionsEnabled(false)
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
            if (!alive) return@execute
            runOnUiThread {
                setTemplateActionsEnabled(true)
                if (failure != null) showError(failure) else {
                    selectedTemplateId = value.id
                    showStatus(message, NativeUi.GREEN)
                    refreshTemplates()
                }
            }
        }
    }

    private fun confirmDeleteTemplate() {
        val id = selectedTemplateId ?: run {
            showError("Pilih template tersimpan terlebih dahulu.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Hapus template?")
            .setMessage("Template ini dihapus dari penyimpanan terenkripsi perangkat. Jadwal aktif yang memakai template ini ikut dibatalkan.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ -> deleteTemplate(id) }
            .show()
    }

    private fun deleteTemplate(id: String) {
        setTemplateActionsEnabled(false)
        executor.execute {
            val failure = try {
                val store = AutoSubmitStore(this)
                store.delete(id)
                if (store.scheduled()?.state !in setOf("ARMED", "CLAIMED")) AutoSubmitScheduler(this).cancel()
                null
            } catch (_: Exception) {
                "Template tidak dapat dihapus. Jadwal yang tidak pasti tidak diubah."
            }
            if (!alive) return@execute
            runOnUiThread {
                setTemplateActionsEnabled(true)
                if (failure != null) showError(failure) else {
                    selectedTemplateId = null
                    scheduled = null
                    nameText.setText("")
                    activityText.setText("")
                    lessonText.setText("")
                    obstaclesText.setText("")
                    showWeekdays(emptySet())
                    showStatus("Template dihapus.", NativeUi.MUTED)
                    refreshTemplates()
                    refreshScheduled()
                }
            }
        }
    }

    private fun beginSchedule() {
        if (!requireSession()) return
        val date = datedDate
        if (date == null && selectedTemplateId == null) {
            showError("Pilih atau simpan template sebelum menjadwalkan.")
            return
        }
        if (date != null && date != AppState(this).today()) {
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
        if (DatedReportPolicy.blocksNewPlan(scheduled, AppState(this).today())) {
            showError("Sudah ada jadwal atau hasil yang belum pasti untuk sesi ini.")
            return
        }
        val currentClock = AppState(this).serverClock()
        pendingSendMinute = currentSendMinute()
        val delay = try { AutoSubmitPolicy.delay(currentClock, currentClock?.optString("today").orEmpty(), pendingSendMinute) } catch (_: Exception) { null }
        if (currentClock == null || delay == null) {
            showError("Jadwal hanya dapat dibuat sebelum pukul ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} menurut waktu server. Ubah Jam kirim bila perlu.")
            return
        }
        setScheduleLoading(true)
        executor.execute {
            val result = try {
                val loaded = AttendanceRepository(this).load()
                val freshClock = AppState(this).serverClock()
                val reason = armabilityError(loaded, freshClock)
                if (reason != null) ScheduleAttempt.Failure(reason)
                else ScheduleAttempt.Ready(loaded, freshClock!!)
            } catch (_: Exception) {
                ScheduleAttempt.Failure("Status akun belum dapat diverifikasi; jadwal tidak dibuat.")
            }
            if (!alive) return@execute
            runOnUiThread {
                setScheduleLoading(false)
                when (result) {
                    is ScheduleAttempt.Failure -> showError(result.message)
                    is ScheduleAttempt.Ready -> showReview(result.snapshot, result.clock)
                }
            }
        }
    }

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
        if (before == null) return "Jadwal hanya dapat dibuat sebelum pukul ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} menurut waktu server. Ubah Jam kirim bila perlu."
        return null
    }

    private fun showReview(value: AttendanceSnapshot, server: JSONObject) {
        val zone = server.optString("timezone").ifBlank {
            showError("Zona waktu server belum terverifikasi.")
            return
        }
        val date = value.date
        val review = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AutoSubmitActivity, 4), 0, NativeUi.dp(this@AutoSubmitActivity, 4), 0)
        }
        review.addView(NativeUi.text(this, "Tanggal: $date", 15, NativeUi.INK, true))
        review.addView(NativeUi.text(this, "Waktu lokasi magang: ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} · $zone", 14, NativeUi.MUTED))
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
            text = "Saya mengonfirmasi kegiatan ini benar untuk tanggal $date dan mengizinkan kirim otomatis ${AutoSubmitPolicy.timeLabel(pendingSendMinute)} $zone"
            textSize = 15f
            setTextColor(NativeUi.INK)
            minHeight = NativeUi.dp(this@AutoSubmitActivity, 60)
            setPadding(0, NativeUi.dp(this@AutoSubmitActivity, 12), 0, NativeUi.dp(this@AutoSubmitActivity, 6))
        }
        review.addView(consent)
        val reviewScroll = ScrollView(this).apply { addView(review) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Tinjau dan setujui laporan")
            .setView(reviewScroll)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Setujui dan jadwalkan", null)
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
        val prepared = editedReport()
        val id = prepared?.id ?: selectedTemplateId ?: run {
            showError("Template tidak tersedia; jadwal tidak dibuat.")
            return
        }
        val report = ScheduledReport(
            UUID.randomUUID().toString(),
            value.date,
            value.profile.optString("id").trim(),
            value.sessionVersion,
            id,
            activityText.text.toString().trim(),
            lessonText.text.toString().trim(),
            obstaclesText.text.toString().trim(),
            "ARMED",
            "",
            pendingSendMinute
        )
        setScheduleLoading(true)
        executor.execute {
            val failure = try {
                val store = AutoSubmitStore(this)
                // The text just reviewed becomes the saved text, so the approval can never cover something else.
                prepared?.let(store::saveDated)
                store.arm(report)
                try {
                    AutoSubmitScheduler(this).schedule(report)
                    try { SessionHealthScheduler(this).schedule() } catch (_: Exception) { /* Best effort. */ }
                    null
                } catch (error: Exception) {
                    try { store.cancel() } catch (_: Exception) { }
                    try { AutoSubmitScheduler(this).cancel() } catch (_: Exception) { }
                    "Jadwal tidak dapat dibuat: ${safeUiMessage(error)}"
                }
            } catch (error: Exception) {
                "Jadwal tidak dapat dibuat: ${safeUiMessage(error)}"
            }
            if (!alive) return@execute
            runOnUiThread {
                setScheduleLoading(false)
                if (failure != null) showError(failure) else {
                    scheduled = report
                    showStatus("Jadwal aktif untuk ${report.date}; Android dapat menunda pekerjaan latar.", NativeUi.GREEN)
                    updateScheduleButton()
                    refreshDated()
                }
            }
        }
    }

    private fun confirmCancelSchedule() {
        if (scheduled?.state !in setOf("ARMED", "CLAIMED")) return
        AlertDialog.Builder(this)
            .setTitle("Batalkan jadwal?")
            .setMessage("Pembatalan menghentikan jadwal sebelum dikirim. Permintaan yang sudah terkirim tidak bisa dibatalkan.")
            .setNegativeButton("Pertahankan", null)
            .setPositiveButton("Batalkan") { _, _ -> cancelSchedule() }
            .show()
    }

    private fun cancelSchedule() {
        setScheduleLoading(true)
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
                setScheduleLoading(false)
                if (failure != null) showError(failure) else {
                    scheduled = null
                    showStatus("Jadwal hari ini dibatalkan.", NativeUi.MUTED)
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
            .setTitle("Izinkan lokasi latar?")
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
            REQUEST_FOREGROUND_LOCATION -> if (hasForegroundLocation()) showStatus("Izin lokasi presisi tersedia. Aktifkan Izin lokasi latar berikutnya.", NativeUi.GREEN) else showError("Izin lokasi presisi ditolak. Presensi manual tetap tersedia.")
            REQUEST_BACKGROUND_LOCATION -> if (AutoSubmitScheduler.backgroundLocationAllowed(this)) showStatus("Izin lokasi latar tersedia.", NativeUi.GREEN) else showError("Izin lokasi latar ditolak. Presensi manual tetap tersedia.")
            REQUEST_NOTIFICATIONS -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) showStatus("Izin notifikasi tersedia.", NativeUi.GREEN) else showError("Notifikasi ditolak; jadwal tetap tidak boleh dianggap tepat waktu.")
        }
    }

    private fun updatePermissionCopy() {
        if (!::foregroundButton.isInitialized) return
        foregroundButton.text = if (hasForegroundLocation()) "Lokasi presisi diizinkan" else "Izin lokasi presisi"
        foregroundButton.isEnabled = !hasForegroundLocation()
        foregroundButton.alpha = if (foregroundButton.isEnabled) 1f else 0.6f
        val backgroundReady = Build.VERSION.SDK_INT < 29 || AutoSubmitScheduler.backgroundLocationAllowed(this)
        backgroundButton.text = if (backgroundReady) "Lokasi latar diizinkan" else "Izin lokasi latar"
        backgroundButton.isEnabled = !backgroundReady
        backgroundButton.alpha = if (backgroundButton.isEnabled) 1f else 0.6f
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

    private fun setTemplateActionsEnabled(enabled: Boolean) {
        if (!::saveButton.isInitialized) return
        saveButton.isEnabled = enabled
        editButton.isEnabled = enabled && selectedTemplateId != null
        deleteButton.isEnabled = enabled && selectedTemplateId != null
    }

    private fun scheduleLabel(): String {
        val date = datedDate
        val today = AppState(this).today()
        return when {
            date == null || date == today -> "Jadwalkan ${AutoSubmitPolicy.timeLabel(currentSendMinute())} Hari Ini"
            today.isNotEmpty() && date < today -> "Tanggal laporan sudah lewat"
            else -> "Disetujui pada ${DatedReportPolicy.label(date)}"
        }
    }

    private fun scheduleAllowed(): Boolean {
        val today = AppState(this).today()
        return !DatedReportPolicy.blocksNewPlan(scheduled, today) && (datedDate == null || datedDate == today)
    }

    /** 24-hour picker; 23.51 and later is refused because the 10 minute window must end by 23.59. */
    private fun pickMinute(current: Int, chosen: (Int) -> Unit) {
        android.app.TimePickerDialog(this, { _, hour, minute ->
            val value = hour * 60 + minute
            if (AutoSubmitPolicy.validSendMinute(value)) chosen(value)
            else showError("Jam kirim paling lambat 23.50 agar jendela 10 menit selesai sebelum 23.59.")
        }, current / 60, current % 60, true).show()
    }

    /** The default time; a report with its own time keeps it. */
    private fun chooseSendTime() = pickMinute(AutoSubmitTime(this).get()) { chosen ->
        if (!AutoSubmitTime(this).set(chosen)) showError("Jam kirim belum tersimpan. Coba lagi.")
        else {
            timeButton.text = "Jam kirim: ${AutoSubmitPolicy.timeLabel(chosen)}"
            renderMode()
            showStatus("Jam kirim ${AutoSubmitPolicy.timeLabel(chosen)} dipakai untuk jadwal berikutnya. Jadwal yang sudah aktif tidak berubah.", NativeUi.MUTED)
        }
    }

    private fun setScheduleLoading(value: Boolean) {
        if (!::scheduleButton.isInitialized) return
        scheduleButton.isEnabled = !value && scheduleAllowed()
        scheduleButton.text = if (value) "Memeriksa akun…" else scheduleLabel()
        scheduleButton.alpha = if (scheduleButton.isEnabled) 1f else 0.52f
        cancelButton.isEnabled = !value && scheduled?.state in setOf("ARMED", "CLAIMED")
    }

    private fun showError(message: String) {
        if (!::errorView.isInitialized) return
        errorView.text = message.take(512)
        errorView.visibility = View.VISIBLE
        errorView.announceForAccessibility(errorView.text)
        if (fieldHelpers.keys.none { it.hasFocus() && it.error != null }) errorView.post { errorView.requestRectangleOnScreen(android.graphics.Rect(0, 0, errorView.width, errorView.height), false) }
        statusView.setTextColor(NativeUi.DANGER)
    }

    private fun showStatus(message: String, color: Int) {
        errorView.visibility = View.GONE
        statusView.text = message
        statusView.setTextColor(color)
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
