package dev.kalane.maganghub

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/** Local inspection never requests permissions, opens login, or calls the network. */
class DiagnosticsActivity : ThemedActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var alive = true
    private lateinit var reportView: LinearLayout
    private lateinit var notice: TextView
    private lateinit var refreshButton: Button
    private lateinit var checkButton: Button
    private var report = DiagnosticsReport.format(emptyMap())
    private var reportGeneration: Long? = null
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Pusat diagnostik"
        val content = NativeUi.column(this).apply {
            val p = NativeUi.dp(this@DiagnosticsActivity, 16)
            setPadding(p, p, p, p)
        }
        content.addView(NativeUi.pageHeader(this, "Pusat diagnostik", "diagnostics-back") { finish() })
        notice = NativeUi.text(this, "Pemeriksaan lokal saja. Tidak ada login atau izin yang diminta otomatis.", 14, NativeUi.MUTED)
        content.addView(notice)
        reportView = NativeUi.column(this).apply { tag = "diagnostics-report" }
        content.addView(reportView)
        renderReport(emptyMap())
        refreshButton = NativeUi.button(this, "Segarkan lokal", false) { refresh(false) }.apply { tag = "diagnostics-refresh" }
        checkButton = NativeUi.button(this, "Periksa status (GET saja)") { refresh(true) }.apply { tag = "diagnostics-check" }
        content.addView(refreshButton)
        content.addView(checkButton)
        content.addView(NativeUi.button(this, "Salin diagnostik", false) { copyReport() }.apply { tag = "diagnostics-copy" })
        setContentView(ScrollView(this).apply { background = NativeUi.pageBackground(); addView(content) })
    }

    override fun onResume() {
        super.onResume()
        if (themeRecreationPending) return
        refresh(false)
    }

    private fun refresh(remote: Boolean) {
        val expectedGeneration = AppState(applicationContext).sessionVersion
        if (reportGeneration != null && reportGeneration != expectedGeneration) invalidateReport()
        if (loading) return
        loading = true
        refreshButton.isEnabled = false
        checkButton.isEnabled = false
        notice.text = if (remote) "Memeriksa status melalui GET; tanpa pengiriman laporan atau refresh token…" else "Membaca status lokal…"
        executor.execute {
            var verified = false
            var resultNotice = "Status lokal diperbarui. Tidak ada permintaan API."
            val values = try {
                if (remote) {
                    val state = AppState(applicationContext)
                    val session = synchronized(SessionVault.SESSION_LOCK) {
                        state.sessionVersion to SessionVault(applicationContext).hasSession()
                    }
                    if (session.second && session.first == expectedGeneration && state.sessionVersion == expectedGeneration) {
                        // Parent adds this GET-only option; default check() may POST /auth/refresh.
                        verified = OfficialApi(applicationContext).check(refreshSession = false)
                        resultNotice = if (verified) "Pemeriksaan status selesai; ini bukan verifikasi seluruh profil akun." else "Status belum dapat diverifikasi. Periksa sesi, jaringan, dan hak akun; profil terakhir bisa gagal terpisah."
                    } else {
                        resultNotice = "Sesi tidak tersedia atau berubah. Login resmi tidak dibuka otomatis."
                    }
                }
                collect(expectedGeneration, verified)
            } catch (_: Exception) {
                resultNotice = "Status belum dapat dibaca. Tidak ada data akun ditampilkan."
                emptyMap<String, Any?>()
            }
            if (alive) runOnUiThread {
                if (!alive || isFinishing) return@runOnUiThread
                loading = false
                if (AppState(applicationContext).sessionVersion != expectedGeneration) {
                    invalidateReport()
                    refresh(false)
                    return@runOnUiThread
                }
                renderReport(values)
                reportGeneration = expectedGeneration
                notice.text = resultNotice
                refreshButton.isEnabled = true
                checkButton.isEnabled = true
            }
        }
    }

    private fun collect(expectedGeneration: Long?, verified: Boolean): Map<String, Any?> {
        val app = applicationContext
        val values = mutableMapOf<String, Any?>()
        synchronized(SessionVault.SESSION_LOCK) {
            val state = AppState(app)
            val generation = state.sessionVersion
            val present = SessionVault(app).hasSession()
            val clock = state.serverClock()
            values["sessionPresent"] = present
            val failures = SessionFailureLog(app)
            values["sessionFailure"] = if (present) null else failures.lastCode("session")
            values["renewalFailure"] = failures.lastCode("renewal")
            values["allowanceFailure"] = AllowanceFailureLog(app).last()
            values["verified"] = verified && present && generation == expectedGeneration
            values["lastHttpStatus"] = state.lastHttpStatus
            values["checkedAt"] = state.lastCheckedAt
            values["clockAvailable"] = clock != null
            values["serverNow"] = clock?.optLong("epoch_ms")
            values["zone"] = clock?.optString("timezone")
        }
        fun <T> inspect(key: String, read: () -> T) { values[key] = try { read() } catch (_: Exception) { null } }
        inspect("appVersion") { packageManager.getPackageInfo(packageName, 0).versionName }
        inspect("versionCode") {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }
        fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        inspect("fine") { granted(Manifest.permission.ACCESS_FINE_LOCATION) }
        inspect("coarse") { granted(Manifest.permission.ACCESS_COARSE_LOCATION) }
        inspect("background") { if (Build.VERSION.SDK_INT >= 29) granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION) }
        inspect("gps") { getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER) }
        inspect("networkLocation") { getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.NETWORK_PROVIDER) }
        inspect("notificationPermission") { Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS) }
        inspect("notifications") { getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
        mapOf("reminderChannel" to "attendance_reminder", "alarmChannel" to "attendance_alarm",
            "connectionChannel" to "connection_status", "resultChannel" to "scheduled_report_results", "reviewChannel" to "review_updates").forEach { (key, id) ->
            inspect(key) {
                val channel = getSystemService(NotificationManager::class.java).getNotificationChannel(id)
                when { channel == null -> "missing"; channel.importance == NotificationManager.IMPORTANCE_NONE -> "blocked"; else -> "enabled" }
            }
        }
        inspect("exactAlarm") { Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }
        inspect("batteryExempt") { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }
        try {
            val manager = getSystemService(ConnectivityManager::class.java)
            val network = manager.activeNetwork
            val caps = network?.let { manager.getNetworkCapabilities(it) }
            values["internet"] = if (network == null) false else caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            values["validated"] = if (network == null) false else caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            values["networkTransport"] = when {
                network == null -> "none"
                caps == null -> null
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "other"
            }
        } catch (_: Exception) { /* Unknown, not success. No SSID, address or coordinates collected. */ }
        return values
    }

    private fun invalidateReport() {
        reportGeneration = null
        renderReport(emptyMap())
        notice.text = "Sesi berubah. Status lama dibatalkan; membaca ulang status lokal tanpa API."
    }

    private fun renderReport(values: Map<String, Any?>) {
        report = DiagnosticsReport.format(values)
        reportView.removeAllViews()
        DiagnosticsReport.sections(values).forEach { (title, lines) ->
            reportView.addView(NativeUi.card(this).apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = NativeUi.dp(this@DiagnosticsActivity, 16)
                elevation = 0f
                addView(NativeUi.text(this@DiagnosticsActivity, title, 18, bold = true).apply {
                    androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                })
                addView(NativeUi.space(this@DiagnosticsActivity, 8))
                addView(NativeUi.text(this@DiagnosticsActivity, lines.joinToString("\n"), 15))
            })
        }
    }

    private fun copyReport() {
        if (reportGeneration != AppState(applicationContext).sessionVersion) {
            invalidateReport()
            refresh(false)
        }
        try {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Diagnostik MagangHub", report))
            notice.text = "Diagnostik tersalin. Token, identitas akun, lokasi, dan isi laporan tidak disertakan."
        } catch (_: Exception) {
            notice.text = "Diagnostik tidak dapat disalin."
        }
    }

    override fun onDestroy() {
        alive = false
        executor.shutdownNow()
        super.onDestroy()
    }
}
