package dev.kalane.maganghub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResignationInstrumentationTest {
    private fun type(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.ResignationActivity") }
        catch (_: ClassNotFoundException) { fail("Form pengunduran diri native belum diimplementasikan"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun snapshot(status: String? = null) = JSONObject("""{"session_version":0,"profile":{"id":"fixture","user_type":"peserta","internship_start_date":"2026-01-01","internship_end_date":"2027-01-01","participant_status":{"active_internship":true}},"home":{"date":"2026-12-10","has_attendance":false},"today":"2026-12-10","minimum_date":"2026-12-10","current":null}""").apply {
        if (status != null) put("current", JSONObject().put("id", "fixture-resignation").put("status", status)
            .put("category", "HEALTH_ISSUE").put("reason", "Alasan pengunduran diri fixture.")
            .put("effective_date", "2026-12-12").put("submitted_at", "2026-12-09T08:00:00Z")
            .put("cancellation", JSONObject().put("status", "PENDING").put("reason", "Alasan mentor fixture").put("requested_at", "2026-12-10")))
    }
    private fun render(activity: Activity, data: JSONObject) {
        activity.javaClass.getDeclaredMethod("renderResignation", JSONObject::class.java).apply { isAccessible = true }.invoke(activity, data)
    }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun labels(a: Activity) = views(a.window.decorView).filterIsInstance<TextView>()
    private fun launch() = ActivityScenario.launch(type())

    @Test fun ownSummaryAndCancellationStayReadOnlyWithoutWebView() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        launch().use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                render(a, snapshot("SUBMITTED"))
                val text = labels(a).joinToString("\n") { it.text }
                assertTrue(text.contains("Alasan pengunduran diri fixture."))
                assertTrue(text.contains("Alasan mentor fixture"))
                assertTrue(text.contains("2026-12-12"))
                assertTrue(text.contains("Lihat Surat Pengunduran Diri"))
                assertFalse(views(a.window.decorView).any { it is WebView || it is EditText })
                assertFalse(labels(a).any { it.text == "Ajukan pembatalan" || it.text == "Setujui" || it.text == "Tolak" })
            }
        }
    }
    @Test fun formUsesNativeEditorsAndSystemDocumentPickerWithoutStoragePermission() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(android.content.IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*"); addCategory(Intent.CATEGORY_OPENABLE) }, null, true)
        try {
            launch().use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    render(a, snapshot())
                    labels(a).first { it.text == "Ajukan Pengunduran Diri" }.performClick()
                    assertEquals(2, views(a.window.decorView).filterIsInstance<EditText>().size)
                    assertFalse(views(a.window.decorView).any { it is WebView })
                    labels(a).first { it.text == "Pilih surat bertanda tangan" }.performClick()
                    assertEquals(1, monitor.hits)
                    labels(a).first { it.text == "Batal form" }.performClick()
                    assertFalse(views(a.window.decorView).any { it is EditText })
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }
    @Test fun accountChangeDiscardsPreviousNativeDraftAndDocumentSelection() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        launch().use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                render(a, snapshot())
                labels(a).first { it.text == "Ajukan Pengunduran Diri" }.performClick()
                views(a.window.decorView).filterIsInstance<EditText>().first().setText("ALASAN_AKUN_SEBELUMNYA")
                a.javaClass.getDeclaredMethod("captureDraft").apply { isAccessible = true }.invoke(a)
                val nextAccount = snapshot().apply { getJSONObject("profile").put("id", "fixture-other") }
                render(a, nextAccount)
                assertFalse(views(a.window.decorView).any { it is EditText })
                labels(a).first { it.text == "Ajukan Pengunduran Diri" }.performClick()
                assertFalse(views(a.window.decorView).filterIsInstance<EditText>().any { it.text.toString().contains("ALASAN_AKUN_SEBELUMNYA") })
            }
        }
    }
    @Test fun explicitHighStakesDialogRequiresFinalButtonAndCancelDoesNotDispatch() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        launch().use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                render(a, snapshot())
                labels(a).first { it.text == "Ajukan Pengunduran Diri" }.performClick()
                val edits = views(a.window.decorView).filterIsInstance<EditText>()
                edits[0].setText("Alasan pengunduran diri fixture untuk dialog.")
                edits[1].setText("2026-12-12")
                views(a.window.decorView).filterIsInstance<android.widget.Spinner>().single().setSelection(7)
                fun field(name: String, value: Any) { a.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(a, value) }
                field("document", android.net.Uri.parse("content://fixture.invalid/letter.pdf"))
                field("letterMime", "application/pdf"); field("letterName", "fixture-letter.pdf"); field("letterSize", 12L)
                labels(a).first { it.text == "Kirim Pengajuan" }.performClick()
                val dialog = a.javaClass.getDeclaredField("confirmation").apply { isAccessible = true }.get(a) as AlertDialog
                assertTrue(dialog.isShowing)
                val text = views(dialog.window!!.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
                assertTrue(text.contains("Yakin ingin mengundurkan diri?"))
                assertTrue(text.contains("mengikuti batch berikutnya"))
                assertEquals("Ya, Kirim Pengajuan", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
                assertFalse(a.javaClass.getDeclaredField("attempted").apply { isAccessible = true }.getBoolean(a))
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                assertFalse(a.javaClass.getDeclaredField("attempted").apply { isAccessible = true }.getBoolean(a))
            }
        }
    }
    @Test fun recreationKeepsUncertainAttemptLockedWithoutSendingOrAuth() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        launch().use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a -> a.javaClass.getDeclaredField("attempted").apply { isAccessible = true }.setBoolean(a, true) }
            repeat(2) {
                scenario.recreate()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(a.javaClass.getDeclaredField("attempted").apply { isAccessible = true }.getBoolean(a))
                    render(a, snapshot())
                    assertFalse(labels(a).any { it.text == "Ajukan Pengunduran Diri" || it.text == "Kirim Pengajuan" })
                }
            }
        }
    }
    @Test fun unauthenticatedScreenDoesNotExposeForm() {
        SessionVault(ApplicationProvider.getApplicationContext()).clear()
        launch().use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                assertTrue(labels(a).any { it.text.contains("Login resmi diperlukan") })
                assertFalse(views(a.window.decorView).any { it is EditText || it is WebView })
            }
        }
    }
}
