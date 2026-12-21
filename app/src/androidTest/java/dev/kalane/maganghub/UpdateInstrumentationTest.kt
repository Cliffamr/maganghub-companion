package dev.kalane.maganghub

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Switch
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Updater UI and archive gate only: no network, no install session. */
@RunWith(AndroidJUnit4::class)
class UpdateInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun reset() = context.getSharedPreferences(UpdateScheduler.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    @Before fun isolate() { reset(); SessionVault(context).clear() }
    @After fun cleanup() { reset() }

    @Test fun accountCardShowsVersionChannelSwitchAndCheckButton() {
        val intent = Intent(context, MainActivity::class.java).putExtra("page", "Akun")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val all = views(activity.window.decorView)
                val version = UpdateRepository(activity).currentVersion()
                assertTrue("Installed version shown", all.any { (it as? android.widget.TextView)?.text?.contains("Versi terpasang $version") == true })
                val toggle = all.filterIsInstance<Switch>().single { it.text == "Termasuk pre-release (versi uji)" }
                assertFalse("Stable only by default", toggle.isChecked)
                assertTrue(toggle.height >= NativeUi.dp(activity, 48))
                toggle.performClick()
                assertTrue("Choice persists", UpdateScheduler(activity).includePrerelease)
                val check = all.filterIsInstance<Button>().single { it.text == "Cek update" }
                assertTrue(check.isEnabled && check.height >= NativeUi.dp(activity, 44))
            }
        }
    }

    @Test fun archiveGateRefusesNonApkAndSameVersion() {
        val junk = File(context.cacheDir, "update-test.apk").apply { writeText("bukan apk") }
        try {
            val error = runCatching { UpdateRepository.verifyArchive(context, junk) }.exceptionOrNull()
            assertTrue("$error", error is UpdateException && error.message!!.contains("bukan APK"))
        } finally { junk.delete() }
        // The installed APK passes package and signer checks but is not newer.
        val own = File(context.applicationInfo.sourceDir)
        val error = runCatching { UpdateRepository.verifyArchive(context, own) }.exceptionOrNull()
        assertTrue("$error", error is UpdateException && error.message!!.contains("bukan versi yang lebih baru"))
    }

    @Test fun changingChannelForgetsLastNotifiedVersion() {
        val scheduler = UpdateScheduler(context)
        scheduler.notifiedVersion = "9.9.9"
        scheduler.includePrerelease = true
        assertNull(scheduler.notifiedVersion)
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
