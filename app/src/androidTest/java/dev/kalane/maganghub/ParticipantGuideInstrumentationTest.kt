package dev.kalane.maganghub

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import android.widget.EditText
import android.widget.Button
import android.widget.ImageView
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Offline native guide: no live login, provider API, business mutation or test data in production. */
@RunWith(AndroidJUnit4::class)
class ParticipantGuideInstrumentationTest {
    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantGuideActivity") }
        catch (_: ClassNotFoundException) { fail("Layar Panduan Peserta native belum tersedia"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }

    @Test fun guideRendersPublishedParticipantTextOfflineWithoutWebViewOrLogin() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { activity ->
                val views = views(activity.window.decorView)
                val labels = views.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("Panduan Peserta" in labels)
                assertTrue(labels.any { it.contains("Monev membantu Peserta menjalani kegiatan magang sehari-hari") })
                assertTrue("Daftar topik" in labels)
                assertTrue("Lihat panduan lengkap" in labels)
                assertTrue("Unduh PDF" in labels)
                assertFalse(views.any { it is WebView })
                assertFalse(labels.any { it == "Login resmi" || it == "Mentor" || it == "Operator" || it == "Supervisi" || it == "PPK" })
            }
        }
    }

    @Test fun searchHighlightBackPreviousNextFullGuideZoomAndPdfAreNative() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { activity ->
                fun labels() = views(activity.window.decorView).filterIsInstance<TextView>()
                fun click(text: String) = assertTrue(labels().first { it.text.toString() == text }.performClick())
                val search = labels().filterIsInstance<EditText>().single()
                search.setText("snackbar biru")
                assertTrue(labels().any { it.text.toString().contains("hasil pencarian") })
                assertTrue(labels().any { (it.text as? Spanned)?.getSpans(0, it.text.length, BackgroundColorSpan::class.java)?.isNotEmpty() == true })
                labels().filterIsInstance<Button>().first { it.text.startsWith("Buka topik:") }.performClick()
                assertTrue(labels().any { it.text.toString() == "Kembali ke hasil pencarian" })
                assertTrue(views(activity.window.decorView).any { it is ImageView })
                click("Kembali ke hasil pencarian")
                assertTrue(labels().any { it.text.toString().contains("hasil pencarian") })
                search.setText("")
                click("Berikutnya"); click("Sebelumnya")
                click("Lihat panduan lengkap")
                assertTrue(labels().any { it.text.toString() == "Membaca pengumuman" })
                assertTrue(labels().any { it.text.toString().contains("Membuka panduan sesuai peran") })
                search.setText("kata-tidak-ada-di-panduan")
                assertTrue(labels().any { it.text.toString().contains("Tidak ada topik yang cocok") })
                search.setText("")
                activity.javaClass.getDeclaredMethod("showImage", String::class.java, String::class.java).apply { isAccessible = true }
                    .invoke(activity, "Beranda Peserta", "../../public/user-manual/assets/participant-home.png")
            }
            val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val zoom = androidx.test.uiautomator.By.text("Perbesar")
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(zoom), 3000))
            device.findObject(zoom).click()
            device.findObject(androidx.test.uiautomator.By.text("Perkecil")).click()
            val close = androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Tutup", java.util.regex.Pattern.CASE_INSENSITIVE))
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(close), 3000))
            device.findObject(close).click()
            scenario.onActivity { activity ->
                activity.javaClass.getDeclaredMethod("showPdf").apply { isAccessible = true }.invoke(activity)
                val dialog = activity.javaClass.getDeclaredField("pdfDialog").apply { isAccessible = true }.get(activity) as AlertDialog
                val labels = views(dialog.window!!.decorView).filterIsInstance<TextView>()
                assertTrue(labels.any { it.text.toString().startsWith("Halaman 1 dari ") })
                labels.first { it.text.toString() == "Halaman berikutnya" }.performClick()
                assertTrue(labels.any { it.text.toString().startsWith("Halaman 2 dari ") })
                assertFalse(views(dialog.window!!.decorView).any { it is WebView })
                dialog.dismiss()
                val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                val context: Context = ApplicationProvider.getApplicationContext()
                java.io.File(context.getExternalFilesDir(null), "participant-guide.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
    }

    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
