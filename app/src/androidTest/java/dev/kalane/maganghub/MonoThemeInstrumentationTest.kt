package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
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

/** "Monokrom" presentation only: no credentials, provider requests or business writes. */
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
                    assertTabBar(activity, screen.simpleName)
                }
            }
            // A detail menu: theme window and tokens follow mono too.
            ActivityScenario.launch(AllowanceActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity: Activity ->
                    assertEquals(page, (activity.window.decorView.background as? ColorDrawable)?.color)
                    assertEquals(page, NativeUi.PAGE_END)
                    assertEquals(26, NativeUi.TITLE_SIZE)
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

    /** Only the four tabs, edge to edge at the bottom, and the page ends above them. */
    private fun assertTabBar(activity: Activity, screen: String) {
        val bar = activity.window.decorView.findViewWithTag<View>("tab-bar") as ViewGroup?
        assertNotNull("$screen keeps its tabs at the bottom", bar)
        val tabs = views(bar!!).filter { it.isClickable }
        assertEquals("Nothing else sits in the bar", NativeUi.TABS.map { it.first }, tabs.map { it.contentDescription?.toString() })
        tabs.forEach { assertTrue("Tab target >= 48dp", it.height >= NativeUi.dp(activity, 48)) }
        val page = bar.parent as ViewGroup
        assertEquals("The bar spans the page", page.width, bar.width)
        assertEquals("The bar reaches the bottom edge", page.height, bar.bottom)
        val scroll = views(page).first { it is ScrollView }
        val spots = listOf(scroll, bar).map { view -> IntArray(2).also(view::getLocationInWindow)[1] }
        assertTrue("Content never sits under the bar", spots[0] + scroll.height <= spots[1])
    }

    @Test fun classicUsesTheSameTabBar() {
        assertTrue(AppTheme.setStyle(context, "classic"))
        for (screen in listOf(MainActivity::class.java, HistoryActivity::class.java)) ActivityScenario.launch(screen).use { scenario ->
            instrumentation.waitForIdleSync(); instrumentation.waitForIdleSync()
            scenario.onActivity { assertTabBar(it, screen.simpleName) }
        }
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("style", "not-a-style").commit()
        assertEquals("classic", AppTheme.style(context))
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
