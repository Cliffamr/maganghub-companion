package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.InvocationTargetException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture lokal AndroidKeyStore; tanpa API, posting notifikasi, izin, atau GPS. */
@RunWith(AndroidJUnit4::class)
class ReviewNotificationStoreInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val accountA = "11111111-1111-4111-8111-111111111111"
    private val accountB = "22222222-2222-4222-8222-222222222222"
    private val reportA = "report:33333333-3333-4333-8333-333333333333"
    private val reportB = "report:44444444-4444-4444-8444-444444444444"
    private val announcement = "announcement:55555555-5555-4555-8555-555555555555"
    private var version = 0L

    @Before
    fun isolateFixtureSession() {
        assertTrue(prefs.edit().clear().commit())
        version = nextSession()
    }

    @After
    fun clearFixtureSession() {
        assertTrue(prefs.edit().clear().commit())
        synchronized(SessionVault.SESSION_LOCK) {
            SessionVault(context).clear()
            val state = AppState(context)
            state.sessionVersion = state.sessionVersion + 1L
        }
    }

    private fun nextSession(): Long = synchronized(SessionVault.SESSION_LOCK) {
        SessionVault(context).save(FIXTURE_TOKEN, FIXTURE_COOKIE)
        assertTrue("Fixture terenkripsi harus memiliki sesi lokal", SessionVault(context).hasSession())
        val state = AppState(context)
        val next = state.sessionVersion + 1L
        state.sessionVersion = next
        assertEquals(next, state.sessionVersion)
        next
    }

    // Refleksi: kelas produksi yang belum ada menghasilkan assertion RED, bukan gagal kompilasi.
    private fun store(): Any {
        val type = try {
            Class.forName("dev.kalane.maganghub.ReviewNotificationStore")
        } catch (missing: ClassNotFoundException) {
            throw AssertionError("ReviewNotificationStore belum diimplementasikan", missing)
        }
        return type.getConstructor(Context::class.java).newInstance(context)
    }

    @Suppress("UNCHECKED_CAST")
    private fun apply(
        current: Map<String, String>,
        accountId: String = accountA,
        generation: Long = version,
        target: Any = store(),
        deliver: (String) -> Boolean
    ): List<String> {
        val method = target.javaClass.getMethod(
            "apply", String::class.java, Long::class.javaPrimitiveType,
            Map::class.java, kotlin.jvm.functions.Function1::class.java
        )
        return try {
            method.invoke(target, accountId, generation, current, deliver) as List<String>
        } catch (error: InvocationTargetException) {
            throw (error.cause ?: error)
        }
    }

    private fun assertDelivered(expected: Set<String>, result: List<String>, callbacks: List<String>) {
        assertEquals(expected, result.toSet())
        assertEquals("Hasil tidak boleh menduplikasi ID", expected.size, result.size)
        assertEquals(expected, callbacks.toSet())
        assertEquals("Callback harus sekali per ID", expected.size, callbacks.size)
    }

    @Test fun trackedChangeSurvivesFailedReadsAndAlertsOnlyWhenItsFingerprintChanges() {
        val before = ReviewChanges.of(listOf("2026-11 Draf"), "Belum siap").states
        assertEquals(emptyList<String>(), apply(before) { true })
        assertEquals(emptyList<String>(), apply(ReviewChanges.of(null, null).states) { true })
        val after = ReviewChanges.of(listOf("2026-11 Selesai"), "Belum siap").states
        assertEquals(listOf(ReviewChanges.EVALUATION), apply(after) { true })
        assertFalse(prefs.getString("state", "").orEmpty().contains("Selesai"))
    }

    @Test
    fun firstExistingHistoryIsSilentAndBaselineSurvivesRecreation() {
        val existing = linkedMapOf(
            reportA to "approved", reportB to "revision", "existing-rejected" to "rejected",
            "existing-leave" to "approvedLeave", announcement to "announcement:abc123"
        )
        val callbacks = mutableListOf<String>()
        repeat(2) {
            assertEquals(emptyList<String>(), apply(existing) { callbacks.add(it); true })
        }
        assertTrue("Riwayat pertama bukan notifikasi baru", callbacks.isEmpty())
        assertTrue("Baseline harus benar-benar tersimpan", prefs.all.isNotEmpty())
    }

    @Test
    fun persistedEmptyBaselineDeliversNewEligibleItemsExactlyOnce() {
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(emptyMap()) { callbacks.add(it); true })
        val current = linkedMapOf(
            reportA to "approved", reportB to "revision", "new-rejected" to "rejected",
            "new-leave" to "approvedLeave", announcement to "announcement:abc123"
        )
        assertDelivered(current.keys, apply(current) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
    }

    @Test
    fun approvedRevisionRejectedAndLeaveTransitionsDeliverOncePerChange() {
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "pending")) { callbacks.add(it); true })
        for (status in listOf("approved", "revision", "rejected", "approvedLeave", "approved")) {
            callbacks.clear()
            val current = mapOf(reportA to status)
            assertDelivered(setOf(reportA), apply(current) { callbacks.add(it); true }, callbacks)
            callbacks.clear()
            assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
            assertTrue("Status sama tidak boleh dikirim ulang: $status", callbacks.isEmpty())
        }
    }

    @Test
    fun announcementFingerprintChangeDeliversOnce() {
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(mapOf(announcement to "announcement:abc123")) {
            callbacks.add(it); true
        })
        val changed = mapOf(announcement to "announcement:def456")
        assertDelivered(setOf(announcement), apply(changed) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(changed) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
    }

    @Test
    fun falseDeliveryRetriesAfterRecreationInsteadOfAdvancingDeliveredState() {
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(emptyMap()) { callbacks.add(it); true })
        val current = mapOf(reportA to "approved")
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); false })
        assertEquals(listOf(reportA), callbacks)
        callbacks.clear()
        assertDelivered(setOf(reportA), apply(current) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
    }

    @Test
    fun partialDeliveryRetriesOnlyFailedId() {
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "pending", reportB to "pending")) {
            callbacks.add(it); true
        })
        val changed = linkedMapOf(reportA to "approved", reportB to "revision")
        assertEquals(listOf(reportA), apply(changed) { callbacks.add(it); it == reportA })
        assertEquals(changed.keys, callbacks.toSet())
        assertEquals(2, callbacks.size)
        callbacks.clear()
        assertDelivered(setOf(reportB), apply(changed) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(changed) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
    }

    @Test
    fun accountChangeDiscardsOldBaselineAndUndeliveredEvents() {
        val callbacks = mutableListOf<String>()
        apply(mapOf(reportA to "pending")) { callbacks.add(it); true }
        apply(mapOf(reportA to "approved")) { false }
        val otherAccount = mapOf(reportA to "rejected", reportB to "approved")
        assertEquals(emptyList<String>(), apply(otherAccount, accountId = accountB) { callbacks.add(it); true })
        assertTrue("Akun baru tidak boleh menerima antrean akun lama", callbacks.isEmpty())
        val changed = otherAccount + (reportB to "revision")
        assertDelivered(setOf(reportB), apply(changed, accountId = accountB) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "revision")) { callbacks.add(it); true })
        assertTrue("Kembali ke akun lama harus membentuk baseline baru", callbacks.isEmpty())
    }

    @Test
    fun newSessionGenerationResetsBaselineAndRejectsStaleSnapshot() {
        val oldVersion = version
        apply(mapOf(reportA to "pending")) { true }
        apply(mapOf(reportA to "approved")) { false }
        version = nextSession()
        assertTrue(version > oldVersion)
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "approved")) { callbacks.add(it); true })
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "rejected"), generation = oldVersion) {
            callbacks.add(it); true
        })
        assertTrue("Snapshot sesi lama tidak boleh mengirim atau mereset baseline", callbacks.isEmpty())
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "approved")) { callbacks.add(it); true })
        assertTrue("Snapshot yang ditolak tidak boleh mengubah baseline sesi aktif", callbacks.isEmpty())
        assertDelivered(setOf(reportA), apply(mapOf(reportA to "revision")) { callbacks.add(it); true }, callbacks)
    }

    @Test
    fun logoutRejectsCapturedGenerationEvenWhenLegacyStateRemains() {
        apply(mapOf(reportA to "pending")) { true }
        assertTrue(prefs.all.isNotEmpty())
        synchronized(SessionVault.SESSION_LOCK) { SessionVault(context).clear() }
        assertFalse(SessionVault(context).hasSession())
        // Sengaja tidak menaikkan generation: hasSession wajib diperiksa secara independen.
        assertTrue(prefs.edit()
            .putString("account_id", accountA)
            .putLong("session_version", version)
            .putString("previous", "{\"$reportA\":\"pending\"}")
            .commit())
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "approved")) { callbacks.add(it); true })
        assertTrue("Data lama tidak dapat menggantikan sesi vault yang sudah logout", callbacks.isEmpty())
        version = nextSession()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "approved")) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
        assertDelivered(setOf(reportA), apply(mapOf(reportA to "revision")) { callbacks.add(it); true }, callbacks)
    }

    @Test
    fun persistedStateContainsNoRawAccountIdsReportIdsTextOrCredentials() {
        val reportText = "Isi laporan privat fixture, bukan aktivitas yang akan dikirim."
        val current = linkedMapOf(
            reportA to "approved", reportB to "revision", announcement to "announcement:abc123",
            "report:private-content-fixture" to reportText
        )
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
        assertTrue(prefs.all.isNotEmpty())
        val raw = prefs.all.entries.joinToString("|") { "${it.key}=${it.value}" }
        for (secret in listOf(accountA, accountB, reportA, reportA.removePrefix("report:"),
            reportB, announcement, reportText, FIXTURE_TOKEN, FIXTURE_COOKIE)) {
            assertFalse("Preferences tidak boleh menyimpan fixture sensitif mentah", raw.contains(secret))
        }
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
        assertTrue(callbacks.isEmpty())
        val changed = current + (reportA to "rejected")
        assertDelivered(setOf(reportA), apply(changed) { callbacks.add(it); true }, callbacks)
    }

    @Test
    fun temporarilyUnknownStatusMustNotForgetAlreadyDeliveredApproval() {
        val callbacks = mutableListOf<String>()
        apply(mapOf(reportA to "pending")) { true }
        assertDelivered(setOf(reportA), apply(mapOf(reportA to "approved")) { callbacks.add(it); true }, callbacks)
        callbacks.clear()
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "unknown")) { callbacks.add(it); true })
        assertEquals(emptyList<String>(), apply(mapOf(reportA to "approved")) { callbacks.add(it); true })
        assertTrue("An incomplete read must not make an old approval look newly approved", callbacks.isEmpty())
    }

    @Test
    fun clearRemovesBaselineAndPendingRetry() {
        apply(emptyMap()) { true }
        val current = mapOf(reportA to "approved")
        apply(current) { false }
        val target = store()
        target.javaClass.getMethod("clear").invoke(target)
        val callbacks = mutableListOf<String>()
        assertEquals(emptyList<String>(), apply(current) { callbacks.add(it); true })
        assertTrue("Clear tidak boleh meninggalkan antrean lama", callbacks.isEmpty())
        assertDelivered(setOf(reportA), apply(mapOf(reportA to "revision")) { callbacks.add(it); true }, callbacks)
    }

    private companion object {
        const val PREFS = "maganghub_review_notification_state"
        const val FIXTURE_TOKEN = "fixture-review-access-not-a-real-credential"
        const val FIXTURE_COOKIE = "fixture_refresh=not-a-real-credential"
    }
}
