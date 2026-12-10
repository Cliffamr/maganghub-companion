package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.os.SystemClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException

/** Real AndroidKeyStore fixture tests; no login, network, or attendance mutation. */
@RunWith(AndroidJUnit4::class)
class AutoSubmitStoreInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val ownerId = "11111111-1111-4111-8111-111111111111"
    private val templateId = "22222222-2222-4222-8222-222222222222"
    private val reportId = "33333333-3333-4333-8333-333333333333"
    private val activity = "fixture activity that was actually done ".repeat(3).trim()
    private val lesson = "fixture lesson learned from actual work ".repeat(3).trim()
    private val obstacles = "fixture obstacles encountered during actual work ".repeat(3).trim()

    @Before
    fun clearFixtureStore() {
        invokeStore("clear")
        synchronized(SessionVault.SESSION_LOCK) { SessionVault(context).clear() }
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        AppState(context).sessionVersion = 0L
    }

    @After
    fun cleanupFixtureStore() {
        invokeStore("clear")
        synchronized(SessionVault.SESSION_LOCK) { SessionVault(context).clear() }
    }

    private fun store(): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.AutoSubmitStore")
        } catch (_: ClassNotFoundException) {
            fail("AutoSubmitStore is not implemented")
            error("unreachable")
        }
        val constructor = type.constructors.singleOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == Context::class.java && !it.isSynthetic
        } ?: error("AutoSubmitStore must expose one public Context constructor")
        return constructor.newInstance(context)
    }

    private fun model(name: String, vararg args: Any?): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.$name")
        } catch (_: ClassNotFoundException) {
            fail("$name is not implemented")
            error("unreachable")
        }
        val constructor = type.constructors.singleOrNull { it.parameterCount == args.size && !it.isSynthetic }
            ?: error("$name must expose one public nonsynthetic constructor")
        return constructor.newInstance(*args)
    }

    private fun template(id: String = templateId, name: String = "Fixture template"): Any = model(
        "ReportTemplate", id, name, activity, lesson, obstacles
    )

    private fun report(state: String = "ARMED"): Any = model(
        "ScheduledReport",
        reportId,
        "2026-12-10",
        ownerId,
        7L,
        templateId,
        activity,
        lesson,
        obstacles,
        state,
        ""
    )

    private fun invokeStore(name: String, vararg args: Any?): Any? {
        val target = store()
        val method = target.javaClass.methods.singleOrNull {
            it.name == name && it.parameterCount == args.size && !it.isSynthetic
        } ?: error("AutoSubmitStore.$name signature not found")
        return try {
            method.invoke(target, *args)
        } catch (error: InvocationTargetException) {
            throw (error.cause ?: error)
        }
    }

    @Test
    fun freshStoreIsEmptyAndTemplatePersistsEncryptedAcrossInstances() {
        val first = store()
        val templates = first.javaClass.getMethod("templates").invoke(first) as List<*>
        assertTrue(templates.isEmpty())
        first.javaClass.getMethod("save", Class.forName("dev.kalane.maganghub.ReportTemplate"))
            .invoke(first, template())

        val second = store()
        val restored = second.javaClass.getMethod("templates").invoke(second) as List<*>
        assertEquals(1, restored.size)
        assertEquals(templateId, restored.single()!!.javaClass.getMethod("getId").invoke(restored.single()))

        val prefs = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE)
        val raw = prefs.all.values.joinToString("|")
        assertFalse(raw.contains(activity))
        assertFalse(raw.contains(lesson))
        assertFalse(raw.contains(obstacles))
    }

    @Test
    fun saveRejectsInvalidUuidAndEnforcesTwentyTemplateLimit() {
        val templateType = Class.forName("dev.kalane.maganghub.ReportTemplate")
        val save = store().javaClass.getMethod("save", templateType)
        try {
            save.invoke(store(), template("not-a-uuid"))
            fail("invalid UUID must be rejected")
        } catch (_: InvocationTargetException) {
            // expected validation failure
        }
        for (index in 0 until 20) {
            val id = "%08d-0000-4000-8000-000000000000".format(index + 1)
            save.invoke(store(), template(id, "Fixture $index"))
        }
        assertEquals(20, (store().javaClass.getMethod("templates").invoke(store()) as List<*>).size)
        try {
            save.invoke(store(), template("44444444-4444-4444-8444-444444444444", "Fixture overflow"))
            fail("twenty-template limit must be enforced")
        } catch (_: InvocationTargetException) {
            // expected bounded-store failure
        }
    }

    @Test
    fun deleteArmedTemplateCancelsPlanButClaimedPlanSurvives() {
        val target = store()
        val templateType = Class.forName("dev.kalane.maganghub.ReportTemplate")
        target.javaClass.getMethod("save", templateType).invoke(target, template())
        fixtureSession()
        val reportType = Class.forName("dev.kalane.maganghub.ScheduledReport")
        target.javaClass.getMethod("arm", reportType).invoke(target, report())
        target.javaClass.getMethod("delete", String::class.java).invoke(target, templateId)
        assertEquals("CANCELLED", target.javaClass.getMethod("scheduled").invoke(target)!!.javaClass
            .getMethod("getState").invoke(target.javaClass.getMethod("scheduled").invoke(target)))

        target.javaClass.getMethod("save", templateType).invoke(target, template())
        target.javaClass.getMethod("arm", reportType).invoke(target, report())
        val claimed = target.javaClass.getMethod("claim", String::class.java, Long::class.javaPrimitiveType)
            .invoke(target, reportId, 7L)
        assertNotNull(claimed)
        target.javaClass.getMethod("delete", String::class.java).invoke(target, templateId)
        assertEquals("CLAIMED", target.javaClass.getMethod("scheduled").invoke(target)!!.javaClass
            .getMethod("getState").invoke(target.javaClass.getMethod("scheduled").invoke(target)))
    }

    @Test fun claimIsPersistentAndUncertainCannotBeArmedAgain() {
        fixtureSession()
        invokeStore("save", template())
        invokeStore("arm", report())
        assertNotNull(invokeStore("claim", reportId, 7L))
        org.junit.Assert.assertNull(invokeStore("claim", reportId, 7L))
        invokeStore("finish", reportId, "UNCERTAIN", "Periksa riwayat sebelum melanjutkan.")
        try { invokeStore("arm", report()); fail("Uncertain write must not be rearmed") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun tamperedCiphertextFailsClosedWithoutOverwriting() {
        invokeStore("save", template())
        val prefs = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE)
        prefs.edit().putString("ciphertext", "invalid-ciphertext").commit()
        try { invokeStore("templates"); fail("Corrupt store must not look empty") }
        catch (_: IllegalStateException) { }
        try { invokeStore("save", template()); fail("Corrupt store must not be overwritten") }
        catch (_: IllegalStateException) { }
        assertEquals("invalid-ciphertext", prefs.getString("ciphertext", ""))
    }

    private fun fixtureSession() {
        synchronized(SessionVault.SESSION_LOCK) {
            SessionVault(context).save("fixture-token", "")
            val state = AppState(context)
            state.sessionVersion = 7L
            val elapsed = SystemClock.elapsedRealtime()
            check(state.recordServerClock(
                JSONObject().put("data", JSONObject()
                    .put("datetime", "2026-12-10T15:00:00+00:00")
                    .put("timezone", "Asia/Jakarta")).toString(), elapsed, elapsed
            ))
        }
    }
}
