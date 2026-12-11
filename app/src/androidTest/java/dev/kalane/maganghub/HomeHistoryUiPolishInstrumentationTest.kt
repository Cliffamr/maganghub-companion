package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Offline synthetic fixtures only. No saved session, HTTP, clock override or provider writes. */
@RunWith(AndroidJUnit4::class)
class HomeHistoryUiPolishInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun reset() {
        SessionVault(context).clear()
        for (name in listOf(APP_STATE_PREFERENCES, "participant_home_policy", "participant_view_state")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
    @After fun cleanup() = reset()

    @Test fun calendarTargetsFit320dpAtNormalAndDoubleFontWithoutClippingDates() {
        for (scale in listOf(1f, 2f)) {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    configured(activity, scale) {
                        activity.javaClass.getDeclaredMethod("buildUi").apply { isAccessible = true }.invoke(activity)
                        val profile = JSONObject().put("internship_start_date", "2026-12-01")
                            .put("internship_end_date", "2026-12-31").put("off_days", JSONArray(listOf("FRIDAY")))
                        activity.renderHistorySnapshot(AttendanceHistorySnapshot(
                            listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 0, profile,
                            "2026-12-10", emptyList(), setOf("2026-12-25"), AppState(context).sessionVersion))
                        measure320(activity)
                        capture(activity, "native-history-320-font$scale-fixture.png")
                        val cells = views(activity.window.decorView).filter {
                            it.isClickable && it.contentDescription?.toString()?.matches(Regex("2026-12-\\d{2}, (Senin|Selasa|Rabu|Kamis|Jumat|Sabtu|Minggu),.*")) == true
                        }
                        assertEquals("Every date remains available", 31, cells.size)
                        for (cell in cells) {
                            val minimum = NativeUi.dp(activity, 44)
                            assertTrue("${cell.contentDescription}: target width ${cell.width} < $minimum at font $scale", cell.width >= minimum)
                            assertTrue("${cell.contentDescription}: target height ${cell.height}/${cell.measuredHeight} < $minimum at font $scale", cell.height >= minimum)
                            assertTrue("Calendar is keyboard reachable", cell.isFocusable)
                            assertEquals(Button::class.java.name, cell.createAccessibilityNodeInfo().className.toString())
                            val label = views(cell).filterIsInstance<TextView>().single()
                            assertTrue("Date glyphs must fit at font $scale", label.height >= label.layout.height + label.compoundPaddingTop + label.compoundPaddingBottom)
                            assertTrue("Date text must fit horizontally", label.paint.measureText(label.text.toString()) <= label.width - label.compoundPaddingLeft - label.compoundPaddingRight)
                        }
                        assertTrue(cells.single { it.contentDescription.toString().startsWith("2026-12-11,") }.contentDescription.toString().contains("Hari Libur"))
                        val labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                        for (label in listOf("Hadir disetujui", "Izin disetujui", "Tidak Hadir", "Kehadiran Ditolak", "Perlu Tindakan Anda", "Menunggu Tindakan Mentor", "Belum Diisi", "Hari Libur")) {
                            assertTrue("Legend retained: $label", label in labels)
                        }
                    }
                }
            }
        }
    }

    @Test fun homePrioritizesTodayAndKeepsWarningsPolicyAndSelectedNavigationReachable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                configured(activity, 2f) {
                    activity.renderProfile(JSONObject().put("id", "fixture-ui-home").put("name", "Peserta Uji").put("user_type", "peserta")
                        .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
                        .put("participant_status", JSONObject().put("active_internship", true)))
                    activity.renderParticipantHome(ParticipantHome("fixture-ui-home", "2026-12-10", true, true,
                        listOf(ParticipantWarning("fixture-ui-warning", "CONSECUTIVE_ABSENCE", "2026-12-01", "2026-12-31", 3)),
                        AppState(context).sessionVersion, hasAttendance = false, offDay = false, surveyBlocked = false,
                        revisionCount = 2, oldestRevision = "2026-12-02", pendingCount = 3))
                    measure320(activity)
                    capture(activity, "native-home-320-font2-fixture.png")
                    val all = views(activity.window.decorView)
                    val cta = activity.findViewById<TextView>(MainActivity.PRESENCE_ID)
                    val policy = all.filterIsInstance<TextView>().single { it.text.toString() == ParticipantHomePresentation.LEAVE_POLICY }
                    assertTrue("Today action must precede support policy", top(cta) < top(policy))
                    assertTrue("Today action must precede supervision notices", top(cta) < top(all.filterIsInstance<TextView>().single { it.text.toString() == "Anda sedang dalam pengawasan" }))
                    assertEquals("Unknown clock retains safe retry CTA", "Coba Lagi", cta.text.toString())
                    val greeting = all.filterIsInstance<TextView>().single { it.text.toString() == "Halo, Peserta Uji" }
                    assertEquals(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 24f, activity.resources.displayMetrics), greeting.textSize, 0.1f)
                    val selected = all.single { it.contentDescription?.toString() == "Beranda" && it.isClickable }
                    assertTrue("Current destination exposes selection", selected.isSelected)
                    assertTrue(selected.isFocusable)
                    assertEquals(Button::class.java.name, selected.createAccessibilityNodeInfo().className.toString())
                    assertEquals("Navigation wraps instead of fixed 72dp", ViewGroup.LayoutParams.WRAP_CONTENT, (selected.parent as View).layoutParams.height)
                    for (label in listOf("Tutup informasi izin", "Tutup peringatan", "Uraian aktivitas perlu diperbaiki", "Menunggu peninjauan Mentor", "Muat ulang status")) {
                        val target = all.filterIsInstance<TextView>().single { it.text.toString() == label }
                        assertTrue("Policy/action still present: $label", target.visibility == View.VISIBLE)
                    }
                    val scroll = all.filterIsInstance<ScrollView>().single()
                    assertTrue("Support policy stays inside scrollable content", views(scroll).contains(policy))
                    all.filterIsInstance<TextView>().single { it.text.toString() == "Tutup informasi izin" }.performClick()
                    assertFalse(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == ParticipantHomePresentation.LEAVE_POLICY })
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configured(activity: Activity, scale: Float, block: () -> Unit) {
        val original = Configuration(activity.resources.configuration)
        try {
            activity.resources.updateConfiguration(Configuration(original).apply { fontScale = scale; screenWidthDp = 320 }, activity.resources.displayMetrics)
            block()
        } finally {
            activity.resources.updateConfiguration(original, activity.resources.displayMetrics)
        }
    }

    private fun measure320(activity: Activity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val width = NativeUi.dp(activity, 320)
        val height = NativeUi.dp(activity, 900)
        fun force(view: View) {
            view.forceLayout()
            if (view is ViewGroup) for (index in 0 until view.childCount) force(view.getChildAt(index))
        }
        force(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
    }
    private fun capture(activity: Activity, name: String) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        val automation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.executeShellCommand("mkdir -p /sdcard/Download").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
        val file = java.io.File(activity.getExternalFilesDir(null), name)
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        automation.executeShellCommand("cp ${file.absolutePath} /sdcard/Download/$name").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
        val bytes = automation.executeShellCommand("stat -c %s /sdcard/Download/$name").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim().toLongOrNull()
        }
        assertTrue("Fixture PNG must be present", bytes != null && bytes > 0)
        bitmap.recycle()
    }
    private fun top(view: View): Int = view.top + ((view.parent as? View)?.let { top(it) } ?: 0)
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
