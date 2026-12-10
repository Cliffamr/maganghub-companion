package dev.kalane.maganghub

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Native rendering fixtures only. No logged-in session, production schema, or write. */
@RunWith(AndroidJUnit4::class)
class SurveyInstrumentationTest {
    private fun type(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.SurveyActivity") }
        catch (_: ClassNotFoundException) { fail("Survei native belum diimplementasikan"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun text(a: Activity) = views(a.window.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
    private fun render(a: Activity, data: JSONObject) = a.javaClass.getDeclaredMethod("renderSurvey", JSONObject::class.java).apply { isAccessible = true }.invoke(a, data)
    private fun fixture(schema: String) = JSONObject().put("id", "synthetic-survey").put("version_id", 1).put("schema", JSONObject(schema))
    private fun launch(block: (Activity) -> Unit) {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        ActivityScenario.launch(type()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { block(it) }
        }
    }
    @Test fun nativeCommonWidgetsPagesPanelsConditionsAndValidationNoHostedFallback() = launch { a ->
        render(a, fixture("""{"title":"Survei sintetis","pages":[{"title":"Halaman satu","elements":[
          {"type":"text","name":"note","title":"Catatan","isRequired":true},
          {"type":"comment","name":"comment"},{"type":"boolean","name":"gate"},
          {"type":"text","name":"conditional","visibleIf":"{gate} = true"},
          {"type":"panel","name":"p","title":"Panel","elements":[{"type":"radiogroup","name":"r","choices":["a","b"]},
          {"type":"dropdown","name":"d","choices":["a","b"]},{"type":"checkbox","name":"c","choices":["x","y"]},
          {"type":"rating","name":"rating"}]}]}]}"""))
        val all = views(a.window.decorView)
        assertFalse(all.any { it is WebView })
        assertTrue(text(a).contains("Halaman satu")); assertTrue(text(a).contains("Panel"))
        assertTrue(all.any { it is EditText }); assertTrue(all.any { it is RadioGroup }); assertTrue(all.any { it is Spinner }); assertTrue(all.any { it is CheckBox })
        assertEquals(View.GONE, all.first { it.tag == "question:conditional" }.visibility)
        val gate = all.first { it.tag == "answer:gate:true" } as RadioButton
        gate.performClick()
        assertEquals(View.VISIBLE, all.first { it.tag == "question:conditional" }.visibility)
        all.filterIsInstance<Button>().first { it.text == "Kirim jawaban" }.performClick()
        assertTrue(text(a).contains("Catatan wajib diisi"))
    }
    @Test fun availableFormRetainsNativeBatchSelectionAfterDetailReplacesList() = launch { a ->
        val rows = listOf(JSONObject("""{"id":"wait","state":"NOT_OPEN"}"""), JSONObject("""{"id":"done","state":"COMPLETED"}"""))
        a.javaClass.getDeclaredMethod("renderList", List::class.java).apply { isAccessible = true }.invoke(a, rows)
        render(a, fixture("""{"elements":[{"type":"text","name":"note"}]}"""))
        assertTrue("Detail must retain batch selection", views(a.window.decorView).filterIsInstance<Button>().any { it.text == "Pilih batch survei" })
    }
    @Test fun anyUnsupportedRuleBlocksWholeNativeFormWithoutPartialEditors() = launch { a ->
        render(a, fixture("""{"elements":[{"type":"text","name":"safe"},{"type":"matrix","name":"unknown","visible":false}]}"""))
        assertTrue(text(a).contains("belum didukung native"))
        assertFalse(views(a.window.decorView).any { it is EditText || it is WebView })
        assertFalse(views(a.window.decorView).filterIsInstance<Button>().any { it.text == "Kirim jawaban" })
    }
    @Test fun completedAndNotOpenNeverRenderFormAndUnknownStateIsLabelled() = launch { a ->
        val list = JSONArray("""[{"id":"waiting","schedule_label":" Nanti ","is_current":true,"state":"NOT_OPEN","opens_at":"2027-01-01T00:00:00Z"},{"id":"done","state":"COMPLETED"},{"id":"unknown","state":"NEW_STATE"}]""")
        a.javaClass.getDeclaredMethod("renderList", List::class.java).apply { isAccessible = true }
            .invoke(a, (0 until list.length()).map { list.getJSONObject(it) })
        assertTrue(text(a).contains("belum dibuka"))
        assertTrue(text(a).contains("Januari"))
        val spinner = views(a.window.decorView).filterIsInstance<Spinner>().single()
        spinner.setSelection(1)
        spinner.onItemSelectedListener!!.onItemSelected(spinner, null, 1, 1)
        assertTrue(text(a).contains("Jawaban tidak dapat diubah"))
        assertFalse(views(a.window.decorView).any { it is EditText || it is WebView })
        spinner.setSelection(2)
        spinner.onItemSelectedListener!!.onItemSelected(spinner, null, 2, 2)
        assertTrue(text(a).contains("belum dikenali"))
    }
}
