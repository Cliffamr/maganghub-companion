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
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.text("Pilih template tersimpan")), 5000))
            scenario.onActivity { activity -> findSpinner(activity.window.decorView)!!.setSelection(1) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(findText(activity.window.decorView, template.activity))
                assertNotNull(findText(activity.window.decorView, template.lesson))
                assertNotNull(findText(activity.window.decorView, template.obstacles))
            }
        }
    }

    private fun findSpinner(view: View): android.widget.Spinner? {
        if (view is android.widget.Spinner) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findSpinner(view.getChildAt(i))?.let { return it }
        return null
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
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                val expectedLabels = listOf(
                    "Kegiatan & Kirim Otomatis",
                    "Template laporan",
                    "Nama template",
                    "Uraian aktivitas",
                    "Pembelajaran yang diperoleh",
                    "Kendala yang dialami",
                    "Simpan template",
                    "Edit template",
                    "Hapus template",
                    "Gunakan di form presensi",
                    "Jadwalkan 23.00 Hari Ini"
                )
                expectedLabels.forEach { label ->
                    assertNotNull("Missing native UI label: $label", findText(root, label))
                }
                org.junit.Assert.assertFalse("Auto-submit screen must be native", containsNoWebView(root))
                UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                    .executeShellCommand("screencap -p /sdcard/Download/native-auto-submit.png")
            }
        }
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
