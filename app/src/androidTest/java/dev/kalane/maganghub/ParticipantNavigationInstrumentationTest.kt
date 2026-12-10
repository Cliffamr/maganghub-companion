package dev.kalane.maganghub

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Before
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ParticipantNavigationInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun reset() { SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() { SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun progressHubContainsAllFourOriginalParticipantFeatures() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                click(activity, "Perkembangan")
                val labels = labels(activity)
                for (name in listOf("Perkembangan Magang", "Kurikulum", "Evaluasi Bulanan", "Uang Saku", "Survei")) {
                    assertTrue("Original participant menu missing: $name", name in labels)
                }
                assertFalse("Laporan hari ini is not a replacement for the original progress hub", "Laporan hari ini" in labels)
            }
        }
    }

    @Test fun accountShowsOnlyOfficialParticipantProfileFieldsNotRawJson() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(JSONObject().put("name", "Peserta Sintetis").put("email", "participant@example.invalid")
                    .put("phone_number", "Nomor sintetis").put("internship_company", "Perusahaan Sintetis")
                    .put("job_role", "Posisi Sintetis").put("internship_location_regency_name", "Wilayah Sintetis")
                    .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-06-30")
                    .put("participant_status", JSONObject().put("active_internship", true)))
                click(activity, "Akun")
                for (name in listOf("Peserta Sintetis", "participant@example.invalid", "Nomor sintetis", "Perusahaan Sintetis",
                    "Posisi Sintetis", "Wilayah Sintetis", "Panduan Pengguna", "Pengunduran Diri", "Peserta Magang")) {
                    assertTrue("Official participant account field/menu missing: $name", name in labels(activity))
                }
                assertFalse(labels(activity).any { it.contains("accessToken") || it.contains("participant_status") })
            }
        }
    }

    @Test fun homeOffersNativeAnnouncementFeedInsteadOfOnlyPollingNotifications() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(ParticipantAnnouncementsActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    click(activity, "Pengumuman")
                    assertEquals(1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun accountOffersOfficialLogoutSeparateFromLocalDisconnect() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(OfficialLogoutActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    click(activity, "Akun")
                    assertTrue("Local disconnect must remain distinct", "Putus tautan akun" in labels(activity))
                    assertEquals("Rendering account must not start logout", 0, monitor.hits)
                    click(activity, "Keluar akun resmi")
                    assertEquals("Explicit action opens native logout confirmation, not local disconnect", 1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    private fun labels(activity: MainActivity) = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun click(activity: MainActivity, label: String) {
        val text = views(activity.window.decorView).filterIsInstance<TextView>().firstOrNull { it.text.toString() == label }
        assertNotNull("Missing menu $label", text)
        var current: View? = text
        while (current != null && !current.isClickable) current = current.parent as? View
        assertNotNull("Menu $label must have an actionable native target", current)
        assertTrue(current!!.performClick())
    }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
