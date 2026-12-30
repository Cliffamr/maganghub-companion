package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic accounts and counts only; no request leaves the device because no session is stored. */
@RunWith(AndroidJUnit4::class)
class AllowanceSimulationInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val basis = AllowanceBasis(20, 7, 2, 10, listOf(AllowanceCut("Tidak diisi", 1)))
    private val snapshot = AllowanceSnapshot("participant-fixture", 0L, listOf(AllowancePeriod("2026-11-16", "2026-12-15")), 0,
        "Kesiapan sintetis", emptyList(), false, basis = basis)

    @Before fun reset() { SessionVault(context).clear(); AllowanceAmountStore(context).clear() }
    @After fun clean() { AllowanceAmountStore(context).clear() }

    @Test fun knownCityShowsEstimateCutsAndWhoPaysTheRest() = open { scenario ->
        scenario.onActivity { activity ->
            activity.renderAllowance(snapshot.copy(city = AllowanceCity("Kota Contoh", 4_000_000)))
            val shown = texts(activity.window.decorView)
            for (expected in listOf("Simulasi uang saku", "Rp3.800.000", "Rp4.000.000", "Kota Contoh, Kepmenaker 252/2026", "Rp200.000",
                "Sudah disetujui, 7 hari", "Rp1.400.000", "Tidak diisi, 1 hari", "−Rp200.000", "Dibayar Kemnaker", "Ditanggung jika cair 2026")) {
                assertTrue("$expected missing in $shown", expected in shown)
            }
            assertTrue(shown.any { it.contains("bukan angka resmi") })
        }
    }

    @Test fun unknownCityAsksForTheAmountAndKeepsItForThatAccountOnly() = open { scenario ->
        scenario.onActivity { activity ->
            activity.renderAllowance(snapshot)
            val before = texts(activity.window.decorView)
            assertTrue("19 dari 20 hari" in before)
            assertFalse("No amount may be guessed", before.any { it.contains("Rp") })
            tagged(activity.window.decorView, "allowance-amount").performClick()
        }
        settle()
        scenario.onActivity { activity ->
            val dialog = dialog(activity)!!
            val field = tagged(dialog.window!!.decorView, "allowance-amount-field") as EditText
            field.setText("37")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            assertTrue("A refused amount keeps the dialog open", dialog.isShowing)
            assertNotNull(field.error)
            assertNull(AllowanceAmountStore(context).amount("participant-fixture"))
            field.setText("4.000.000")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            assertFalse(dialog.isShowing)
            val shown = texts(activity.window.decorView)
            assertTrue("Rp3.800.000" in shown); assertTrue("Besaran yang Anda isi" in shown)
            // Another participant on the same phone starts empty.
            activity.renderAllowance(snapshot.copy(participantId = "participant-other"))
            assertFalse(texts(activity.window.decorView).any { it.contains("Rp") })
        }
    }

    @Test fun unknownWorkingDaysShowNoNumber() = open { scenario ->
        scenario.onActivity { activity ->
            activity.renderAllowance(snapshot.copy(basis = null, basisNote = "Hari kerja belum dapat dipastikan"))
            val shown = texts(activity.window.decorView)
            assertTrue("Hari kerja belum dapat dipastikan" in shown)
            assertFalse(shown.any { it.contains("Rp") })
            tagged(activity.window.decorView, "allowance-explain").performClick()
            assertTrue(dialog(activity)!!.isShowing)
        }
    }

    private fun open(check: (ActivityScenario<AllowanceActivity>) -> Unit) {
        ActivityScenario.launch(AllowanceActivity::class.java).use { scenario -> settle(); check(scenario) }
    }
    private fun settle() { InstrumentationRegistry.getInstrumentation().waitForIdleSync(); Thread.sleep(300); InstrumentationRegistry.getInstrumentation().waitForIdleSync() }
    private fun dialog(activity: AllowanceActivity) = AllowanceActivity::class.java.getDeclaredField("amountDialog").apply { isAccessible = true }.get(activity) as AlertDialog?
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun texts(view: View) = views(view).filterIsInstance<TextView>().map { it.text.toString() }
    private fun tagged(view: View, tag: String) = views(view).first { it.tag == tag }
}
