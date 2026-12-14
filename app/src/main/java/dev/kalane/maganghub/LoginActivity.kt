package dev.kalane.maganghub

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONTokener

internal object AuthTokenCodec {
    fun decodeEvaluateJavascriptResult(raw: String?): String? {
        if (raw == null || raw.length > 32_768) return null
        return try { JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
    }
}

class LoginActivity : ThemedActivity() {
    override val allowThemeRecreation: Boolean get() = false // Do not restart an active hosted login.
    private lateinit var webView: WebView
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null
    private var targetPath: String = "/dashboard"
    private var savingSession = false
    private val handler = Handler(Looper.getMainLooper())
    private var restoreDone = false
    private var restoreAttempts = 0
    private val restorePoll = Runnable { pollRestore() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(false)
        targetPath = safeTarget(intent.getStringExtra(EXTRA_TARGET))
        webView = WebView(this)
        configureWebView(webView)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 8)
        }
        header.addView(TextView(this).apply {
            text = "Situs resmi SIAPKerja"
        })
        header.addView(Button(this).apply {
            text = "Simpan sesi resmi di perangkat"
            setOnClickListener { promptSessionConsent() }
        })
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(layout)
        webView.loadUrl(if (SessionVault(this).hasSession() || SessionRestoreConsent(this).granted()) OFFICIAL_SITE + targetPath else OFFICIAL_SITE)
    }

    @SuppressLint("SetJavaScriptEnabled", "DEPRECATION")
    private fun configureWebView(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            saveFormData = false
            savePassword = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) safeBrowsingEnabled = true
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        CookieManager.getInstance().setAcceptCookie(true)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleNavigation(request.url.toString())

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = handleNavigation(url)

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (OfficialNavigationPolicy.isDashboardUrl(url)) scheduleRestore()
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val current = webView.url
                if (!isExactOfficialOrigin(origin, current) || !isOfficialAttendancePage(current)) {
                    callback.invoke(origin, false, false)
                    return
                }
                geoCallback?.invoke(geoOrigin.orEmpty(), false, false)
                geoOrigin = origin
                geoCallback = callback
                AlertDialog.Builder(this@LoginActivity)
                    .setTitle("Izin lokasi resmi")
                    .setMessage("Situs resmi meminta lokasi untuk proses manual. Companion tidak mengirim absensi otomatis.")
                    .setNegativeButton("Tolak") { _, _ -> finishGeo(false) }
                    .setPositiveButton("Izinkan") { _, _ -> requestGeoPermissions() }
                    .setOnCancelListener { finishGeo(false) }
                    .show()
            }
        }
    }

    private fun handleNavigation(url: String): Boolean {
        if (OfficialNavigationPolicy.isAllowed(url)) return false
        OfficialNavigationPolicy.upgradeOfficialHttp(url)?.let {
            webView.loadUrl(it)
            return true
        }
        if (OfficialNavigationPolicy.isExternalTelephoneOrMail(url)) {
            AlertDialog.Builder(this)
                .setTitle("Buka aplikasi eksternal?")
                .setMessage("Tautan resmi meminta aplikasi telepon atau email.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Buka") { _, _ ->
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { }
                }
                .show()
        }
        return true
    }

    private fun isOfficialAttendancePage(url: String?): Boolean {
        val uri = try { Uri.parse(url ?: return false) } catch (_: Exception) { return false }
        return OfficialNavigationPolicy.isAllowed(url) &&
            uri.host?.lowercase() == OFFICIAL_HOST &&
            uri.path == "/dashboard/riwayat"
    }

    private fun isSessionPage(url: String?): Boolean = isDashboard(url) || isOfficialAttendancePage(url)

    private fun promptSessionConsent() {
        val current = webView.url ?: return
        if (!isSessionPage(current)) {
            Notifications(this).showStatus("Buka dashboard resmi sebelum menyimpan sesi.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Simpan sesi resmi di perangkat?")
            .setMessage("Simpan token sesi resmi terenkripsi untuk fitur native. Izinkan aplikasi menggunakan cookie API resmi yang sudah dikelola WebView untuk memperbarui token akun yang sama saat mendekati kedaluwarsa. Bila sesi lokal hilang atau habis, aplikasi menyimpannya lagi otomatis untuk akun yang sama setiap dashboard resmi dibuka di layar ini; akun lain tetap meminta persetujuan. Cookie tidak disalin ke vault; password tidak dibaca. Sesi yang dicabut server tetap memerlukan masuk resmi. Laporan tidak dikirim ulang otomatis; persetujuan kirim tetap terpisah. Putus tautan akun mencabut izin ini.")
            .setNegativeButton("Jangan simpan", null)
            .setPositiveButton("Simpan sesi") { _, _ -> captureSession(current) }
            .setOnCancelListener { }
            .show()
    }

    private fun captureSession(consentedUrl: String, silent: Boolean = false) {
        if (savingSession) return
        val expectedVersion = AppState(this).sessionVersion
        val consentedOrigin = officialOrigin(consentedUrl) ?: return
        if (!isSessionPage(consentedUrl)) return
        // Return the storage value directly; evaluateJavascript already JSON-encodes its callback once.
        webView.evaluateJavascript("sessionStorage.getItem('monev_access_token')") { raw ->
            val callbackUrl = webView.url
            if (!isSessionPage(callbackUrl) || officialOrigin(callbackUrl) != consentedOrigin ||
                !OfficialNavigationPolicy.isAllowed(callbackUrl)
            ) {
                if (!silent) Notifications(this).showStatus("Halaman resmi berubah; sesi tidak disimpan.")
                return@evaluateJavascript
            }
            val token = AuthTokenCodec.decodeEvaluateJavascriptResult(raw)
            if (!CredentialPolicy.validToken(token)) {
                if (!silent) Notifications(this).showStatus("Sesi resmi tidak ditemukan; login tetap berada di WebView.")
                return@evaluateJavascript
            }
            savingSession = true
            Thread {
                val owner = try {
                    val response = HttpsAttendanceTransport().execute(AttendanceRequest("/users/me", "GET",
                        credentials = SessionVault.Credentials(token!!, "")))
                    if (response.status in 200..299 && !response.authenticationRequired) SessionRenewal.verifiedOwner(response.body) else null
                } catch (_: Exception) { null }
                runOnUiThread {
                    savingSession = false
                    if (isDestroyed || isFinishing || !isSessionPage(webView.url) ||
                        officialOrigin(webView.url ?: "") != consentedOrigin || AppState(this).sessionVersion != expectedVersion) return@runOnUiThread
                    if (owner == null) {
                        if (!silent) Notifications(this).showStatus("Profil peserta belum dapat diverifikasi; sesi lama tetap disimpan. Muat ulang halaman resmi lalu coba lagi.")
                        return@runOnUiThread
                    }
                    val consent = SessionRestoreConsent(this)
                    if (silent && !SessionRestorePolicy.acceptOwner(consent.granted(), consent.ownerTag(), owner)) {
                        Notifications(this).showStatus("Akun resmi berbeda dari sesi sebelumnya; pilih Simpan sesi resmi untuk menyimpannya.")
                        return@runOnUiThread
                    }
                    try {
                        synchronized(SessionVault.SESSION_LOCK) {
                            if (AppState(this).sessionVersion != expectedVersion) return@synchronized
                            val vault = SessionVault(this)
                            val expected = vault.credentials()
                            // Same account with an expired token: rotate in place so drafts and dated approvals keep their generation.
                            val rotated = silent && expected != null && vault.ownerId() == owner &&
                                vault.rotate(expectedVersion, expected, token!!, owner)
                            val state = AppState(this)
                            if (!rotated) {
                                vault.saveVerified(token!!, owner)
                                state.bumpSessionVersion()
                                state.clearStatus()
                            }
                            state.lastMessage = if (silent) "Sesi resmi dipulihkan otomatis untuk akun yang sama."
                                else "Sesi resmi tersimpan. Pembaruan token akun yang sama diizinkan selama cookie API resmi masih berlaku."
                            consent.grant(owner)
                        }
                        CookieManager.getInstance().flush()
                        if (silent) Toast.makeText(this, "Sesi resmi dipulihkan otomatis.", Toast.LENGTH_SHORT).show()
                        ReminderScheduler(this).checkNow()
                        if (targetPath != "/dashboard") webView.loadUrl(OFFICIAL_SITE + targetPath)
                        setResult(RESULT_OK)
                        if (targetPath == "/dashboard" && !silent) finish()
                    } catch (_: Exception) {
                        Notifications(this).showStatus("Sesi resmi tidak dapat disimpan secara aman.")
                    }
                }
            }.start()
        }
    }

    private fun restoreState(): SessionRestorePolicy.SessionState {
        val credentials = SessionVault(this).credentials()
        val expired = credentials != null && SessionTokenPolicy.needsRefresh(credentials.accessToken, System.currentTimeMillis() / 1000)
        return SessionRestorePolicy.stateOf(credentials != null, expired)
    }

    /** Silent restore: only after one-time consent, on the official dashboard, and only while the stored session is absent or expired. */
    private fun scheduleRestore() {
        if (isDestroyed || isFinishing || !::webView.isInitialized) return
        if (!SessionRestorePolicy.shouldAttempt(SessionRestoreConsent(this).granted(), isDashboard(webView.url), restoreState(), restoreDone || savingSession)) return
        restoreAttempts = 0
        handler.removeCallbacks(restorePoll)
        handler.postDelayed(restorePoll, 1_500)
    }

    /** The dashboard stores its token after its own refresh finishes, so poll briefly instead of reading once. */
    private fun pollRestore() {
        if (isDestroyed || isFinishing || restoreDone || savingSession) return
        val url = webView.url
        if (!isDashboard(url) || !OfficialNavigationPolicy.isAllowed(url)) return
        webView.evaluateJavascript("sessionStorage.getItem('monev_access_token')") { raw ->
            if (isDestroyed || isFinishing || restoreDone) return@evaluateJavascript
            if (CredentialPolicy.validToken(AuthTokenCodec.decodeEvaluateJavascriptResult(raw))) {
                restoreDone = true
                webView.url?.let { captureSession(it, silent = true) }
            } else if (++restoreAttempts < 20) handler.postDelayed(restorePoll, 1_000)
        }
    }

    private fun isDashboard(url: String?): Boolean = OfficialNavigationPolicy.isDashboardUrl(url)

    private fun officialOrigin(url: String?): String? {
        val uri = try { Uri.parse(url ?: return null) } catch (_: Exception) { return null }
        if (!OfficialNavigationPolicy.isAllowed(url) || uri.host?.lowercase() != OFFICIAL_HOST) return null
        return "${uri.scheme?.lowercase()}://${uri.host?.lowercase()}:${uri.port}"
    }

    private fun isExactOfficialOrigin(first: String?, second: String?): Boolean =
        officialOrigin(first) != null && officialOrigin(first) == officialOrigin(second)

    private fun requestGeoPermissions() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            finishGeo(true)
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQUEST_GEO
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_GEO) finishGeo(grantResults.any { it == PackageManager.PERMISSION_GRANTED })
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    private fun finishGeo(allowed: Boolean) {
        geoCallback?.invoke(geoOrigin.orEmpty(), allowed, allowed)
        geoCallback = null
        geoOrigin = null
    }

    override fun onDestroy() {
        geoCallback?.invoke(geoOrigin.orEmpty(), false, false)
        geoCallback = null
        handler.removeCallbacks(restorePoll)
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val OFFICIAL_SITE = "https://monev.maganghub.kemnaker.go.id"
        private const val OFFICIAL_HOST = "monev.maganghub.kemnaker.go.id"
        private const val REQUEST_GEO = 4101
        const val EXTRA_TARGET = "target"
    }

    private fun safeTarget(value: String?): String {
        val candidate = value ?: return "/dashboard"
        if (!candidate.matches(Regex("/dashboard/[A-Za-z0-9/_-]+")) || candidate.contains("..")) return "/dashboard"
        return candidate.takeIf { it.length <= 256 } ?: "/dashboard"
    }
}
