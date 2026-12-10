package dev.kalane.maganghub

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfficialLogoutInstrumentationTest {
    private fun type(): Class<out Activity> = try { Class.forName("dev.kalane.maganghub.OfficialLogoutActivity").asSubclass(Activity::class.java) }
        catch (_: ClassNotFoundException) { fail("Official logout requires an explicit native confirmation before any API or SSO WebView"); error("unreachable") }

    @Test fun openingRecreatingAndCancellingNeverDisconnectsOrCreatesWebView() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val before = AppState(context).sessionVersion
        ActivityScenario.launch(type()).use { scenario ->
            scenario.onActivity { activity ->
                val views = views(activity.window.decorView)
                assertFalse(views.any { it is WebView })
                val button = views.filterIsInstance<Button>().single { it.text.toString() == "Keluar dari Monev dan SSO" }
                button.performClick()
                val field = activity.javaClass.getDeclaredField("confirmation").apply { isAccessible = true }
                val dialog = field.get(activity) as AlertDialog
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                assertEquals(before, AppState(context).sessionVersion)
                assertFalse(views(activity.window.decorView).any { it is WebView })
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertEquals(before, AppState(context).sessionVersion)
                assertFalse(views(activity.window.decorView).any { it is WebView })
                assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == "Keluar akun resmi" })
            }
        }
    }

    @Test fun confirmedFixtureFailureClearsVaultGenerationAndSchedulersWithoutExternalAuthentication() {
        val context: Context = ApplicationProvider.getApplicationContext()
        SessionVault(context).save("fixture-logout-only", "")
        AppState(context).enabled = true
        val before = AppState(context).sessionVersion
        val requests = mutableListOf<AttendanceRequest>()
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                requests += request
                return AttendanceResponse(503, "fixture")
            }
        }
        try {
            val cls = Class.forName("dev.kalane.maganghub.OfficialLogoutRepository")
            val constructor = cls.getDeclaredConstructor(Context::class.java, AttendanceTransport::class.java).apply { isAccessible = true }
            val repository = constructor.newInstance(context, transport)
            val result = cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, true)
            assertEquals(503, result.javaClass.getMethod("getHttpStatus").invoke(result))
            assertEquals(true, result.javaClass.getMethod("getLocalDisconnected").invoke(result))
            assertEquals(1, requests.size)
            assertEquals("/auth/logout", requests.single().path)
            assertEquals("fixture-logout-only", requests.single().credentials?.accessToken)
            assertFalse(SessionVault(context).hasSession())
            assertTrue(AppState(context).sessionVersion > before)
            assertFalse(AppState(context).enabled)
        } finally { SessionVault(context).clear() }
    }

    @Test fun rotationDuringLogoutRetainsOutcomeAndOffersSsoWithoutRepeatingLocalDisconnect() {
        val context: Context = ApplicationProvider.getApplicationContext()
        SessionVault(context).clear() // No credentials: real repository must not send an external request.
        val before = AppState(context).sessionVersion
        val locked = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val worker = Thread {
            synchronized(SessionVault.SESSION_LOCK) {
                locked.countDown()
                release.await(20, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        try {
            ActivityScenario.launch(type()).use { scenario ->
                worker.start()
                assertTrue("Session lock not acquired", locked.await(5, java.util.concurrent.TimeUnit.SECONDS))
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<Button>()
                        .single { it.text.toString() == "Keluar dari Monev dan SSO" }.performClick()
                    val dialog = activity.javaClass.getDeclaredField("confirmation").apply { isAccessible = true }.get(activity) as AlertDialog
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                }
                scenario.recreate() // Repository remains blocked until the old Activity is destroyed.
                release.countDown()
                var ready = false
                val deadline = android.os.SystemClock.uptimeMillis() + 18_000
                while (!ready && android.os.SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity { activity ->
                        assertFalse("SSO must still require an explicit tap", views(activity.window.decorView).any { it is WebView })
                        ready = views(activity.window.decorView).filterIsInstance<Button>()
                            .any { it.text.toString() == "Lanjutkan logout SSO resmi" }
                    }
                    if (!ready) android.os.SystemClock.sleep(100)
                }
                assertTrue("Rotated logout lost its result/SSO continuation", ready)
                assertEquals("Logout must not be repeated after recreation", before + 1, AppState(context).sessionVersion)
                assertFalse(SessionVault(context).hasSession())
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertTrue(views(activity.window.decorView).filterIsInstance<Button>()
                        .any { it.text.toString() == "Lanjutkan logout SSO resmi" })
                    assertEquals(before + 1, AppState(context).sessionVersion)
                    assertFalse(views(activity.window.decorView).any { it is WebView })
                }
            }
        } finally { release.countDown(); if (worker.isAlive) worker.join(5_000); SessionVault(context).clear() }
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
