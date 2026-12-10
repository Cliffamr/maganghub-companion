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
                "/users/me" -> JSONObject("""{"id":"fixture-own","user_type":"peserta","internship_start_date":"2026-01-01","internship_end_date":"2027-01-01","internship_location_province_code":"31","participant_status":{"active_internship":true}}""")
                "/system/time" -> JSONObject("""{"datetime":"2026-12-10T08:00:00+07:00","timezone":"Asia/Jakarta"}""")
                "/users/me/home" -> JSONObject("""{"date":"2026-12-10","has_attendance":false}""")
                "/resignations/current" -> current ?: JSONObject.NULL
                "/resignations/fixture-resignation/letter" -> JSONObject().put("url", "https://storage.example.org/letter.pdf?signature=abc")
                else -> error("Request tidak diizinkan: ${request.path}")
            }
            return AttendanceResponse(200, JSONObject().put("data", data).toString())
        }
    }
    private fun repository(): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ResignationRepository") }
        catch (_: ClassNotFoundException) { fail("ResignationRepository belum diimplementasikan"); error("unreachable") }
        val upload: (Any, Any?) -> AttendanceResponse = { _, _ -> uploads++; AttendanceResponse(uploadStatus, """{"data":{"id":"fixture-file"}}""") }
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
