package dev.kalane.maganghub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AttendanceActivity : Activity() {
    companion object {
        const val EXTRA_DATE = "date"
        const val ID_TITLE = 0x2301
        const val ID_STATE = 0x2302
        const val ID_STATUS = 0x2303
        const val ID_ACTIVITY = 0x2304
        const val ID_LESSON = 0x2305
        const val ID_OBSTACLES = 0x2306
        const val ID_LOCATION = 0x2307
        const val ID_SUBMIT = 0x2308
        const val ID_LOGIN = 0x2309
        const val ID_LEAVE_REASON = 0x230A
        const val ID_CONFIRM = 0x230B
        const val ID_ERROR = 0x230C
        private const val REQUEST_LOCATION = 2301
        private const val LOCATION_TIMEOUT_MS = 12_000L
        private const val MAX_TEXT = 5_000
        private const val MIN_TEXT = 100
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager
    private lateinit var title: TextView
    private lateinit var stateView: TextView
    private lateinit var errorView: TextView
    private lateinit var locationView: TextView
    private lateinit var status: Spinner
    private lateinit var activityText: EditText
    private lateinit var lessonText: EditText
    private lateinit var obstaclesText: EditText
    private lateinit var leaveReasonText: EditText
    private lateinit var confirmation: CheckBox
    private lateinit var submitButton: Button
    private lateinit var locationButton: Button
    private var snapshot: AttendanceSnapshot? = null
    private var locationFix: GpsFix? = null
    private var locationListener: LocationListener? = null
    private var locationRequest = 0
    private var locationTimeout: Runnable? = null
    private var locationCancellation: android.os.CancellationSignal? = null
    private var uncertainSubmission = false
    private var loading = false
    private var submitting = false
    private var alive = true
    private var suppressStatus = false
    private var statusLocked = false
    private var loadedSessionVersion = -1L
    private var restored = false
    private val gatedViews = mutableListOf<View>()
    private val fieldGroups = mutableMapOf<Int, List<View>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        locationManager = getSystemService(LocationManager::class.java)
        buildUi()
        restoreInput(savedInstanceState)
        loadSnapshot()
    }

    override fun onResume() {
        super.onResume()
        if (!loading && snapshot == null && SessionVault(this).hasSession()) loadSnapshot()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("attendance.status", status.selectedItemPosition.toString())
        outState.putString("attendance.activity", activityText.text.toString())
        outState.putString("attendance.lesson", lessonText.text.toString())
        outState.putString("attendance.obstacles", obstaclesText.text.toString())
        outState.putString("attendance.leave", leaveReasonText.text.toString())
        outState.putBoolean("attendance.confirmed", confirmation.isChecked)
        outState.putBoolean("attendance.uncertain", uncertainSubmission || submitting)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        alive = false
        cancelLocation()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(NativeUi.PAGE)
            isFillViewport = true
            fitsSystemWindows = true
        }
        val body = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 18), NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 24))
        }
        scroll.addView(body)
        val card = NativeUi.card(this)
        body.addView(card, LinearLayout.LayoutParams(-1, -2))

        title = NativeUi.text(this, "Tambah laporan · Memuat…", 20, NativeUi.INK, true).apply { id = ID_TITLE }
        card.addView(title)
        card.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, NativeUi.dp(this@AttendanceActivity, 1)).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 14); bottomMargin = NativeUi.dp(this@AttendanceActivity, 14) })

        stateView = NativeUi.text(this, "Memuat data akun…", 14, NativeUi.MUTED).apply { id = ID_STATE }
        card.addView(stateView)
        errorView = NativeUi.text(this, "", 14, NativeUi.DANGER).apply { id = ID_ERROR; visibility = View.GONE }
        card.addView(errorView)
        val login = NativeUi.button(this, "Login resmi", false) {
            startActivity(Intent(this, LoginActivity::class.java))
        }.apply { id = ID_LOGIN; visibility = View.GONE }
        card.addView(login)

        card.addView(locationNotice())
        val attendanceLabel = label("Kehadiran")
        gatedViews += attendanceLabel
        card.addView(attendanceLabel)
        status = Spinner(this).apply {
            id = ID_STATUS
            contentDescription = "Kehadiran"
            minimumHeight = NativeUi.dp(this@AttendanceActivity, 48)
            background = NativeUi.background(NativeUi.SURFACE, 12, this@AttendanceActivity, NativeUi.BORDER)
            adapter = ArrayAdapter(this@AttendanceActivity, android.R.layout.simple_spinner_item, arrayOf("Hadir", "Izin", "Tidak Hadir")).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (!suppressStatus) statusChanged()
                }
            }
        }
        gatedViews += status
        val statusBox = android.widget.FrameLayout(this)
        statusBox.addView(status, android.widget.FrameLayout.LayoutParams(-1, -1))
        statusBox.addView(NativeUi.icon(this, "chevron", NativeUi.MUTED, 20).apply { rotation = 90f }, android.widget.FrameLayout.LayoutParams(NativeUi.dp(this, 20), NativeUi.dp(this, 20), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = NativeUi.dp(this@AttendanceActivity, 14) })
        gatedViews += statusBox
        card.addView(statusBox, LinearLayout.LayoutParams(-1, NativeUi.dp(this, 52)).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 4) })

        activityText = multilineField(card, "Uraian aktivitas", ID_ACTIVITY)
        lessonText = multilineField(card, "Pembelajaran yang diperoleh", ID_LESSON)
        obstaclesText = multilineField(card, "Kendala yang dialami", ID_OBSTACLES)
        leaveReasonText = multilineField(card, "Alasan izin", ID_LEAVE_REASON)
        leaveReasonText.visibility = View.GONE

        confirmation = CheckBox(this).apply {
            id = ID_CONFIRM
            text = "Saya menyatakan telah meninjau dan memastikan isian laporan ini sudah benar"
            textSize = 16f
            setTextColor(NativeUi.INK)
            minHeight = NativeUi.dp(this@AttendanceActivity, 52)
            setPadding(0, NativeUi.dp(this@AttendanceActivity, 6), 0, NativeUi.dp(this@AttendanceActivity, 6))
            setOnCheckedChangeListener { _, _ -> updateSubmitState() }
        }
        gatedViews += confirmation
        card.addView(confirmation, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 10) })

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        val cancel = NativeUi.button(this, "Batal", false) { finish() }
        cancel.layoutParams = LinearLayout.LayoutParams(0, NativeUi.dp(this, 52), 1f).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 14); rightMargin = NativeUi.dp(this@AttendanceActivity, 6) }
        actions.addView(cancel)
        submitButton = NativeUi.button(this, "Simpan dan Kirim", true) { reviewBeforeSubmit() }.apply {
            id = ID_SUBMIT
            isEnabled = false
            alpha = 0.52f
        }
        submitButton.layoutParams = LinearLayout.LayoutParams(0, NativeUi.dp(this, 52), 2.1f).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 14); leftMargin = NativeUi.dp(this@AttendanceActivity, 6) }
        actions.addView(submitButton)
        gatedViews += actions
        card.addView(actions)
        setFormVisible(false)
        card.addView(NativeUi.text(this, "Pendamping tidak resmi. Jadwal otomatis hanya berlaku setelah persetujuan per tanggal.", 12, NativeUi.MUTED).apply {
            setPadding(0, NativeUi.dp(this@AttendanceActivity, 18), 0, 0)
        })
        setContentView(scroll)
    }

    private fun locationNotice(): View {
        val notice = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 10))
            background = NativeUi.background(NativeUi.SURFACE, 13, this@AttendanceActivity, NativeUi.BORDER)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 16); bottomMargin = NativeUi.dp(this@AttendanceActivity, 14) }
        }
        gatedViews += notice
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(NativeUi.icon(this, "location", Color.rgb(180, 75, 11), 22))
        heading.addView(NativeUi.text(this, "Akses lokasi belum diizinkan", 16, Color.rgb(180, 75, 11), true).apply { setPadding(NativeUi.dp(this@AttendanceActivity, 10), 0, 0, 0) })
        notice.addView(heading)
        locationView = NativeUi.text(this, "GPS diperlukan untuk kehadiran. Lokasi hanya dipakai untuk pengiriman laporan manual.", 14, NativeUi.INK).apply { setPadding(NativeUi.dp(this@AttendanceActivity, 32), NativeUi.dp(this@AttendanceActivity, 4), 0, 0) }
        notice.addView(locationView)
        locationButton = linkButton("Tambahkan lokasi") { requestLocationWithConsent() }.apply { id = ID_LOCATION }
        notice.addView(locationButton, LinearLayout.LayoutParams(-1, NativeUi.dp(this, 52)).apply { leftMargin = NativeUi.dp(this@AttendanceActivity, 18) })
        return notice
    }

    private fun label(value: String): TextView = NativeUi.text(this, value, 16, NativeUi.MUTED).apply {
        setPadding(0, NativeUi.dp(this@AttendanceActivity, 6), 0, NativeUi.dp(this@AttendanceActivity, 3))
    }

    private fun multilineField(parent: LinearLayout, name: String, id: Int): EditText {
        val fieldLabel = label(name)
        gatedViews += fieldLabel
        // Official report fields place their prompts inside the textarea.
        val edit = EditText(this).apply {
            hint = name
            setHintTextColor(NativeUi.MUTED)
            this.id = id
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            minHeight = NativeUi.dp(this@AttendanceActivity, 104)
            setPadding(NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 10))
            setTextColor(NativeUi.INK)
            textSize = 16f
            maxLines = 5
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            background = NativeUi.background(NativeUi.SURFACE, 12, this@AttendanceActivity, NativeUi.BORDER)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateSubmitState()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        gatedViews += edit
        parent.addView(edit, LinearLayout.LayoutParams(-1, NativeUi.dp(this, 104)).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 12); bottomMargin = NativeUi.dp(this@AttendanceActivity, 3) })
        val helper = NativeUi.text(this, "Minimal 100 karakter", 13, NativeUi.MUTED).apply {
            setPadding(NativeUi.dp(this@AttendanceActivity, 14), 0, 0, NativeUi.dp(this@AttendanceActivity, 6)); tag = "helper:$id"
        }
        gatedViews += helper
        parent.addView(helper)
        fieldGroups[id] = listOf(fieldLabel, edit, helper)
        return edit
    }

    private fun linkButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        setTextColor(NativeUi.BLUE)
        setBackgroundColor(Color.TRANSPARENT)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        minHeight = NativeUi.dp(this@AttendanceActivity, 48)
        setPadding(0, 0, 0, 0)
        setOnClickListener { action() }
    }

    private fun loadSnapshot() {
        if (!alive || loading) return
        if (!SessionVault(this).hasSession()) {
            loading = false
            stateView.text = "Login resmi diperlukan; kehadiran belum dapat diverifikasi."
            stateView.setTextColor(NativeUi.MUTED)
            findViewById<View>(ID_LOGIN).visibility = View.VISIBLE
            updateSubmitState()
            return
        }
        loading = true
        stateView.text = "Memuat data akun…"
        findViewById<View>(ID_LOGIN).visibility = View.GONE
        val requestedDate = intent.getStringExtra(EXTRA_DATE)
        executor.execute {
            try {
                val result = AttendanceRepository(this).load(requestedDate)
                if (!alive) return@execute
                runOnUiThread { applySnapshot(result) }
            } catch (_: Exception) {
                if (!alive) return@execute
                runOnUiThread {
                    loading = false
                    stateView.text = "Tidak dapat memuat laporan. Periksa koneksi atau login resmi."
                    stateView.setTextColor(NativeUi.DANGER)
                    findViewById<View>(ID_LOGIN).visibility = View.VISIBLE
                    updateSubmitState()
                }
            }
        }
    }

    private fun applySnapshot(result: AttendanceSnapshot) {
        if (!alive) return
        loading = false
        snapshot = result
        loadedSessionVersion = result.sessionVersion
        title.text = "Tambah laporan · ${displayDate(result.date)}"
        findViewById<View>(ID_LOGIN).visibility = View.GONE
        setFormVisible(true)
        stateView.text = when {
            uncertainSubmission -> "Pengiriman sebelumnya belum pasti. Periksa riwayat sebelum mencoba lagi."
            result.surveyBlocked -> "Pengisian dibatasi karena survei akhir program belum selesai."
            !result.editable -> result.blockReason.ifBlank { "Laporan ini tidak dapat diubah." }
            else -> "Isi laporan sesuai kegiatan hari ini."
        }
        stateView.visibility = if (result.editable && !result.surveyBlocked && !uncertainSubmission) View.GONE else View.VISIBLE
        stateView.setTextColor(if (result.editable && !result.surveyBlocked) NativeUi.MUTED else NativeUi.DANGER)
        statusLocked = isRevision(result)
        suppressStatus = true
        if (!restored || statusLocked) status.setSelection(statusIndex(attendanceStatus(result)))
        suppressStatus = false
        status.isEnabled = result.editable && !result.surveyBlocked && !statusLocked
        if (!restored) {
            val log = result.log
            activityText.setText(log?.optString("activity_log", "") ?: "")
            lessonText.setText(log?.optString("lesson_learned", "") ?: "")
            obstaclesText.setText(log?.optString("obstacles", "") ?: "")
            val templateId = intent.getStringExtra("template_id")
            if (log == null && result.attendance == null && result.editable && templateId != null) {
                try {
                    AutoSubmitStore(this).templates().firstOrNull { it.id == templateId }?.let {
                        activityText.setText(it.activity); lessonText.setText(it.lesson); obstaclesText.setText(it.obstacles)
                    }
                } catch (_: Exception) { errorView.text = "Template tidak dapat dibuka; isi laporan secara manual."; errorView.visibility = View.VISIBLE }
            }
        }
        listOf(activityText, lessonText, obstaclesText, leaveReasonText, confirmation).forEach { it.isEnabled = result.editable && !result.surveyBlocked }
        if (!restored) leaveReasonText.setText(result.attendance?.optString("leave_reason", "") ?: "")
        locationButton.isEnabled = result.editable && !result.surveyBlocked && !statusLocked
        locationButton.alpha = if (locationButton.isEnabled) 1f else 0.5f
        updateFieldVisibility()
        updateSubmitState()
    }

    private fun isRevision(value: AttendanceSnapshot): Boolean {
        val state = value.log?.optString("state", "")?.uppercase() ?: return false
        return state == "DRAFT" || state == "NEEDS_REVISION" || state == "REVISION"
    }

    private fun attendanceStatus(value: AttendanceSnapshot): String {
        val raw = value.attendance?.optString("status", "")?.uppercase() ?: ""
        return when (raw) {
            "ON_LEAVE", "IZIN", "LEAVE" -> "ON_LEAVE"
            "ABSENT", "TIDAK_HADIR" -> "ABSENT"
            else -> "PRESENT"
        }
    }

    private fun statusIndex(code: String): Int = when (code) {
        "ON_LEAVE" -> 1
        "ABSENT" -> 2
        else -> 0
    }

    private fun statusCode(): String = when (status.selectedItemPosition) {
        1 -> "ON_LEAVE"
        2 -> "ABSENT"
        else -> "PRESENT"
    }

    private fun statusChanged() {
        if (snapshot == null) return
        updateFieldVisibility()
        updateSubmitState()
    }

    private fun updateFieldVisibility() {
        if (snapshot == null) { fieldGroups.values.flatten().forEach { it.visibility = View.GONE }; return }
        val present = statusCode() == "PRESENT"
        val leave = statusCode() == "ON_LEAVE"
        activityText.visibility = if (present) View.VISIBLE else View.GONE
        lessonText.visibility = if (present) View.VISIBLE else View.GONE
        obstaclesText.visibility = if (present) View.VISIBLE else View.GONE
        leaveReasonText.visibility = if (leave) View.VISIBLE else View.GONE
        fieldGroups[ID_ACTIVITY]?.forEach { it.visibility = activityText.visibility }
        fieldGroups[ID_LESSON]?.forEach { it.visibility = lessonText.visibility }
        fieldGroups[ID_OBSTACLES]?.forEach { it.visibility = obstaclesText.visibility }
        fieldGroups[ID_LEAVE_REASON]?.forEach { it.visibility = leaveReasonText.visibility }
    }

    private fun setFormVisible(visible: Boolean) {
        gatedViews.forEach { it.visibility = if (visible) View.VISIBLE else View.GONE }
        if (visible) updateFieldVisibility()
    }

    /** Test-only rendering hook: fixture snapshots stay in instrumentation source, never production data. */
    internal fun renderSnapshot(fixture: AttendanceSnapshot) {
        if (!alive) return
        applySnapshot(fixture)
    }

    private fun updateSubmitState() {
        if (!::submitButton.isInitialized) return
        val current = snapshot
        if (::leaveReasonText.isInitialized) {
            for (field in listOf(activityText, lessonText, obstaclesText, leaveReasonText)) {
                val invalid = current?.editable == true && field.text.toString().trim().length < MIN_TEXT
                setFieldBorder(field, if (invalid) NativeUi.DANGER else NativeUi.BORDER)
                field.setHintTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
                findViewById<View>(android.R.id.content)?.findViewWithTag<TextView>("helper:${field.id}")?.setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
            }
        }
        val code = if (::status.isInitialized) statusCode() else "PRESENT"
        val textReady = when (code) {
            "PRESENT" -> listOf(activityText.text, lessonText.text, obstaclesText.text).all { it.toString().trim().length >= MIN_TEXT }
            "ON_LEAVE" -> leaveReasonText.text.toString().trim().length >= MIN_TEXT
            else -> true
        }
        val locationReady = statusLocked || code != "PRESENT" || validFix(locationFix)
        val can = current != null && current.editable && !current.surveyBlocked && !loading && !submitting && !uncertainSubmission && textReady && locationReady && confirmation.isChecked
        submitButton.isEnabled = can
        submitButton.alpha = if (can) 1f else 0.52f
    }

    private fun input(): AttendanceInput = AttendanceInput(
        status = statusCode(),
        activity = activityText.text.toString(),
        lesson = lessonText.text.toString(),
        obstacles = obstaclesText.text.toString(),
        leaveReason = leaveReasonText.text.toString(),
        confirmed = confirmation.isChecked,
        latitude = locationFix?.latitude,
        longitude = locationFix?.longitude,
        locationElapsedMs = locationFix?.elapsedMs
    )

    private fun reviewBeforeSubmit() {
        val current = snapshot ?: return
        val value = input()
        val errors = try {
            AttendancePolicy.errors(current, value, SystemClock.elapsedRealtime())
        } catch (_: Exception) {
            listOf("Validasi laporan tidak tersedia; coba muat ulang.")
        }
        if (errors.isNotEmpty()) {
            errorView.text = errors.joinToString("\n")
            errorView.visibility = View.VISIBLE
            showValidationBorders(value)
            updateSubmitState()
            return
        }
        errorView.visibility = View.GONE
        val summary = "Tanggal: ${current.date}\nKehadiran: ${statusLabel(value.status)}\n\nIsian akan dikirim ke akun resmi kamu. Tidak ada pengiriman otomatis."
        AlertDialog.Builder(this)
            .setTitle("Tinjau laporan")
            .setMessage(summary)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Kirim") { _, _ -> submit(value, current) }
            .setOnCancelListener { }
            .show()
    }

    private fun showValidationBorders(value: AttendanceInput) {
        val red = NativeUi.DANGER
        if (value.status == "PRESENT") {
            setFieldBorder(activityText, if (value.activity.trim().length < MIN_TEXT) red else NativeUi.BORDER)
            setFieldBorder(lessonText, if (value.lesson.trim().length < MIN_TEXT) red else NativeUi.BORDER)
            setFieldBorder(obstaclesText, if (value.obstacles.trim().length < MIN_TEXT) red else NativeUi.BORDER)
        }
        if (value.status == "ON_LEAVE") setFieldBorder(leaveReasonText, if (value.leaveReason.trim().length < MIN_TEXT) red else NativeUi.BORDER)
    }

    private fun submit(value: AttendanceInput, current: AttendanceSnapshot) {
        if (submitting || !alive) return
        submitting = true
        submitButton.isEnabled = false
        submitButton.text = "Mengirim…"
        stateView.visibility = View.VISIBLE
        stateView.text = "Mengirim laporan secara manual…"
        executor.execute {
            val result = try {
                AttendanceRepository(this).submit(current, value)
            } catch (_: Exception) {
                SubmitResult(false, true, "Hasil pengiriman belum pasti. Periksa riwayat sebelum mencoba lagi.")
            }
            if (!alive) return@execute
            runOnUiThread { finishSubmit(result) }
        }
    }

    private fun finishSubmit(result: SubmitResult) {
        submitting = false
        submitButton.text = "Simpan dan Kirim"
        when {
            result.confirmed -> {
                stateView.text = result.message.ifBlank { "Laporan berhasil dikirim dan diverifikasi." }
                stateView.setTextColor(NativeUi.GREEN)
                setFormEnabled(false)
            }
            result.uncertain -> {
                uncertainSubmission = true
                stateView.text = result.message.ifBlank { "Status pengiriman belum pasti. Periksa riwayat sebelum mencoba lagi." }
                stateView.setTextColor(NativeUi.DANGER)
                updateSubmitState()
            }
            else -> {
                stateView.text = result.message.ifBlank { "Laporan belum terkirim. Periksa koneksi atau login resmi." }
                stateView.setTextColor(NativeUi.DANGER)
                updateSubmitState()
            }
        }
    }

    private fun setFormEnabled(enabled: Boolean) {
        status.isEnabled = enabled && !statusLocked
        activityText.isEnabled = enabled
        lessonText.isEnabled = enabled
        obstaclesText.isEnabled = enabled
        leaveReasonText.isEnabled = enabled
        confirmation.isEnabled = enabled
        locationButton.isEnabled = enabled
        submitButton.isEnabled = false
        submitButton.alpha = 0.52f
    }

    private fun requestLocationWithConsent() {
        if (!alive) return
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi GPS?")
            .setMessage("Lokasi GPS asli diperlukan untuk kehadiran. Companion tidak membuat koordinat dan tidak mengirim laporan tanpa tinjauan serta konfirmasi kamu.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Izinkan lokasi") { _, _ -> requestLocationPermission() }
            .show()
    }

    private fun requestLocationPermission() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startLocationFix()
        } else {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_LOCATION || !alive) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startLocationFix()
        else {
            locationView.text = "Akses lokasi belum diizinkan. Aktifkan izin lokasi untuk mengambil GPS asli."
            locationView.setTextColor(NativeUi.DANGER)
        }
    }

    private fun startLocationFix() {
        if (!alive) return
        cancelLocation()
        locationFix = null
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationView.text = "GPS perangkat belum aktif. Aktifkan GPS lalu coba lagi."
            locationView.setTextColor(NativeUi.DANGER)
            return
        }
        val requestId = ++locationRequest
        locationView.text = "Mencari lokasi GPS asli…"
        locationView.setTextColor(NativeUi.MUTED)
        locationButton.isEnabled = false
        val accept = java.util.function.Consumer<Location?> { location ->
            if (location != null) acceptLocation(location, requestId)
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                locationCancellation = android.os.CancellationSignal()
                locationManager.getCurrentLocation(
                    LocationManager.GPS_PROVIDER,
                    locationCancellation,
                    Executor { runnable -> main.post(runnable) },
                    accept
                )
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        acceptLocation(location, requestId)
                    }
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                    @Deprecated("Legacy API callback")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                locationListener = listener
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            }
            val timeout = Runnable {
                if (requestId == locationRequest && locationFix == null) {
                    cancelLocation()
                    locationView.text = "Lokasi GPS belum tersedia. Coba lagi di tempat terbuka."
                    locationView.setTextColor(NativeUi.DANGER)
                    locationButton.isEnabled = true
                }
            }
            locationTimeout = timeout
            main.postDelayed(timeout, LOCATION_TIMEOUT_MS)
        } catch (_: SecurityException) {
            cancelLocation()
            locationView.text = "Akses lokasi belum diizinkan."
            locationView.setTextColor(NativeUi.DANGER)
            locationButton.isEnabled = true
        } catch (_: RuntimeException) {
            cancelLocation()
            locationView.text = "GPS tidak dapat digunakan pada perangkat ini."
            locationView.setTextColor(NativeUi.DANGER)
            locationButton.isEnabled = true
        }
    }

    private fun acceptLocation(location: Location, requestId: Int) {
        if (!alive || requestId != locationRequest) return
        val now = SystemClock.elapsedRealtime()
        val locationElapsed = TimeUnit.NANOSECONDS.toMillis(location.elapsedRealtimeNanos)
        val age = now - locationElapsed
        val mock = location.isFromMockProvider || (android.os.Build.VERSION.SDK_INT >= 31 && location.isMock)
        if (mock || !location.hasAccuracy() || !location.latitude.isFinite() || !location.longitude.isFinite() || location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0 || locationElapsed <= 0L || age !in 0L..60_000L) {
            locationView.text = "Lokasi GPS tidak memenuhi syarat kesegaran atau keaslian."
            locationView.setTextColor(NativeUi.DANGER)
            return
        }
        locationFix = GpsFix(location.latitude, location.longitude, locationElapsed)
        cancelLocation()
        locationView.text = "Lokasi GPS asli tersedia dan masih segar."
        locationView.setTextColor(NativeUi.GREEN)
        locationButton.isEnabled = true
        updateSubmitState()
    }

    private fun validFix(fix: GpsFix?): Boolean {
        if (fix == null) return false
        val age = SystemClock.elapsedRealtime() - fix.elapsedMs
        return age in 0L..60_000L && fix.latitude.isFinite() && fix.longitude.isFinite()
    }

    private fun cancelLocation() {
        locationTimeout?.let { main.removeCallbacks(it) }
        locationTimeout = null
        locationCancellation?.cancel()
        locationCancellation = null
        locationListener?.let {
            try { locationManager.removeUpdates(it) } catch (_: Exception) { }
        }
        locationListener = null
        locationRequest++
    }

    private fun restoreInput(state: Bundle?) {
        if (state == null) return
        restored = true
        uncertainSubmission = state.getBoolean("attendance.uncertain", false)
        activityText.setText(state.getString("attendance.activity", ""))
        lessonText.setText(state.getString("attendance.lesson", ""))
        obstaclesText.setText(state.getString("attendance.obstacles", ""))
        leaveReasonText.setText(state.getString("attendance.leave", ""))
        suppressStatus = true
        status.setSelection(state.getString("attendance.status", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0)
        suppressStatus = false
        confirmation.isChecked = state.getBoolean("attendance.confirmed", false)
        updateFieldVisibility()
        updateSubmitState()
    }

    private fun setFieldBorder(field: EditText, color: Int) {
        field.background = NativeUi.background(NativeUi.SURFACE, 12, this, color)
    }

    private fun statusLabel(code: String): String = when (code) {
        "ON_LEAVE" -> "Izin"
        "ABSENT" -> "Tidak Hadir"
        else -> "Hadir"
    }

    private fun displayDate(value: String): String {
        val date = try { java.time.LocalDate.parse(value) } catch (_: Exception) { return value }
        val months = arrayOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember")
        return "${date.dayOfMonth} ${months[date.monthValue - 1]} ${date.year}"
    }

    private data class GpsFix(val latitude: Double, val longitude: Double, val elapsedMs: Long)
}
