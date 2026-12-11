package dev.kalane.maganghub

import android.os.Bundle

internal class CurriculumActivity : ParticipantScreenActivity() {
    override val screenTitle = "Kurikulum Magang"
    private var period: String? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        period = savedInstanceState?.getString("period") ?: intent.getStringExtra("period") ?: intent.data?.getQueryParameter("period")
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("period", period); super.onSaveInstanceState(outState) }
    override fun reload() {
        loadData({ CurriculumRepository(this).load(period) }, ::renderCurriculum)
        message("Memuat kurikulum...")
    }
    fun renderCurriculum(snapshot: CurriculumSnapshot) {
        heading()
        if (snapshot.periods.isEmpty()) { message("Periode belum tersedia"); return }
        period = "${snapshot.selectedIndex + 1}"
        val selected = snapshot.periods[snapshot.selectedIndex]
        message("Periode $period dari ${snapshot.periods.size}: ${selected.start} - ${selected.end}")
        if (!snapshot.clockKnown) message("Waktu server belum tersedia; periode pertama dipilih jika periode belum ditentukan.")
        listOf(-1 to "Periode sebelumnya", 1 to "Periode berikutnya").forEach { (delta, label) ->
            body.addView(NativeUi.button(this, label, false) { period = "${snapshot.selectedIndex + delta + 1}"; reload() }.apply {
                contentDescription = label; isEnabled = snapshot.selectedIndex + delta in snapshot.periods.indices
            })
        }
        when (snapshot.state) {
            "NOT_AVAILABLE" -> message("Kurikulum belum tersedia untuk periode ini.")
            "EMPTY" -> message("Belum ada materi untuk periode ini. Materi muncul ketika tersedia di MagangHub.")
            else -> {
                message("${snapshot.materials.size} materi")
                snapshot.materials.forEach { item -> card(item.subject, "${item.typeLabel} · ${item.monthLabel} · ${item.durationLabel}" + if (item.description.isEmpty()) "" else "\n\n${item.description}") }
            }
        }
        if (snapshot.state != "NOT_AVAILABLE") card("Fokus Pembelajaran · Opsional", snapshot.focus.ifEmpty { "Belum ada fokus pembelajaran untuk periode ini." })
    }
}
