package dev.kalane.maganghub

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

/** The estimate on the Uang Saku page: one number, how it came about, and what lowers it. */
internal object AllowanceSimulationView {
    private fun rupiah(amount: Long) = AllowanceSimulationPolicy.rupiah(amount)

    fun section(context: Context, onExplain: () -> Unit): View =
        ScheduleViews.section(context, "Simulasi uang saku", "Cara hitung", "allowance-explain", onExplain).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = 0
        }

    /** [monthly] null asks for the amount first; the day counts are already useful without it. */
    fun card(context: Context, basis: AllowanceBasis, monthly: Long?, source: String, periodEnd: String, onAmount: () -> Unit): LinearLayout {
        val estimate = monthly?.let { AllowanceSimulationPolicy.estimate(basis, it) }
        return ScheduleViews.card(context, 0).apply {
            clipToOutline = true
            addView(NativeUi.column(context).apply {
                setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
                addView(NativeUi.text(context, if (estimate == null) "Hari kerja dibayar" else "Perkiraan diterima", 14, NativeUi.MUTED))
                addView(NativeUi.text(context, estimate?.let { rupiah(it.estimate) } ?: "${basis.payable} dari ${basis.total} hari",
                    if (ScheduleViews.compact(context)) 22 else 30, NativeUi.INK, true).apply { tag = "allowance-estimate" }, gap(context, 4))
                val days = if (estimate == null) "" else "${basis.payable} dari ${basis.total} hari kerja dibayar. "
                addView(NativeUi.text(context, days + condition(basis), 14, NativeUi.MUTED), gap(context, 4))
                if (estimate == null) {
                    addView(NativeUi.text(context, "Isi besaran uang saku kota penempatan Anda untuk melihat perkiraan rupiahnya.", 15), gap(context, 12))
                    addView(NativeUi.button(context, "Isi besaran uang saku") { onAmount() }.apply { tag = "allowance-amount" }, gap(context, 12))
                }
            })
            if (estimate != null) {
                line(this)
                addView(amountRow(context, estimate.monthly, source, onAmount))
                line(this)
                addView(group(context).apply {
                    addView(pair(context, "Per hari kerja", rupiah(estimate.perDay)))
                    if (!basis.submitted) addView(pair(context, "Sudah disetujui, ${basis.paid} hari", rupiah(estimate.settled)), gap(context, 12))
                })
            }
            line(this)
            addView(group(context).apply {
                addView(NativeUi.text(context, "Potongan", 15, NativeUi.INK, true))
                if (basis.cuts.isEmpty()) addView(NativeUi.text(context, "Tidak ada potongan sejauh ini.", 15, NativeUi.MUTED), gap(context, 8))
                else if (estimate == null) basis.cuts.forEach { addView(pair(context, it.reason, "${it.days} hari", NativeUi.DANGER), gap(context, 12)) }
                else estimate.cuts.forEach { (cut, amount) ->
                    addView(pair(context, "${cut.reason}, ${cut.days} hari", "−${rupiah(amount)}", NativeUi.DANGER), gap(context, 12))
                }
            })
            line(this)
            addView(group(context).apply {
                addView(pair(context, "Iuran BPJS", "Dibayar Kemnaker"))
                addView(pair(context, "Pajak (PPh 21)", if (AllowanceSimulationPolicy.taxCovered(periodEnd)) "Ditanggung jika cair 2026" else "Belum dihitung"), gap(context, 12))
            })
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
    }

    /** What has to happen for the estimate to come true. */
    fun condition(basis: AllowanceBasis): String {
        if (basis.submitted) return "Menurut pengajuan Mentor."
        val parts = listOfNotNull(
            basis.waiting.takeIf { it > 0 }?.let { "$it hari yang menunggu disetujui Mentor" },
            basis.remaining.takeIf { it > 0 }?.let { "$it hari kerja tersisa dihadiri" })
        return if (parts.isEmpty()) "Semua hari di periode ini sudah diputuskan." else "Berlaku jika ${parts.joinToString(" dan ")}."
    }

    private fun amountRow(context: Context, monthly: Long, source: String, onAmount: () -> Unit): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(context, 56)
        setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
        addView(NativeUi.column(context).apply {
            addView(pair(context, "Besaran penuh", rupiah(monthly)))
            addView(NativeUi.text(context, source, 13, NativeUi.MUTED), gap(context, 4))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(NativeUi.icon(context, "chevron", NativeUi.MUTED), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply { leftMargin = dp(context, 12) })
        contentDescription = "Besaran penuh ${rupiah(monthly)}. $source. Ketuk untuk mengubah"
        tag = "allowance-amount"
        NativeUi.interactive(this, 0, Button::class.java.name)
        stateListAnimator = null
        setOnClickListener { onAmount() }
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }

    /** Label and value on one line, or stacked when large text needs the width. */
    private fun pair(context: Context, label: String, value: String, color: Int = NativeUi.INK): View = LinearLayout(context).apply {
        val stacked = ScheduleViews.compact(context)
        orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        addView(NativeUi.text(context, label, 15, NativeUi.MUTED), if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        addView(NativeUi.text(context, value, 15, color, true).apply { if (!stacked) gravity = Gravity.END },
            LinearLayout.LayoutParams(-2, -2).apply { if (stacked) topMargin = dp(context, 2) else leftMargin = dp(context, 12) })
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }

    private fun group(context: Context) = NativeUi.column(context).apply {
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }
    private fun line(parent: LinearLayout) = parent.addView(View(parent.context).apply { setBackgroundColor(NativeUi.BORDER) },
        LinearLayout.LayoutParams(-1, dp(parent.context, 1).coerceAtLeast(1)))
    private fun gap(context: Context, top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, top) }
    private fun dp(context: Context, value: Int) = NativeUi.dp(context, value)
}
