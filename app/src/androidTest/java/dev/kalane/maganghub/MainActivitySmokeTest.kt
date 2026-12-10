package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @Test fun nativeHomeLaunchesWithoutLoginOrNetwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull("Native status view must exist", activity.findViewById<android.view.View>(0x1001))
                assertNotNull("Open attendance action must exist", activity.findViewById<android.view.View>(0x1002))
                assertNotNull("Enable reminders switch must exist", activity.findViewById<android.view.View>(0x1003))
            }
            val output = java.io.File(context.getExternalFilesDir(null), "native-home.png")
            assertTrue(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(output))
        }
    }

    @Test fun nativeRustLibraryEvaluatesUnconfiguredStateSafely() {
        val type = try { Class.forName("dev.kalane.maganghub.RustCore") }
            catch (_: ClassNotFoundException) { fail("Rust JNI bridge is not implemented"); return }
        val instance = type.getField("INSTANCE").get(null)
        val result = org.json.JSONObject(type.getMethod("evaluate", String::class.java).invoke(instance, "{}") as String)
        assertEquals("unknown", result.getString("status"))
        assertFalse(result.getBoolean("remind"))
        assertFalse(result.getBoolean("alarm"))
    }
}
