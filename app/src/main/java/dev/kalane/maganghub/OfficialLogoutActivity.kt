package dev.kalane.maganghub

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayInputStream

/** Native account action. Only the optional official SSO termination crosses the authentication WebView boundary. */
class OfficialLogoutActivity : ThemedActivity() {
    override val allowThemeRecreation: Boolean get() = browser == null
    private class PendingLogout {
        @Volatile var result: OfficialLogoutResult? = null
        @Volatile var finished = false
    }
    private var pending: PendingLogout? = null
    private val handler = Handler(Looper.getMainLooper())
    private var confirmation: AlertDialog? = null
    private var browser: WebView? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var attempted = false
    private var result: OfficialLogoutResult? = null
    private var cleanupDeadline = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pending = lastNonConfigurationInstance as? PendingLogout
        attempted = pending != null || savedInstanceState?.getBoolean("attempted") == true
        if (savedInstanceState?.getBoolean("hasResult") == true) result = OfficialLogoutResult(
            savedInstanceState.getInt("http").takeIf { it > 0 }, savedInstanceState.getBoolean("local"), savedInstanceState.getLong("generation"))
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(NativeUi.SURFACE)
        }
        setContentView(root)
        label("Keluar akun resmi", 24f)
        status = label("Keluar mengirim permintaan ke Monev, memutus sesi lokal dan menonaktifkan pengingat. SSO diakhiri melalui situs resmi pada langkah terpisah.")
        if (!attempted) button("Keluar dari Monev dan SSO") { confirmLogout() }
        else if (pending != null) awaitResult(pending!!)
        else if (result != null) showResult(result!!)
        else status.text = "Proses keluar telah dimulai. Tidak diulang otomatis setelah layar dibuat ulang. Tutup layar lalu periksa sesi lokal."
        button("Tutup") { finishAffinity() }
        // No API, credential reads or WebView on entry. Never restore authenticated browser history.
    }

    @Deprecated("Retain only an operation outcome, never credentials, Activity or WebView.")
    override fun onRetainNonConfigurationInstance(): Any? = pending

    private fun awaitResult(operation: PendingLogout) {
        if (isDestroyed || isFinishing) return
        if (!operation.finished) {
            status.text = "Mengirim permintaan logout Monev…"
            handler.postDelayed({ awaitResult(operation) }, 100L)
            return
        }
        result = operation.result
        if (result == null) status.text = "Logout lokal belum dapat dipastikan. Tutup layar dan periksa sesi."
        else showResult(result!!)
    }

    private fun confirmLogout() {
        if (attempted) return
        confirmation = AlertDialog.Builder(this)
            .setTitle("Keluar dari Monev dan SSO?")
            .setMessage("Permintaan logout resmi akan dikirim. Sesi lokal dan draft pribadi dibersihkan; jadwal latar dihentikan walaupun jaringan gagal. Template lokal tetap tersimpan. Anda dapat melanjutkan ke situs resmi untuk mengakhiri SSO.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ya, keluar") { _, _ ->
                if (attempted) return@setPositiveButton
                attempted = true
                root.removeAllViews()
                label("Keluar akun resmi", 24f)
                status = label("Mengirim permintaan logout Monev…")
                button("Tutup") { finishAffinity() }
                // OfficialApi.disconnect posts asynchronous cookie/DOM cleanup to main; never load SSO yet.
                val operation = PendingLogout().also { pending = it }
                val app = applicationContext
                Thread {
                    operation.result = try { OfficialLogoutRepository(app).logout(true) } catch (_: Exception) { null }
                    operation.finished = true
                }.start()
                awaitResult(operation)
            }.create().also { it.show() }
    }

    private fun showResult(outcome: OfficialLogoutResult) {
        status.text = when {
            !outcome.localDisconnected -> "Sesi berubah saat keluar; sesi pengganti tidak dihapus. Buka ulang fitur keluar untuk akun yang aktif."
            else -> "Sesi lokal terputus. " + (outcome.httpStatus?.let { "Monev merespons HTTP $it." }
                ?: "Respons Monev tidak diterima; hasil server belum pasti.") +
                " Pencabutan JWT server tidak diverifikasi. Menunggu pembersihan WebView sebelum langkah SSO."
        }
        if (!outcome.localDisconnected) return
        cleanupDeadline = SystemClock.elapsedRealtime() + 15_000L
        awaitCleanup(outcome)
    }

    private fun awaitCleanup(outcome: OfficialLogoutResult) {
        if (isDestroyed || isFinishing) return
        val state = AppState(this)
        if (state.sessionVersion != outcome.sessionVersion) { status.append(" Sesi berubah; langkah SSO diblokir."); return }
        when (state.lastMessage) {
            // These are OfficialApi.disconnect's callback acknowledgements, not a timer assumption.
            "Sesi lokal terputus; data WebView dibersihkan." -> button("Lanjutkan logout SSO resmi") { openSso(outcome.sessionVersion) }
            "Sesi lokal terputus; pembersihan WebView tidak lengkap." -> status.append(" Pembersihan tidak lengkap; SSO belum dibuka.")
            else -> if (SystemClock.elapsedRealtime() < cleanupDeadline) handler.postDelayed({ awaitCleanup(outcome) }, 100L)
                else status.append(" Pembersihan belum terkonfirmasi; SSO belum dibuka.")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun openSso(generation: Long) {
        if (browser != null || AppState(this).sessionVersion != generation ||
            AppState(this).lastMessage != "Sesi lokal terputus; data WebView dibersihkan.") return
        val web = WebView(this)
        browser = web
        WebView.setWebContentsDebuggingEnabled(false)
        web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            saveFormData = false
            savePassword = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = object : WebViewClient() {
            private fun navigate(url: String): Boolean {
                if (AppState(this@OfficialLogoutActivity).sessionVersion != generation) { web.stopLoading(); return true }
                if (url == OfficialLogoutRepository.LOGGED_OUT_URL) { finishSso(); return true }
                return !OfficialLogoutRepository.isAllowedSsoNavigation(url)
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = navigate(request.url.toString())
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = navigate(url)
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                status.text = "Certifikat SSL tidak valid; logout SSO dibatalkan. Sesi lokal tetap terputus."
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val allowed = if (request.isForMainFrame) OfficialLogoutRepository.isAllowedSsoNavigation(request.url.toString())
                    else OfficialNavigationPolicy.isAllowed(request.url.toString())
                return if (allowed) null else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (url == OfficialLogoutRepository.LOGGED_OUT_URL) finishSso()
                else view.clearHistory()
            }
        }
        root.removeAllViews()
        status = label("Logout SSO resmi: account.kemnaker.go.id. Sesi lokal telah terputus; hasil server belum diverifikasi.")
        button("Tutup") { finishAffinity() }
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        // Fixed continue only. No JS interfaces, token capture, vault writes or browser-state persistence.
        web.loadUrl(OfficialLogoutRepository.SSO_LOGOUT_URL)
    }

    private fun finishSso() {
        browser?.let { it.stopLoading(); it.clearHistory(); root.removeView(it); it.destroy() }
        browser = null
        root.removeAllViews()
        label("Sesi sudah berakhir", 24f)
        status = label("Sesi lokal terputus. Situs resmi mengarahkan ke /logged-out. Pencabutan JWT server tidak diverifikasi.")
        button("Tutup") { finishAffinity() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("attempted", attempted)
        result?.let { outState.putBoolean("hasResult", true); outState.putInt("http", it.httpStatus ?: 0)
            outState.putBoolean("local", it.localDisconnected); outState.putLong("generation", it.sessionVersion) }
        super.onSaveInstanceState(outState)
    }
    @Deprecated("Never navigate back into authenticated dashboard history")
    override fun onBackPressed() { finishAffinity() }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        confirmation?.dismiss()
        browser?.let { it.stopLoading(); it.clearHistory(); it.destroy() }
        browser = null
        super.onDestroy()
    }
    private fun label(value: String, size: Float = 16f): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(NativeUi.INK); setPadding(0, 12, 0, 12); root.addView(this)
    }
    private fun button(value: String, action: () -> Unit) { root.addView(Button(this).apply { text = value; setOnClickListener { action() } }) }
}
