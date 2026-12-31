package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic state only: no session is stored, so the Activity never contacts the official service. */
@RunWith(AndroidJUnit4::class)
class HomeRefreshInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val state get() = AppState(context)
    private val waiting = "Mengecek laporan hari ini"

    @Before fun reset() { SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() = reset()

    private val profile get() = JSONObject().put("id", "fixture-own").put("name", "Peserta Sintetis").put("user_type", "peserta")
        .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-03-31").put("internship_location_province_code", "33")
    private fun homeAnswer(attended: Boolean, date: String = "2028-02-10") = JSONObject().put("data", JSONObject().put("date", date)
        .put("has_attendance", attended).put("is_scheduled_off_day", false).put("is_holiday", false))
    private fun clock(at: String) = SystemClock.elapsedRealtime().let {
        HomeReads.Clock(JSONObject().put("data", JSONObject().put("datetime", at)).toString(), it, it)
    }
    private fun record(attended: Boolean, at: String = "2028-02-10T06:05:00Z") =
        OfficialApi(context).record(state.sessionVersion, homeAnswer(attended), profile, clock(at))
    private fun home(attended: Boolean, pending: Boolean = false) = ParticipantHome("fixture-own", "2028-02-10", false, !pending, emptyList(),
        state.sessionVersion, hasAttendance = attended, offDay = false, surveyBlocked = false,
        revisionCount = if (pending) null else 0, pendingCount = if (pending) null else 0, detailsPending = pending)
    private fun account(home: ParticipantHome?) = ParticipantAccount(profile, home, "", state.sessionVersion, true)
    private fun refresh(activity: MainActivity) {
        activity.javaClass.getDeclaredField("loading").apply { isAccessible = true }.setBoolean(activity, true)
        activity.javaClass.getDeclaredField("statusReady").apply { isAccessible = true }.setBoolean(activity, false)
        activity.javaClass.declaredMethods.first { it.name == "render" && it.parameterTypes.isEmpty() }.apply { isAccessible = true }.invoke(activity)
    }
    private fun labels(activity: MainActivity) = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun launch(block: (MainActivity) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { it.onActivity(block) }

    @Test fun answersOfAnAccountLoadAreStoredLikeTheSeparateCheck() {
        assertTrue(record(true))
        assertEquals("2028-02-10", state.today())
        assertEquals("Asia/Jakarta", state.zoneId)
        assertEquals("complete", state.evaluate().getString("status"))
        assertEquals(200, state.lastHttpStatus)
        val stored = state.lastHomeJson
        assertFalse("An answer for an older session must not be stored",
            OfficialApi(context).record(state.sessionVersion - 1, homeAnswer(false), profile, clock("2028-02-10T06:06:00Z")))
        assertEquals(stored, state.lastHomeJson)
    }

    @Test fun answerForAnotherDateIsNotStoredAsToday() {
        assertFalse(OfficialApi(context).record(state.sessionVersion, homeAnswer(true, "2028-02-09"), profile, clock("2028-02-10T06:05:00Z")))
        assertEquals("unknown", state.evaluate().getString("status"))
    }

    @Test fun recordedReportStaysVisibleDuringAColdStartRefresh() {
        record(true)
        launch { activity ->
            refresh(activity)
            val shown = labels(activity)
            assertTrue("$shown", "Laporan hari ini sudah diisi" in shown)
            assertFalse(waiting in shown)
            assertTrue("The age of the status must be visible", "Dicek 13.05, sedang diperbarui…" in shown)
        }
    }

    @Test fun reopeningKeepsTheVerifiedStatusInsteadOfAWaitingScreen() {
        record(false)
        launch { activity ->
            refresh(activity)
            assertTrue("Without the survey gate of this session, not filled is not claimed", waiting in labels(activity))
            activity.showAccount(account(home(false)), state.sessionVersion, true)
            assertTrue("Laporan hari ini belum diisi" in labels(activity))
            refresh(activity)
            val shown = labels(activity)
            assertTrue("$shown", "Laporan hari ini belum diisi" in shown)
            assertFalse(waiting in shown)
            assertEquals("Isi Laporan Hari Ini", activity.findViewById<TextView>(MainActivity.PRESENCE_ID).text.toString())
        }
    }

    @Test fun oldNotFilledStatusFallsBackToWaiting() {
        record(false)
        launch { activity ->
            activity.showAccount(account(home(false)), state.sessionVersion, true)
            state.lastCheckedAt = state.serverNow()!! - 46 * 60_000L
            refresh(activity)
            assertTrue("A check older than 45 minutes is unknown", waiting in labels(activity))
        }
    }

    @Test fun todayAppearsBeforeTheActivitySummaryWithoutFalseFailures() {
        record(true)
        launch { activity ->
            refresh(activity)
            activity.showAccount(account(home(true, pending = true)), state.sessionVersion, false)
            var shown = labels(activity)
            assertTrue("Laporan hari ini sudah diisi" in shown)
            assertTrue("Dicek 13.05" in shown)
            assertTrue("Memuat informasi aktivitas…" in shown)
            assertFalse(shown.any { it.contains("belum dapat diverifikasi") })
            activity.showAccount(account(home(true)), state.sessionVersion, true)
            shown = labels(activity)
            assertFalse("Memuat informasi aktivitas…" in shown)
            assertFalse(shown.any { it.contains("belum dapat diverifikasi") })
        }
    }

    @Test fun lostConnectionKeepsARecordedDayButARefusedSessionDoesNot() {
        record(true)
        launch { activity ->
            refresh(activity)
            activity.applyAccountFailure(AttendanceRepositoryException("Tidak dapat terhubung ke server resmi.", retryable = true), state.sessionVersion)
            assertTrue("Laporan hari ini sudah diisi" in labels(activity))
            assertTrue("Dicek 13.05, belum bisa diperbarui" in labels(activity))
            activity.applyAccountFailure(AttendanceRepositoryException("Sesi resmi tidak diterima (HTTP 401)."), state.sessionVersion)
            assertTrue("Status laporan belum dapat dimuat" in labels(activity))
            assertFalse(labels(activity).any { it.startsWith("Dicek ") })
        }
    }

    @Test fun answerOfAnOlderSessionIsIgnored() {
        launch { activity ->
            val old = state.sessionVersion
            state.bumpSessionVersion()
            activity.showAccount(account(home(true)), old, true)
            assertFalse(labels(activity).any { it.contains("Peserta Sintetis") })
        }
    }
}
