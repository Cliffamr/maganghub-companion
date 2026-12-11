package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Local fixture cleanup/navigation only; disconnect never calls the provider. */
@RunWith(AndroidJUnit4::class)
class PriorityAccountIntegrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun setup() = cleanup()
    @After fun cleanup() {
        SessionVault(context).clear()
        AutoSubmitStore(context).clear()
        AttendanceDraftStore(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun localDisconnectPreservesTemplatesButRevokesPlanAndPersonalDrafts() {
        val owner = "11111111-1111-4111-8111-111111111111"
        val id = "22222222-2222-4222-8222-222222222222"
        val template = ReportTemplate(id, "Disconnect fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
        SessionVault(context).save("fixture-disconnect-priority-only", "")
        val state = AppState(context)
        val elapsed = SystemClock.elapsedRealtime()
        assertTrue(state.recordServerClock(JSONObject().put("data", JSONObject()
            .put("datetime", "2026-12-10T15:00:00+00:00").put("timezone", "Asia/Jakarta")).toString(), elapsed, elapsed))
        val store = AutoSubmitStore(context)
        store.save(template)
        store.arm(ScheduledReport("33333333-3333-4333-8333-333333333333", "2026-12-10", owner,
            state.sessionVersion, id, template.activity, template.lesson, template.obstacles, "ARMED", ""))
        val drafts = AttendanceDraftStore(context)
        val partial = AttendanceInput("PRESENT", "Personal fixture", "", "", "", false)
        drafts.save(owner, "2026-12-10", partial, drafts.revision(owner, "2026-12-10"))
        OfficialApi(context).disconnect()
        assertFalse(SessionVault(context).hasSession())
        assertEquals("Reusable local templates must survive disconnect", listOf(template), store.templates())
        assertNull("Dated approval must be revoked", store.scheduled())
        assertNull("Personal draft must be removed on logout", AttendanceDraftStore(context).load(owner, "2026-12-10"))
    }

    @Test fun accountOpensNativeDiagnosticsOnlyAfterExplicitClick() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(DiagnosticsActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    var account: View? = views(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Akun" }
                    while (account != null && !account.isClickable) account = account.parent as? View
                    assertNotNull(account)
                    assertTrue(account!!.performClick())
                    assertEquals(0, monitor.hits)
                    var view: View? = views(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Diagnosis aplikasi" }
                    while (view != null && !view.isClickable) view = view.parent as? View
                    assertNotNull(view)
                    assertTrue(view!!.performClick())
                    assertEquals(1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
