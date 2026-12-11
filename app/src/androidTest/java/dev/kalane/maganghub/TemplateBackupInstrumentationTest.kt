package dev.kalane.maganghub

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.InvocationTargetException

/** Synthetic local fixtures only; no backend requests or attendance mutation. */
@RunWith(AndroidJUnit4::class)
class TemplateBackupInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val template = ReportTemplate("11111111-1111-4111-8111-111111111111", "Synthetic template", "a".repeat(100), "b".repeat(100), "c".repeat(100))
    private fun store() = AutoSubmitStore(context)
    @Before fun prepare() { store().clear(); SessionVault(context).clear() }
    @After fun cleanup() { store().clear(); SessionVault(context).clear(); context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit() }
    private fun merge(items: List<ReportTemplate>) {
        val method = AutoSubmitStore::class.java.methods.singleOrNull { it.name == "importTemplates" }
            ?: run { fail("AutoSubmitStore.importTemplates missing"); error("unreachable") }
        try { method.invoke(store(), items) } catch (error: InvocationTargetException) { throw error.cause ?: error }
    }
    @Test fun mergeIsEncryptedPreservesPlanAndOtherPreferences() {
        store().save(template)
        SessionVault(context).save("synthetic-token", "synthetic-cookie")
        val state = AppState(context)
        state.sessionVersion = 7L
        val elapsed = SystemClock.elapsedRealtime()
        check(state.recordServerClock(JSONObject().put("data", JSONObject().put("datetime", "2026-12-10T15:00:00+00:00").put("timezone", "Asia/Jakarta")).toString(), elapsed, elapsed))
        store().arm(ScheduledReport("22222222-2222-4222-8222-222222222222", "2026-12-10", "33333333-3333-4333-8333-333333333333", 7L, template.id, template.activity, template.lesson, template.obstacles, "ARMED", ""))
        val plan = store().scheduled()
        val unrelated = listOf("maganghub_session_vault", APP_STATE_PREFERENCES).associateWith { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
        merge(listOf(template.copy(name = "Imported synthetic")))
        assertEquals(plan, store().scheduled())
        assertEquals(2, store().templates().size)
        assertEquals(template, store().templates().first())
        assertNotEquals(template.id, store().templates().last().id)
        unrelated.forEach { (name, values) -> assertEquals(values, context.getSharedPreferences(name, Context.MODE_PRIVATE).all) }
        val raw = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all.toString()
        assertFalse(raw.contains("Imported synthetic"))
        assertFalse(raw.contains(template.activity))
        val imported = store().templates()
        val clearSchedule = AutoSubmitStore::class.java.methods.singleOrNull { it.name == "clearSchedule" }
            ?: run { fail("AutoSubmitStore.clearSchedule missing"); error("unreachable") }
        clearSchedule.invoke(store())
        assertNull(store().scheduled())
        assertEquals(imported, store().templates())
    }
    @Test fun invalidOrOverflowImportLeavesCiphertextUntouched() {
        store().save(template)
        val prefs = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE)
        val before = prefs.all.toMap()
        try { merge(listOf(template.copy(name = "Valid"), template.copy(activity = "short"))); fail("Reject whole batch") } catch (_: IllegalArgumentException) { }
        assertEquals(before, prefs.all)
        try { merge(List(20) { template }); fail("Reject overflow") } catch (_: IllegalArgumentException) { }
        assertEquals(before, prefs.all)
    }
    @Test fun previewCancelDoesNothingThenExplicitConfirmationMerges() {
        store().save(template)
        val before = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all.toMap()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            fun preview() { scenario.onActivity { activity ->
                val method = AutoSubmitActivity::class.java.declaredMethods.singleOrNull { it.name == "previewTemplateImport" }
                    ?: run { fail("Import preview missing"); error("unreachable") }
                method.isAccessible = true
                method.invoke(activity, listOf(template.copy(name = "Preview synthetic")))
            } }
            preview()
            assertEquals(before, context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all)
            device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Batal", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
            instrumentation.waitForIdleSync()
            assertEquals(before, context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all)
            preview()
            device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Impor template", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
            val deadline = SystemClock.elapsedRealtime() + 3000
            while (store().templates().size != 2 && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
            assertEquals(2, store().templates().size)
        }
    }
    @Test fun confirmedImportPreservesUnsavedEditorAndSelection() {
        store().save(template)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            fun field(activity: AutoSubmitActivity, name: String) = AutoSubmitActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)
            val deadline = SystemClock.elapsedRealtime() + 5000
            var ready = false
            while (!ready && SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { ready = (field(it, "templateSpinner") as android.widget.Spinner).count == 2 }
                if (!ready) SystemClock.sleep(50)
            }
            assertTrue("Initial templates loaded", ready)
            scenario.onActivity { (field(it, "templateSpinner") as android.widget.Spinner).setSelection(1) }
            instrumentation.waitForIdleSync()
            val edits = listOf("Unsaved B", "B".repeat(120), "L".repeat(130), "O".repeat(140))
            val names = listOf("nameText", "activityText", "lessonText", "obstaclesText")
            scenario.onActivity { activity ->
                names.zip(edits).forEach { (name, text) -> (field(activity, name) as android.widget.EditText).apply { setText(text); setSelection(2, 5) } }
                AutoSubmitActivity::class.java.getDeclaredMethod("previewTemplateImport", List::class.java).apply { isAccessible = true }
                    .invoke(activity, listOf(template.copy(id = "44444444-4444-4444-8444-444444444444", name = "Imported C")))
            }
            device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Impor template", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
            scenario.onActivity { activity ->
                val status = field(activity, "statusView") as android.widget.TextView
                status.requestRectangleOnScreen(android.graphics.Rect(0, 0, status.width, status.height), true)
            }
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textContains("1 template diimpor")), 5000))
            val refreshed = SystemClock.elapsedRealtime() + 5000
            var complete = false
            while (!complete && SystemClock.elapsedRealtime() < refreshed) {
                scenario.onActivity { complete = (field(it, "templateSpinner") as android.widget.Spinner).count == 3 }
                if (!complete) SystemClock.sleep(50)
            }
            assertTrue("Import refresh read back", complete)
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                names.zip(edits).forEach { (name, text) ->
                    val editor = field(activity, name) as android.widget.EditText
                    assertEquals("Unsaved editor $name", text, editor.text.toString())
                    assertEquals(2, editor.selectionStart); assertEquals(5, editor.selectionEnd)
                }
                assertEquals(template.id, field(activity, "selectedTemplateId"))
                assertEquals(1, (field(activity, "templateSpinner") as android.widget.Spinner).selectedItemPosition)
            }
            assertEquals(listOf(template.name, "Imported C"), store().templates().map { it.name })
            assertNull("Import cannot authorize a schedule", store().scheduled())
            assertEquals(0L, AppState(context).lastCheckedAt)
        }
    }
    @Test fun exportWarningMustBeConfirmedBeforeNativeCreateDocument() {
        store().save(template)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        var creates = 0
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CREATE_DOCUMENT) return null
                creates++
                assertTrue(intent.categories.contains(Intent.CATEGORY_OPENABLE))
                assertEquals("application/json", intent.type)
                assertTrue(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val button = find(activity.window.decorView, "template_backup_export") as? Button
                    assertNotNull("Native export button missing", button); button!!.performClick()
                }
                assertEquals(0, creates)
                device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Batal", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
                assertEquals(0, creates)
                scenario.onActivity { activity -> (find(activity.window.decorView, "template_backup_export") as Button).performClick() }
                device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Pilih berkas", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
                instrumentation.waitForIdleSync()
                assertEquals(1, creates)
                assertEquals(listOf(template), store().templates())
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }
    @Test fun safFixtureExportAndImportRoundTripRequiresConfirmation() {
        store().save(template)
        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "synthetic-template-backup-${System.nanoTime()}.json")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("Fixture URI unavailable")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action in listOf(Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT))
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)) else null
        }
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> (find(activity.window.decorView, "template_backup_export") as Button).performClick() }
                device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Pilih berkas", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
                val exported = device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textContains("Template diekspor sebagai JSON")), 5000)
                assertTrue("Export must complete", exported)
                val bytes = resolver.openInputStream(uri)!!.use { it.readBytes() }
                assertEquals(listOf(template), TemplateBackup.decode(bytes))
                val before = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all.toMap()
                scenario.onActivity { activity -> (find(activity.window.decorView, "template_backup_import") as Button).performClick() }
                assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.text("Pratinjau impor template")), 5000))
                assertEquals(before, context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all)
                device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Impor template", java.util.regex.Pattern.CASE_INSENSITIVE))), 3000).click()
                val deadline = SystemClock.elapsedRealtime() + 3000
                while (store().templates().size != 2 && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
                assertEquals(2, store().templates().size)
            }
        } finally { instrumentation.removeMonitor(monitor); resolver.delete(uri, null, null) }
    }
    private fun find(root: View, tag: String): View? {
        if (root.tag == tag) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) find(root.getChildAt(i), tag)?.let { return it }
        return null
    }
    @Test fun safOpenCancellationAndMissingUriDoNotWrite() {
        store().save(template)
        val before = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all.toMap()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_OPEN_DOCUMENT) return null
                assertTrue(intent.categories.contains(Intent.CATEGORY_OPENABLE))
                assertEquals("application/json", intent.type)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val button = find(activity.window.decorView, "template_backup_import") as? Button
                    assertNotNull("Native import button missing", button)
                    button!!.performClick()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val method = AutoSubmitActivity::class.java.getDeclaredMethod("onActivityResult", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java)
                    method.isAccessible = true
                    method.invoke(activity, 2411, Activity.RESULT_OK, Intent())
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
        assertEquals(before, context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE).all)
    }
}
