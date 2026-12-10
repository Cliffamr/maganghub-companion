package dev.kalane.maganghub

import android.content.Context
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

@RunWith(AndroidJUnit4::class)
class AccountFailureInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun reset() { SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() { reset() }

    private fun failAccount(activity: MainActivity, message: String, version: Long = AppState(context).sessionVersion, retryable: Boolean = false) {
        val method = activity.javaClass.declaredMethods.firstOrNull {
            it.name.substringBefore('$') == "applyAccountFailure" && it.parameterTypes.size == 2
        }
        assertNotNull("Account failure must have a persistent safe UI state, not only a truncated toast", method)
        method!!.apply { isAccessible = true }.invoke(activity, AttendanceRepositoryException(message, retryable = retryable), version)
    }
    private fun account(activity: MainActivity) {
        val label = views(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Akun" }
        var target: View? = label
        while (target != null && !target.isClickable) target = target.parent as? View
        assertTrue(target!!.performClick())
    }
    private fun labels(activity: MainActivity) = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test fun failedProfileIsUnverifiedAndErrorStaysVisibleAfterSwitchingTabs() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val error = "Akses profil ditolak (HTTP 403). Periksa akses akun melalui login resmi."
                failAccount(activity, error)
                account(activity)
                assertTrue("Profile failure must not claim no login", "Profil belum berhasil dimuat" in labels(activity))
                assertFalse("Belum masuk" in labels(activity))
                assertTrue("Full error must stay on screen, not only toast", error in labels(activity))
                account(activity)
                assertTrue(error in labels(activity))
            }
        }
    }
    @Test fun transientFailurePreservesVerifiedIdentityButNeverAnotherSession() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(JSONObject().put("id", "fixture-own").put("name", "Peserta Sintetis").put("user_type", "peserta"))
                failAccount(activity, "Layanan profil belum tersedia (HTTP 503). Coba lagi nanti.", retryable = true)
                account(activity)
                assertTrue("Verified same-session identity must survive retry failure", "Peserta Sintetis" in labels(activity))
                AppState(context).bumpSessionVersion()
                failAccount(activity, "Profil sesi baru belum dapat dimuat.")
                assertFalse("Previous account must never survive a session change", "Peserta Sintetis" in labels(activity))
            }
        }
    }
    @Test fun rejectedRoleClearsPreviouslyVerifiedIdentity() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(JSONObject().put("id", "fixture-own").put("name", "Peserta Sintetis").put("user_type", "peserta"))
                failAccount(activity, "Fitur ini hanya untuk akun peserta.")
                account(activity)
                assertFalse("Invalid role must invalidate the old profile, not look transient", "Peserta Sintetis" in labels(activity))
            }
        }
    }
    @Test fun oldGenerationFailureCannotLeaveLoadingLockedOrOldIdentityVisible() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val old = AppState(context).sessionVersion
                activity.renderProfile(JSONObject().put("id", "fixture-old").put("name", "Identitas Lama").put("user_type", "peserta"))
                val field = activity.javaClass.getDeclaredField("loading").apply { isAccessible = true }
                field.setBoolean(activity, true)
                AppState(context).bumpSessionVersion()
                failAccount(activity, "Hasil sesi lama diabaikan.", old)
                account(activity)
                assertFalse("Old request must not lock the next synchronization", field.getBoolean(activity))
                assertFalse("Old account cannot remain after session replacement", "Identitas Lama" in labels(activity))
            }
        }
    }

    @Test fun expiredProfileRequiresLoginWithoutErasingLocalSessionSilently() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderProfile(JSONObject().put("id", "fixture-own").put("name", "Peserta Sintetis").put("user_type", "peserta"))
                failAccount(activity, "Sesi resmi tidak diterima (HTTP 401). Masuk kembali ke SIAPKerja.")
                account(activity)
                assertFalse("Unauthorized identity is no longer verified", "Peserta Sintetis" in labels(activity))
                assertTrue(labels(activity).any { it.contains("HTTP 401") })
            }
        }
    }
}
