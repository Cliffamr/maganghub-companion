package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic native fixtures; no credentials, provider calls, GPS or SAF writes. */
@RunWith(AndroidJUnit4::class)
class FormUiPolishInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() { SessionVault(context).clear(); AttendanceDraftStore(context).clear(); AutoSubmitStore(context).clear() }
    @After fun cleanup() { AttendanceDraftStore.IO.submit {}.get(); AttendanceDraftStore(context).clear(); AutoSubmitStore(context).clear(); SessionVault(context).clear() }

    @Test fun attendanceLabelsPersistAndPristineHelpersStayNeutral() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                a.renderSnapshot(AttendanceSnapshot("2026-12-11", JSONObject().put("id", "form-ui-fixture").put("user_type", "peserta"), null, null, null, false, true, "", AppState(context).sessionVersion))
                val root = a.window.decorView
                for (id in listOf(AttendanceActivity.ID_ACTIVITY, AttendanceActivity.ID_LESSON, AttendanceActivity.ID_OBSTACLES)) {
                    val edit = a.findViewById<EditText>(id)
                    val label = views(root).filterIsInstance<TextView>().firstOrNull { it !is EditText && it.labelFor == id }
                    assertNotNull("Persistent visible label missing for attendance field $id", label)
                    assertEquals(View.VISIBLE, label!!.visibility)
                    val helper = root.findViewWithTag<TextView>("helper:$id")
                    assertNotEquals("Pristine field must not show an error", NativeUi.DANGER, helper.currentTextColor)
                    edit.setText("Fixture text")
                    assertEquals(View.VISIBLE, label.visibility)
                    assertTrue("Counter must remain textual", helper.text.contains("100"))
                }
            }
            screenshot("forms-attendance")
        }
    }

    @Test fun templateValidationShowsFieldErrorsAndFocusesFirstInvalidWithoutSaving() {
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a -> openTemplate(a, null) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val root = a.window.decorView
                val edits = views(root).filterIsInstance<EditText>()
                edits.forEach { edit ->
                    assertTrue("Template field needs persistent labelFor", views(root).filterIsInstance<TextView>().any { it !is EditText && it.labelFor == edit.id && it.visibility == View.VISIBLE })
                }
                AutoSubmitActivity::class.java.getDeclaredMethod("templateErrors").apply { isAccessible = true }.invoke(a)
                assertNotNull("Invalid name needs an inline textual error", edits.first().error)
                assertTrue("First invalid field should receive focus", edits.first().hasFocus())
                assertTrue("Report helper must show minimum length", views(root).filterIsInstance<TextView>().any { it.currentTextColor == NativeUi.DANGER && it.text.contains("100") })
            }
            assertTrue(AutoSubmitStore(context).templates().isEmpty())
            screenshot("forms-template-errors")
        }
    }

    @Test fun templateControlsFit320DpAtFont2WithoutGlobalConfigurationChanges() {
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a -> openTemplate(a, ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val before = a.resources.configuration.fontScale
                val config = Configuration(a.resources.configuration).apply { fontScale = 2f; screenWidthDp = 320 }
                val local = a.createConfigurationContext(config)
                val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                views(root).filterIsInstance<TextView>().forEach { text ->
                    val sp = text.textSize / a.resources.displayMetrics.scaledDensity
                    text.setTextSize(TypedValue.COMPLEX_UNIT_PX, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, local.resources.displayMetrics))
                }
                val width = NativeUi.dp(a, 320)
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(NativeUi.dp(a, 800), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, root.measuredHeight)
                val buttons = views(root).filterIsInstance<Button>().filter { it.text.toString() in listOf("Simpan template", "Simpan dan jadwalkan", "Gunakan di form presensi", "Hapus template") }
                assertEquals(4, buttons.size)
                buttons.forEach { button ->
                    assertTrue("Template actions must stack at narrow large font", button.width >= width / 2)
                    assertTrue("Button text must fit vertically", button.height >= button.layout.height + button.compoundPaddingTop + button.compoundPaddingBottom)
                }
                views(root).filterIsInstance<EditText>().forEach { edit ->
                    assertTrue("Input height must grow with text", edit.layoutParams.height < 0)
                }
                assertEquals(before, a.resources.configuration.fontScale)
            }
            screenshot("forms-template-large")
        }
    }

    private fun openTemplate(activity: AutoSubmitActivity, template: ReportTemplate?) =
        AutoSubmitActivity::class.java.getDeclaredMethod("openTemplate", ReportTemplate::class.java).apply { isAccessible = true }.invoke(activity, template)

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun screenshot(name: String) { UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand("screencap -p /sdcard/Download/$name.png") }
}
