package dev.kalane.maganghub

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Local rendering only: no credentials or provider requests. */
@RunWith(AndroidJUnit4::class)
class StatusWidgetInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before @After fun signOut() { SessionVault(context).clear() }

    @Test fun signedOutWidgetInflatesAndAsksToLogIn() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = StatusWidget.views(context).apply(context, FrameLayout(context))
            assertEquals("Belum login", view.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals("Buka aplikasi untuk login resmi", view.findViewById<TextView>(R.id.widget_detail).text.toString())
        }
        StatusWidget.refresh(context) // No widget placed in the emulator: must be a safe no-op.
    }

    @Test fun systemRegistersTheWidgetProvider() {
        val providers = android.appwidget.AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(context.packageName, null)
        assertEquals(listOf(StatusWidget::class.java.name), providers.map { it.provider.className })
    }
}
