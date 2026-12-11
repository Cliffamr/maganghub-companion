package dev.kalane.maganghub

import android.content.Context
import android.view.View
import android.view.ViewGroup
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

/** Copy-only reference verification. No credentials, network mutation, GPS or submission. */
@RunWith(AndroidJUnit4::class)
class AttendanceLabelsInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val expected = listOf("Hadir", "Tidak Hadir Dengan Keterangan", "Tidak Hadir Tanpa Keterangan")
    @Before fun reset() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }

    private fun fixture(status: String = "PRESENT", editable: Boolean = true) = AttendanceSnapshot(
        "2026-12-11", JSONObject().put("user_type", "peserta"),
        if (editable) null else JSONObject().put("status", status), null, null, false, editable, "", 1L)

    @Test fun dropdownMatchesExactReferenceLabelsAndPreservesApiCodes() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                activity.renderSnapshot(fixture())
                val spinner = activity.findViewById<Spinner>(AttendanceActivity.ID_STATUS)
                assertEquals(expected, (0 until spinner.adapter.count).map { spinner.adapter.getItem(it).toString() })
                val statusCode = activity.javaClass.getDeclaredMethod("statusCode").apply { isAccessible = true }
                val statusLabel = activity.javaClass.getDeclaredMethod("statusLabel", String::class.java).apply { isAccessible = true }
                for ((index, code) in listOf("PRESENT", "ON_LEAVE", "ABSENT").withIndex()) {
                    spinner.setSelection(index)
                    assertEquals("Display change must not alter API status", code, statusCode.invoke(activity))
                    assertEquals("Review must use the same wording", expected[index], statusLabel.invoke(activity, code))
                }
                spinner.setSelection(0)
                spinner.performClick()
            }
            val device = UiDevice.getInstance(instrumentation)
            for (label in expected) assertTrue("Popup label missing: $label", device.wait(Until.hasObject(By.text(label)), 3_000))
            for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/native-attendance-status-labels.png")) {
                instrumentation.uiAutomation.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
            }
            val size = device.executeShellCommand("stat -c %s /sdcard/Download/native-attendance-status-labels.png").trim().toLongOrNull()
            assertTrue("Actual dropdown screenshot must exist", size != null && size > 0)
            device.pressBack()
            assertFalse(SessionVault(context).hasSession())
        }
    }
    @Test fun readonlyAttendanceUsesSameLabelsWithoutEnablingEditing() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            for ((code, label) in listOf("ON_LEAVE" to expected[1], "ABSENT" to expected[2])) {
                scenario.onActivity { activity ->
                    activity.renderSnapshot(fixture(code, false))
                    val labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                    assertTrue("Readonly $code must match reference wording", label in labels)
                    assertFalse(views(activity.window.decorView).any { it is Spinner })
                    assertFalse(activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
                }
            }
        }
    }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
