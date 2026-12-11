package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class TemplateBackupTest {
    private val template = ReportTemplate("11111111-1111-4111-8111-111111111111", "Synthetic template", "a".repeat(100), "b".repeat(100), "c".repeat(100))
    private fun call(name: String, value: Any): Any {
        val type = try { Class.forName("dev.kalane.maganghub.TemplateBackup") }
        catch (_: ClassNotFoundException) { fail("TemplateBackup codec is not implemented"); error("unreachable") }
        val method = type.methods.single { it.name == name && it.parameterCount == 1 }
        return try { method.invoke(type.getField("INSTANCE").get(null), value) }
        catch (error: InvocationTargetException) { throw error.cause ?: error }
    }
    @Test fun exportRoundTripsOnlyTemplateContent() {
        val encoded = call("encode", listOf(template)) as ByteArray
        val json = String(encoded, Charsets.UTF_8)
        assertTrue(json.contains("Synthetic template"))
        listOf("accessToken", "cookie", "account", "profile", "scheduled", "consent", "GPS").forEach { assertFalse(json.contains(it)) }
        assertEquals(listOf(template), call("decode", encoded))
    }
}
