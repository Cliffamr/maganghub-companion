package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class TemplateBackupTest {
    @Test fun leaveTemplateKeepsReasonWithoutPresentReport() {
        val reason = "Izin ".repeat(21).trim()
        val json = """{"schema":1,"templates":[{"id":"${template.id}","name":"Izin","activity":"","lesson":"","obstacles":"","leaveReason":"$reason"}]}"""
        val items = TemplateBackup.decode(json.toByteArray())
        val encoded = TemplateBackup.encode(items)
        assertEquals(reason, org.json.JSONObject(String(encoded)).getJSONArray("templates").getJSONObject(0).getString("leaveReason"))
        assertEquals(items, TemplateBackup.decode(encoded))
        rejected(json.replace(reason, "x".repeat(99)))
        rejected(json.replace(reason, "x".repeat(5001)))
        rejected(json.replace("\"activity\":\"\"", "\"activity\":\"${template.activity}\""))
    }

    private val template = ReportTemplate("11111111-1111-4111-8111-111111111111", "Synthetic template", "a".repeat(100), "b".repeat(100), "c".repeat(100))
    private fun call(name: String, value: Any): Any {
        val type = try { Class.forName("dev.kalane.maganghub.TemplateBackup") }
        catch (_: ClassNotFoundException) { fail("TemplateBackup codec is not implemented"); error("unreachable") }
        val method = type.methods.single { it.name == name && it.parameterCount == 1 }
        return try { method.invoke(type.getField("INSTANCE").get(null), value) }
        catch (error: InvocationTargetException) { throw error.cause ?: error }
    }
    private fun rejected(text: String) {
        try { call("decode", text.toByteArray(Charsets.UTF_8)); fail("Untrusted input accepted: $text") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
    @Test fun rejectsUnknownSchemaInjectedFieldsAndMalformedJson() {
        val valid = String(call("encode", listOf(template)) as ByteArray, Charsets.UTF_8)
        listOf("accessToken", "cookie", "account", "profile", "scheduled", "consent", "GPS").forEach { key ->
            rejected(valid.replaceFirst("{", "{\"$key\":\"injected\","))
            rejected(valid.replace("\"name\":", "\"$key\":\"injected\",\"name\":"))
        }
        rejected(valid.replace("\"schema\":1", "\"schema\":2"))
        rejected(valid.replace("\"schema\":1", "\"schema\":\"1\""))
        rejected(valid + " trailing")
        rejected(valid.replaceFirst("{", "{/* comment */"))
        rejected(valid.replace('"', '\''))
        rejected(valid.replace("\"schema\":1", "\"schema\":1,\"schema\":1"))
        rejected(valid.replace("\"name\":\"Synthetic template\"", "\"name\":null"))
        rejected("{}")
        rejected(" ".repeat(1_048_577))
    }
    @Test fun validatesEveryTemplateAndAllBounds() {
        fun invalid(items: List<ReportTemplate>) {
            try { call("encode", items); fail("Invalid export accepted") } catch (_: IllegalArgumentException) { }
        }
        invalid(listOf(template.copy(name = " ")))
        invalid(listOf(template.copy(name = "n".repeat(81))))
        invalid(listOf(template.copy(id = "invalid")))
        invalid(listOf(template, template.copy(activity = "a".repeat(99))))
        invalid(listOf(template.copy(lesson = "a".repeat(5001))))
        invalid(List(21) { template })
        val text = String(call("encode", listOf(template)) as ByteArray, Charsets.UTF_8)
        rejected(text.replace("\"activity\":\"${template.activity}\"", "\"activity\":\"short\""))
        val array = text.substringAfter("\"templates\":").substringBeforeLast('}')
        rejected("{\"schema\":1,\"templates\":[${array.drop(1).dropLast(1)},${array.drop(1).dropLast(1)}]}")
        val escaped = template.copy(name = "Quote \" newline\n Unicode 字")
        assertEquals(listOf(escaped), call("decode", call("encode", listOf(escaped))))
    }
    @Test fun exportRoundTripsOnlyTemplateContent() {
        val encoded = call("encode", listOf(template)) as ByteArray
        val json = String(encoded, Charsets.UTF_8)
        assertTrue(json.contains("Synthetic template"))
        listOf("accessToken", "cookie", "account", "profile", "scheduled", "consent", "GPS").forEach { assertFalse(json.contains(it)) }
        assertEquals(listOf(template), call("decode", encoded))
    }
}
