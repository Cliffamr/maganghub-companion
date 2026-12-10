package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic fixtures only. No production schema, accounts, answers, or HTTP. */
class SurveyRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var role = "peserta"
        var list = JSONObject().put("data", JSONArray().put(row("fixture", "AVAILABLE")))
        var detail = JSONObject().put("data", JSONObject().put("id", "fixture").put("version_id", 7)
            .put("schema", JSONObject().put("elements", JSONArray().put(JSONObject().put("type", "text").put("name", "note")))))
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            return AttendanceResponse(200, when (request.path) {
                "/users/me" -> JSONObject().put("data", JSONObject().put("id", "synthetic-participant").put("user_type", role)).toString()
                "/surveys" -> list.toString()
                "/surveys/fixture" -> detail.toString()
                else -> "{}"
            })
        }
    }
    private fun repository(t: AttendanceTransport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.SurveyRepository") }
        catch (_: ClassNotFoundException) { fail("SurveyRepository belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    }
    @Suppress("UNCHECKED_CAST") private fun load(r: Any) = r.javaClass.getMethod("load").invoke(r) as List<JSONObject>
    private fun detail(r: Any, id: Any) = r.javaClass.getMethod("detail", Any::class.java).invoke(r, id) as JSONObject
    private fun rejected(block: () -> Unit) {
        try { block(); fail("Data tidak sah harus ditolak") }
        catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
    }
    @Test fun listAndDetailUseFirstPartyPathsWithoutQueryAndPreserveSchemaAndScalarVersion() {
        val t = Transport(); val r = repository(t)
        val rows = load(r)
        assertEquals(7, detail(r, rows.single().get("id")).get("version_id"))
        assertEquals(listOf("/users/me", "/surveys", "/surveys/fixture"), t.requests.map { it.path })
        assertTrue(t.requests.all { it.method == "GET" && it.query.isEmpty() && it.body == null })
    }
    @Test fun missingAndNullListDataMeanEmptyButMalformedListDoesNot() {
        for (root in listOf(JSONObject(), JSONObject().put("data", JSONObject.NULL))) {
            assertTrue(load(repository(Transport().apply { list = root })).isEmpty())
        }
        rejected { load(repository(Transport().apply { list = JSONObject().put("data", "wrong") })) }
    }
    @Test fun selectionPrefersTruthyCurrentThenAvailableThenFirst() {
        val r = repository(Transport())
        val method = r.javaClass.getMethod("initial", List::class.java)
        val available = row("available", "AVAILABLE")
        val current = row("current", "NOT_OPEN").put("is_current", "yes")
        assertEquals("current", (method.invoke(r, listOf(available, current)) as JSONObject).get("id"))
        assertEquals("available", (method.invoke(r, listOf(row("waiting", "NOT_OPEN"), available)) as JSONObject).get("id"))
        assertEquals("waiting", (method.invoke(r, listOf(row("waiting", "NOT_OPEN"))) as JSONObject).get("id"))
        assertNull(method.invoke(r, emptyList<JSONObject>()))
    }
    @Test fun onlyAvailableIdFromLatestListMayFetchDetail() {
        for (state in listOf("NOT_OPEN", "COMPLETED", "UNKNOWN", "")) {
            val t = Transport().apply { list = JSONObject().put("data", JSONArray().put(row("fixture", state))) }
            val r = repository(t); load(r); rejected { detail(r, "fixture") }
            assertEquals(0, t.requests.count { it.path == "/surveys/fixture" })
        }
        val t = Transport(); val r = repository(t); load(r)
        rejected { detail(r, "not-from-list") }
        assertEquals(0, t.requests.count { it.path == "/surveys/not-from-list" })
    }
    @Test fun wrongRoleAndMalformedOrDuplicateIdsFailClosed() {
        for (role in listOf("mentor", "operator", "ppk", "supervisi")) {
            val t = Transport().apply { this.role = role }; rejected { load(repository(t)) }
            assertEquals(0, t.requests.count { it.path == "/surveys" })
        }
        for (rows in listOf(JSONArray().put(row("../x", "AVAILABLE")), JSONArray().put(row("fixture", "AVAILABLE")).put(row("fixture", "AVAILABLE")))) {
            rejected { load(repository(Transport().apply { list = JSONObject().put("data", rows) })) }
        }
    }
    @Test fun detailRequiresScalarIdAndVersionAndObjectSchema() {
        for (key in listOf("id", "version_id", "schema")) {
            val t = Transport().apply { detail.getJSONObject("data").remove(key) }
            val r = repository(t); load(r); rejected { detail(r, "fixture") }
        }
    }
    companion object {
        private fun row(id: Any, state: String) = JSONObject().put("id", id).put("state", state)
    }
}
