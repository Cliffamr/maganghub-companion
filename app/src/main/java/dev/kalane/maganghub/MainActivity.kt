package dev.kalane.maganghub

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object RustCore {
    init { System.loadLibrary("maganghub_core") }
    external fun evaluate(input: String): String
}

class MainActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {
    companion object {
        const val STATUS_ID = 0x1001
        const val PRESENCE_ID = 0x1002
        const val ENABLED_ID = 0x1003
    }

    private val paper = Color.rgb(247, 243, 234)
    private val ink = Color.rgb(57, 43, 34)
    private val muted = Color.rgb(112, 99, 88)
    private val green = Color.rgb(82, 104, 74)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var state: AppState
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var permissions: TextView
    private lateinit var connection: TextView
    private lateinit var enabledSwitch: Switch
    private lateinit var alarmSwitch: Switch
    private lateinit var startButton: Button
    private lateinit var endButton: Button
    private lateinit var zoneButton: Button
    private var updating = false
    private val tick = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 30_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppState(this)
        val root = ScrollView(this).apply {
            setBackgroundColor(paper)
            isFillViewport = true
            fitsSystemWindows = true
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
        }
        root.addView(body)
        body.addView(label("PENDAMPING TIDAK RESMI", 11, muted).apply { letterSpacing = 0.12f })
        body.addView(label("Magang,\nlebih teringat.", 34, ink, true).apply { setPadding(0, dp(10), 0, dp(8)) })
        body.addView(label("Presensi tetap kamu lakukan sendiri. Pengingat membantu sebelum hari berakhir.", 15, muted))

        val card = section(body, "HARI INI")
        status = label("Status belum diketahui", 25, ink, true).apply { id = STATUS_ID; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        detail = label("Masuk ke akun resmi untuk memeriksa.", 14, muted)
        card.addView(status)
        card.addView(detail)
        card.addView(button("Buka Presensi", true) { startActivity(Intent(this, LoginActivity::class.java).putExtra("target", "/dashboard/riwayat")) }.apply { id = PRESENCE_ID })
        card.addView(button("Periksa sekarang") {
            if (!SessionVault(this).hasSession()) showMessage("Masuk dan izinkan penyimpanan sesi lokal terlebih dahulu.")
            else { ReminderScheduler(this).checkNow(); showMessage("Pemeriksaan dijadwalkan.") }
        })

        val reminders = section(body, "PENGINGAT")
        enabledSwitch = Switch(this).apply {
            id = ENABLED_ID; text = "Ingatkan setiap 30 menit"; textSize = 17f; setTextColor(ink); minHeight = dp(56)
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    state.enabled = checked
                    if (checked) { requestNotificationPermission(); ReminderScheduler(this@MainActivity).reschedule(); ReminderScheduler(this@MainActivity).checkNow() }
                    else ReminderScheduler(this@MainActivity).cancel()
                    updateStatus()
                }
            }
        }
        reminders.addView(enabledSwitch)
        reminders.addView(label("Pemeriksaan dapat terlambat saat Android menghemat baterai. Berhenti hari ini setelah presensi atau libur terkonfirmasi.", 13, muted))
        startButton = button("Mulai 08.00") { chooseTime(true) }
        endButton = button("Sampai 23.59") { chooseTime(false) }
        reminders.addView(startButton)
        reminders.addView(endButton)
        zoneButton = button("Waktu mengikuti server akun") { showMessage("Zona dan jam disinkronkan dari server resmi setelah login; tidak mengikuti jam HP.") }
        reminders.addView(zoneButton)

        val alarm = section(body, "BATAS HARI")
        alarmSwitch = Switch(this).apply {
            text = "Alarm 23.29"; textSize = 19f; setTextColor(ink); minHeight = dp(56)
            setOnCheckedChangeListener { _, checked ->
                if (!updating) { state.alarmEnabled = checked; ReminderScheduler(this@MainActivity).reschedule(); updateStatus() }
            }
        }
        alarm.addView(alarmSwitch)
        alarm.addView(label("30 menit sebelum 23.59 menurut server akun yang login. Jika status tidak dapat diperiksa, alarm meminta kamu mengecek sendiri—bukan menyatakan belum hadir.", 13, muted))
        alarm.addView(button("Tunda 10 menit") {
            state.snooze(10)
            stopService(Intent(this, AlarmService::class.java))
            Notifications(this).cancelAll()
            ReminderScheduler(this).scheduleSnooze()
            showMessage("Ditunda 10 menit. Presensi tidak berubah.")
            updateStatus()
        })
        alarm.addView(button("Hentikan alarm hari ini") {
            AlertDialog.Builder(this).setTitle("Hentikan alarm hari ini?")
                .setMessage("Ini hanya membisukan alarm hari ini. Tidak mencatat atau mengubah presensi.")
                .setNegativeButton("Batal", null).setPositiveButton("Hentikan") { _, _ ->
                    state.dismissedDate = state.today()
                    state.cancelSnooze()
                    stopService(Intent(this, AlarmService::class.java))
                    Notifications(this).cancelAll()
                    ReminderScheduler(this).reschedule()
                    updateStatus()
                }.show()
        })
        alarm.addView(button("Tes bunyi alarm") {
            AlertDialog.Builder(this).setTitle("Tes alarm sekarang?")
                .setMessage("Alarm bersuara maksimal 60 detik, mengikuti pengaturan perangkat. Tes tidak mengubah status presensi.")
                .setNegativeButton("Batal", null).setPositiveButton("Tes") { _, _ ->
                    requestNotificationPermission()
                    val intent = Intent(this, AlarmService::class.java).setAction("dev.kalane.maganghub.TEST_ALARM").putExtra("test", true).putExtra("message", "Tes alarm. Tidak mengubah presensi.")
                    try { startForegroundService(intent) }
                    catch (_: RuntimeException) { showMessage("Alarm tidak dapat dijalankan. Periksa izin dan pengaturan suara.") }
                }.show()
        })

        val permissionCard = section(body, "IZIN PERANGKAT")
        permissions = label("Memeriksa izin…", 14, muted)
        permissionCard.addView(permissions)
        permissionCard.addView(button("Izin notifikasi") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestNotificationPermission()
            else openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        })
        permissionCard.addView(button("Izin alarm tepat waktu") {
            if (Build.VERSION.SDK_INT >= 31) openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            else showMessage("Versi Android ini tidak memerlukan izin alarm khusus.")
        })

        val account = section(body, "AKUN & PRIVASI")
        connection = label("Belum terhubung", 14, muted)
        account.addView(connection)
        account.addView(button("Masuk ke SIAPKerja") { startActivity(Intent(this, LoginActivity::class.java)) })
        account.addView(button("Privasi & batas aplikasi") { showPrivacy() })
        account.addView(button("Putus tautan akun") {
            AlertDialog.Builder(this).setTitle("Hapus sesi lokal?")
                .setMessage("Pengingat dimatikan, sesi lokal dan data WebView dibersihkan. Tidak menghapus akun atau data MagangHub.")
                .setNegativeButton("Batal", null).setPositiveButton("Putus tautan") { _, _ ->
                    OfficialApi(this).disconnect()
                    updateStatus()
                    showMessage("Pembersihan sesi lokal dijalankan.")
                }.show()
        })
        body.addView(label("Bukan aplikasi Kemnaker. Tidak melakukan presensi otomatis. Jangan jadikan pengingat sebagai satu-satunya pengaman tenggat.", 12, muted).apply { setPadding(0, dp(20), 0, dp(8)) })
        setContentView(root)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        getSharedPreferences(APP_STATE_PREFERENCES, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(this)
        handler.post(tick)
        updateStatus()
    }
    override fun onPause() {
        handler.removeCallbacks(tick)
        getSharedPreferences(APP_STATE_PREFERENCES, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }
    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) { runOnUiThread { updateStatus() } }

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val result = try { state.evaluate() } catch (_: RuntimeException) { org.json.JSONObject().put("status", "unknown") }
        status.text = when (result.optString("status")) {
            "complete" -> "Presensi sudah tercatat"
            "off_day" -> "Hari ini libur"
            "pending" -> "Belum presensi"
            else -> "Status belum diketahui"
        }
        val time = if (state.lastCheckedAt > 0) {
            try { DateTimeFormatter.ofPattern("dd MMM · HH.mm").withZone(ZoneId.of(state.zoneId)).format(Instant.ofEpochMilli(state.lastCheckedAt)) } catch (_: RuntimeException) { "—" }
        } else "belum pernah"
        detail.text = "Pemeriksaan: $time\n${state.lastMessage}"
        updating = true
        enabledSwitch.isChecked = state.enabled
        alarmSwitch.isChecked = state.alarmEnabled
        updating = false
        startButton.text = "Mulai ${clock(state.startMinute)}"
        endButton.text = "Sampai ${clock(state.endMinute)}"
        zoneButton.text = if (state.serverClock() != null) "Waktu server akun: ${state.zoneId}" else "Waktu server akun belum terverifikasi"
        val notification = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val exact = ReminderScheduler(this).exactAlarmAllowed()
        permissions.text = "Notifikasi: ${if (notification) "diizinkan" else "belum diizinkan"}\nAlarm tepat waktu: ${if (exact) "diizinkan" else "belum diizinkan; jadwal dapat terlambat"}"
        val session = SessionVault(this).hasSession()
        connection.text = if (session) "Sesi tersimpan terenkripsi di perangkat. Koneksi background tetap bergantung sesi resmi." else "Belum ada sesi lokal. Login dilakukan pada situs resmi."
        if (state.snoozeUntil > (state.serverNow() ?: Long.MAX_VALUE)) connection.append("\nPengingat sedang ditunda.")
        if (state.today().isNotEmpty() && state.dismissedDate == state.today()) connection.append("\nAlarm hari ini dibisukan, bukan dianggap sudah presensi.")
    }

    private fun chooseTime(start: Boolean) {
        val value = if (start) state.startMinute else state.endMinute
        TimePickerDialog(this, { _, hour, minute ->
            val chosen = hour * 60 + minute
            if ((start && chosen > state.endMinute) || (!start && chosen < state.startMinute)) {
                showMessage("Jam akhir tidak boleh lebih awal dari jam mulai.")
            } else {
                if (start) state.startMinute = chosen else state.endMinute = chosen
                ReminderScheduler(this).reschedule()
                updateStatus()
            }
        }, value / 60, value % 60, true).show()
    }
    private fun showPrivacy() {
        AlertDialog.Builder(this).setTitle("Pendamping tidak resmi")
            .setMessage("Login dilakukan langsung pada situs SIAPKerja. Dengan izinmu, token/cookie minimum disimpan terenkripsi di perangkat untuk membaca status akun sendiri. Password tidak dikumpulkan atau dikirim ke server tambahan.\n\nPutus tautan membersihkan sesi lokal dan data WebView. Backup credential dinonaktifkan. Tidak ada auto-presensi, koordinat palsu atau akses akun orang lain.\n\nPemeriksaan 30 menit dapat tertunda. Alarm 23.29 membutuhkan izin dan mengikuti waktu server akun. Force stop, perangkat mati, offline, DND dan penghemat baterai dapat menghambat. Jika sesi/data tidak valid, status tetap tidak diketahui.\n\nKompatibilitas login dan refresh pihak ketiga harus diuji dengan akun/perangkatmu. Tenggat 23.59 adalah pengaturan pengingat, bukan jaminan aturan backend resmi.")
            .setPositiveButton("Tutup", null).show()
    }
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
    }
    private fun openSettings(intent: Intent) { try { startActivity(intent) } catch (_: RuntimeException) { showMessage("Pengaturan ini tidak tersedia pada perangkat.") } }
    private fun showMessage(text: String) { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    private fun clock(minute: Int): String = "%02d.%02d".format(minute / 60, minute % 60)
    private fun zoneLabel(id: String): String = when (id) { "Asia/Makassar" -> "WITA"; "Asia/Jayapura" -> "WIT"; else -> "WIB" }
    private fun dp(value: Int) = (resources.displayMetrics.density * value).toInt()
    private fun label(text: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(3), 0, dp(7))
    }
    private fun button(text: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 15f; minHeight = dp(52)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setTextColor(if (primary) Color.WHITE else ink)
        background = GradientDrawable().apply { setColor(if (primary) green else Color.rgb(236, 231, 220)); cornerRadius = dp(12).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        setOnClickListener { action() }
    }
    private fun section(parent: LinearLayout, title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(17), dp(18), dp(18))
        background = GradientDrawable().apply { setColor(Color.rgb(255, 253, 248)); cornerRadius = dp(18).toFloat() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) }
        addView(label(title, 11, muted, true).apply { letterSpacing = 0.1f })
        parent.addView(this)
    }
}
