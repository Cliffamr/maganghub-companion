package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** "Kaca monokrom" presentation only: no credentials, provider requests or business writes. */
@RunWith(AndroidJUnit4::class)
class MonoThemeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun reset() = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().clear().commit()
    @Before fun isolate() { reset(); SessionVault(context).clear() }
    @After fun cleanup() { reset() }

    @Test fun monoReachesTabsAndDetailScreensInDarkAndLight() {
        assertEquals("Classic stays the default", "classic", AppTheme.style(context))
        for (mode in listOf("dark", "light")) {
            assertTrue(AppTheme.setMode(context, mode)); assertTrue(AppTheme.setStyle(context, "mono"))
            val page = if (mode == "dark") 0xFF000000.toInt() else 0xFFF2F2F7.toInt()
            for (screen in listOf(MainActivity::class.java, HistoryActivity::class.java)) ActivityScenario.launch(screen).use { scenario ->
                instrumentation.waitForIdleSync(); instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals("$mode page", page, NativeUi.PAGE)
                    val dock = activity.window.decorView.findViewWithTag<View>("glass-dock") as LiquidGlass?
                    assertNotNull("${screen.simpleName} floats its tabs on liquid glass", dock)
                    if (Build.VERSION.SDK_INT >= 31) assertTrue("Android 12+ blurs behind the dock", dock!!.blurring)
                    val tabs = views(dock!!).filter { it.isClickable && it.contentDescription?.toString() in NativeUi.TABS.map { t -> t.first } }
                    assertEquals(4, tabs.size)
                    tabs.forEach { assertTrue("Tab target >= 48dp", it.height >= NativeUi.dp(activity, 48)) }
                    val scroll = (dock.parent as ViewGroup).getChildAt(0) as ScrollView
                    assertTrue("Last row can scroll above the dock", scroll.paddingBottom >= dock.height && !scroll.clipToPadding)
                    if (activity is MainActivity) {
                        val card = views(dock).firstOrNull { it.contentDescription?.startsWith("Status hari ini") == true }
                        assertNotNull("Floating status card sits in the dock", card)
                        assertTrue("Card target >= 48dp", card!!.height >= NativeUi.dp(activity, 48) && card.isClickable)
                        assertTrue("Signed out: the widget's copy", views(card).any { (it as? android.widget.TextView)?.text?.contains("Belum login") == true })
                        assertTrue(card.performClick())
                        assertFalse("Signed out tap stays in the app", activity.isFinishing)
                    }
                }
            }
            // A detail menu: theme window and tokens follow mono too.
            ActivityScenario.launch(AllowanceActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity: Activity ->
                    assertEquals(page, (activity.window.decorView.background as? ColorDrawable)?.color)
                    assertEquals(page, NativeUi.PAGE_END)
                    assertEquals(30, NativeUi.TITLE_SIZE)
                }
            }
        }
    }

    @Test fun widgetFollowsMonoUnlessTransparent() {
        val state = AppState(context)
        assertTrue(AppTheme.setStyle(context, "mono"))
        try {
            for (clear in listOf(false, true)) {
                state.widgetClear = clear
                instrumentation.runOnMainSync {
                    val root = StatusWidget.views(context).apply(context, android.widget.FrameLayout(context))
                    val fill = (root.background as? android.graphics.drawable.GradientDrawable)?.color?.defaultColor
                    if (clear) assertNotEquals("Transparent widget keeps its own look", 0xFF1C1C1E.toInt(), fill)
                    else assertEquals("Mono widget is graphite", 0xFF1C1C1E.toInt(), fill)
                }
            }
        } finally { state.widgetClear = false }
    }

    @Test fun classicKeepsStackedNavigation() {
        assertTrue(AppTheme.setStyle(context, "classic"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNull(it.window.decorView.findViewWithTag<View>("glass-dock")) }
        }
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("style", "not-a-style").commit()
        assertEquals("classic", AppTheme.style(context))
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
