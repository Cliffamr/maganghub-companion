package dev.kalane.maganghub

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real activity lifecycle; no credentials, API calls, provider requests or submissions. */
@RunWith(AndroidJUnit4::class)
class AttendanceLifecycleInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val activityPrefs get() = context.getSharedPreferences("AttendanceActivity", Context.MODE_PRIVATE)
    private var previousPermissionRequested: Boolean? = null
    private val serverText = listOf("Aktivitas dari server", "Pembelajaran dari server", "Kendala dari server")
    private val typedText = listOf("Aktivitas diketik pengguna", "Pembelajaran diketik pengguna", "Kendala diketik pengguna")
    private val textIds = listOf(AttendanceActivity.ID_ACTIVITY, AttendanceActivity.ID_LESSON, AttendanceActivity.ID_OBSTACLES)

    @Before fun isolateAccount() {
        SessionVault(context).clear()
        previousPermissionRequested = if (activityPrefs.contains("location.requested")) activityPrefs.getBoolean("location.requested", false) else null
        activityPrefs.edit().remove("location.requested").commit()
    }

    @After fun restorePreferences() {
        SessionVault(context).clear()
        activityPrefs.edit().apply {
            val previous = previousPermissionRequested
            if (previous == null) remove("location.requested") else putBoolean("location.requested", previous)
        }.commit()
    }

    @Test fun submittingDisablesLocationControlOnRefresh() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderSnapshot(snapshot())
                assertTrue(activity.findViewById<View>(AttendanceActivity.ID_LOCATION).isEnabled)
                set(activity, "submitting", true)
                invoke(activity, "refreshLocationState")
                assertFalse("GPS must stay disabled during submission", activity.findViewById<View>(AttendanceActivity.ID_LOCATION).isEnabled)
            }
        }
    }

    @Test fun stalePermissionCallbackOnReadOnlySnapshotDoesNotRequestPermission() {
        // Never revoke a runtime grant: revocation can kill the instrumentation process.
        assumeTrue("Requires an ungranted fine-location permission; no grants are changed", context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
        val scenario = ActivityScenario.launch(AttendanceActivity::class.java)
        var invoked = false
        try {
            scenario.onActivity { activity ->
                activity.renderSnapshot(snapshot(editable = false, state = "COMPLETED"))
                assertFalse(get(activity, "permissionRequested") as Boolean)
                invoked = true
                invoke(activity, "requestLocationPermission")
                assertFalse("A stale consent callback must not open an OS request for a read-only report", get(activity, "permissionRequested") as Boolean)
                assertFalse(activityPrefs.getBoolean("location.requested", false))
            }
        } finally {
            // The unfixed implementation opens an OS dialog. Dismiss it before scenario cleanup.
            if (invoked) UiDevice.getInstance(instrumentation).pressBack()
            scenario.close()
        }
    }

    @Test fun confirmedSubmissionCancelsPendingLocationAndClearsStoredFix() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderSnapshot(snapshot())
                set(activity, "submitting", true)
                set(activity, "locationRequesting", true)
                set(activity, "locationRequest", 41)
                // Storage-only sentinel. Never injected into Android LocationManager or sent anywhere.
                val fixClass = AttendanceActivity::class.java.declaredClasses.single { it.simpleName == "GpsFix" }
                val constructor = fixClass.getDeclaredConstructor(java.lang.Double.TYPE, java.lang.Double.TYPE, java.lang.Long.TYPE).apply { isAccessible = true }
                set(activity, "locationFix", constructor.newInstance(0.0, 0.0, 0L))
                invoke(activity, "finishSubmit", SubmitResult(true, false, "Terverifikasi"))
                assertFalse("Confirmed submission must cancel pending GPS work", get(activity, "locationRequesting") as Boolean)
                assertNull("Confirmed submission must discard the stored fix", get(activity, "locationFix"))
                assertTrue("Cancellation must invalidate late callbacks", (get(activity, "locationRequest") as Int) > 41)
            }
        }
    }

    @Test fun confirmedSubmissionHidesSendLocationAndConsentControls() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderSnapshot(snapshot())
                assertTrue(activity.findViewById<View>(AttendanceActivity.ID_SUBMIT).isShown)
                set(activity, "submitting", true)
                invoke(activity, "finishSubmit", SubmitResult(true, false, "Terverifikasi"))
                for (id in listOf(AttendanceActivity.ID_SUBMIT, AttendanceActivity.ID_LOCATION, AttendanceActivity.ID_CONFIRM)) {
                    assertFalse("Confirmed report must hide control $id, not merely disable it", activity.findViewById<View>(id).isShown)
                }
            }
        }
    }

    @Test fun savedStateMarksWhetherSnapshotHasActuallyLoaded() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val before = Bundle()
                invoke(activity, "onSaveInstanceState", before)
                assertTrue("Saved state needs an explicit loaded marker", before.containsKey("attendance.loaded"))
                assertFalse(before.getBoolean("attendance.loaded"))
                activity.renderSnapshot(snapshot(state = "DRAFT"))
                val after = Bundle()
                invoke(activity, "onSaveInstanceState", after)
                assertTrue("A rendered snapshot must mark saved input as loaded", after.getBoolean("attendance.loaded"))
            }
        }
    }

    @Test fun restoredBeforeSnapshotLoadedDoesNotBlankServerDraft() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                invoke(activity, "restoreInput", savedInput(loaded = false, text = listOf("", "", "")))
                activity.renderSnapshot(snapshot(state = "DRAFT"))
                assertText(activity, serverText)
            }
        }
    }

    @Test fun restoredLoadedDraftKeepsTypedInputAndConsent() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                invoke(activity, "restoreInput", savedInput(loaded = true, text = typedText).apply {
                    putString("attendance.leave", "Alasan izin diketik pengguna")
                    putBoolean("attendance.confirmed", true)
                })
                activity.renderSnapshot(snapshot(state = "DRAFT"))
                assertText(activity, typedText)
                assertEquals("Alasan izin diketik pengguna", activity.findViewById<EditText>(AttendanceActivity.ID_LEAVE_REASON).text.toString())
                assertTrue(activity.findViewById<CheckBox>(AttendanceActivity.ID_CONFIRM).isChecked)
            }
        }
    }

    @Test fun restoredInputSurvivesAnotherRotationWhileServerReloadIsPending() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                invoke(activity, "restoreInput", savedInput(loaded = true, text = typedText))
                set(activity, "snapshot", null)
                set(activity, "loading", true)
                val again = Bundle()
                invoke(activity, "onSaveInstanceState", again)
                assertTrue("Already-restored input must remain loaded during a subsequent reload", again.getBoolean("attendance.loaded"))
                invoke(activity, "restoreInput", again)
                activity.renderSnapshot(snapshot(state = "DRAFT"))
                assertText(activity, typedText)
            }
        }
    }

    @Test fun loginRequiredSnapshotDoesNotPreventReloadWhenReturningFromLogin() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderSnapshot(AttendanceSnapshot("", JSONObject(), null, null, null, false, false,
                    "Login resmi diperlukan", AppState(context).sessionVersion))
                assertNull("Unloaded account must remain eligible for an async retry on resume", get(activity, "snapshot"))
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
        }
    }

    @Test fun launchResumesWhileSessionLockIsHeldOffMainThread() {
        val workers = Executors.newFixedThreadPool(2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var launch: Future<ActivityScenario<AttendanceActivity>>? = null
        val holder = workers.submit {
            synchronized(SessionVault.SESSION_LOCK) {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS)) { "Session lock cleanup timed out" }
            }
        }
        try {
            assertTrue("Background worker did not acquire session lock", entered.await(2, TimeUnit.SECONDS))
            // Launch AttendanceActivity directly: MainActivity has its own session checks.
            launch = workers.submit<ActivityScenario<AttendanceActivity>> { ActivityScenario.launch(AttendanceActivity::class.java) }
            try {
                val scenario = launch.get(2, TimeUnit.SECONDS)
                assertEquals(Lifecycle.State.RESUMED, scenario.state)
                assertEquals("The lock must still be held during the resume assertion", 1L, release.count)
            } catch (_: TimeoutException) {
                fail("AttendanceActivity could not resume within 2 seconds while SESSION_LOCK was held; session checks must not block main")
            }
        } finally {
            // Release before awaiting launch or closing; the unfixed main thread is blocked here.
            release.countDown()
            try {
                launch?.get(10, TimeUnit.SECONDS)?.close()
                holder.get(5, TimeUnit.SECONDS)
            } finally {
                workers.shutdownNow()
                assertTrue("Lifecycle test leaked executor threads", workers.awaitTermination(5, TimeUnit.SECONDS))
            }
        }
    }

    private fun snapshot(editable: Boolean = true, state: String = "EMPTY") = AttendanceSnapshot(
        date = "2026-12-10",
        profile = JSONObject().put("user_type", "peserta"),
        attendance = if (state == "EMPTY") null else JSONObject().put("status", "PRESENT"),
        log = if (state == "EMPTY") null else JSONObject().put("id", "lifecycle-fixture-log").put("state", state)
            .put("activity_log", serverText[0]).put("lesson_learned", serverText[1]).put("obstacles", serverText[2]),
        home = null,
        surveyBlocked = false,
        editable = editable,
        blockReason = "Baca-saja",
        sessionVersion = 1L
    )

    private fun savedInput(loaded: Boolean, text: List<String>) = Bundle().apply {
        putBoolean("attendance.loaded", loaded)
        putString("attendance.status", "0")
        putString("attendance.activity", text[0])
        putString("attendance.lesson", text[1])
        putString("attendance.obstacles", text[2])
        putString("attendance.leave", "")
        putBoolean("attendance.confirmed", false)
        putBoolean("attendance.uncertain", false)
    }

    private fun assertText(activity: AttendanceActivity, expected: List<String>) {
        textIds.zip(expected).forEach { (id, text) ->
            assertEquals("Restoration selected the wrong report text for $id", text, activity.findViewById<EditText>(id).text.toString())
        }
    }

    private fun get(activity: AttendanceActivity, name: String): Any? =
        AttendanceActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)

    private fun set(activity: AttendanceActivity, name: String, value: Any?) {
        AttendanceActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.set(activity, value)
    }

    private fun invoke(activity: AttendanceActivity, name: String, vararg arguments: Any) {
        AttendanceActivity::class.java.getDeclaredMethod(name, *arguments.map { it.javaClass }.toTypedArray())
            .apply { isAccessible = true }.invoke(activity, *arguments)
    }
}
