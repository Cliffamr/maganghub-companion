package dev.kalane.maganghub

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Synthetic assessments only. No mentor identity or value is copied from the reference image. */
class EvaluationReferenceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun fixture(): EvaluationSnapshot {
        val periods = listOf(AttendancePeriod("2028-01-31", "2028-02-28"), AttendancePeriod("2028-02-29", "2028-03-28"))
        val report = EvaluationReport(periods[0].start, periods[0].end, "2028-01", "Selesai",
            listOf("Sangat Baik / SB", "Baik / B", "Nilai belum tersedia", "-", "Cukup / C", "Kurang / K", "Baik / B", "Sangat Baik / SB"),
            emptyList(), "Fokus pengujian", "Komentar fixture", "Diselesaikan oleh Mentor Fixture pada 28 Februari 2028 pukul 15:15 WIB")
        return EvaluationSnapshot(periods, 0, listOf(report), report, "HIDDEN", null, "", "", AppState(context).sessionVersion, "2028-02-28")
    }
    @Test fun compactPeriodSelectorKeepsFullRangeAndBothAccessibleActions() {
        ActivityScenario.launch(EvaluationActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { it.renderEvaluation(fixture()) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val all = views(activity.window.decorView)
                for (label in listOf("Periode sebelumnya", "Periode berikutnya")) {
                    val target = all.single { it.contentDescription?.toString() == label }
                    assertTrue("Period action must be compact rather than a full-width button", target.width <= NativeUi.dp(activity, 56))
                    assertTrue("Period touch target stays 48dp", target.width >= NativeUi.dp(activity, 48) && target.height >= NativeUi.dp(activity, 48))
                }
                assertFalse(all.single { it.contentDescription?.toString() == "Periode sebelumnya" }.isEnabled)
                assertTrue(all.single { it.contentDescription?.toString() == "Periode berikutnya" }.isEnabled)
                val range = all.filterIsInstance<TextView>().single { it.text.contains("2028-01-31") && it.text.contains("2028-02-28") }
                assertNull("Full period dates must wrap, never ellipsize", range.ellipsize)
                assertTrue(range.maxLines > 1)
                assertEquals(0, (0 until range.layout.lineCount).sumOf { range.layout.getEllipsisCount(it) })
            }
        }
    }
    @Test fun assessmentLabelsAndGradeValuesAreSeparateWithoutInventingMissingGrades() {
        ActivityScenario.launch(EvaluationActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.renderEvaluation(fixture())
                val all = views(activity.window.decorView)
                val labels = all.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("Penilaian Mentor"))
                assertTrue("Completion status is separate from metadata", labels.contains("Selesai"))
                EvaluationText.gradeTitles.forEach { title ->
                    assertEquals("Each indicator has one heading", 1, labels.count { it == title })
                    assertFalse("Do not repeat the indicator inside its grade", labels.any { it.startsWith("$title:") })
                }
                assertTrue(labels.contains("Nilai belum tersedia"))
                assertTrue(labels.contains("-"))
                assertTrue(labels.any { it.contains("Mentor Fixture") && it.contains("15:15 WIB") })
                assertTrue(labels.contains("Komentar fixture"))
                assertFalse(all.any { it is EditText || it is WebView })
                activity.renderEvaluation(fixture().copy(report = null))
                val empty = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertFalse(empty.contains("Selesai"))
                assertFalse(empty.any { it.contains("Mentor Fixture") || it == "Sangat Baik / SB" })
                assertTrue(empty.any { it.contains("Evaluasi belum tersedia") })
            }
        }
    }
}
