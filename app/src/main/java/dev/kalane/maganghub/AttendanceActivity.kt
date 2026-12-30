package dev.kalane.maganghub

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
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

class AttendanceActivity : ThemedActivity() {
    companion object {
        const val EXTRA_DATE = "date"
        const val EXTRA_AI = "open_ai"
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
    private lateinit var locationHeading: TextView
    private lateinit var detailContent: LinearLayout
    private lateinit var detailBadge: TextView
    private lateinit var status: Spinner
    private lateinit var activityText: EditText
    private lateinit var lessonText: EditText
    private lateinit var obstaclesText: EditText
    private lateinit var leaveReasonText: EditText
    private lateinit var confirmation: CheckBox
    private lateinit var submitButton: Button
    private lateinit var locationButton: Button
    private var snapshot: AttendanceSnapshot? = null
    private lateinit var copyButton: Button
    private lateinit var aiButton: Button
    private var copyGeneration = 0
    private var locationFix: GpsFix? = null
    private var locationListener: LocationListener? = null
    private var locationRequest = 0
    private var locationTimeout: Runnable? = null
    private var locationCancellation: android.os.CancellationSignal? = null
    private var locationRequesting = false
    private var locationExpiry: Runnable? = null
    private var locationMessage: String? = null
    private var permissionRequested = false
    private val providerChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshLocationState()
    }
    private var uncertainSubmission = false
    private var loading = false
    private var submitting = false
    private var reviewDialog: AlertDialog? = null
    private var alive = true
    private var suppressStatus = false
    private var statusLocked = false
    private var restored = false
    private var requestGeneration = 0
    private val gatedViews = mutableListOf<View>()
    private val fieldGroups = mutableMapOf<Int, List<View>>()
    private val interactedFields = mutableSetOf<Int>()
    private val touchedFields = mutableSetOf<Int>()
    private var validationAttempted = false
    private val draftStore by lazy { AttendanceDraftStore(applicationContext) }
    private data class DraftBinding(val owner: String, val date: String, val session: Long, val credentials: SessionVault.Credentials?)
    private var draftBinding: DraftBinding? = null
    private var draftDialog: AlertDialog? = null
    private var suppressDraft = false
    private var draftDirty = false
    private var draftRevision = 0L
    private var draftPending: Runnable? = null
    private var draftOffered = false
    private var lastDraftStatus = "PRESENT"
    private var restoredOwner: String? = null
    private var restoredDate: String? = null
    private var restoredSession = -1L
    private fun ownerBoundary(owner: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(owner.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun eligibleDraft(): Boolean = snapshot?.let {
        it.editable && !it.surveyBlocked && !loading && !submitting && !uncertainSubmission && it.log == null && it.attendance == null
    } == true

    private fun draftSessionMatches(binding: DraftBinding): Boolean = synchronized(SessionVault.SESSION_LOCK) {
        SessionVault(this).matches(binding.session, binding.credentials)
    }

    private fun draftChanged() {
        if (suppressDraft || !eligibleDraft() || draftDialog?.isShowing == true) return
        val binding = draftBinding ?: return
        draftDirty = true
        draftRevision = try { draftStore.revision(binding.owner, binding.date) } catch (_: Exception) { draftError(); return }
        draftPending?.let { main.removeCallbacks(it) }
        draftPending = Runnable { flushDraft() }.also { main.postDelayed(it, 600) }
    }

    private fun draftError() {
        if (!alive) return
        errorView.text = "Draft lokal tidak dapat dibuka/disimpan. Data terenkripsi tidak dihapus; salin isian sebelum menutup."
        errorView.visibility = View.VISIBLE
    }

    private fun flushDraft() {
        draftPending?.let { main.removeCallbacks(it) }
        draftPending = null
        val binding = draftBinding ?: return
        if (!draftDirty || !eligibleDraft()) return
        val text = input().copy(confirmed = false, latitude = null, longitude = null, locationElapsedMs = null)
        val revision = draftRevision
        AttendanceDraftStore.IO.execute {
            try {
                val saved = synchronized(SessionVault.SESSION_LOCK) {
                    draftSessionMatches(binding) && draftStore.save(binding.owner, binding.date, text, revision)
                }
                main.post {
                    if (saved && draftBinding == binding && draftRevision == revision) draftDirty = false
                }
            } catch (_: Exception) { main.post { draftError() } }
        }
    }

    private fun offerDraft() {
        val binding = draftBinding ?: return
        if (!eligibleDraft() || restored || draftOffered) return
        draftOffered = true
        val revision = draftRevision
        val generation = requestGeneration
        AttendanceDraftStore.IO.execute {
            try {
                val saved = synchronized(SessionVault.SESSION_LOCK) {
                    if (draftSessionMatches(binding)) draftStore.load(binding.owner, binding.date) else null
                } ?: return@execute
                main.post {
                    if (!alive || draftBinding != binding || !eligibleDraft() || draftDirty || draftRevision != revision || requestGeneration != generation) return@post
                    draftDialog = AlertDialog.Builder(this)
                        .setTitle("Pulihkan draft lokal?")
                        .setMessage("Draft terenkripsi untuk tanggal ${binding.date} tersedia. Pulihkan hanya isian teks; lokasi dan persetujuan harus diberikan kembali.")
                        .setNegativeButton("Abaikan") { _, _ -> }
                        .setPositiveButton("Pulihkan") { _, _ ->
                            // Credential checks stay on IO; the generation read here is nonblocking.
                            if (draftBinding == binding && eligibleDraft() && !draftDirty && draftRevision == revision && requestGeneration == generation && AppState(this).sessionVersion == binding.session) {
                                suppressDraft = true
                                suppressStatus = true
                                status.setSelection(statusIndex(saved.status))
                                activityText.setText(saved.activity); lessonText.setText(saved.lesson)
                                obstaclesText.setText(saved.obstacles); leaveReasonText.setText(saved.leaveReason)
                                confirmation.isChecked = false
                                cancelLocation(); clearLocationFix()
                                lastDraftStatus = saved.status
                                suppressStatus = false
                                suppressDraft = false
                                updateFieldVisibility(); refreshLocationState()
                            }
                        }.create().also { it.setOnDismissListener { draftDialog = null }; it.show() }
                }
            } catch (_: Exception) { main.post { draftError() } }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("review_session_version") && intent.getLongExtra("review_session_version", -1L) != AppState(this).sessionVersion) {
            finish()
            return
        }
        locationManager = getSystemService(LocationManager::class.java)
        permissionRequested = getPreferences(MODE_PRIVATE).getBoolean("location.requested", false)
        buildUi()
        restoreInput(savedInstanceState)
        loadSnapshot()
    }

    override fun onResume() {
        super.onResume()
        if (!::locationManager.isInitialized) return
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(providerChanges, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(providerChanges, filter)
        if (themeRecreationPending) return
        refreshLocationState()
        if (!loading && snapshot == null) loadSnapshot()
    }

    override fun onPause() {
        flushDraft()
        if (!::locationManager.isInitialized) { super.onPause(); return }
        unregisterReceiver(providerChanges)
        cancelLocation()
        refreshLocationState()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("attendance.loaded", restored || ((snapshot?.profile?.length() ?: 0) > 0 && !loading))
        outState.putString("attendance.owner", snapshot?.profile?.optString("id")?.let { ownerBoundary(it) } ?: restoredOwner)
        outState.putString("attendance.date", snapshot?.date ?: restoredDate)
        outState.putLong("attendance.session", snapshot?.sessionVersion ?: restoredSession)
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
        draftPending?.let { main.removeCallbacks(it) }
        draftDialog?.dismiss()
        reviewDialog?.dismiss()
        reviewDialog = null
        cancelLocation()
        clearLocationFix()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            background = NativeUi.pageBackground()
            isFillViewport = true
        }
        val body = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 18), NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 24))
        }
        scroll.addView(body)
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val focused = currentFocus as? EditText ?: return@addOnLayoutChangeListener
            focused.post { if (alive && focused.hasFocus()) focused.requestRectangleOnScreen(android.graphics.Rect(0, 0, focused.width, focused.height), true) }
        }
        val card = NativeUi.card(this)
        body.addView(card, LinearLayout.LayoutParams(-1, -2))

        title = NativeUi.text(this, "Tambah laporan · Memuat…", 20, NativeUi.INK, true).apply { id = ID_TITLE }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        detailBadge = NativeUi.text(this, "", 11, NativeUi.BLUE, true).apply {
            visibility = View.GONE
            maxWidth = NativeUi.dp(this@AttendanceActivity, 160)
            gravity = Gravity.CENTER
            setPadding(NativeUi.dp(this@AttendanceActivity, 9), NativeUi.dp(this@AttendanceActivity, 6), NativeUi.dp(this@AttendanceActivity, 9), NativeUi.dp(this@AttendanceActivity, 6))
        }
        header.addView(detailBadge, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = NativeUi.dp(this@AttendanceActivity, 8) })
        card.addView(header)
        card.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, NativeUi.dp(this@AttendanceActivity, 1)).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 14); bottomMargin = NativeUi.dp(this@AttendanceActivity, 14) })
        detailContent = NativeUi.column(this).apply { visibility = View.GONE }
        card.addView(detailContent, LinearLayout.LayoutParams(-1, -2))

        stateView = NativeUi.text(this, "Memuat data akun…", 14, NativeUi.MUTED).apply { id = ID_STATE }
        card.addView(stateView)
        errorView = NativeUi.text(this, "", 14, NativeUi.DANGER).apply { id = ID_ERROR; visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE }
        card.addView(errorView)
        val login = NativeUi.button(this, "Login resmi", false) {
            startActivity(Intent(this, LoginActivity::class.java))
        }.apply { id = ID_LOGIN; visibility = View.GONE }
        card.addView(login)

        val attendanceSection = NativeUi.sectionTitle(this, "Kehadiran dan lokasi")
        gatedViews += attendanceSection
        card.addView(attendanceSection, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 4) })
        card.addView(locationNotice())
        val attendanceLabel = label("Kehadiran").apply { labelFor = ID_STATUS }
        gatedViews += attendanceLabel
        card.addView(attendanceLabel)
        status = Spinner(this).apply {
            id = ID_STATUS
            contentDescription = "Kehadiran"
            minimumHeight = NativeUi.dp(this@AttendanceActivity, 48)
            background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this@AttendanceActivity, NativeUi.CONTROL_BORDER)
            adapter = ArrayAdapter(this@AttendanceActivity, android.R.layout.simple_spinner_item, arrayOf("Hadir", "Tidak Hadir Dengan Keterangan", "Tidak Hadir Tanpa Keterangan")).also {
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
        statusBox.addView(status, android.widget.FrameLayout.LayoutParams(-1, -2))
        statusBox.addView(NativeUi.icon(this, "chevron", NativeUi.MUTED, 20).apply { rotation = 90f }, android.widget.FrameLayout.LayoutParams(NativeUi.dp(this, 20), NativeUi.dp(this, 20), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = NativeUi.dp(this@AttendanceActivity, 14) })
        gatedViews += statusBox
        card.addView(statusBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 4) })

        val reportSection = NativeUi.sectionTitle(this, "Laporan harian")
        gatedViews += reportSection
        card.addView(reportSection, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 20); bottomMargin = NativeUi.dp(this@AttendanceActivity, 4) })
        copyButton = linkButton("Salin dari laporan sebelumnya") { copyPreviousReport() }
        gatedViews += copyButton
        card.addView(copyButton, LinearLayout.LayoutParams(-1, -2))
        aiButton = linkButton("Buat draf dengan AI (Gemini)") { askAiDraft() }
        card.addView(aiButton, LinearLayout.LayoutParams(-1, -2))
        activityText = multilineField(card, "Uraian aktivitas", ID_ACTIVITY)
        fieldGroups[ID_ACTIVITY] = fieldGroups.getValue(ID_ACTIVITY) + aiButton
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

        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cancel = NativeUi.button(this, "Batal", false) { finish() }
        cancel.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 14) }
        actions.addView(cancel)
        submitButton = NativeUi.button(this, "Simpan dan Kirim", true) { reviewBeforeSubmit() }.apply {
            id = ID_SUBMIT
            isEnabled = false
            alpha = 0.52f
        }
        submitButton.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 8) }
        actions.addView(submitButton)
        gatedViews += actions
        card.addView(actions)
        setFormVisible(false)
        val footer = NativeUi.text(this, "Pendamping tidak resmi. Jadwal otomatis hanya berlaku setelah persetujuan per tanggal.", 12, NativeUi.MUTED).apply {
            setPadding(0, NativeUi.dp(this@AttendanceActivity, 18), 0, 0)
        }
        gatedViews += footer
        card.addView(footer)
        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun locationNotice(): View {
        val notice = NativeUi.column(this).apply {
            setPadding(NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 12), NativeUi.dp(this@AttendanceActivity, 14), NativeUi.dp(this@AttendanceActivity, 10))
            background = NativeUi.glass(this@AttendanceActivity)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 16); bottomMargin = NativeUi.dp(this@AttendanceActivity, 14) }
        }
        gatedViews += notice
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(NativeUi.icon(this, "location", NativeUi.WARNING, 22))
        locationHeading = NativeUi.text(this, "", 16, NativeUi.WARNING, true).apply { setPadding(NativeUi.dp(this@AttendanceActivity, 10), 0, 0, 0) }
        heading.addView(locationHeading)
        notice.addView(heading)
        locationView = NativeUi.text(this, "GPS diperlukan untuk kehadiran. Lokasi hanya dipakai untuk pengiriman laporan manual.", 14, NativeUi.INK).apply { setPadding(NativeUi.dp(this@AttendanceActivity, 32), NativeUi.dp(this@AttendanceActivity, 4), 0, 0) }
        notice.addView(locationView)
        locationButton = linkButton("Tambahkan lokasi") { requestLocationWithConsent() }.apply { id = ID_LOCATION }
        notice.addView(locationButton, LinearLayout.LayoutParams(-1, -2))
        return notice
    }

    private fun label(value: String): TextView = NativeUi.text(this, value, 16, NativeUi.MUTED).apply {
        setPadding(0, NativeUi.dp(this@AttendanceActivity, 6), 0, NativeUi.dp(this@AttendanceActivity, 3))
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun multilineField(parent: LinearLayout, name: String, id: Int): EditText {
        val fieldLabel = label(name).apply { labelFor = id }
        parent.addView(fieldLabel)
        gatedViews += fieldLabel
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
            minLines = 3
            filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT))
            background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this@AttendanceActivity, NativeUi.CONTROL_BORDER)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (hasFocus() && !suppressDraft) interactedFields += id; updateSubmitState(); draftChanged() }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        // Focus lost because the field was disabled/hidden by a reload is not the person leaving it empty.
        edit.setOnTouchListener { _, event -> if (event.actionMasked == android.view.MotionEvent.ACTION_UP) touchedFields += id; false }
        edit.setOnFocusChangeListener { view, focused ->
            if (!focused && FieldValidationPolicy.countsAsInteraction(id in touchedFields, view.isEnabled, view.isShown)) interactedFields += id
            updateSubmitState()
        }
        NativeUi.interactive(edit, role = EditText::class.java.name)
        gatedViews += edit
        parent.addView(edit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 12); bottomMargin = NativeUi.dp(this@AttendanceActivity, 3) })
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
        NativeUi.interactive(this)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        minHeight = NativeUi.dp(this@AttendanceActivity, 48)
        setPadding(0, 0, 0, 0)
        setOnClickListener { action() }
    }

    private fun loadSnapshot() {
        if (!alive || loading) return
        val generation = ++requestGeneration
        loading = true
        stateView.text = "Memuat data akun…"
        findViewById<View>(ID_LOGIN).visibility = View.GONE
        val requestedDate = intent.getStringExtra(EXTRA_DATE)
        executor.execute {
            try {
                SessionRenewal.prepare(applicationContext)
                val version = AppState(this).sessionVersion
                val credentials = SessionVault(this).credentials()
                val result = AttendanceRepository(this).load(requestedDate)
                val verified = synchronized(SessionVault.SESSION_LOCK) {
                    credentials != null && version == result.sessionVersion && SessionVault(this).matches(version)
                }
                if (!alive) return@execute
                runOnUiThread {
                    if (alive && generation == requestGeneration) applySnapshot(result, credentials, verified)
                }
            } catch (_: Exception) {
                if (!alive) return@execute
                runOnUiThread {
                    if (!alive || generation != requestGeneration) return@runOnUiThread
                    loading = false
                    stateView.text = "Tidak dapat memuat laporan. Periksa koneksi atau login resmi."
                    stateView.setTextColor(NativeUi.DANGER)
                    findViewById<View>(ID_LOGIN).visibility = View.VISIBLE
                    updateSubmitState()
                }
            }
        }
    }

    private fun applySnapshot(result: AttendanceSnapshot, credentials: SessionVault.Credentials? = null, verifiedDraft: Boolean = false) {
        if (!alive) return
        suppressDraft = true
        val previousBinding = draftBinding
        draftBinding = null
        draftDirty = false
        draftDialog?.dismiss()
        if (previousBinding?.owner != result.profile.optString("id") || previousBinding?.date != result.date) draftOffered = false
        if (restoredOwner != null && (restoredOwner != ownerBoundary(result.profile.optString("id")) || restoredDate != result.date || restoredSession != result.sessionVersion)) {
            restored = false
            confirmation.isChecked = false
            cancelLocation(); clearLocationFix()
        }
        loading = false
        snapshot = result
        if (result.profile.length() == 0 && result.attendance == null && result.log == null) {
            snapshot = null
            setFormVisible(false)
            detailContent.visibility = View.GONE
            detailBadge.visibility = View.GONE
            stateView.text = result.blockReason
            stateView.visibility = View.VISIBLE
            findViewById<View>(ID_LOGIN).visibility = View.VISIBLE
            updateSubmitState()
            return
        }
        if (!result.editable && !isRevision(result) && (result.attendance != null || result.log != null)) {
            showDetail(result)
            return
        }
        detailContent.visibility = View.GONE
        detailBadge.visibility = View.GONE
        title.textSize = 20f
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
                    val store = AutoSubmitStore(this)
                    store.templates().firstOrNull { it.id == templateId }?.let {
                        activityText.setText(it.activity); lessonText.setText(it.lesson); obstaclesText.setText(it.obstacles)
                    }
                    store.dated().firstOrNull { it.id == templateId && it.date == result.date }?.let {
                        activityText.setText(it.activity); lessonText.setText(it.lesson); obstaclesText.setText(it.obstacles)
                    }
                } catch (_: Exception) { errorView.text = "Template tidak dapat dibuka; isi laporan secara manual."; errorView.visibility = View.VISIBLE }
            }
        }
        listOf(activityText, lessonText, obstaclesText, leaveReasonText, confirmation, aiButton).forEach { it.isEnabled = result.editable && !result.surveyBlocked }
        copyButton.visibility = if (result.editable && !result.surveyBlocked && result.log == null && !uncertainSubmission) View.VISIBLE else View.GONE
        if (!restored) leaveReasonText.setText(result.attendance?.optString("leave_reason", "") ?: "")
        locationButton.isEnabled = result.editable && !result.surveyBlocked && !statusLocked
        locationButton.alpha = if (locationButton.isEnabled) 1f else 0.5f
        updateFieldVisibility()
        refreshLocationState()
        suppressDraft = false
        // "Draf AI" shortcut: open the dialog once, only where the button itself is usable (editable, Hadir).
        if (intent.getBooleanExtra(EXTRA_AI, false)) {
            intent.removeExtra(EXTRA_AI)
            if (aiButton.isEnabled && aiButton.visibility == View.VISIBLE) askAiDraft()
        }
        val owner = result.profile.optString("id").trim()
        lastDraftStatus = statusCode()
        if (verifiedDraft && owner.isNotEmpty() && eligibleDraft()) {
            draftBinding = DraftBinding(owner, result.date, result.sessionVersion, credentials)
            offerDraft()
        }
    }

    private fun showDetail(value: AttendanceSnapshot) {
        cancelLocation()
        clearLocationFix()
        setFormVisible(false)
        stateView.visibility = View.GONE
        errorView.visibility = View.GONE
        findViewById<View>(ID_LOGIN).visibility = View.GONE
        title.text = displayDate(value.date)
        title.textSize = 18f
        val reportStatus = AttendancePresentation.status(
            value.attendance?.optString("status").orEmpty(),
            value.attendance?.optString("approval_status").orEmpty(),
            value.log?.optString("state").orEmpty()
        )
        detailBadge.text = if (reportStatus.key == "rejected") "Ditolak" else reportStatus.label
        detailBadge.setTextColor(NativeUi.statusColor(reportStatus))
        detailBadge.background = NativeUi.background((NativeUi.statusColor(reportStatus) and 0x00FFFFFF) or 0x12000000, 30, this)
        detailBadge.visibility = if (reportStatus.key == "empty") View.GONE else View.VISIBLE
        detailContent.removeAllViews()
        val attendance = when (value.attendance?.optString("status")) {
            "PRESENT" -> "Hadir"
            "ON_LEAVE" -> "Tidak Hadir Dengan Keterangan"
            "ABSENT" -> "Tidak Hadir Tanpa Keterangan"
            "DAYOFF" -> "Hari Libur"
            else -> "Belum tersedia"
        }
        val fields = mutableListOf(
            "Kehadiran" to attendance,
            "Uraian Aktivitas" to value.log?.optString("activity_log").orEmpty(),
            "Pembelajaran yang Diperoleh" to value.log?.optString("lesson_learned").orEmpty(),
            "Kendala yang Dialami" to value.log?.optString("obstacles").orEmpty()
        )
        value.attendance?.optString("leave_reason")?.takeIf { it.isNotBlank() }?.let { fields += "Alasan Izin" to it }
        fields.forEachIndexed { index, (heading, content) ->
            if (index > 0) detailContent.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, NativeUi.dp(this, 1)).apply { topMargin = NativeUi.dp(this@AttendanceActivity, 16); bottomMargin = NativeUi.dp(this@AttendanceActivity, 16) })
            detailContent.addView(NativeUi.text(this, heading, 14, NativeUi.MUTED, true), LinearLayout.LayoutParams(-1, -2))
            detailContent.addView(NativeUi.text(this, content.ifBlank { "Belum tersedia" }, 16).apply {
                setPadding(0, NativeUi.dp(this@AttendanceActivity, 8), 0, 0)
                setTextIsSelectable(true)
                maxLines = Int.MAX_VALUE
                ellipsize = null
            }, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        detailContent.visibility = View.VISIBLE
        updateSubmitState()
    }

    /** Fills the editor from the latest earlier official report; the user must still review, tick and send. */
    private fun copyPreviousReport() {
        val current = snapshot ?: return
        if (!current.editable || current.surveyBlocked || current.log != null) return
        val generation = ++copyGeneration
        val version = current.sessionVersion
        val date = current.date
        copyButton.isEnabled = false
        showCopyMessage("Mencari laporan sebelumnya di data resmi…", false)
        executor.execute {
            var found: Pair<String, AttendanceSnapshot>? = null
            var failed = false
            try {
                SessionRenewal.prepare(applicationContext)
                val earlier = ReportCopyPolicy.latestEarlier(AttendanceRepository(this).historySnapshot(null).days, date)
                if (earlier != null) {
                    found = AttendanceRepository(this).load(earlier).takeIf { it.sessionVersion == version }?.let { earlier to it }
                }
            } catch (_: Exception) { failed = true }
            if (!alive) return@execute
            runOnUiThread {
                if (!alive || generation != copyGeneration) return@runOnUiThread
                copyButton.isEnabled = true
                val live = snapshot
                if (live == null || live.date != date || live.sessionVersion != version || !SessionVault(this).matches(version)) return@runOnUiThread
                val source = found
                when {
                    failed -> showCopyMessage("Laporan sebelumnya belum dapat dimuat dari data resmi. Isi manual atau coba lagi.", true)
                    source == null -> showCopyMessage("Belum ada laporan sebelumnya yang dapat disalin pada periode ini.", false)
                    else -> applyCopiedReport(source.first, source.second.log)
                }
            }
        }
    }

    /** Sends only the typed points and the current three fields to Gemini with the user's own key; never submits. */
    private fun askAiDraft() {
        val keys = GeminiKeyStore(this)
        val hasKey = keys.hasKey()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(NativeUi.dp(this@AttendanceActivity, 20), NativeUi.dp(this@AttendanceActivity, 8), NativeUi.dp(this@AttendanceActivity, 20), 0) }
        box.addView(NativeUi.text(this, "Tulis poin kegiatan hari ini. Poin dan isian saat ini dikirim ke Google Gemini memakai kunci API Anda sendiri. Jangan masukkan data pribadi. Hasil hanya mengisi formulir; tinjau sebelum mengirim.", 14, NativeUi.MUTED))
        val dp = { n: Int -> NativeUi.dp(this, n) }
        // Same look as the report fields: outlined surface box instead of a bare underline.
        fun field(hintText: String) = EditText(this).apply {
            hint = hintText; textSize = 16f; setTextColor(NativeUi.INK); setHintTextColor(NativeUi.MUTED)
            background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this@AttendanceActivity, NativeUi.CONTROL_BORDER)
            setPadding(dp(14), dp(12), dp(14), dp(12)); minHeight = dp(48)
        }
        val gap = { top: Int -> LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) } }
        val points = field("Contoh: rapat tim, merapikan data di Excel, belajar VLOOKUP").apply { gravity = Gravity.TOP; minLines = 4; maxLines = 8 }
        box.addView(points, gap(12))
        val keyField = field("Tempel kunci API (AIza…)").apply {
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            typeface = android.graphics.Typeface.DEFAULT // The password input type otherwise forces a monospace hint.
        }
        if (!hasKey) {
            box.addView(NativeUi.text(this, "Buat kunci gratis di aistudio.google.com, lalu tempel di sini. Kunci disimpan terenkripsi di perangkat ini saja.", 14, NativeUi.MUTED), gap(16))
            box.addView(keyField, gap(8))
        }
        val dialog = AlertDialog.Builder(this).setTitle("Draf laporan dengan AI").setView(box)
            .setNegativeButton("Batal", null).setPositiveButton("Buat draf", null)
        if (hasKey) dialog.setNeutralButton("Hapus kunci") { _, _ ->
            AlertDialog.Builder(this).setTitle("Hapus kunci API Gemini?").setMessage("Anda perlu menempel kunci lagi untuk memakai draf AI.")
                .setNegativeButton("Batal", null).setPositiveButton("Hapus") { _, _ -> keys.clear(); android.widget.Toast.makeText(this, "Kunci API dihapus.", android.widget.Toast.LENGTH_SHORT).show() }.show()
        }
        val shown = dialog.show()
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (points.text.toString().trim().length < 10) { points.error = "Tulis minimal satu poin kegiatan."; return@setOnClickListener }
            if (!hasKey) {
                if (!GeminiDraft.validKey(keyField.text.toString().trim())) { keyField.error = "Format kunci API tidak dikenali."; return@setOnClickListener }
                try { keys.save(keyField.text.toString()) } catch (_: Exception) { keyField.error = "Kunci API tidak tersimpan."; return@setOnClickListener }
            }
            shown.dismiss()
            generateAiDraft(points.text.toString())
        }
    }

    private fun generateAiDraft(points: String) {
        val live = snapshot ?: return
        val key = GeminiKeyStore(this).key() ?: run { showCopyMessage("Kunci API Gemini tidak dapat dibaca. Tempel ulang kunci.", true); return }
        val generation = ++copyGeneration
        val current = ReportDraft(activityText.text.toString(), lessonText.text.toString(), obstaclesText.text.toString())
        aiButton.isEnabled = false
        showCopyMessage("Gemini sedang menyusun draf…", false)
        executor.execute {
            val result = try { Result.success(GeminiDraft.generate(key, live.date, points, current)) } catch (error: Exception) { Result.failure(error) }
            if (!alive) return@execute
            runOnUiThread {
                if (!alive || generation != copyGeneration) return@runOnUiThread
                aiButton.isEnabled = true
                val now = snapshot
                if (now == null || now.date != live.date || now.sessionVersion != live.sessionVersion) return@runOnUiThread
                result.onFailure { showCopyMessage((it as? AttendanceRepositoryException)?.message ?: "Gemini tidak dapat dihubungi. Periksa koneksi lalu coba lagi.", true) }
                result.onSuccess { draft ->
                    activityText.setText(draft.activity); lessonText.setText(draft.lesson); obstaclesText.setText(draft.obstacles)
                    confirmation.isChecked = false
                    val short = listOf(draft.activity, draft.lesson, draft.obstacles).any { it.length < GeminiDraft.MIN_TEXT }
                    showCopyMessage("Draf AI diisi. Tinjau, sesuaikan dengan kegiatan sebenarnya, lalu centang pernyataan sebelum mengirim." +
                        if (short) " Ada bagian di bawah 100 karakter; lengkapi dulu." else "", short)
                }
            }
        }
    }

    private fun showCopyMessage(message: String, error: Boolean) {
        stateView.text = message
        stateView.setTextColor(if (error) NativeUi.DANGER else NativeUi.MUTED)
        stateView.visibility = View.VISIBLE
    }

    private fun applyCopiedReport(date: String, log: org.json.JSONObject?) {
        val activity = log?.optString("activity_log").orEmpty().trim()
        val lesson = log?.optString("lesson_learned").orEmpty().trim()
        val obstacles = log?.optString("obstacles").orEmpty().trim()
        if (activity.isEmpty() && lesson.isEmpty() && obstacles.isEmpty()) {
            showCopyMessage("Laporan ${displayDate(date)} tidak memuat isian yang dapat disalin.", false)
            return
        }
        fun fill() {
            activityText.setText(activity); lessonText.setText(lesson); obstaclesText.setText(obstacles)
            confirmation.isChecked = false
            showCopyMessage("Isian disalin dari laporan ${displayDate(date)}. Tinjau dan sesuaikan dengan kegiatan hari ini, lalu centang pernyataan sebelum mengirim.", false)
        }
        if (listOf(activityText, lessonText, obstaclesText).any { it.text.isNotBlank() }) {
            AlertDialog.Builder(this).setTitle("Ganti isian saat ini?")
                .setMessage("Isian yang sudah ada akan diganti dengan laporan ${displayDate(date)}.")
                .setNegativeButton("Batal", null).setPositiveButton("Ganti") { _, _ -> fill() }.show()
        } else fill()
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
        val changed = lastDraftStatus != statusCode()
        lastDraftStatus = statusCode()
        if (changed) draftChanged()
    }

    private fun updateFieldVisibility() {
        if (snapshot == null || detailContent.visibility == View.VISIBLE) { fieldGroups.values.flatten().forEach { it.visibility = View.GONE }; return }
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
        requestGeneration++
        applySnapshot(fixture, verifiedDraft = true)
    }

    private fun updateSubmitState() {
        if (!::submitButton.isInitialized) return
        val current = snapshot
        if (::leaveReasonText.isInitialized) {
            val editable = current?.editable == true && !current.surveyBlocked && !submitting
            status.isEnabled = editable && !statusLocked
            listOf(activityText, lessonText, obstaclesText, leaveReasonText, confirmation, aiButton).forEach { it.isEnabled = editable }
            for (field in listOf(activityText, lessonText, obstaclesText, leaveReasonText)) {
                val length = field.text.toString().trim().length
                val invalid = FieldValidationPolicy.isInvalid(length, MIN_TEXT, current?.editable == true, validationAttempted, field.id in interactedFields)
                setFieldBorder(field, if (invalid) NativeUi.DANGER else if (field.hasFocus()) NativeUi.BLUE else NativeUi.CONTROL_BORDER)
                field.setHintTextColor(NativeUi.MUTED)
                findViewById<View>(android.R.id.content)?.findViewWithTag<TextView>("helper:${field.id}")?.apply {
                    text = "$length / $MAX_TEXT karakter · Minimal 100 karakter"
                    setTextColor(if (invalid) NativeUi.DANGER else NativeUi.MUTED)
                }
            }
        }
        val code = if (::status.isInitialized) statusCode() else "PRESENT"
        val textReady = when (code) {
            "PRESENT" -> listOf(activityText.text, lessonText.text, obstaclesText.text).all { it.toString().trim().length >= MIN_TEXT }
            "ON_LEAVE" -> leaveReasonText.text.toString().trim().length >= MIN_TEXT
            else -> true
        }
        val locationReady = statusLocked || code != "PRESENT" || validFix(locationFix)
        val can = current != null && current.editable && detailContent.visibility != View.VISIBLE && !current.surveyBlocked && !loading && !submitting && !uncertainSubmission && textReady && locationReady && confirmation.isChecked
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
        if (submitting || !alive || reviewDialog?.isShowing == true) return
        val current = snapshot ?: return
        refreshLocationState()
        if (!statusLocked && statusCode() == "PRESENT" && !validFix(locationFix)) return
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
            errorView.announceForAccessibility(errorView.text)
            updateSubmitState()
            return
        }
        errorView.visibility = View.GONE
        val leave = value.status in setOf("ON_LEAVE", "ABSENT")
        val summary = "Tanggal: ${current.date}\nKehadiran: ${statusLabel(value.status)}\n\n" +
            if (leave) "Kirim izin untuk tanggal dan status di atas? Pilih Batal jika belum yakin. Izin hanya dikirim setelah Anda memilih Ya, kirim izin."
            else "Isian akan dikirim ke akun resmi kamu. Tidak ada pengiriman otomatis."
        reviewDialog = AlertDialog.Builder(this)
            .setTitle(if (leave) "Kirim izin ini?" else "Tinjau laporan")
            .setMessage(summary)
            .setNegativeButton("Batal", null)
            .setPositiveButton(if (leave) "Ya, kirim izin" else "Kirim") { _, _ -> submit(value, current) }
            .setOnCancelListener { }
            .create().also { dialog ->
                dialog.setOnDismissListener { if (reviewDialog === dialog) reviewDialog = null }
                // Back, outside tap, cancellation and recreation never authorize a send.
                dialog.setCanceledOnTouchOutside(false)
            }
        reviewDialog?.show()
    }

    private fun showValidationBorders(value: AttendanceInput) {
        validationAttempted = true
        val fields = if (value.status == "PRESENT") listOf(activityText, lessonText, obstaclesText) else if (value.status == "ON_LEAVE") listOf(leaveReasonText) else emptyList()
        fields.firstOrNull { it.text.toString().trim().length < MIN_TEXT }?.apply { requestFocus(); post { requestRectangleOnScreen(android.graphics.Rect(0, 0, width, height), false) } }
        val red = NativeUi.DANGER
        if (value.status == "PRESENT") {
            setFieldBorder(activityText, if (value.activity.trim().length < MIN_TEXT) red else NativeUi.CONTROL_BORDER)
            setFieldBorder(lessonText, if (value.lesson.trim().length < MIN_TEXT) red else NativeUi.CONTROL_BORDER)
            setFieldBorder(obstaclesText, if (value.obstacles.trim().length < MIN_TEXT) red else NativeUi.CONTROL_BORDER)
        }
        if (value.status == "ON_LEAVE") setFieldBorder(leaveReasonText, if (value.leaveReason.trim().length < MIN_TEXT) red else NativeUi.CONTROL_BORDER)
    }

    private fun submit(value: AttendanceInput, current: AttendanceSnapshot) {
        if (submitting || !alive) return
        refreshLocationState()
        if (!statusLocked && value.status == "PRESENT" && (!validFix(locationFix) || value.locationElapsedMs != locationFix?.elapsedMs)) {
            errorView.text = "Lokasi GPS tidak lagi siap. Ambil lokasi baru lalu tinjau kembali laporan."
            errorView.visibility = View.VISIBLE
            return
        }
        flushDraft()
        submitting = true
        refreshLocationState()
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
            if (result.confirmed) {
                val owner = current.profile.optString("id").trim()
                if (owner.isNotEmpty()) AttendanceDraftStore.IO.execute {
                    try { draftStore.remove(owner, current.date) } catch (_: Exception) { main.post { draftError() } }
                }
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
                draftPending?.let { main.removeCallbacks(it) }
                draftDirty = false
                draftBinding = null
                cancelLocation()
                clearLocationFix()
                snapshot = snapshot?.copy(editable = false)
                stateView.text = result.message.ifBlank { "Laporan berhasil dikirim dan diverifikasi." }
                stateView.setTextColor(NativeUi.GREEN)
                setFormEnabled(false)
                setFormVisible(false)
                restored = false
                loadSnapshot()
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
        if (!alive || submitting || snapshot?.editable != true || snapshot?.surveyBlocked == true || statusLocked) return
        refreshLocationState()
        val settings = when {
            permanentlyDenied() -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            preciseGranted() && !gpsEnabled() -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            else -> null
        }
        if (settings != null) {
            try { startActivity(settings) }
            catch (_: android.content.ActivityNotFoundException) {
                locationView.text = "Buka Pengaturan perangkat untuk mengaktifkan izin lokasi presisi dan GPS."
            }
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Izinkan lokasi GPS?")
            .setMessage("Lokasi GPS asli diperlukan untuk kehadiran. Companion tidak membuat koordinat dan tidak mengirim laporan tanpa tinjauan serta konfirmasi kamu.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Izinkan lokasi") { _, _ -> requestLocationPermission() }
            .show()
    }

    private fun requestLocationPermission() {
        if (!alive || submitting || snapshot?.editable != true || snapshot?.surveyBlocked == true || statusLocked) return
        if (preciseGranted()) startLocationFix()
        else {
            permissionRequested = true
            getPreferences(MODE_PRIVATE).edit().putBoolean("location.requested", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_LOCATION || !alive) return
        permissionRequested = true
        if (AttendanceLocationPolicy.precisePermissionGranted(permissions, grantResults) && preciseGranted()) startLocationFix()
        else {
            cancelLocation()
            clearLocationFix()
            refreshLocationState()
        }
    }

    private fun preciseGranted(): Boolean = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun gpsEnabled(): Boolean = try { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }
        catch (_: RuntimeException) { false }

    private fun permanentlyDenied(): Boolean = !preciseGranted() && permissionRequested &&
        !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun refreshLocationState() {
        if (!alive || !::locationHeading.isInitialized) return
        val fine = preciseGranted()
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = gpsEnabled()
        if (!fine || !provider) {
            cancelLocation()
            clearLocationFix()
            locationMessage = null
        }
        val heading = AttendanceLocationPolicy.heading(fine, coarse, permissionRequested, provider,
            locationRequesting, locationFix?.elapsedMs, SystemClock.elapsedRealtime())
        locationHeading.text = heading
        val ready = validFix(locationFix)
        locationHeading.setTextColor(if (ready) NativeUi.GREEN else NativeUi.MUTED)
        locationView.text = when {
            !fine && coarse -> "Izin perkiraan belum cukup. Aktifkan lokasi presisi untuk pengiriman kehadiran."
            !fine && permanentlyDenied() -> "Izin lokasi ditolak. Buka Pengaturan aplikasi untuk mengaktifkan lokasi presisi."
            !fine -> "Lokasi presisi diperlukan hanya untuk pengiriman laporan manual."
            !provider -> "Aktifkan GPS di Pengaturan lokasi perangkat lalu ambil lokasi baru."
            locationRequesting -> locationMessage ?: "Menunggu GPS perangkat; laporan tidak dikirim otomatis."
            ready -> "Lokasi GPS asli tersedia dan masih segar."
            heading == "Lokasi GPS kedaluwarsa" -> "Lokasi lebih dari 60 detik. Ambil lokasi baru sebelum mengirim."
            else -> locationMessage ?: "Belum ada lokasi GPS segar. Tambahkan lokasi saat siap mengirim."
        }
        locationView.setTextColor(if (ready) NativeUi.GREEN else NativeUi.INK)
        locationButton.text = when {
            permanentlyDenied() -> "Buka Pengaturan aplikasi"
            fine && !provider -> "Buka Pengaturan lokasi"
            else -> "Tambahkan lokasi"
        }
        locationButton.isEnabled = snapshot?.editable == true && snapshot?.surveyBlocked != true && !statusLocked && !submitting && !locationRequesting
        locationButton.alpha = if (locationButton.isEnabled) 1f else 0.5f
        updateSubmitState()
    }

    private fun startLocationFix() {
        if (!alive || submitting || snapshot?.editable != true || snapshot?.surveyBlocked == true || statusLocked) return
        cancelLocation()
        clearLocationFix()
        locationMessage = null
        if (!preciseGranted() || !gpsEnabled()) { refreshLocationState(); return }
        val requestId = ++locationRequest
        locationRequesting = true
        refreshLocationState()
        val accept = java.util.function.Consumer<Location?> { location ->
            if (location != null) acceptLocation(location, requestId)
            else if (alive && requestId == locationRequest) {
                cancelLocation()
                locationMessage = "GPS belum memberikan lokasi. Coba lagi di tempat terbuka."
                refreshLocationState()
            }
        }
        try {
            val timeout = Runnable {
                if (alive && requestId == locationRequest) {
                    cancelLocation()
                    locationMessage = "Pencarian GPS melewati batas waktu. Coba lagi di tempat terbuka."
                    refreshLocationState()
                }
            }
            locationTimeout = timeout
            main.postDelayed(timeout, LOCATION_TIMEOUT_MS)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                locationCancellation = android.os.CancellationSignal()
                locationManager.getCurrentLocation(LocationManager.GPS_PROVIDER, locationCancellation,
                    Executor { runnable -> main.post(runnable) }, accept)
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) { acceptLocation(location, requestId) }
                    override fun onProviderEnabled(provider: String) { refreshLocationState() }
                    override fun onProviderDisabled(provider: String) { refreshLocationState() }
                    @Deprecated("Legacy API callback")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                locationListener = listener
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            cancelLocation()
            locationMessage = "Izin lokasi berubah. Periksa izin lokasi presisi lalu coba lagi."
            refreshLocationState()
        } catch (_: RuntimeException) {
            cancelLocation()
            locationMessage = "Permintaan GPS tidak dapat diselesaikan. Periksa Pengaturan lokasi lalu coba lagi."
            refreshLocationState()
        }
    }

    private fun acceptLocation(location: Location, requestId: Int) {
        if (!alive || submitting || snapshot?.editable != true || requestId != locationRequest) return
        if (!preciseGranted() || !gpsEnabled()) { refreshLocationState(); return }
        val now = SystemClock.elapsedRealtime()
        val locationElapsed = TimeUnit.NANOSECONDS.toMillis(location.elapsedRealtimeNanos)
        val mock = location.isFromMockProvider || (android.os.Build.VERSION.SDK_INT >= 31 && location.isMock)
        if (!AttendanceLocationPolicy.validFix(location.latitude, location.longitude, location.hasAccuracy(), mock, locationElapsed, now)) {
            locationMessage = "Lokasi GPS tidak memenuhi syarat kesegaran atau keaslian. Menunggu lokasi baru."
            refreshLocationState()
            return
        }
        locationFix = GpsFix(location.latitude, location.longitude, locationElapsed)
        cancelLocation()
        locationMessage = null
        val expiry = Runnable { refreshLocationState() }
        locationExpiry = expiry
        main.postDelayed(expiry, 60_001L - (now - locationElapsed))
        refreshLocationState()
    }

    private fun validFix(fix: GpsFix?): Boolean = fix != null && preciseGranted() && gpsEnabled() &&
        AttendanceLocationPolicy.validFix(fix.latitude, fix.longitude, true, false, fix.elapsedMs, SystemClock.elapsedRealtime())

    private fun clearLocationFix() {
        locationExpiry?.let { main.removeCallbacks(it) }
        locationExpiry = null
        locationFix = null
    }

    private fun cancelLocation() {
        locationRequest++
        locationRequesting = false
        locationTimeout?.let { main.removeCallbacks(it) }
        locationTimeout = null
        locationCancellation?.cancel()
        locationCancellation = null
        locationListener?.let {
            try { locationManager.removeUpdates(it) } catch (_: Exception) { }
        }
        locationListener = null
    }

    private fun restoreInput(state: Bundle?) {
        if (state == null) return
        uncertainSubmission = state.getBoolean("attendance.uncertain", false)
        restored = state.getBoolean("attendance.loaded", false)
        restoredOwner = state.getString("attendance.owner")
        restoredDate = state.getString("attendance.date")
        restoredSession = state.getLong("attendance.session", -1L)
        if (!restored) return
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
        field.background = NativeUi.background(NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, this, color)
    }

    private fun statusLabel(code: String): String = when (code) {
        "ON_LEAVE" -> "Tidak Hadir Dengan Keterangan"
        "ABSENT" -> "Tidak Hadir Tanpa Keterangan"
        else -> "Hadir"
    }

    private fun displayDate(value: String): String {
        val date = try { java.time.LocalDate.parse(value) } catch (_: Exception) { return value }
        val months = arrayOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember")
        return "${date.dayOfMonth} ${months[date.monthValue - 1]} ${date.year}"
    }

    private data class GpsFix(val latitude: Double, val longitude: Double, val elapsedMs: Long)
}
