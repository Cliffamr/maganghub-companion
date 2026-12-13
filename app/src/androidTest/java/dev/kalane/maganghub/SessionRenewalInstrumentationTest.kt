package dev.kalane.maganghub

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Synthetic fixtures only. All HTTP and cookie access terminate at injected fakes. */
@RunWith(AndroidJUnit4::class)
class SessionRenewalInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val vault get() = SessionVault(context)
    private val state get() = AppState(context)
    private lateinit var renewal: Class<*>
    private lateinit var bridge: Class<*>
    private val oldToken = jwt(1L)
    private val newToken = jwt(4102444800L)

    @Before
    fun requireRenewalContractBeforeTouchingFixtures() {
        // Baseline RED must be an assertion, never a Kotlin compilation failure.
        renewal = requiredClass("SessionRenewal")
        bridge = requiredClass("SessionCookieBridge")
        clearFixture()
    }

    @After
    fun clearFixture() {
        synchronized(SessionVault.SESSION_LOCK) {
            vault.clear()
            state.bumpSessionVersion()
            state.clearStatus()
        }
    }

    @Test
    fun expiredLegacyJwtUsesApiCookieOnceValidatesProfileRotatesWithoutGenerationChange() {
        vault.save(oldToken, "")
        allowRenewal()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = successfulTransport()

        assertTrue(ensure(transport, cookies))

        assertEquals(listOf("POST /auth/refresh", "GET /users/me"), transport.calls.map { "${it.method} ${it.path}" })
        assertEquals(API_COOKIE, transport.calls[0].credentials?.refreshCookie)
        assertEquals(newToken, transport.calls[1].credentials?.accessToken)
        assertEquals("", transport.calls[1].credentials?.refreshCookie)
        assertEquals(newToken, vault.credentials()?.accessToken)
        assertEquals("", vault.credentials()?.refreshCookie)
        assertEquals(OWNER, ownerId())
        assertEquals(version, state.sessionVersion)
        assertEquals(1, cookies.reads.get())
        assertEquals(listOf(listOf(SET_COOKIE)), cookies.writes.toList())
    }

    @Test
    fun freshJwtDoesNotReadCookiesOrDispatchTransport() {
        saveVerified(newToken)
        val before = vault.credentials()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = RecordingTransport { error("Fresh token must not dispatch HTTP") }

        assertTrue(ensure(transport, cookies))

        assertEquals(0, cookies.reads.get())
        assertTrue(cookies.writes.isEmpty())
        assertTrue(transport.calls.isEmpty())
        assertEquals(before, vault.credentials())
        assertEquals(version, state.sessionVersion)
    }

    @Test
    fun absentApiCookiePreservesOldSessionWithoutTransportOrSave() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(null)
        val transport = RecordingTransport { error("No API cookie must mean no refresh") }

        assertFalse(ensure(transport, cookies))

        assertTrue(transport.calls.isEmpty())
        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun refreshHttpFailurePreservesExactEncryptedSessionWithoutCookieCommit() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = RecordingTransport { AttendanceResponse(401, "{}") }

        assertFalse(ensure(transport, cookies))

        assertEquals(listOf("/auth/refresh"), transport.calls.map { it.path })
        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun refreshTransportFailurePreservesExactEncryptedSessionWithoutRetry() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = RecordingTransport { throw AttendanceTransportException(true) }

        assertFalse(ensure(transport, cookies))

        assertEquals(1, transport.calls.size)
        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun refreshRequiresExactAccessTokenField() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = RecordingTransport {
            response(200, JSONObject().put("token", newToken).toString(), listOf(SET_COOKIE))
        }

        assertFalse(ensure(transport, cookies))

        assertEquals(1, transport.calls.size)
        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun candidateOwnProfileMustMatchPinnedOwner() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = successfulTransport(profileOwner = "fixture-other-owner")

        assertFalse(ensure(transport, cookies))

        assertEquals(2, transport.calls.size)
        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun candidateOwnProfileMustRemainParticipant() {
        saveVerified(oldToken)
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = successfulTransport(role = "admin")

        assertFalse(ensure(transport, cookies))

        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version)
    }

    @Test
    fun legacyJwtCannotMigrateAcrossSubjects() {
        vault.save(oldToken, "")
        allowRenewal()
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = successfulTransport(candidate = jwt(4102444800L, subject = "fixture-other-owner"), profileOwner = "fixture-other-owner")

        assertFalse(ensure(transport, cookies))

        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version, expectedOwner = null)
    }

    @Test
    fun legacyJwtCannotMigrateAcrossIssuers() {
        vault.save(oldToken, "")
        allowRenewal()
        val before = vault.credentials()
        val encryptedBefore = vaultPreferences()
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val transport = successfulTransport(candidate = jwt(4102444800L, issuer = "fixture-other-issuer"))

        assertFalse(ensure(transport, cookies))

        assertTrue(cookies.writes.isEmpty())
        assertUnchanged(before, encryptedBefore, version, expectedOwner = null)
    }

    @Test
    fun logoutDuringRefreshWinsWithoutResurrectionOrCookieCommit() {
        saveVerified(oldToken)
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val transport = successfulTransport(onRefresh = {
            entered.countDown()
            check(resume.await(5, TimeUnit.SECONDS)) { "Refresh fixture release timed out" }
        })
        try {
            val result = executor.submit<Boolean> { ensure(transport, cookies) }
            assertTrue("Refresh must enter fixture transport", entered.await(5, TimeUnit.SECONDS))
            // Another thread must acquire SESSION_LOCK while the network is blocked.
            executor.submit {
                synchronized(SessionVault.SESSION_LOCK) {
                    vault.clear()
                    state.bumpSessionVersion()
                }
            }.get(3, TimeUnit.SECONDS)
            resume.countDown()
            assertFalse(result.get(5, TimeUnit.SECONDS))
            assertFalse(vault.hasSession())
            assertNull(ownerId())
            assertEquals(version + 1L, state.sessionVersion)
            assertTrue(cookies.writes.isEmpty())
        } finally {
            resume.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun rotateRejectsStaleGenerationAndCredentialsButPreservesGenerationOnSuccess() {
        saveVerified(oldToken)
        val captured = vault.credentials()!!
        val version = state.sessionVersion
        val encryptedBefore = vaultPreferences()

        assertFalse(rotate(version - 1L, captured, newToken))
        assertFalse(rotate(version, captured.copy(accessToken = "fixture-stale-token"), newToken))
        assertEquals(encryptedBefore, vaultPreferences())
        assertTrue(rotate(version, captured, newToken))
        assertEquals(newToken, vault.credentials()?.accessToken)
        assertEquals(OWNER, ownerId())
        assertEquals(version, state.sessionVersion)
        val encryptedAfter = vaultPreferences()
        assertFalse(rotate(version, captured, jwt(4102444800L, issuer = "fixture-later")))
        assertEquals(encryptedAfter, vaultPreferences())
    }

    @Test
    fun concurrentEnsureSharesSingleRefresh() {
        saveVerified(oldToken)
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        val entered = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val transport = successfulTransport(onRefresh = {
            entered.countDown()
            check(resume.await(5, TimeUnit.SECONDS)) { "Concurrent fixture release timed out" }
        })
        try {
            val first = executor.submit<Boolean> { ensure(transport, cookies) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = executor.submit<Boolean> {
                secondStarted.countDown()
                ensure(transport, cookies)
            }
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            resume.countDown()
            assertTrue(first.get(5, TimeUnit.SECONDS))
            assertTrue(second.get(5, TimeUnit.SECONDS))
            assertEquals(1, transport.calls.count { it.method == "POST" && it.path == "/auth/refresh" })
            assertEquals(1, transport.calls.count { it.method == "GET" && it.path == "/users/me" })
            assertEquals(newToken, vault.credentials()?.accessToken)
            assertEquals(version, state.sessionVersion)
            assertEquals(listOf(listOf(SET_COOKIE)), cookies.writes.toList())
        } finally {
            resume.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun profileNetworkFailureResumesCandidateWithoutRepeatingRotatingRefresh() {
        saveVerified(oldToken)
        val version = state.sessionVersion
        val cookies = Cookies(API_COOKIE)
        var profiles = 0
        val normal = successfulTransport()
        val transport = RecordingTransport { request ->
            if (request.path == "/users/me" && ++profiles == 1) throw AttendanceTransportException(true)
            normal.execute(request)
        }
        assertFalse(ensure(transport, cookies))
        assertEquals(oldToken, vault.credentials()?.accessToken)
        assertTrue(cookies.writes.isEmpty())
        android.os.SystemClock.sleep(5100)
        assertTrue(ensure(transport, cookies))
        assertEquals(1, transport.calls.count { it.path == "/auth/refresh" })
        assertEquals(2, profiles)
        assertEquals(newToken, vault.credentials()?.accessToken)
        assertEquals(version, state.sessionVersion)
        assertEquals(listOf(listOf(SET_COOKIE)), cookies.writes.toList())
    }

    @Test fun retainedSurveyDispatchUsesNewTokenWithoutLosingAnswersOrReplayingPut() {
        saveVerified(jwt(4102444799L))
        var completed = false
        val calls = mutableListOf<AttendanceRequest>()
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                calls += request
                return when (request.path) {
                    "/users/me" -> AttendanceResponse(200, """{"data":{"id":"$OWNER","user_type":"peserta"}}""")
                    "/surveys" -> AttendanceResponse(200, """{"data":[{"id":"renewal-survey","state":"${if (completed) "COMPLETED" else "AVAILABLE"}"}]}""")
                    "/surveys/renewal-survey" -> AttendanceResponse(200, """{"data":{"id":"renewal-detail","version_id":1,"schema":{"elements":[{"type":"text","name":"note","isRequired":true}]}}}""")
                    "/surveys/renewal-detail/response" -> {
                        assertEquals("PUT", request.method)
                        assertEquals(newToken, request.credentials?.accessToken)
                        assertEquals("Synthetic preserved answer", request.body!!.getJSONObject("answers").getString("note"))
                        completed = true
                        AttendanceResponse(200, "{\"data\":null}")
                    }
                    else -> error("Unexpected fixture path")
                }
            }
        }
        val constructor = SurveyRepository::class.java.declaredConstructors.single {
            it.parameterCount == 2 && it.parameterTypes[0] == Context::class.java
        }.apply { isAccessible = true }
        val repository = constructor.newInstance(context, transport) as SurveyRepository
        repository.load(); repository.detail("renewal-survey")
        val version = state.sessionVersion
        assertTrue(rotate(version, vault.credentials()!!, newToken))
        val answer = JSONObject().put("note", "Synthetic preserved answer")
        assertEquals("COMPLETED", repository.submit(answer, true).status)
        assertEquals("COMPLETED", repository.submit(answer, true).status)
        assertEquals(1, calls.count { it.method == "PUT" })
        assertEquals("Synthetic preserved answer", answer.getString("note"))
        context.getSharedPreferences("maganghub_survey_dispatch", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun cookieBridgeUsesExactApiScopeAndPersistsPlatformCookieRotation() {
        val manager = android.webkit.CookieManager.getInstance()
        val url = "https://monev-api.maganghub.kemnaker.go.id/api/v1/auth/refresh"
        val name = "renewal_fixture_scope"
        val written = CountDownLatch(1)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            manager.setCookie(url, "$name=before; Path=/api/v1/auth/refresh; Secure; HttpOnly") { written.countDown() }
        }
        assertTrue(written.await(5, TimeUnit.SECONDS))
        val actual = renewal.getDeclaredField("browser").apply { isAccessible = true }.get(null)
        val read = bridge.getMethod("read").apply { isAccessible = true }
        val write = bridge.getMethod("write", List::class.java).apply { isAccessible = true }
        try {
            assertTrue((read.invoke(actual) as String).contains("$name=before"))
            assertFalse(manager.getCookie("https://monev.maganghub.kemnaker.go.id/dashboard").orEmpty().contains(name))
            write.invoke(actual, listOf("$name=after; Path=/api/v1/auth/refresh; Secure; HttpOnly"))
            assertTrue((read.invoke(actual) as String).contains("$name=after"))
        } finally {
            manager.setCookie(url, "$name=; Max-Age=0; Path=/api/v1/auth/refresh; Secure; HttpOnly")
            manager.flush()
        }
    }

    @Test fun sameOwnerRotationPreservesEncryptedDraftTemplateAndDatedApproval() {
        saveVerified(oldToken)
        val version = state.sessionVersion
        val templates = AutoSubmitStore(context)
        val drafts = AttendanceDraftStore(context)
        val template = ReportTemplate("f1111111-1111-4111-8111-111111111111", "Renewal fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
        templates.clear(); drafts.clear()
        try {
            val now = android.os.SystemClock.elapsedRealtime()
            assertTrue(state.recordServerClock("""{"data":{"datetime":"2026-12-13T10:00:00+00:00","timezone":"Asia/Jakarta"}}""", now, now))
            templates.save(template)
            val report = ScheduledReport("f2222222-2222-4222-8222-222222222222", "2026-12-13", OWNER, version,
                template.id, template.activity, template.lesson, template.obstacles, "ARMED", "")
            templates.arm(report)
            val partial = AttendanceInput("PRESENT", "Unsaved synthetic draft", "", "", "", false)
            drafts.save(OWNER, report.date, partial, drafts.revision(OWNER, report.date))
            val before = drafts.load(OWNER, report.date)
            assertTrue(ensure(successfulTransport(), Cookies(API_COOKIE)))
            assertEquals(version, state.sessionVersion)
            assertTrue(vault.matches(version))
            assertEquals(report, AutoSubmitStore(context).scheduled())
            assertEquals(listOf(template), AutoSubmitStore(context).templates())
            assertEquals(before, AttendanceDraftStore(context).load(OWNER, report.date))
        } finally { templates.clear(); drafts.clear() }
    }

    @Test fun expiredPendingCandidateRefreshesWithRotatedCookieNotRevokedBrowserCookie() {
        saveVerified(oldToken)
        val finalToken = jwt(4102444900L)
        val finalCookie = SET_COOKIE.replace("fixture-rotated-cookie", "fixture-final-cookie")
        val cookies = Cookies(API_COOKIE, finalToken)
        var posts = 0
        var failProfile = true
        val transport = RecordingTransport { request ->
            if (request.path == "/auth/refresh") {
                posts++
                assertEquals(if (posts == 1) API_COOKIE else "refresh_token=fixture-rotated-cookie", request.credentials?.refreshCookie)
                response(200, JSONObject().put("access_token", if (posts == 1) newToken else finalToken).toString(), listOf(if (posts == 1) SET_COOKIE else finalCookie))
            } else {
                if (failProfile) throw AttendanceTransportException(true)
                assertEquals(finalToken, request.credentials?.accessToken)
                AttendanceResponse(200, """{"data":{"id":"$OWNER","user_type":"peserta"}}""")
            }
        }
        assertFalse(ensure(transport, cookies))
        val field = renewal.getDeclaredField("pending").apply { isAccessible = true }
        val candidate = field.get(null)!!
        val constructor = candidate.javaClass.declaredConstructors.single { !it.isSynthetic }.apply { isAccessible = true }
        field.set(null, constructor.newInstance(state.sessionVersion, vault.credentials()!!, jwt(2L), listOf(SET_COOKIE)))
        failProfile = false
        android.os.SystemClock.sleep(5100)
        assertTrue(ensure(transport, cookies))
        assertEquals(2, posts)
        assertEquals(finalToken, vault.credentials()?.accessToken)
        assertEquals(listOf(listOf(finalCookie)), cookies.writes.toList())
    }

    private fun requiredClass(name: String): Class<*> = try {
        Class.forName("dev.kalane.maganghub.$name")
    } catch (missing: ClassNotFoundException) {
        throw AssertionError("Missing session renewal contract: $name", missing)
    }

    private fun method(type: Class<*>, name: String, vararg parameters: Class<*>): Method =
        type.declaredMethods.singleOrNull {
            it.name.substringBefore('$') == name && it.parameterTypes.contentEquals(parameters)
        }?.apply { isAccessible = true }
            ?: throw AssertionError("Missing session renewal method: ${type.simpleName}.$name")

    private fun invoke(method: Method, receiver: Any?, vararg args: Any?): Any? = try {
        method.invoke(receiver, *args)
    } catch (wrapped: InvocationTargetException) {
        throw wrapped.targetException
    }

    private fun ensure(transport: AttendanceTransport, cookies: Cookies): Boolean {
        val ensure = method(renewal, "ensure", Context::class.java, AttendanceTransport::class.java, bridge)
        assertTrue("SessionRenewal.ensure must be @JvmStatic", Modifier.isStatic(ensure.modifiers))
        return invoke(ensure, null, context, transport, cookies.proxy()) as Boolean
    }

    private fun saveVerified(token: String) {
        invoke(method(SessionVault::class.java, "saveVerified", String::class.java, String::class.java), vault, token, OWNER)
    }

    private fun allowRenewal() {
        assertTrue(invoke(method(SessionVault::class.java, "allowRenewal", java.lang.Long.TYPE,
            SessionVault.Credentials::class.java), vault, state.sessionVersion, vault.credentials()!!) as Boolean)
    }

    @Test fun legacyConsentIsRequiredBeforeReadingAnyCookieOrRefreshing() {
        vault.save(oldToken, "")
        val cookies = Cookies(API_COOKIE)
        val transport = RecordingTransport { error("No consent must mean no HTTP") }
        assertFalse(ensure(transport, cookies))
        assertEquals(0, cookies.reads.get())
        assertTrue(transport.calls.isEmpty())
        assertEquals(oldToken, vault.credentials()?.accessToken)
    }

    private fun ownerId(): String? = invoke(method(SessionVault::class.java, "ownerId"), vault) as String?

    private fun rotate(version: Long, expected: SessionVault.Credentials, token: String): Boolean =
        invoke(method(SessionVault::class.java, "rotate", java.lang.Long.TYPE, SessionVault.Credentials::class.java,
            String::class.java, String::class.java), vault, version, expected, token, OWNER) as Boolean

    private fun vaultPreferences(): Map<String, *> =
        context.getSharedPreferences("maganghub_session_vault", Context.MODE_PRIVATE).all.toMap()

    private fun assertUnchanged(before: SessionVault.Credentials?, encrypted: Map<String, *>, version: Long, expectedOwner: String? = OWNER) {
        assertEquals(before, vault.credentials())
        assertEquals(encrypted, vaultPreferences())
        assertEquals(version, state.sessionVersion)
        assertEquals(expectedOwner, ownerId())
    }

    private inner class Cookies(private val value: String?, private val expectedToken: String = newToken) {
        val reads = AtomicInteger()
        val writes = CopyOnWriteArrayList<List<String>>()
        fun proxy(): Any = Proxy.newProxyInstance(bridge.classLoader, arrayOf(bridge)) { proxy, method, args ->
            when (method.name.substringBefore('$')) {
                "read" -> { reads.incrementAndGet(); value }
                "write" -> {
                    assertEquals("Cookies cannot commit before token CAS", expectedToken, vault.credentials()?.accessToken)
                    @Suppress("UNCHECKED_CAST")
                    val values = args!![0] as List<String>
                    writes.add(values.toList())
                    null
                }
                "toString" -> "SyntheticSessionCookieBridge"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> throw AssertionError("Unexpected cookie bridge method: ${method.name}")
            }
        }
    }

    private class RecordingTransport(private val reply: (AttendanceRequest) -> AttendanceResponse) : AttendanceTransport {
        val calls = CopyOnWriteArrayList<AttendanceRequest>()
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            calls.add(request)
            return reply(request)
        }
    }

    private fun successfulTransport(candidate: String = newToken, profileOwner: String = OWNER,
        role: String = "peserta", onRefresh: () -> Unit = {}): RecordingTransport = RecordingTransport { request ->
        when ("${request.method} ${request.path}") {
            "POST /auth/refresh" -> {
                assertEquals(API_COOKIE, request.credentials?.refreshCookie)
                onRefresh()
                response(200, JSONObject().put("access_token", candidate).toString(), listOf(SET_COOKIE))
            }
            "GET /users/me" -> {
                assertEquals(candidate, request.credentials?.accessToken)
                assertEquals("", request.credentials?.refreshCookie)
                AttendanceResponse(200, JSONObject().put("data", JSONObject()
                    .put("id", profileOwner).put("user_type", role)).toString())
            }
            else -> throw AssertionError("Unexpected request: ${request.method} ${request.path}")
        }
    }

    private fun response(status: Int, body: String, cookies: List<String>): AttendanceResponse {
        // Baseline has three fields. Select the exact nonsynthetic four-field constructor when added.
        val constructor = AttendanceResponse::class.java.declaredConstructors.singleOrNull {
            !it.isSynthetic && it.parameterTypes.contentEquals(arrayOf(java.lang.Integer.TYPE,
                String::class.java, java.lang.Boolean.TYPE, List::class.java))
        } ?: throw AssertionError("AttendanceResponse must expose setCookies: List<String>")
        constructor.isAccessible = true
        return constructor.newInstance(status, body, false, cookies) as AttendanceResponse
    }

    private fun jwt(exp: Long, subject: String = OWNER, issuer: String = "fixture"): String {
        fun encoded(text: String): String = Base64.encodeToString(text.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val header = encoded("""{"alg":"HS256","typ":"JWT"}""")
        val payload = encoded(JSONObject().put("exp", exp).put("sub", subject).put("iss", issuer).toString())
        return "$header.$payload.${encoded("synthetic-signature-not-valid") }"
    }

    private companion object {
        const val OWNER = "f3333333-3333-4333-8333-333333333333"
        const val API_COOKIE = "refresh_token=fixture-api-cookie"
        const val SET_COOKIE = "refresh_token=fixture-rotated-cookie; Path=/api/v1/auth/refresh; Secure; HttpOnly"
    }
}
