package dev.kalane.maganghub

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ParticipantHomeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun reset() { SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit(); context.getSharedPreferences("participant_view_state", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() { reset() }

    private fun render(activity: MainActivity, data: ParticipantHome) {
        val method = activity.javaClass.declaredMethods.firstOrNull { it.name.substringBefore('$') == "renderParticipantHome" }
        assertNotNull("Official own warnings/supervision must be connected to the native Home", method)
        method!!.apply { isAccessible = true }.invoke(activity, data)
    }

    @Test fun officialSupervisionAndAbsenceWarningAreVisibleWithoutInventedAccountStatus() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                render(activity, ParticipantHome("fixture-participant", "2028-01-10", true, true,
                    listOf(ParticipantWarning("fixture-warning", "CONSECUTIVE_ABSENCE", "2028-01-01", "2028-01-31", 3)), AppState(context).sessionVersion))
                val labels = labels(activity)
                assertTrue("Anda sedang dalam pengawasan" in labels)
                assertTrue(labels.any { it.contains("3 hari") && it.contains("berturut-turut") })
                assertFalse(labels.any { it == "Diberhentikan" })
            }
        }
    }

    @Test fun unavailableWarningsAreExplicitlyUnknownNotAClaimThatAccountHasNoWarning() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                render(activity, ParticipantHome("fixture-participant", "2028-01-10", false, false,
                    emptyList(), AppState(context).sessionVersion))
                assertTrue(labels(activity).any { it == "Peringatan ketidakhadiran belum dapat diverifikasi." })
                assertFalse(labels(activity).any { it == "Tidak ada peringatan ketidakhadiran." })
            }
        }
    }

    @Test fun staleSessionWarningSnapshotIsNotRendered() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                render(activity, ParticipantHome("fixture-old-account", "2028-01-10", true, true,
                    emptyList(), AppState(context).sessionVersion - 1))
                assertFalse("Anda sedang dalam pengawasan" in labels(activity))
            }
        }
    }

    @Test fun dismissedWarningStaysHiddenButChangedFingerprintAndOtherAccountReappear() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val warning = ParticipantWarning("fixture-warning", "CONSECUTIVE_ABSENCE", "2028-01-01", "2028-01-31", 3)
                val data = ParticipantHome("fixture-participant", "2028-01-10", false, true, listOf(warning), AppState(context).sessionVersion)
                render(activity, data)
                val dismiss = views(activity.window.decorView).filterIsInstance<TextView>().firstOrNull { it.text.toString() == "Tutup peringatan" }
                assertNotNull("A warning needs an explicit local dismissal", dismiss)
                dismiss!!.performClick()
                render(activity, data)
                assertFalse(labels(activity).any { it.contains("3 hari berturut-turut") })
                render(activity, data.copy(warnings = listOf(warning.copy(absentDays = 4))))
                assertTrue(labels(activity).any { it.contains("4 hari berturut-turut") })
                render(activity, data.copy(accountId = "fixture-other-participant"))
                assertTrue(labels(activity).any { it.contains("3 hari berturut-turut") })
            }
        }
    }

    @Test fun inactiveParticipantCannotSeeAttendanceOrDeadlineObligation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(org.json.JSONObject().put("id", "fixture-participant").put("user_type", "peserta")
                    .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-01-31")
                    .put("participant_status", org.json.JSONObject().put("active_internship", false).put("reason", "WITHDRAWAL")))
                render(activity, ParticipantHome("fixture-participant", "2028-01-10", false, true, emptyList(), AppState(context).sessionVersion))
                assertFalse("Inactive Home must hide attendance CTA", views(activity.window.decorView).any { it.id == MainActivity.PRESENCE_ID })
                assertTrue("Lifecycle withdrawal reason must be visible", "Mengundurkan diri" in labels(activity))
                assertFalse(labels(activity).any { it.contains("Batas pengisian") })
            }
        }
    }

    private fun fixtureProfile() = org.json.JSONObject().put("id", "fixture-participant").put("user_type", "peserta")
        .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-02-29")
        .put("participant_status", org.json.JSONObject().put("active_internship", true))

    @Test fun offDayHidesCtaAndUnknownOffersRetryWithoutRustOrDeviceClock() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(fixtureProfile())
                val data = ParticipantHome("fixture-participant", "2028-01-10", false, true, emptyList(), AppState(context).sessionVersion,
                    hasAttendance = false, offDay = true, holidayName = "Hari Libur Sintetis", surveyBlocked = false)
                render(activity, data)
                assertFalse(views(activity.window.decorView).any { it.id == MainActivity.PRESENCE_ID })
                assertTrue(labels(activity).any { it.contains("Hari Libur Sintetis") })
                render(activity, data.copy(offDay = false, surveyBlocked = null))
                assertEquals("Coba Lagi", activity.findViewById<TextView>(MainActivity.PRESENCE_ID).text.toString())
                render(activity, data.copy(date = "2027-12-31", offDay = false))
                assertTrue("Program magang belum dimulai" in labels(activity))
                assertFalse(views(activity.window.decorView).any { it.id == MainActivity.PRESENCE_ID })
            }
        }
    }
    @Test fun blockedSurveyCtaOpensNativeSurveyWithoutAttendanceMutation() {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(SurveyActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.renderProfile(fixtureProfile())
                    render(activity, ParticipantHome("fixture-participant", "2028-01-10", false, true, emptyList(), AppState(context).sessionVersion,
                        hasAttendance = false, offDay = false, surveyBlocked = true))
                    val button = activity.findViewById<TextView>(MainActivity.PRESENCE_ID)
                    assertEquals("Isi Survei Akhir Program", button.text.toString())
                    button.performClick()
                    assertEquals(1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }
    @Test fun leaveDismissalStaysHiddenForSamePeriodAndReappearsNextPeriod() {
        context.getSharedPreferences("participant_home_policy", Context.MODE_PRIVATE).edit().clear().commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(fixtureProfile())
                val data = ParticipantHome("fixture-participant", "2028-01-10", false, true, emptyList(), AppState(context).sessionVersion)
                render(activity, data)
                views(activity.window.decorView).filterIsInstance<TextView>().single { it.text.toString() == "Tutup informasi izin" }.performClick()
                render(activity, data)
                assertFalse(labels(activity).any { it == ParticipantHomePresentation.LEAVE_POLICY })
                render(activity, data.copy(date = "2028-02-01"))
                assertTrue(ParticipantHomePresentation.LEAVE_POLICY in labels(activity))
            }
        }
        context.getSharedPreferences("participant_home_policy", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @Test fun revisionAndPendingCardsShowCountsAndOldestDate() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(fixtureProfile())
                render(activity, ParticipantHome("fixture-participant", "2028-01-10", false, true, emptyList(), AppState(context).sessionVersion,
                    revisionCount = 2, oldestRevision = "2028-01-02", pendingCount = 3))
                assertTrue(labels(activity).any { it.contains("2 laporan") && it.contains("2028-01-02") })
                assertTrue(labels(activity).any { it.contains("3 kehadiran") && it.contains("Tidak ada tindakan") })
            }
        }
    }

    private fun labels(activity: MainActivity) = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
