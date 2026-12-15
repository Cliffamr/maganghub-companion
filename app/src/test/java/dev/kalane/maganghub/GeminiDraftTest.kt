package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiDraftTest {
    private fun response(text: String) = JSONObject().put("candidates", JSONArray().put(JSONObject()
        .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))).toString()

    @Test fun parsesTheThreeStructuredFieldsAndRejectsIncompleteAnswers() {
        val fields = JSONObject().put("activity", " Rapat tim. ").put("lesson", "Belajar VLOOKUP.").put("obstacles", "Tidak ada kendala.")
        assertEquals(ReportDraft("Rapat tim.", "Belajar VLOOKUP.", "Tidak ada kendala."), GeminiDraft.parse(response(fields.toString())))
        assertEquals("Rapat tim.", GeminiDraft.parse(response("```json\n$fields\n```"))?.activity)
        assertNull(GeminiDraft.parse(response(JSONObject().put("activity", "x").put("lesson", "y").toString())))
        assertNull(GeminiDraft.parse("{\"error\":{}}"))
        assertNull(GeminiDraft.parse("bukan json"))
    }

    @Test fun requestAsksForJsonWithAllThreeFieldsAndKeepsTheKeyOutOfTheBody() {
        val body = JSONObject(GeminiDraft.requestBody(GeminiDraft.prompt("2026-12-15", "rapat tim", null)))
        val config = body.getJSONObject("generationConfig")
        assertEquals("application/json", config.getString("responseMimeType"))
        assertEquals(listOf("activity", "lesson", "obstacles"), config.getJSONObject("responseSchema").getJSONArray("required").let { a -> (0 until a.length()).map(a::getString) })
        assertFalse(body.toString().contains("AIza"))
    }

    @Test fun revisionIncludesTheCurrentDraftOnlyWhenThereIsOne() {
        assertFalse(GeminiDraft.prompt("2026-12-15", "rapat", ReportDraft("", "", "")).contains("Draf saat ini"))
        assertTrue(GeminiDraft.prompt("2026-12-15", "lebih singkat", ReportDraft("a", "b", "c")).contains("Draf saat ini"))
    }

    @Test fun onlyPlausibleApiKeysAreAccepted() {
        assertTrue(GeminiDraft.validKey("AIzaSyA1234567890abcdefghijklmnopqrstu"))
        assertFalse(GeminiDraft.validKey("short"))
        assertFalse(GeminiDraft.validKey("AIza key with spaces 1234567890"))
    }
}
