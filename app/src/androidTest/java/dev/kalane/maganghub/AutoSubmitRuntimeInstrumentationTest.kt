package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoSubmitRuntimeInstrumentationTest {
    @Test fun schedulerIsOptInAndCannotExecuteWithoutSession() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        val schedulerType = try { Class.forName("dev.kalane.maganghub.AutoSubmitScheduler") }
            catch (_: ClassNotFoundException) { fail("Scheduled runtime is not implemented"); return }
        val scheduler = schedulerType.getConstructor(Context::class.java).newInstance(context)
        schedulerType.getMethod("cancel").invoke(scheduler)
        val storeType = Class.forName("dev.kalane.maganghub.AutoSubmitStore")
        val store = storeType.getConstructor(Context::class.java).newInstance(context)
        storeType.getMethod("clear").invoke(store)
        assertNull(storeType.getMethod("scheduled").invoke(store))
        val state = AppState(context)
        assertFalse(state.enabled)
    }
}
