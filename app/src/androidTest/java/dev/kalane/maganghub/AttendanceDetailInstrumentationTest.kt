package dev.kalane.maganghub

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Reference rendering only. No login, API request, location fix, confirmation or submission. */
@RunWith(AndroidJUnit4::class)
class AttendanceDetailInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val activityContent = "Hari ini saya melakukan standardisasi mini PC dan AIO PC, serta standardisasi printer. Pada AIO PC, peningkatan sistem operasi ke Windows 11 belum dilakukan."
    private val lessonContent = "Saya belajar bahwa standardisasi perangkat perlu disertai pemeriksaan versi sistem operasi. Status AIO PC yang belum menggunakan Windows 11 perlu dicatat untuk tindak lanjut."
    private val obstaclesContent = "AIO PC belum ditingkatkan ke Windows 11, sehingga standardisasi pada perangkat tersebut belum sepenuhnya selesai. Peningkatan sistem operasi masih perlu ditindaklanjuti."

    @Before fun isolateAccount() { SessionVault(context).clear() }
    @After fun clearAccount() { SessionVault(context).clear() }

    private fun submitted(
        approval: String? = "SUBMITTED",
        logState: String = "COMPLETED",
        attendanceStatus: String = "PRESENT"
    ) = AttendanceSnapshot(
        date = "2026-12-10",
        profile = JSONObject().put("user_type", "peserta"),
        attendance = JSONObject().put("status", attendanceStatus).apply {
            if (approval != null) put("approval_status", approval)
        },
        log = JSONObject().put("id", "fixture-readonly-log").put("state", logState)
            .put("activity_log", activityContent).put("lesson_learned", lessonContent)
            .put("obstacles", obstaclesContent),
        home = null,
        surveyBlocked = false,
        editable = false,
        blockReason = "Laporan tanggal ini sudah dikirim. Isi ditampilkan sebagai baca-saja; perubahan hanya tersedia jika diminta revisi.",
        sessionVersion = 1L
    )

    private fun withSnapshot(snapshot: AttendanceSnapshot, screenshot: String? = null, assertion: (AttendanceActivity) -> Unit) {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { it.renderSnapshot(snapshot) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertion(it) }
            if (screenshot != null) saveScreenshot(screenshot)
        }
    }

    @Test fun submittedHeaderMatchesReferenceDateWithoutAddReportWording() {
        withSnapshot(submitted(), "native-attendance-detail.png") { activity ->
            assertEquals("10 Desember 2026", activity.findViewById<TextView>(AttendanceActivity.ID_TITLE).text.toString())
        }
    }

    @Test fun submittedDetailHasActualPendingBadgeAndStaticAttendance() {
        withSnapshot(submitted()) { activity ->
            val views = renderedViews(activity.window.decorView)
            assertTrue("Actual SUBMITTED approval must render the reference pending badge", views.any { it is TextView && it.text.toString() == "Menunggu Persetujuan" })
            assertTrue(views.any { it is TextView && it.text.toString() == "Kehadiran" })
            assertTrue(views.any { it is TextView && it.text.toString() == "Hadir" })
            assertFalse("Attendance detail must not retain a disabled dropdown", views.any { it is Spinner })
        }
    }

    @Test fun submittedParagraphsHaveExactReferenceLabelsAndNoClippedEditors() {
        withSnapshot(submitted()) { activity ->
            val views = renderedViews(activity.window.decorView)
            for ((heading, content) in listOf(
                "Uraian Aktivitas" to activityContent,
                "Pembelajaran yang Diperoleh" to lessonContent,
                "Kendala yang Dialami" to obstaclesContent
            )) {
                assertTrue("Missing static reference label: $heading", views.any { it is TextView && it !is EditText && it.text.toString() == heading })
                val paragraph = views.filterIsInstance<TextView>().firstOrNull { it !is EditText && it.text.toString() == content }
                assertNotNull("Complete static paragraph missing for $heading", paragraph)
                paragraph!!
                assertEquals("Paragraph height must grow to fit all saved text", ViewGroup.LayoutParams.WRAP_CONTENT, paragraph.layoutParams.height)
                assertTrue("Paragraph must not retain the five-line editor cap", paragraph.maxLines < 0 || paragraph.maxLines == Int.MAX_VALUE)
                assertEquals("Paragraph must not ellipsize the saved ending", null, paragraph.ellipsize)
                paragraph.layout?.let { layout ->
                    assertTrue("Paragraph last line is clipped", paragraph.height >= paragraph.totalPaddingTop + layout.getLineBottom(layout.lineCount - 1) + paragraph.totalPaddingBottom)
                }
            }
            assertFalse("Read-only is static text, not disabled EditText", views.any { it is EditText })
            assertFalse("Detail remains native", views.any { it is WebView })
        }
    }

    @Test fun submittedDetailHasNoGpsHelpersConfirmationOrSendControls() {
        withSnapshot(submitted()) { activity ->
            val views = renderedViews(activity.window.decorView)
            assertFalse("Read-only detail must not expose location permission/request UI", views.any { it.id == AttendanceActivity.ID_LOCATION })
            assertFalse("Read-only detail must not expose send controls", views.any { it.id == AttendanceActivity.ID_SUBMIT })
            assertFalse("Read-only detail must not expose consent", views.any { it is CheckBox || it.id == AttendanceActivity.ID_CONFIRM })
            assertFalse("Editor hints/GPS/banner copy must not leak into static detail", views.filterIsInstance<TextView>().any {
                val text = it.text.toString()
                text.contains("Minimal 100 karakter") || text.contains("Akses lokasi") || text.contains("GPS") || text.contains("Lokasi belum tersedia") || text.contains("Lokasi siap") || text.contains("Tambahkan lokasi") || text.contains("Simpan dan Kirim")
            })
            assertFalse(SessionVault(context).hasSession())
        }
    }

    @Test fun approvedLogWithoutAttendanceApprovalDoesNotInventApprovalOrPendingBadge() {
        withSnapshot(submitted(approval = null, logState = "APPROVED")) { activity ->
            val labels = renderedViews(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertFalse("Log state alone is not attendance approval", "Disetujui" in labels)
            assertFalse("Unknown official approval must stay unknown", "Menunggu Persetujuan" in labels)
        }
    }

    @Test fun actualRejectedApprovalDoesNotUseGenericSubmittedPendingBadge() {
        withSnapshot(submitted(approval = "REJECTED", logState = "SUBMITTED")) { activity ->
            val labels = renderedViews(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Badge must derive from actual attendance approval", "Ditolak" in labels)
            assertFalse("Menunggu Persetujuan" in labels)
        }
    }

    @Test fun editableHeadingReflectsRealPermissionAndProviderWithoutRequestingGps() {
        // Observe permissions only. Revoking a runtime grant can kill the instrumentation process.
        val editable = AttendanceSnapshot("2026-12-10", JSONObject().put("user_type", "peserta"), null, null, null, false, true, "", 1L)
        withSnapshot(editable, "editable-location-state.png") { activity ->
            val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val providerEnabled = LocationSearch.providers(context.getSystemService(LocationManager::class.java)).isNotEmpty()
            val expected = when {
                !fine && coarse -> "Lokasi presisi diperlukan"
                !fine -> "Akses lokasi diperlukan"
                !providerEnabled -> "Lokasi HP belum aktif"
                else -> "Lokasi belum tersedia"
            }
            val labels = renderedViews(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Unrequested/fine/approximate/provider/no-fix heading must reflect actual state: $expected", expected in labels)
            assertFalse("No denied callback occurred: the heading must not hardcode denial", "Akses lokasi belum diizinkan" in labels)
            assertFalse(activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
            assertFalse(SessionVault(context).hasSession())
        }
    }

    private fun saveScreenshot(name: String) {
        instrumentation.waitForIdleSync()
        val file = File(context.getExternalFilesDir(null), name)
        file.parentFile?.mkdirs()
        assertTrue("Native screenshot capture failed: $name", UiDevice.getInstance(instrumentation).takeScreenshot(file))
        assertTrue(file.isFile && file.length() > 0L)
        // CI collects Download, including on devices that restrict app-specific storage access.
        instrumentation.uiAutomation.executeShellCommand("mkdir -p /sdcard/Download").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
        instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/$name").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
        val size = instrumentation.uiAutomation.executeShellCommand("stat -c %s /sdcard/Download/$name").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().toString(Charsets.UTF_8).trim().toLongOrNull()
        }
        assertTrue("CI screenshot is missing: $name", size != null && size > 0L)
    }

    private fun renderedViews(root: View): List<View> {
        // Test visibility through ancestors, not isShown: offscreen scroll content still belongs to detail.
        if (root.visibility != View.VISIBLE) return emptyList()
        val result = mutableListOf(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) result += renderedViews(root.getChildAt(i))
        return result
    }
}
