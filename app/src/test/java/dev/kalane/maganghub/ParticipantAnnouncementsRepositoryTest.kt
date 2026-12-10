package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Own-user official announcements only; no live account or provider requests. */
class ParticipantAnnouncementsRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var role: Any = "peserta"
        var firstPage = page(listOf(announcement("announcement-1")))
        var secondPage: String? = null
        var status = 200
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            if (request.path == "/users/me") return AttendanceResponse(200, JSONObject().put("data", JSONObject()
                .put("id", "fixture-own-participant").put("user_type", role)).toString())
            if (request.path != "/users/announcements") return AttendanceResponse(404, "{}")
            return AttendanceResponse(status, if (request.query["page"] == "2") secondPage ?: "{}" else firstPage)
        }
    }

    private fun repository(transport: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantAnnouncementsRepository") }
        catch (_: ClassNotFoundException) { fail("ParticipantAnnouncementsRepository belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(transport)
    }
    @Suppress("UNCHECKED_CAST") private fun load(repository: Any): List<Any> = repository.javaClass.getMethod("load").invoke(repository) as List<Any>
    private fun value(row: Any, key: String): String = row.javaClass.getMethod("get$key").invoke(row) as String
    private fun rejected(transport: Transport) {
        val repository = repository(transport)
        try { load(repository); fail("Malformed, unauthorized or incomplete announcements must not look empty") }
        catch (error: InvocationTargetException) { assertTrue(error.cause is AttendanceRepositoryException) }
        assertTrue(transport.requests.all { it.method == "GET" && it.body == null })
    }

    @Test fun loadsOnlyEnabledOwnUserAnnouncementsWithPlainTextContent() {
        val transport = Transport()
        transport.firstPage = page(listOf(announcement("announcement-1"), announcement("disabled").put("enabled", false)))
        val rows = load(repository(transport))
        assertEquals(1, rows.size)
        assertEquals("announcement-1", value(rows.single(), "Id"))
        assertEquals("Pengumuman & jadwal", value(rows.single(), "Title"))
        assertEquals("Informasi resmi", value(rows.single(), "Body"))
        assertEquals("INFORMATION", value(rows.single(), "Type"))
        assertEquals(listOf("/users/me", "/users/announcements"), transport.requests.map { it.path })
        assertTrue(transport.requests.all { it.method == "GET" && it.body == null })
    }

    @Test fun integralNumericAnnouncementIdsMatchTheOfficialClient() {
        val transport = Transport().apply { firstPage = page(listOf(announcement("temporary").put("id", 17))) }
        val rows = load(repository(transport))
        assertEquals("17", value(rows.single(), "Id"))
    }

    @Test fun nonIntegralOrNonScalarAnnouncementIdsAreRejected() {
        for (id in listOf(1.5, true, JSONObject(), JSONArray())) {
            rejected(Transport().apply { firstPage = page(listOf(announcement("temporary").put("id", id))) })
        }
    }

    @Test fun readsTheEntire101RecordListBeforeRenderingAnyResult() {
        val transport = Transport()
        transport.firstPage = page((1..100).map { announcement("a-$it") }, total = 101)
        transport.secondPage = page(listOf(announcement("a-101")), total = 101, number = 2)
        assertEquals(101, load(repository(transport)).size)
        assertEquals(listOf("1", "2"), transport.requests.filter { it.path == "/users/announcements" }.map { it.query["page"] })
    }

    @Test fun incompleteOrInconsistentPaginationCannotRenderPartialAnnouncements() {
        rejected(Transport().apply { firstPage = page(listOf(announcement("a-1")), total = 2) })
        rejected(Transport().apply { firstPage = JSONObject(page()).put("has_more", true).toString() })
    }

    @Test fun missingRequiredFieldsAndDuplicateIdentifiersFailClosed() {
        for (key in listOf("id", "title", "content", "type", "enabled")) {
            rejected(Transport().apply { firstPage = page(listOf(announcement("a-1").apply { remove(key) })) })
        }
        rejected(Transport().apply { firstPage = page(listOf(announcement("a-1"), announcement("a-1"))) })
    }

    @Test fun noMentorOrOperatorProfileCanEnterParticipantFeatureRepository() {
        for (type in listOf("mentor", "operator", "ppk", "supervisi", "", "PESERTA_ADMIN", JSONObject.NULL)) {
            rejected(Transport().apply { role = type })
        }
        for (type in listOf("PESERTA", "Peserta")) assertEquals(1, load(repository(Transport().apply { role = type })).size)
    }

    @Test fun authAndHttpErrorsDoNotLookLikeSuccessfulEmptyAnnouncementLists() {
        for (code in listOf(401, 403, 429, 500)) rejected(Transport().apply { status = code })
    }

    companion object {
        private fun announcement(id: String) = JSONObject().put("id", id).put("title", "Pengumuman &amp; jadwal")
            .put("content", "<p>Informasi resmi</p><script>privateScript()</script>")
            .put("type", "INFORMATION").put("enabled", true)
        private fun page(rows: List<JSONObject> = emptyList(), total: Int = rows.size, number: Int = 1) =
            JSONObject().put("data", JSONArray(rows)).put("total", total).put("page", number).put("page_size", 100).toString()
    }
}
