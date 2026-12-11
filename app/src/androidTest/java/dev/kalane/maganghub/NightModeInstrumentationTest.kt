package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Presentation-only fixtures. Never installs credentials, contacts a provider or authorizes a report. */
@RunWith(AndroidJUnit4::class)
class NightModeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun themeType(): Class<*> = try { Class.forName("dev.kalane.maganghub.AppTheme") }
        catch (_: ClassNotFoundException) { fail("System/light/dark native theme selection is not implemented"); throw AssertionError() }
    private fun mode(): String = themeType().getMethod("mode", Context::class.java).invoke(null, context) as String
    private fun choose(value: String) {
        assertEquals(true, themeType().getMethod("setMode", Context::class.java, String::class.java).invoke(null, context, value))
    }
    @Before fun isolate() { SessionVault(context).clear(); context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() { context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().clear().commit(); SessionVault(context).clear() }

    @Test fun defaultFollowsSystemAndExplicitChoicePersistsWithoutTouchingBusinessState() {
        assertEquals("system", mode())
        val state = context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE)
        val before = state.all.toMap()
        for (value in listOf("dark", "light", "system")) {
            choose(value)
            assertEquals(value, mode())
            assertEquals("Theme preference must not mutate authorization or business settings", before, state.all)
            assertFalse(SessionVault(context).hasSession())
        }
        // Corrupt/legacy appearance data cannot override the default or touch business state.
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("mode", "not-a-theme").commit()
        assertEquals("system", mode())
        choose("system")
        ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals("System choice follows the unmodified application configuration",
                    context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
                    activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            }
        }
    }

    @Test fun nativeEditorsDialogsAndContrastFollowDarkAndLightWithoutFakeInvert() {
        for ((value, expected) in listOf("dark" to Configuration.UI_MODE_NIGHT_YES, "light" to Configuration.UI_MODE_NIGHT_NO)) {
            choose(value)
            ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(expected, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                    val background = ColorDrawable(NativeUi.PAGE)
                    assertEquals(value == "dark", luminance(background.color) < 0.15)
                    assertTrue("Primary text contrast", contrast(NativeUi.INK, NativeUi.PAGE) >= 4.5)
                    assertTrue("Secondary surface text contrast", contrast(NativeUi.MUTED, NativeUi.SURFACE) >= 4.5)
                    assertTrue("Input boundary contrast", contrast(NativeUi.CONTROL_BORDER, NativeUi.SURFACE) >= 3)
                    val editor = EditText(activity).apply { hint = "Fixture editor" }
                    val dialog = AlertDialog.Builder(activity).setTitle("Fixture appearance").setView(editor).setPositiveButton("Tutup", null).create()
                    dialog.show()
                    val typed = android.util.TypedValue()
                    activity.theme.resolveAttribute(android.R.attr.colorBackground, typed, true)
                    assertEquals("Native platform background uses actual theme", value == "dark", luminance(typed.data) < 0.15)
                    assertTrue("Native editor text remains visible", contrast(editor.currentTextColor, typed.data) >= 4.5)
                    assertTrue("Native focus/pressed state stays present", activity.window.decorView.findViewWithTag<View>("diagnostics-back").foreground.isStateful)
                    dialog.dismiss()
                }
            }
        }
    }

    @Test fun themeRecreationKeepsUnsavedTemplateEditorWithoutCreatingSendAuthorization() {
        choose("light")
        AutoSubmitStore(context).clear()
        try {
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                val values = linkedMapOf("nameText" to "Fixture belum disimpan", "activityText" to "a".repeat(110),
                    "lessonText" to "b".repeat(120), "obstaclesText" to "c".repeat(130))
                scenario.onActivity { activity -> values.forEach { (field, value) ->
                    (activity.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(activity) as EditText).setText(value)
                } }
                choose("dark")
                scenario.recreate()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals(Configuration.UI_MODE_NIGHT_YES, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                    values.forEach { (field, value) ->
                        assertEquals("Unsaved editor survives theme recreation: $field", value,
                            (activity.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(activity) as EditText).text.toString())
                    }
                }
                assertTrue("Recreation must not save an unapproved template", AutoSubmitStore(context).templates().isEmpty())
                assertNull("Recreation must not authorize a schedule", AutoSubmitStore(context).scheduled())
                assertFalse(SessionVault(context).hasSession())
            }
        } finally { AutoSubmitStore(context).clear() }
    }

    private fun luminance(c: Int): Double {
        fun part(n: Int): Double { val v = n / 255.0; return if (v <= .04045) v / 12.92 else Math.pow((v + .055) / 1.055, 2.4) }
        return .2126 * part(Color.red(c)) + .7152 * part(Color.green(c)) + .0722 * part(Color.blue(c))
    }
    private fun contrast(a: Int, b: Int): Double = (maxOf(luminance(a), luminance(b)) + .05) / (minOf(luminance(a), luminance(b)) + .05)
}
