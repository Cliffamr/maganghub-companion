package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.lang.reflect.InvocationTargetException

class ResignationRepositoryTest {
    private val calls = mutableListOf<AttendanceRequest>()
    private var current: JSONObject? = null
    private var uploads = 0
    private var createFailure: Exception? = null
    private var createStatus = 201
    private var uploadStatus = 201
    private var homeResponse = JSONObject("""{"date":"2026-12-10","has_attendance":false}""")
    private var role = "peserta"
    private var time = JSONObject("""{"datetime":"2026-12-10T08:00:00+07:00","timezone":"Asia/Jakarta"}""")
    private var currentWrapper: ((JSONObject?) -> Any)? = null
    private var uploadOverride: ((Any, Any?) -> AttendanceResponse)? = null
    private val transport = object : AttendanceTransport {
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            calls += request
            if (request.method == "POST") {
                assertEquals("/resignations", request.path)
                val body = request.body!!
                assertEquals(setOf("category", "reason", "effective_date", "letter_file_id"), body.keys().asSequence().toSet())
                assertEquals("fixture-file", body.getString("letter_file_id"))
                if (createStatus == 201) current = JSONObject(body.toString()).put("id", "fixture-resignation").put("status", "SUBMITTED")
                createFailure?.let { throw it }
                return AttendanceResponse(createStatus, JSONObject().put("data", current ?: JSONObject.NULL).toString())
            }
            val data: Any = when (request.path) {
                "/users/me" -> JSONObject("""{"id":"fixture-own","user_type":"peserta","internship_start_date":"2026-01-01","internship_end_date":"2027-01-01","internship_location_province_code":"31","participant_status":{"active_internship":true}}""").put("user_type", role)
                "/system/time" -> time
                "/users/me/home" -> homeResponse
                "/resignations/current" -> currentWrapper?.invoke(current) ?: current ?: JSONObject.NULL
                "/resignations/fixture-resignation/letter" -> JSONObject().put("url", "https://storage.example.org/letter.pdf?signature=abc")
                else -> error("Request tidak diizinkan: ${request.path}")
            }
            return AttendanceResponse(200, JSONObject().put("data", data).toString())
        }
    }
    private fun repository(): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ResignationRepository") }
        catch (_: ClassNotFoundException) { fail("ResignationRepository belum diimplementasikan"); error("unreachable") }
        val upload: (Any, Any?) -> AttendanceResponse = { file, credentials ->
            uploads++
            uploadOverride?.invoke(file, credentials) ?: AttendanceResponse(uploadStatus, """{"data":{"id":"fixture-file"}}""")
        }
        return type.declaredConstructors.single { it.parameterCount == 2 }.apply { isAccessible = true }.newInstance(transport, upload)
    }
    private fun invoke(repo: Any, method: String, vararg args: Any): Any? = try {
        repo.javaClass.declaredMethods.first { it.name == method }.apply { isAccessible = true }.invoke(repo, *args)
    } catch (e: InvocationTargetException) { throw e.targetException }
    private fun letter(): Any {
        val type = Class.forName("dev.kalane.maganghub.ResignationLetter")
        val stream: () -> java.io.InputStream = { ByteArrayInputStream("%PDF-fixture".toByteArray()) }
        return type.constructors.single { it.parameterCount == 4 }.newInstance("letter.pdf", "application/pdf", 12L, stream)
    }
    private fun input() = JSONObject().put("category", "HEALTH_ISSUE").put("reason", "Alasan pengunduran diri untuk pengujian.")
        .put("effective_date", "2026-12-10").put("mime", "application/pdf").put("size", 12)
    private fun result(repo: Any, snapshot: JSONObject, confirmed: Boolean = true): JSONObject =
        invoke(repo, "submit", snapshot, input(), letter(), confirmed) as JSONObject

    @Test fun ownReadsOnlyNeverMutatesWhenOpeningOrWithoutFinalConfirmation() {
        val repo = repository()
        val snapshot = invoke(repo, "load") as JSONObject
        assertEquals("fixture-own", snapshot.getJSONObject("profile").getString("id"))
        assertEquals(setOf("/users/me", "/system/time", "/users/me/home", "/resignations/current"), calls.map { it.path }.toSet())
        assertEquals(0, uploads)
        assertFalse(result(repo, snapshot, false).getBoolean("success"))
        assertEquals(0, uploads)
        assertTrue(calls.all { it.method == "GET" && it.query.isEmpty() })
    }
    @Test fun explicitSubmissionUploadsOnceCreatesExactBodyThenReadsBackOwnCurrentAndProfile() {
        val repo = repository()
        val result = result(repo, invoke(repo, "load") as JSONObject)
        assertTrue(result.getBoolean("success"))
        assertEquals(1, uploads)
        assertEquals(1, calls.count { it.method == "POST" })
        val postIndex = calls.indexOfFirst { it.method == "POST" }
        assertTrue(calls.drop(postIndex + 1).any { it.path == "/resignations/current" })
        assertTrue(calls.drop(postIndex + 1).any { it.path == "/users/me" })
        assertEquals("fixture-resignation", result.getJSONObject("snapshot").getJSONObject("current").getString("id"))
    }
    @Test fun lostCreateResponseVerifiesCommittedRecordWithoutRetry() {
        val repo = repository()
        createFailure = AttendanceTransportException(true)
        assertTrue(result(repo, invoke(repo, "load") as JSONObject).getBoolean("success"))
        assertEquals(1, uploads)
        assertEquals(1, calls.count { it.method == "POST" })
    }
    @Test fun unverifiedCreateLocksFurtherAttemptsIncludingSecondRepository() {
        val repo = repository()
        val snapshot = invoke(repo, "load") as JSONObject
        createStatus = 503
        val unknown = result(repo, snapshot)
        assertFalse(unknown.getBoolean("success"))
        assertTrue(unknown.getBoolean("uncertain"))
        result(repo, snapshot)
        assertEquals(1, uploads)
        assertEquals(1, calls.count { it.method == "POST" })
    }
    @Test fun concurrentRepositoriesCannotUploadTwiceAgainstSameAuthoritativeCurrent() {
        val first = repository()
        val second = repository()
        val snapshot = invoke(first, "load") as JSONObject
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        uploadOverride = { _, _ -> entered.countDown(); check(release.await(5, java.util.concurrent.TimeUnit.SECONDS)); AttendanceResponse(201, """{"data":{"id":"fixture-file"}}""") }
        val results = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        val a = Thread { results += result(first, snapshot) }
        val b = Thread { results += result(second, snapshot) }
        a.start(); assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)); b.start(); release.countDown()
        a.join(5000); b.join(5000)
        assertFalse(a.isAlive); assertFalse(b.isAlive)
        assertEquals(2, results.size)
        assertEquals(1, results.count { it.getBoolean("success") })
        assertEquals(1, uploads)
        assertEquals(1, calls.count { it.method == "POST" })
    }
    @Test fun attendanceChangedDuringUploadPreventsCreateWithoutBlindRetry() {
        val repo = repository()
        val snapshot = invoke(repo, "load") as JSONObject
        uploadOverride = { _, _ -> homeResponse.put("has_attendance", true); AttendanceResponse(201, """{"data":{"id":"fixture-file"}}""") }
        val result = result(repo, snapshot)
        assertFalse(result.getBoolean("success"))
        assertFalse(result.getBoolean("uncertain"))
        assertEquals(1, uploads)
        assertTrue(calls.all { it.method == "GET" })
    }
    @Test fun streamingMultipartUsesExactFileTypeAndRejectsChangedOrSpoofedContent() {
        repository() // Missing repository is the same explicit domain RED as the transport tests.
        val companionType = Class.forName("dev.kalane.maganghub.ResignationRepository")
        val companion = companionType.getField("Companion").get(null)
        val method = companion.javaClass.declaredMethods.first { it.name.startsWith("writeMultipart") }.apply { isAccessible = true }
        fun encode(bytes: ByteArray, size: Long, mime: String = "application/pdf"): ByteArray {
            val type = Class.forName("dev.kalane.maganghub.ResignationLetter")
            val stream: () -> java.io.InputStream = { ByteArrayInputStream(bytes) }
            val file = type.constructors.single { it.parameterCount == 4 }.newInstance("bad\r\nheader.pdf", mime, size, stream)
            val output = java.io.ByteArrayOutputStream()
            try { method.invoke(companion, output, "fixture-boundary", file) } catch (e: InvocationTargetException) { throw e.targetException }
            return output.toByteArray()
        }
        val content = "%PDF-fixture".toByteArray()
        val encoded = String(encode(content, content.size.toLong()), Charsets.UTF_8)
        assertTrue(encoded.contains("name=\"type\"\r\n\r\nRESIGNATION_LETTER"))
        assertTrue(encoded.contains("name=\"file\"; filename=\"signed-letter.pdf\""))
        assertFalse(encoded.contains("bad\r\nheader"))
        for ((bytes, size) in listOf(content to 1L, "not-pdf-content".toByteArray() to 15L, content to 52428801L)) {
            try { encode(bytes, size); fail("Berkas berubah/palsu/melebihi batas harus ditolak") } catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun rejectedOrCancelledReadbackReleasesGuardForNewEligibleApplication() {
        for (status in listOf("REJECTED", "CANCELLED")) {
            current = null
            val repo = repository()
            val initial = invoke(repo, "load") as JSONObject
            createFailure = AttendanceTransportException(true)
            currentWrapper = { row -> row?.put("status", status) ?: JSONObject.NULL }
            result(repo, initial)
            val checked = invoke(repo, "load") as JSONObject
            assertFalse("Status $status tidak boleh terkunci sebagai tidak pasti", checked.optBoolean("uncertain"))
            assertEquals(status, checked.getJSONObject("current").getString("status"))
            currentWrapper = null
        }
    }
    @Test fun changedAttendanceBeforeDispatchPreventsBothUploadAndCreate() {
        val repo = repository()
        val snapshot = invoke(repo, "load") as JSONObject
        homeResponse.put("has_attendance", true)
        assertFalse(result(repo, snapshot).getBoolean("success"))
        assertEquals(0, uploads)
        assertTrue(calls.all { it.method == "GET" })
    }
    @Test fun officialTimeWithoutTimezoneStillVerifiesToday() {
        time = JSONObject("""{"datetime":"2026-12-10T01:00:00.292112881Z"}""")
        val snapshot = invoke(repository(), "load") as JSONObject
        assertEquals("2026-12-10", snapshot.getString("today"))
        assertFalse(snapshot.has("block_reason"))
    }
    @Test fun wrongRoleAndCrossAccountCurrentNeverReachMutations() {
        role = "mentor"
        try { invoke(repository(), "load"); fail("Role mentor harus ditolak") } catch (_: AttendanceRepositoryException) { }
        role = "peserta"
        current = JSONObject().put("id", "foreign").put("status", "SUBMITTED").put("participant_id", "another-participant")
        try { invoke(repository(), "load"); fail("Current peserta lain harus ditolak") } catch (_: AttendanceRepositoryException) { }
        assertEquals(0, uploads)
    }
    @Test fun currentSupportsFirstPartyArrayWrappersAndOwnLetterPathOnly() {
        current = JSONObject().put("id", "fixture-resignation").put("status", "SUBMITTED")
        for (key in listOf("data", "items", "resignations")) {
            currentWrapper = { row -> JSONObject().put(key, org.json.JSONArray().put(row)) }
            val repo = repository()
            val snapshot = invoke(repo, "load") as JSONObject
            assertEquals("fixture-resignation", snapshot.getJSONObject("current").getString("id"))
            assertEquals("https://storage.example.org/letter.pdf?signature=abc", invoke(repo, "letterUrl", snapshot))
        }
        assertTrue(calls.all { it.method == "GET" && it.query.isEmpty() })
    }
    @Test fun uploadRejectionDoesNotCreateAndNoCancellationMutationExists() {
        val repo = repository()
        uploadStatus = 422
        val result = result(repo, invoke(repo, "load") as JSONObject)
        assertFalse(result.getBoolean("success"))
        assertFalse(result.getBoolean("uncertain"))
        assertEquals(1, uploads)
        assertEquals(0, calls.count { it.method != "GET" })
    }
}
