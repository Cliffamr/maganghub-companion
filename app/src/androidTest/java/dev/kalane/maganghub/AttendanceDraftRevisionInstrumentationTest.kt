package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.Context
import android.widget.EditText
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Native fixtures only: no credentials, GPS, API calls or business writes. */
@RunWith(AndroidJUnit4::class)
class AttendanceDraftRevisionInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("attendance_drafts_v1", Context.MODE_PRIVATE)
    private val owner = "revision-owner"
    private val date = "2026-12-10"
    @Before fun isolate() { SessionVault(context).clear(); AttendanceDraftStore(context).clear() }
    @After fun cleanup() { drain(); AttendanceDraftStore(context).clear(); SessionVault(context).clear() }

    @Test fun delayedRestoreOfferCannotOverwriteNewerDebouncedEdit() {
        seed()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        AttendanceDraftStore.IO.execute { entered.countDown(); check(release.await(8, TimeUnit.SECONDS)) }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        try {
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                scenario.onActivity { a -> a.renderSnapshot(snapshot()); a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).setText("B terbaru") }
                // Let the real debounce queue B behind the pending restore read of A.
                await("Debounce did not flush") { var pending = true; scenario.onActivity { pending = field(it, "draftPending") != null }; !pending }
                release.countDown()
                drain()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { a ->
                    assertNull("Stale A must not be offered after B was edited and flushed", field(a, "draftDialog"))
                    assertEquals("B terbaru", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString())
                }
                assertEquals("B terbaru", AttendanceDraftStore(context).load(owner, date)!!.activity)
            }
        } finally { release.countDown() }
    }

    @Test fun inFlightSubmissionLocksEditorsAndFailureEnablesThemAgain() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.renderSnapshot(snapshot())
                AttendanceActivity::class.java.getDeclaredField("submitting").apply { isAccessible = true }.setBoolean(a, true)
                invoke(a, "refreshLocationState")
                for (id in editorIds()) assertFalse("Editor $id must be locked while submitting", a.findViewById<View>(id).isEnabled)
                AttendanceActivity::class.java.getDeclaredMethod("finishSubmit", SubmitResult::class.java).apply { isAccessible = true }
                    .invoke(a, SubmitResult(false, false, "Fixture failure"))
                for (id in editorIds()) assertTrue("Editor $id must reopen after known failure", a.findViewById<View>(id).isEnabled)
                assertFalse("Validation and GPS must still gate submission", a.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
            }
        }
    }

    @Test fun failedSaveRetriesOnPauseWithoutAnotherKeystroke() {
        seed()
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { it.renderSnapshot(snapshot()) }
            await("Restore offer missing") { var shown = false; scenario.onActivity { shown = (field(it, "draftDialog") as? AlertDialog)?.isShowing == true }; shown }
            scenario.onActivity { (field(it, "draftDialog") as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val key = prefs.all.keys.single()
            val valid = prefs.getString(key, null)!!
            assertTrue(prefs.edit().putString(key, "broken ciphertext").commit())
            scenario.onActivity { a -> a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).setText("B retry"); invoke(a, "flushDraft") }
            drain()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a -> assertEquals(View.VISIBLE, a.findViewById<View>(AttendanceActivity.ID_ERROR).visibility) }
            assertEquals("broken ciphertext", prefs.getString(key, null))
            assertTrue(prefs.edit().putString(key, valid).commit())
            scenario.moveToState(Lifecycle.State.CREATED)
            drain()
            assertEquals("Pause must retry the failed revision without typing", "B retry", AttendanceDraftStore(context).load(owner, date)!!.activity)
        }
    }

    private fun seed() { val s = AttendanceDraftStore(context); s.save(owner, date, AttendanceInput("PRESENT", "A lama", "", "", "", false), s.revision(owner, date)) }
    private fun snapshot() = AttendanceSnapshot(date, JSONObject().put("id", owner).put("user_type", "peserta"), null, null, null, false, true, "", AppState(context).sessionVersion)
    private fun editorIds() = listOf(AttendanceActivity.ID_STATUS, AttendanceActivity.ID_ACTIVITY, AttendanceActivity.ID_LESSON, AttendanceActivity.ID_OBSTACLES, AttendanceActivity.ID_LEAVE_REASON, AttendanceActivity.ID_CONFIRM)
    private fun field(a: AttendanceActivity, name: String): Any? = AttendanceActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(a)
    private fun invoke(a: AttendanceActivity, name: String) { AttendanceActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(a) }
    private fun drain() { AttendanceDraftStore.IO.submit {}.get(5, TimeUnit.SECONDS) }
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 4_000
        while (!condition() && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(40)
        assertTrue(message, condition())
    }
}
