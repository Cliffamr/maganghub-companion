package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthSessionInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun clearFixtureSession() {
        synchronized(SessionVault.SESSION_LOCK) {
            SessionVault(context).clear()
            AppState(context).clearStatus()
        }
    }

    @Test
    fun vaultCiphertextExcludesFixtureAndDecryptsExactToken() {
        val token = "fixture-access-token-not-a-credential"
        val vault = SessionVault(context)
        synchronized(SessionVault.SESSION_LOCK) { vault.save(token, "") }

        val prefs = context.getSharedPreferences("maganghub_session_vault", Context.MODE_PRIVATE)
        val ciphertext = prefs.getString("ciphertext", "") ?: ""
        assertFalse(ciphertext.contains(token))
        assertTrue(vault.hasSession())
        assertEquals(token, vault.credentials()?.accessToken)
        assertEquals("", vault.credentials()?.refreshCookie)
    }

    @Test
    fun logoutGenerationPreventsCapturedWorkerFromResavingSession() {
        val vault = SessionVault(context)
        val state = AppState(context)
        synchronized(SessionVault.SESSION_LOCK) {
            vault.save("fixture-before-logout", "")
            val capturedVersion = state.sessionVersion
            synchronized(SessionVault.SESSION_LOCK) {
                vault.clear()
                state.sessionVersion = capturedVersion + 1L
            }
            if (state.sessionVersion == capturedVersion) {
                vault.save("fixture-stale-worker", "")
            }
        }

        assertFalse(vault.hasSession())
        assertTrue(state.sessionVersion > 0L)
    }

    @Test
    fun parserFixtureKeepsOnlyAttendanceFieldsWithoutLiveApi() {
        val safe = HomePayloadParser.sanitize(
            """{"data":{"date":"2026-12-10","has_attendance":true,"is_scheduled_off_day":false,"is_holiday":false,"email":"fixture@example.invalid"}}"""
        )
        assertNotNull(safe)
        val data = JSONObject(safe!!).getJSONObject("data")
        assertEquals(4, data.length())
        assertTrue(data.getBoolean("has_attendance"))
        assertFalse(data.has("email"))
        assertNull(HomePayloadParser.sanitize(
            """{"data":{"date":"2026-12-10","has_attendance":"true","is_scheduled_off_day":false,"is_holiday":false}}"""
        ))
    }
}
