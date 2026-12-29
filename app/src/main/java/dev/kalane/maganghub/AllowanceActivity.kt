package dev.kalane.maganghub

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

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
        if (AllowanceClaimView.isClaim(snapshot.rows)) {
            renderClaim(snapshot.message, AllowanceClaimView.of(snapshot.rows), period)
            body.addView(NativeUi.button(this, "Muat ulang", false) { reload() })
            return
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

    /** Submitted claim, grouped like the official page: banner, calculation, per-date categories, account. */
    private fun renderClaim(message: String, claim: AllowanceClaim, period: AllowancePeriod?) {
        fun text(value: String, size: Int, color: Int = NativeUi.INK, bold: Boolean = false) = NativeUi.text(this, value, size, color, bold)
        fun box(fill: Int, border: Int, radius: Int = NativeUi.CARD_RADIUS) = NativeUi.column(this).apply {
            background = NativeUi.background(fill, radius, this@AllowanceActivity, border)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
        fun pairRow(label: String, value: String, labelColor: Int, valueColor: Int, size: Int = 15, bold: Boolean = false) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(label, size, labelColor, bold), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(value, size, valueColor, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
        }
        fun header(icon: String, fg: Int, bg: Int, title: String, subtitle: String) = LinearLayout(this).apply {
            addView(android.widget.FrameLayout(this@AllowanceActivity).apply {
                background = NativeUi.background(bg, NativeUi.CONTROL_RADIUS, this@AllowanceActivity)
                addView(NativeUi.icon(this@AllowanceActivity, icon, fg, 24), android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(14) })
            addView(NativeUi.column(this@AllowanceActivity).apply {
                addView(text(title, 19, bold = true))
                addView(text(subtitle, 14, NativeUi.MUTED), lp(2))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun days(n: Long?) = n?.let { "$it hari" } ?: "–"

        // Status banner.
        body.addView(box(NativeUi.GREEN_TINT, NativeUi.GREEN, 20).apply {
            addView(LinearLayout(this@AllowanceActivity).apply {
                addView(text(message, 19, NativeUi.GREEN, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(NativeUi.icon(this@AllowanceActivity, "check-circle", NativeUi.GREEN, 28), LinearLayout.LayoutParams(dp(28), dp(28)).apply { leftMargin = dp(12) })
            })
            addView(text(claim.submitted?.let { "Diajukan oleh Mentor pada $it" } ?: "Waktu pengajuan belum dapat dipastikan.", 15, NativeUi.INK), lp(6))
        }, lp())
        body.addView(NativeUi.space(this, 14))

        // Calculation.
        val calc = NativeUi.card(this)
        calc.addView(header("progress", NativeUi.BLUE, NativeUi.BLUE_TINT, "Rincian perhitungan",
            period?.let { "Periode ${AllowanceClaimView.date(it.start)} - ${AllowanceClaimView.date(it.end)}" } ?: "Periode belum dapat dipastikan"))
        calc.addView(text("Ringkasan pembayaran", 14, NativeUi.MUTED), lp(18))
        calc.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val summary = if (claim.payable != null && claim.total != null) "${claim.payable} dari ${claim.total} hari dibayar" else "Hari dibayar belum dapat dipastikan"
            addView(text(summary, 21, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            claim.percent?.let { addView(text("$it%", 26, NativeUi.BLUE, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) }) }
        }, lp(4))
        claim.percent?.coerceIn(0L, 100L)?.let { pct ->
            calc.addView(LinearLayout(this).apply {
                background = NativeUi.background(NativeUi.BORDER, 99, this@AllowanceActivity)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                if (pct > 0) addView(View(this@AllowanceActivity).apply { background = NativeUi.background(NativeUi.GREEN, 99, this@AllowanceActivity) }, LinearLayout.LayoutParams(0, -1, pct.toFloat()))
                if (pct < 100) addView(View(this@AllowanceActivity), LinearLayout.LayoutParams(0, -1, (100 - pct).toFloat()))
            }, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(12) })
        }
        calc.addView(box(NativeUi.GREEN_TINT, NativeUi.GREEN).apply {
            addView(pairRow("Dibayar", days(claim.payable), NativeUi.INK, NativeUi.GREEN, 17))
            addView(View(this@AllowanceActivity).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(10); bottomMargin = dp(4) })
            claim.paid.forEach { (label, n) -> addView(pairRow(label, days(n), NativeUi.MUTED, NativeUi.INK), lp(6)) }
        }, lp(16))
        if ((claim.unpaid ?: 0) > 0) calc.addView(box(NativeUi.DANGER_TINT, NativeUi.DANGER).apply {
            addView(pairRow("Tidak dibayar", days(claim.unpaid), NativeUi.INK, NativeUi.DANGER, 17))
            if (claim.unpaidParts.isNotEmpty()) addView(View(this@AllowanceActivity).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(10); bottomMargin = dp(4) })
            claim.unpaidParts.forEach { (label, n) -> addView(pairRow(label, days(n), NativeUi.MUTED, NativeUi.INK), lp(6)) }
        }, lp(12))
        if (claim.offDays > 0) calc.addView(box(NativeUi.BLUE_TINT, NativeUi.BORDER).apply {
            addView(LinearLayout(this@AllowanceActivity).apply {
                addView(NativeUi.icon(this@AllowanceActivity, "calendar", NativeUi.MUTED, 24), LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) })
                addView(NativeUi.column(this@AllowanceActivity).apply {
                    addView(text("${claim.offDays} tanggal tidak termasuk hari kerja", 15, bold = true))
                    addView(text("Hari libur dan jadwal libur posisi tidak memengaruhi pembayaran.", 14, NativeUi.MUTED), lp(2))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }, lp(12))
        body.addView(calc); body.addView(NativeUi.space(this, 14))

        // Per-date categories; a category with dates expands in place.
        if (claim.categories.isNotEmpty()) {
            val dates = NativeUi.card(this)
            dates.addView(header("calendar", NativeUi.accent(3).first, NativeUi.accent(3).second, "Rincian status per tanggal", "Ketuk kategori untuk melihat tanggal."))
            val list = NativeUi.column(this).apply { background = NativeUi.background(NativeUi.SURFACE, NativeUi.CARD_RADIUS, this@AllowanceActivity, NativeUi.BORDER) }
            claim.categories.forEachIndexed { i, category ->
                if (i > 0) list.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, 1))
                val detail = text(category.dates.joinToString("\n") { line ->
                    line.split(":", limit = 2).let { parts -> AllowanceClaimView.date(parts[0].trim()) + (parts.getOrNull(1)?.let { ": ${it.trim()}" } ?: "") }
                }, 14, NativeUi.MUTED).apply { visibility = View.GONE; setPadding(dp(16), 0, dp(16), dp(14)) }
                val chevron = NativeUi.icon(this, "chevron", NativeUi.MUTED, 18)
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52)
                    setPadding(dp(16), dp(12), dp(12), dp(12))
                    addView(text(category.label, 16), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(text("${category.dates.size} hari", 16, NativeUi.BLUE, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
                    addView(chevron, LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(8) })
                    if (category.dates.isEmpty()) {
                        chevron.visibility = View.INVISIBLE
                        contentDescription = "${category.label}: 0 hari"
                    } else {
                        NativeUi.interactive(this, 0)
                        contentDescription = "${category.label}: ${category.dates.size} hari, ketuk untuk melihat tanggal"
                        setOnClickListener {
                            val open = detail.visibility != View.VISIBLE
                            detail.visibility = if (open) View.VISIBLE else View.GONE
                            chevron.rotation = if (open) 90f else 0f
                            isSelected = open
                        }
                    }
                }
                list.addView(row, lp())
                list.addView(detail, lp())
            }
            dates.addView(list, lp(16))
            body.addView(dates); body.addView(NativeUi.space(this, 14))
        }

        // Account snapshot (masked by the repository).
        val bank = NativeUi.card(this)
        bank.addView(header("bank", NativeUi.GREEN, NativeUi.GREEN_TINT, "Rekening penerima", "Rekening yang digunakan saat uang saku diajukan."))
        claim.bank.fallback?.let { bank.addView(text(it, 15), lp(14)) } ?: listOf(
            "Bank" to claim.bank.bank, "Nomor rekening" to claim.bank.number, "Nama pemilik" to claim.bank.holder
        ).forEach { (label, value) ->
            bank.addView(View(this).apply { setBackgroundColor(NativeUi.BORDER) }, LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(12) })
            bank.addView(LinearLayout(this).apply {
                addView(text(label, 15, NativeUi.MUTED), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
                addView(text(value ?: "Belum tersedia", 15, NativeUi.INK, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
            }, lp(12))
        }
        body.addView(bank); body.addView(NativeUi.space(this, 14))
        body.addView(text("Perhitungan dan rekening mengikuti data saat Mentor mengajukan uang saku.", 14, NativeUi.MUTED))
        body.addView(NativeUi.space(this, 14))
    }
}
