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
            assertEquals("Signed out: no scheduled-send line", android.view.View.GONE, view.findViewById<TextView>(R.id.widget_auto).visibility)
            assertEquals("Signed out shows the attention badge", "!", view.findViewById<TextView>(R.id.widget_badge).text.toString())
            assertEquals(android.graphics.Color.WHITE, view.findViewById<TextView>(R.id.widget_title).currentTextColor)
            val reminder = view.findViewById<TextView>(R.id.widget_reminder).text.toString()
            assertEquals(true, reminder.startsWith("Pengingat "))
        }
        StatusWidget.refresh(context) // No widget placed in the emulator: must be a safe no-op.
    }

    @Test fun transparentStyleInflatesWithWhiteTitle() {
        val state = AppState(context)
        state.widgetClear = true
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val view = StatusWidget.views(context).apply(context, FrameLayout(context))
                val title = view.findViewById<TextView>(R.id.widget_title)
                assertEquals("Belum login", title.text.toString())
                assertEquals(android.graphics.Color.WHITE, title.currentTextColor)
            }
        } finally { state.widgetClear = false }
    }

    @Test fun systemRegistersTheWidgetProvider() {
        val providers = android.appwidget.AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(context.packageName, null)
        assertEquals(listOf(StatusWidget::class.java.name), providers.map { it.provider.className })
    }
}
