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
        message("Periode $period dari ${snapshot.periods.size}: ${selected.start} — ${selected.end}")
        if (snapshot.today.isEmpty()) message("Waktu server belum tersedia; periode pertama dipilih jika periode belum ditentukan.")
        listOf(-1 to "Periode sebelumnya", 1 to "Periode berikutnya").forEach { (delta, label) ->
            body.addView(NativeUi.button(this, label, false) {
                repository?.let { source -> loadData({ source.select(snapshot, snapshot.selectedIndex + delta) }, ::renderEvaluation); message("Memuat evaluasi...") }
            }.apply { contentDescription = label; isEnabled = snapshot.selectedIndex + delta in snapshot.periods.indices })
        }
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
        card("Penilaian Mentor", report.statusLabel + if (report.completion.isEmpty()) "" else "\n${report.completion}")
        report.gradeLabels.forEachIndexed { i, value -> card(EvaluationText.gradeTitles[i], "${EvaluationText.gradeTitles[i]}: $value") }
        val curriculum = card("Capaian Kurikulum")
        if (report.curriculum.isEmpty()) curriculum.addView(NativeUi.text(this, "Nilai belum tersedia"))
        report.curriculum.forEach { curriculum.addView(NativeUi.text(this, "${it.subject}: ${it.gradeLabel}")) }
        if (report.focus.isNotEmpty()) card("Fokus Pembelajaran", report.focus)
        card("Komentar Mentor", report.feedback)
    }
}
