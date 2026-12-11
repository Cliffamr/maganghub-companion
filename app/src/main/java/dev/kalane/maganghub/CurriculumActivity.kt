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
        body.addView(NativeUi.periodSelector(this, snapshot.selectedIndex, snapshot.periods.size, selected.start, selected.end) { index ->
            if (index in snapshot.periods.indices) { period = "${index + 1}"; reload() }
        })
        body.addView(NativeUi.space(this, 16))
        if (!snapshot.clockKnown) message("Waktu server belum tersedia; periode pertama dipilih jika periode belum ditentukan.")
        when (snapshot.state) {
            "NOT_AVAILABLE" -> message("Kurikulum belum tersedia untuk periode ini.")
            "EMPTY" -> message("Belum ada materi untuk periode ini. Materi muncul ketika tersedia di MagangHub.")
            else -> {
                message("${snapshot.materials.size} materi")
                body.addView(NativeUi.space(this, 10))
                snapshot.materials.forEach { item ->
                    val module = card(item.subject)
                    module.addView(NativeUi.space(this, 10))
                    module.addView(NativeUi.text(this, item.typeLabel, 13, NativeUi.BLUE, true).apply {
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        background = NativeUi.background(NativeUi.BLUE_TINT, 8, this@CurriculumActivity)
                    }, android.widget.LinearLayout.LayoutParams(-2, -2))
                    module.addView(NativeUi.space(this, 8))
                    module.addView(NativeUi.text(this, "${item.monthLabel} · ${item.durationLabel}", 14, NativeUi.MUTED))
                    if (item.description.isNotEmpty()) {
                        module.addView(NativeUi.space(this, 12))
                        module.addView(NativeUi.text(this, item.description, 15))
                    }
                }
            }
        }
        if (snapshot.state != "NOT_AVAILABLE") card("Fokus Pembelajaran · Opsional", snapshot.focus.ifEmpty { "Belum ada fokus pembelajaran untuk periode ini." })
    }
}
