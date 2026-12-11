package dev.kalane.maganghub

import android.content.Context
import android.widget.EditText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture-only native lifecycle; no login, provider requests, or business mutations. */
@RunWith(AndroidJUnit4::class)
class AttendanceDraftInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("attendance_drafts_v1", Context.MODE_PRIVATE)

    @Before fun isolate() { SessionVault(context).clear(); prefs.edit().clear().commit() }
    @After fun cleanup() { prefs.edit().clear().commit(); SessionVault(context).clear() }

    @Test fun pausedPartialUserTextSurvivesNewActivityEncryptedAndRequiresExplicitRestore() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.renderSnapshot(snapshot())
                a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).setText("Draft pendek milik peserta")
            }
            scenario.moveToState(Lifecycle.State.CREATED)
        }
        await { prefs.all.isNotEmpty() }
        assertTrue("Partial native edits must persist after pause", prefs.all.isNotEmpty())
        val raw = prefs.all.toString()
        assertFalse("No report plaintext in preferences", raw.contains("Draft pendek"))
        assertFalse("No raw owner ID in preferences", raw.contains("draft-owner-A"))
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.renderSnapshot(snapshot())
                assertEquals("Restore must be explicit", "", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString())
            }
            await {
                var shown = false
                scenario.onActivity { a -> shown = dialog(a)?.isShowing == true }
                shown
            }
            scenario.onActivity { a ->
                val prompt = dialog(a)
                assertNotNull("Fresh verified matching snapshot must offer native restore", prompt)
                prompt!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
            }
            // AlertDialog posts the positive listener to the main queue after performClick returns.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                assertEquals("Draft pendek milik peserta", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString())
                assertFalse(a.findViewById<android.widget.CheckBox>(AttendanceActivity.ID_CONFIRM).isChecked)
                assertNull(AttendanceActivity::class.java.getDeclaredField("locationFix").apply { isAccessible = true }.get(a))
            }
        }
    }

    @Test fun officialDraftRevisionReadonlyAndWrongOwnerNeverOfferLocalRestore() {
        val store = AttendanceDraftStore(context)
        store.save("draft-owner-A", "2026-12-10", AttendanceInput("PRESENT", "Local", "", "", "", false), store.revision("draft-owner-A", "2026-12-10"))
        for (state in listOf("DRAFT", "NEEDS_REVISION", "SUBMITTED")) {
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    val official = snapshot().copy(editable = state != "SUBMITTED",
                        log = JSONObject().put("state", state).put("activity_log", "Resmi"))
                    a.renderSnapshot(official)
                    assertNull(dialog(a))
                    if (state != "SUBMITTED") assertEquals("Resmi", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString())
                }
            }
        }
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.renderSnapshot(snapshot().copy(profile = JSONObject().put("id", "draft-owner-B"))) }
            Thread.sleep(300)
            scenario.onActivity { a -> assertNull(dialog(a)); assertEquals("", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString()) }
        }
    }

    @Test fun ignoreLeavesEditorUnchangedAndInitialLoadDoesNotReplaceSavedDraft() {
        val store = AttendanceDraftStore(context)
        val revision = store.revision("draft-owner-A", "2026-12-10")
        store.save("draft-owner-A", "2026-12-10", AttendanceInput("ON_LEAVE", "Local", "", "", "Alasan", true), revision)
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.renderSnapshot(snapshot()) }
            await { var shown = false; scenario.onActivity { shown = dialog(it)?.isShowing == true }; shown }
            scenario.onActivity { a ->
                assertNotNull(dialog(a))
                dialog(a)!!.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
                assertEquals("", a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString())
            }
            scenario.moveToState(Lifecycle.State.CREATED)
        }
        assertEquals("Local", AttendanceDraftStore(context).load("draft-owner-A", "2026-12-10")!!.activity)
    }

    private fun dialog(a: AttendanceActivity): android.app.AlertDialog? = try {
        AttendanceActivity::class.java.getDeclaredField("draftDialog").apply { isAccessible = true }.get(a) as? android.app.AlertDialog
    } catch (_: NoSuchFieldException) { null }

    private fun snapshot() = AttendanceSnapshot("2026-12-10", JSONObject().put("id", "draft-owner-A").put("user_type", "peserta"),
        null, null, null, false, true, "", AppState(context).sessionVersion)

    private fun await(condition: () -> Boolean) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 4_000
        while (!condition() && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(40)
    }
}
