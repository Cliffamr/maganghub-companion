package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** No credentials/provider writes. Exercise actual native choice, consent and cancel controls. */
@RunWith(AndroidJUnit4::class)
class LeaveConfirmationInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device get() = UiDevice.getInstance(instrumentation)
    @Before fun reset() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }

    private fun prepare(activity: AttendanceActivity, index: Int) {
        activity.renderSnapshot(AttendanceSnapshot("2026-12-11", JSONObject().put("user_type", "peserta"),
            null, null, null, false, true, "", AppState(context).sessionVersion))
        activity.findViewById<Spinner>(AttendanceActivity.ID_STATUS).setSelection(index)
        activity.findViewById<EditText>(AttendanceActivity.ID_LEAVE_REASON)
            .setText("Alasan izin sintetis untuk pengujian konfirmasi native tanpa akun, jaringan produksi, maupun pengiriman presensi nyata.")
        activity.findViewById<CheckBox>(AttendanceActivity.ID_CONFIRM).isChecked = true
    }
    private fun submitting(activity: AttendanceActivity) = activity.javaClass.getDeclaredField("submitting")
        .apply { isAccessible = true }.getBoolean(activity)
    private fun dialog(activity: AttendanceActivity): AlertDialog {
        val field = activity.javaClass.declaredFields.firstOrNull { it.name == "reviewDialog" }
        assertNotNull("Review must retain a single cancellable dialog", field)
        return field!!.apply { isAccessible = true }.get(activity) as AlertDialog
    }

    @Test fun bothLeaveChoicesRequireExplicitYesAndCancellationNeverSubmits() {
        for ((index, label) in listOf(1 to "Tidak Hadir Dengan Keterangan", 2 to "Tidak Hadir Tanpa Keterangan")) {
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity -> prepare(activity, index) }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertFalse("Selecting a leave status must never send", submitting(activity))
                    val send = activity.findViewById<View>(AttendanceActivity.ID_SUBMIT)
                    assertTrue("Valid reviewed leave must allow opening confirmation", send.isEnabled)
                    assertTrue(send.performClick())
                    assertFalse("First tap only opens the dialog", submitting(activity))
                }
                assertTrue("Specific leave confirmation must be visible", device.wait(Until.hasObject(By.text("Kirim izin ini?")), 3_000))
                scenario.onActivity { activity ->
                    val review = dialog(activity)
                    val body = review.findViewById<TextView>(android.R.id.message).text.toString()
                    assertTrue(body.contains("2026-12-11"))
                    assertTrue(body.contains(label))
                    assertEquals("batal", review.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString().lowercase())
                    assertEquals("ya, kirim izin", review.getButton(AlertDialog.BUTTON_POSITIVE).text.toString().lowercase())
                    val first = review
                    activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).performClick()
                    assertSame("Repeated first tap must not stack confirmation dialogs", first, dialog(activity))
                    review.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                    assertFalse("Cancellation must not enter dispatch", submitting(activity))
                    assertFalse(SessionVault(context).hasSession())
                    assertEquals(index, activity.findViewById<Spinner>(AttendanceActivity.ID_STATUS).selectedItemPosition)
                }
            }
        }
    }
    @Test fun onlyExplicitYesStartsTheSubmissionPathWithoutRealCredentials() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity -> prepare(activity, 1) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity -> activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).performClick() }
            assertTrue(device.wait(Until.hasObject(By.text("Kirim izin ini?")), 3_000))
            for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/native-leave-confirmation.png")) {
                instrumentation.uiAutomation.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
            }
            val size = device.executeShellCommand("stat -c %s /sdcard/Download/native-leave-confirmation.png").trim().toLongOrNull()
            assertTrue("Confirmation screenshot must exist", size != null && size > 0L)
            val blocked = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            scenario.onActivity { activity ->
                val executor = activity.javaClass.getDeclaredField("executor").apply { isAccessible = true }.get(activity)
                    as java.util.concurrent.ExecutorService
                executor.execute { blocked.countDown(); release.await(15, java.util.concurrent.TimeUnit.SECONDS) }
            }
            assertTrue("Submission executor must be held before confirmation", blocked.await(5, java.util.concurrent.TimeUnit.SECONDS))
            try {
                scenario.onActivity { activity ->
                    assertFalse("Waiting for confirmation cannot submit", submitting(activity))
                    assertFalse("No credentials: repository cannot contact the authenticated provider", SessionVault(context).hasSession())
                    dialog(activity).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                }
                // AlertDialog posts its button listener; observe only after that main-thread message runs.
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertTrue("Only explicit positive confirmation enters dispatch", submitting(activity))
                    assertFalse(activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
                }
            } finally { release.countDown() }
        }
    }

    @Test fun backAndRecreationNeverConfirmLeaveAutomatically() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity -> prepare(activity, 2) }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity -> activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).performClick() }
            assertTrue(device.wait(Until.hasObject(By.text("Kirim izin ini?")), 3_000))
            device.pressBack()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertFalse(submitting(activity))
                activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).performClick()
            }
            assertTrue(device.wait(Until.hasObject(By.text("Kirim izin ini?")), 3_000))
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse("Recreation must not dispatch a pending confirmation", submitting(activity))
                assertFalse(SessionVault(context).hasSession())
            }
        }
    }
}
