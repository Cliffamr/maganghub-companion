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

/** Reference layout with synthetic modules, never the user's placement curriculum. */
class CurriculumReferenceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun fixture() = CurriculumSnapshot(
        listOf(AttendancePeriod("2028-01-31", "2028-02-28"), AttendancePeriod("2028-02-29", "2028-03-28")), 0,
        listOf(
            CurriculumMaterial("Pengenalan layanan dan perangkat untuk pengujian tampilan", "Teori", "Bulan ke-1", "1–5 hari", "Deskripsi fixture teori yang tetap terbaca lengkap."),
            CurriculumMaterial("Pencatatan layanan, inventaris dan dokumentasi untuk pengujian", "Praktik", "Bulan ke-1", "19–25 hari", "Deskripsi fixture praktik yang tetap terbaca lengkap.")
        ), "Fokus fixture", "READY", AppState(context).sessionVersion, true)

    @Test fun modulesExposeSeparateTypeAndReadableMetadataBesideCompactPeriodActions() {
        ActivityScenario.launch(CurriculumActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { it.renderCurriculum(fixture()) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val all = views(activity.window.decorView)
                val labels = all.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("2 materi"))
                assertTrue("Theory is a distinct text label, not color alone", labels.contains("Teori"))
                assertTrue("Practice is a distinct text label, not color alone", labels.contains("Praktik"))
                for (material in fixture().materials) {
                    assertTrue(labels.contains(material.subject))
                    assertTrue(labels.contains(material.description))
                    assertTrue(labels.any { it.contains(material.monthLabel) && it.contains(material.durationLabel) })
                }
                for (label in listOf("Periode sebelumnya", "Periode berikutnya")) {
                    val target = all.single { it.contentDescription?.toString() == label }
                    assertTrue("Period action stays compact", target.width <= NativeUi.dp(activity, 56))
                    assertTrue(target.width >= NativeUi.dp(activity, 48) && target.height >= NativeUi.dp(activity, 48))
                }
                val range = all.filterIsInstance<TextView>().single { it.text.contains("2028-01-31") && it.text.contains("2028-02-28") }
                assertNull(range.ellipsize)
                assertTrue(range.maxLines > 1)
                assertFalse(all.any { it is EditText || it is WebView })
                activity.renderCurriculum(fixture().copy(materials = emptyList(), state = "NOT_AVAILABLE", focus = ""))
                val empty = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(empty.contains("Kurikulum belum tersedia untuk periode ini."))
                assertFalse(empty.contains("Teori") || empty.contains("Praktik") || empty.contains("2 materi"))
            }
        }
    }
}
