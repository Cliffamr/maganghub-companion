package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

/** A missing Keystore key must never be replaced on a read path; only an explicit save may create one. */
@RunWith(AndroidJUnit4::class)
class SessionKeyLossInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @After
    fun cleanUp() {
        synchronized(SessionVault.SESSION_LOCK) {
            SessionVault(context).clear()
            AutoSubmitStore(context).clear()
            AppState(context).clearStatus()
        }
        SessionFailureLog(context).clear("session")
        SessionRestoreConsent(context).revoke()
    }

    @Test
    fun sessionReadDoesNotRecreateAMissingKeyAndRecordsWhy() {
        SessionFailureLog(context).clear("session")
        val vault = SessionVault(context)
        synchronized(SessionVault.SESSION_LOCK) { vault.save("fixture-access-token-one", "") }
        assertTrue(vault.hasSession())

        store.deleteEntry("maganghub_session_aes")
        assertFalse(vault.hasSession())
        assertFalse("Reading must not create a replacement key", store.containsAlias("maganghub_session_aes"))
        assertEquals(SessionFailure.KEY_MISSING.name, SessionFailureLog(context).lastCode("session"))

        synchronized(SessionVault.SESSION_LOCK) { vault.save("fixture-access-token-two", "") }
        assertTrue("Saving a new session may create the key", vault.hasSession())
        assertNull("A successful save clears the old cause", SessionFailureLog(context).lastCode("session"))
    }

    @Test
    fun autoSubmitStoreKeepsEncryptedDataWhenKeyIsMissing() {
        val template = ReportTemplate("77777777-7777-4777-8777-777777777777", "Key loss fixture", "a".repeat(100), "b".repeat(100), "c".repeat(100))
        val auto = AutoSubmitStore(context)
        auto.save(template)
        val prefs = context.getSharedPreferences("maganghub_auto_submit", Context.MODE_PRIVATE)
        val before = prefs.getString("ciphertext", null)

        store.deleteEntry("maganghub_auto_submit_aes")
        try { auto.templates(); fail("Unreadable store must fail closed") } catch (_: IllegalStateException) { }
        try { auto.save(template.copy(id = "88888888-8888-4888-8888-888888888888")); fail("Write must not overwrite unreadable data") } catch (_: IllegalStateException) { }
        assertFalse("No replacement key", store.containsAlias("maganghub_auto_submit_aes"))
        assertEquals("Ciphertext untouched", before, prefs.getString("ciphertext", null))
    }

    @Test
    fun consentMarkerHoldsNoAccountIdAndIsRevokedOnDisconnect() {
        val consent = SessionRestoreConsent(context)
        consent.grant("owner-id-12345")
        assertTrue(consent.granted())
        val raw = context.getSharedPreferences("maganghub_session_restore", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("12345"))
        OfficialApi(context).disconnect()
        assertFalse(SessionRestoreConsent(context).granted())
        assertEquals(SessionFailure.USER_DISCONNECT.name, SessionFailureLog(context).lastCode("session"))
    }
}
