package dev.kalane.maganghub

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.concurrent.Executors

/** Native feature screens share lifecycle/error handling, never credentials in intents or UI fixtures. */
abstract class ParticipantScreenActivity : ThemedActivity() {
    protected lateinit var body: LinearLayout
    private val executor = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var alive = true
    protected abstract val screenTitle: String
    protected abstract fun reload()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { background = NativeUi.pageBackground(); fitsSystemWindows = true; isFillViewport = true }
        body = NativeUi.column(this).apply { setPadding(dp(16), dp(20), dp(16), dp(24)) }
        scroll.addView(body)
        setContentView(scroll)
    }
    override fun onResume() { super.onResume(); if (!themeRecreationPending) reload() }
    override fun onDestroy() { alive = false; generation++; executor.shutdownNow(); super.onDestroy() }
    protected fun dp(n: Int) = NativeUi.dp(this, n)
    protected fun heading() {
        body.removeAllViews()
        body.addView(NativeUi.pageHeader(this, screenTitle) { finish() })
        body.addView(NativeUi.space(this, 16))
    }
    protected fun message(text: String) { body.addView(NativeUi.text(this, text, 15, NativeUi.MUTED)) }
    protected fun card(title: String, text: String = ""): LinearLayout = NativeUi.card(this).also {
        it.addView(NativeUi.text(this, title, 18, bold = true))
        if (text.isNotEmpty()) { it.addView(NativeUi.space(this, 10)); it.addView(NativeUi.text(this, text, 15)) }
        body.addView(it); body.addView(NativeUi.space(this, 14))
    }
    protected fun <T> loadData(fetch: () -> T, render: (T) -> Unit) {
        val request = ++generation
        heading(); message("Memuat data resmi…")
        executor.execute {
            try {
                SessionRenewal.prepare(applicationContext)
                val state = AppState(this)
                val version = state.sessionVersion
                val credentials = SessionVault(this).credentials()
                    ?: throw AttendanceRepositoryException("Login resmi diperlukan.")
                val result = fetch()
                if (!SessionVault(this).matches(version)) {
                    throw AttendanceRepositoryException("Sesi berubah; muat ulang data akun.")
                }
                runOnUiThread {
                    if (alive && request == generation && version == state.sessionVersion) render(result)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (alive && request == generation) {
                        heading(); message(error.message?.takeIf { error is AttendanceRepositoryException } ?: "Data belum dapat dimuat. Periksa koneksi dan coba lagi.")
                        body.addView(NativeUi.button(this, "Coba lagi", false) { reload() })
                        body.addView(NativeUi.button(this, "Login resmi", false) { startActivity(Intent(this, LoginActivity::class.java)) })
                    }
                }
            }
        }
    }
}
