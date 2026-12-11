package dev.kalane.maganghub

import android.os.Bundle

internal class EvaluationActivity : ParticipantScreenActivity() {
    override val screenTitle = "Evaluasi Bulanan"
    private var period: String? = null
    private var repository: EvaluationRepository? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        period = savedInstanceState?.getString("period") ?: intent.getStringExtra("period") ?: intent.data?.getQueryParameter("period")
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("period", period); super.onSaveInstanceState(outState) }
    override fun reload() {
        val source = EvaluationRepository(this); repository = source
        loadData({ source.load(period) }, ::renderEvaluation)
        message("Memuat evaluasi...")
    }
    fun renderEvaluation(snapshot: EvaluationSnapshot) {
        heading()
        if (snapshot.periods.isEmpty()) { message("Periode belum tersedia"); return }
        period = "${snapshot.selectedIndex + 1}"
        val selected = snapshot.periods[snapshot.selectedIndex]
        body.addView(NativeUi.periodSelector(this, snapshot.selectedIndex, snapshot.periods.size, selected.start, selected.end) { index ->
            if (index in snapshot.periods.indices) repository?.let { source ->
                loadData({ source.select(snapshot, index) }, ::renderEvaluation); message("Memuat evaluasi...")
            }
        })
        body.addView(NativeUi.space(this, 16))
        if (snapshot.today.isEmpty()) message("Waktu server belum tersedia; periode pertama dipilih jika periode belum ditentukan.")
        if (snapshot.finalState != "HIDDEN") {
            val content = when (snapshot.finalState) {
                "ERROR" -> "Evaluasi akhir gagal dimuat. ${snapshot.finalError}"
                "EMPTY" -> "Belum dicatat\nMentor belum mencatat nilai akhir."
                else -> snapshot.finalAssessment?.let { final ->
                    "Tercatat\nPredikat untuk sertifikat: ${final.gradeLabel}" +
                        (if (final.mentor.isNotEmpty()) "\nDicatat oleh ${final.mentor}" else "\nDicatat") +
                        (if (final.recordedAt.isNotEmpty()) " pada ${final.recordedAt}" else "")
                }.orEmpty()
            }
            val panel = card("Evaluasi Akhir", content)
            if (snapshot.finalState == "ERROR") panel.addView(NativeUi.button(this, "Coba lagi evaluasi akhir", false) {
                repository?.let { source -> loadData({ source.retryFinal(snapshot) }, ::renderEvaluation); message("Memuat evaluasi akhir...") }
            })
        }
        val report = snapshot.report
        if (report == null) {
            card("Penilaian Mentor", "Evaluasi belum tersedia\nMentor belum menyelesaikan evaluasi untuk periode ini.")
            if (snapshot.reminder.isNotEmpty()) message(snapshot.reminder)
            return
        }
        val assessment = card("Penilaian Mentor")
        assessment.addView(NativeUi.space(this, 10))
        assessment.addView(NativeUi.text(this, report.statusLabel, 14,
            if (report.statusLabel == "Selesai") NativeUi.GREEN else NativeUi.MUTED, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = NativeUi.background(if (report.statusLabel == "Selesai") NativeUi.GREEN_TINT else NativeUi.PAGE, 8, this@EvaluationActivity)
        }, android.widget.LinearLayout.LayoutParams(-2, -2))
        if (report.completion.isNotEmpty()) {
            assessment.addView(NativeUi.space(this, 10))
            assessment.addView(NativeUi.text(this, report.completion, 14, NativeUi.MUTED))
        }
        report.gradeLabels.forEachIndexed { i, value ->
            val indicator = card(EvaluationText.gradeTitles[i])
            indicator.addView(NativeUi.space(this, 10))
            indicator.addView(NativeUi.text(this, value, 15, NativeUi.BLUE, true).apply {
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = NativeUi.background(NativeUi.BLUE_TINT, 8, this@EvaluationActivity)
            })
        }
        val curriculum = card("Capaian Kurikulum")
        if (report.curriculum.isEmpty()) curriculum.addView(NativeUi.text(this, "Nilai belum tersedia"))
        report.curriculum.forEach { curriculum.addView(NativeUi.text(this, "${it.subject}: ${it.gradeLabel}")) }
        if (report.focus.isNotEmpty()) card("Fokus Pembelajaran", report.focus)
        card("Komentar Mentor", report.feedback)
    }
}
