package dev.kalane.maganghub

import android.content.Intent
import android.os.Bundle

class AllowanceActivity : ParticipantScreenActivity() {
    override val screenTitle = "Uang Saku"
    private var selectedStart: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Identity, schedule and claim IDs from intents are never accepted.
        selectedStart = savedInstanceState?.getString("allowance_period") ?: intent?.getStringExtra("period_start")
    }
    override fun onSaveInstanceState(outState: Bundle) {
        selectedStart?.let { outState.putString("allowance_period", it) }
        super.onSaveInstanceState(outState)
    }
    override fun reload() {
        val period = selectedStart
        loadData({ AllowanceRepository(this).load(period) }, ::renderAllowance)
    }
    fun renderAllowance(snapshot: AllowanceSnapshot) {
        heading()
        val period = snapshot.periods.getOrNull(snapshot.selectedIndex)
        if (period != null) {
            selectedStart = period.start
            card("Periode ${snapshot.selectedIndex + 1} dari ${snapshot.periods.size}", "${period.start} - ${period.end}")
            message("Pemilihan periode default memakai tanggal perangkat zona Asia/Jakarta (WIB), bukan waktu server.")
            body.addView(NativeUi.button(this, "Periode sebelumnya", false) {
                selectedStart = snapshot.periods[snapshot.selectedIndex - 1].start; reload()
            }.apply { isEnabled = snapshot.selectedIndex > 0 })
            body.addView(NativeUi.button(this, "Periode berikutnya", false) {
                selectedStart = snapshot.periods[snapshot.selectedIndex + 1].start; reload()
            }.apply { isEnabled = snapshot.selectedIndex < snapshot.periods.lastIndex })
        }
        card("Status pengajuan", snapshot.message)
        snapshot.rows.forEach { card(it.title, it.detail) }
        if (snapshot.surveyPending) body.addView(NativeUi.button(this, "Isi survei peserta", false) {
            // Native survey destination is registered by the application shell; no participant IDs forwarded.
            val destination = Intent().setClassName(packageName, "$packageName.SurveyActivity")
            if (destination.resolveActivity(packageManager) != null) startActivity(destination)
            else message("Buka survei peserta melalui MagangHub resmi.")
        })
        body.addView(NativeUi.button(this, "Muat ulang", false) { reload() })
    }
}
