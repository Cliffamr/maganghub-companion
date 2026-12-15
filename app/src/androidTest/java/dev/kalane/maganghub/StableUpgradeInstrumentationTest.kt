package dev.kalane.maganghub

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Only explicit two-phase CI runs touch fixture state; no network, activities or business writes. */
@RunWith(AndroidJUnit4::class)
class StableUpgradeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val template = ReportTemplate("66666666-6666-4666-8666-666666666666", "Upgrade fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))

    @Test fun encryptedStateSurvivesReleaseReplacement() {
        val phase = InstrumentationRegistry.getArguments().getString("upgrade_phase")
        assumeTrue(phase in setOf("seed", "verify"))
        if (phase == "seed") {
            assertEquals("Seed must exercise the published old version", "0.12.0", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
            AutoSubmitStore(context).clear()
            AutoSubmitStore(context).save(template)
            SessionVault(context).save("fixture-stable-upgrade-only", "")
            AttendanceDraftStore(context).clear()
            val drafts = AttendanceDraftStore(context)
            val partial = AttendanceInput("PRESENT", "Upgrade partial fixture", "", "", "", false)
            drafts.save("upgrade-owner", "2026-12-10", partial, drafts.revision("upgrade-owner", "2026-12-10"))
            assertTrue(context.getSharedPreferences("stable_upgrade_fixture", Context.MODE_PRIVATE).edit().putBoolean("persisted", true).commit())
            assertEquals(template, AutoSubmitStore(context).templates().single())
            return
        }
        try {
            assertEquals("Replacement must exercise the newly built version", "0.13.0", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
            assertEquals("Published variant must not be debuggable", 0, context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
            assertTrue("Update must preserve preferences without uninstall", context.getSharedPreferences("stable_upgrade_fixture", Context.MODE_PRIVATE).getBoolean("persisted", false))
            assertEquals("Update must preserve the encrypted template and Keystore", template, AutoSubmitStore(context).templates().single())
            assertEquals("Update must preserve encrypted session", "fixture-stable-upgrade-only", SessionVault(context).credentials()?.accessToken)
            assertEquals("Update must preserve encrypted partial drafts", "Upgrade partial fixture", AttendanceDraftStore(context).load("upgrade-owner", "2026-12-10")?.activity)
        } finally {
            SessionVault(context).clear()
            AutoSubmitStore(context).clear()
            AttendanceDraftStore(context).clear()
            context.getSharedPreferences("stable_upgrade_fixture", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
