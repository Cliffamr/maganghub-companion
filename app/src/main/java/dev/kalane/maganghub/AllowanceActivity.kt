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
            body.addView(NativeUi.periodSelector(this, snapshot.selectedIndex, snapshot.periods.size, period.start, period.end) { target ->
                if (target in snapshot.periods.indices) {
                    selectedStart = snapshot.periods[target].start
                    reload()
                }
            })
            body.addView(NativeUi.space(this, 14))
            message("Pemilihan periode default memakai tanggal perangkat zona Asia/Jakarta (WIB), bukan waktu server.")
            body.addView(NativeUi.space(this, 14))
        }
        snapshot.rows.filter { it.title == "Jendela pengajuan" }.forEach { card(it.title, it.detail) }
        val readiness = card("Kesiapan pengajuan pembayaran uang saku", snapshot.message)
        snapshot.rows.filterNot { it.title == "Jendela pengajuan" }.forEach { row ->
            readiness.addView(NativeUi.space(this, 14))
            readiness.addView(NativeUi.text(this, row.title, 16, bold = true))
            readiness.addView(NativeUi.space(this, 6))
            readiness.addView(NativeUi.text(this, row.detail, 15))
        }
        if (snapshot.surveyPending) body.addView(NativeUi.button(this, "Isi survei peserta", false) {
            // Native survey destination is registered by the application shell; no participant IDs forwarded.
            val destination = Intent().setClassName(packageName, "$packageName.SurveyActivity")
            if (destination.resolveActivity(packageManager) != null) startActivity(destination)
            else message("Buka survei peserta melalui MagangHub resmi.")
        })
        body.addView(NativeUi.button(this, "Muat ulang", false) { reload() })
    }
}
