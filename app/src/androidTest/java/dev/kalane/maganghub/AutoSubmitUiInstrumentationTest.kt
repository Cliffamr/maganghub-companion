package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoSubmitUiInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @org.junit.Before fun isolateLocalState() {
        SessionVault(context).clear()
        AutoSubmitStore(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @org.junit.After fun clearLocalState() { AutoSubmitStore(context).clear(); SessionVault(context).clear() }

    @Test fun savedActivityTemplateLoadsIntoNativeFieldsWithoutAccountNetwork() {
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Kegiatan fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
        AutoSubmitStore(context).save(template)
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            var listed = false
            while (!listed && android.os.SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { activity -> listed = find(activity.window.decorView) { it.text.startsWith(template.name) } != null }
                if (!listed) Thread.sleep(50)
            }
            assertTrue("Saved template is listed", listed)
            scenario.onActivity { activity -> find(activity.window.decorView) { it.text.startsWith(template.name) }!!.performClick() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(findText(activity.window.decorView, template.activity))
                assertNotNull(findText(activity.window.decorView, template.lesson))
                assertNotNull(findText(activity.window.decorView, template.obstacles))
            }
        }
    }

    @Test
    fun missingAutoSubmitActivity() {
        val activityClass = Class.forName("dev.kalane.maganghub.AutoSubmitActivity")
        val intent = Intent(context, activityClass)
        assertTrue(intent.component?.className == "dev.kalane.maganghub.AutoSubmitActivity")
    }

    @Test
    fun autoSubmitActivityShowsNativeTemplateAndScheduleLabels() {
        val activityClass = Class.forName("dev.kalane.maganghub.AutoSubmitActivity")
        val intent = Intent(context, activityClass)

        ActivityScenario.launch<Activity>(intent).use { scenario ->
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun shown(activity: Activity, labels: List<String>) = labels.forEach { label ->
                assertTrue("Missing native UI label: $label", findText(activity.window.decorView, label)?.isShown == true)
            }
            fun hidden(activity: Activity, labels: List<String>) = labels.forEach { label ->
                assertFalse("Not relevant on this page: $label", findText(activity.window.decorView, label)?.isShown == true)
            }
            val list = listOf("Kegiatan & Kirim Otomatis", "Jadwal kirim", "Tambah jadwal", "Template saya", "Buat template", "Pengaturan lain")
            val editor = listOf("Template baru", "Nama template", "Uraian aktivitas", "Pembelajaran yang diperoleh", "Kendala yang dialami",
                "Simpan template", "Simpan dan jadwalkan")
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                shown(activity, list)
                hidden(activity, editor + listOf("Ekspor template", "Impor template"))
                assertFalse("Auto-submit screen must be native", containsNoWebView(activity.window.decorView))
            }
            device.executeShellCommand("screencap -p /sdcard/Download/native-auto-submit.png")
            scenario.onActivity { activity ->
                findText(activity.window.decorView, "Pengaturan lain")!!.performClick()
                shown(activity, listOf("Jam kirim bawaan: 23.00", "Ekspor template", "Impor template"))
                findText(activity.window.decorView, "Buat template")!!.performClick()
                shown(activity, editor)
                hidden(activity, list + listOf("Hapus template", "Gunakan di form presensi", "Hapus jadwal", "Isi dari template"))
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            device.executeShellCommand("screencap -p /sdcard/Download/native-auto-submit-editor.png")
        }
    }

    @Test fun backReturnsToTheListAndAsksBeforeDroppingText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        fun by(text: String) = androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile(text, java.util.regex.Pattern.CASE_INSENSITIVE))
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            fun open() = scenario.onActivity { a -> findText(a.window.decorView, "Buat template")!!.performClick() }
            fun back() = scenario.onActivity { a -> a.window.decorView.findViewWithTag<View>("editor-back").performClick() }
            fun onList(): Boolean { var value = false; scenario.onActivity { a -> value = findText(a.window.decorView, "Tambah jadwal")!!.isShown }; return value }
            open(); back()
            assertTrue("An empty editor closes at once", onList())
            open()
            scenario.onActivity { a -> name(a).setText("Belum disimpan") }
            back()
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(by("Perubahan belum disimpan")), 5000))
            device.findObject(by("Tetap di sini")).click()
            instrumentation.waitForIdleSync()
            assertFalse(onList())
            scenario.onActivity { a -> org.junit.Assert.assertEquals("Belum disimpan", name(a).text.toString()) }
            @Suppress("DEPRECATION")
            scenario.onActivity { a -> a.onBackPressed() }
            assertTrue("System back asks as well", device.wait(androidx.test.uiautomator.Until.hasObject(by("Buang perubahan")), 5000))
            device.findObject(by("Buang perubahan")).click()
            instrumentation.waitForIdleSync()
            assertTrue(onList())
            open()
            scenario.onActivity { a -> org.junit.Assert.assertEquals("Dropped text does not come back", "", name(a).text.toString()) }
        }
        assertTrue(AutoSubmitStore(context).templates().isEmpty())
    }

    private fun name(activity: AutoSubmitActivity) =
        AutoSubmitActivity::class.java.getDeclaredField("nameText").apply { isAccessible = true }.get(activity) as TextView

    private fun find(view: View, match: (TextView) -> Boolean): TextView? {
        if (view is TextView && match(view)) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) find(view.getChildAt(index), match)?.let { return it }
        return null
    }

    private fun findText(view: View, expected: String): TextView? {
        if (view is TextView && view.text.toString() == expected) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findText(view.getChildAt(index), expected)?.let { return it }
            }
        }
        return null
    }

    private fun containsNoWebView(view: View): Boolean {
        if (view.javaClass.name == "android.webkit.WebView") return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (containsNoWebView(view.getChildAt(index))) return true
            }
        }
        return false
    }
}
