package dev.kalane.maganghub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AttendanceDraftStoreInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("attendance_drafts_v1", Context.MODE_PRIVATE)
    @Before fun setup() { AttendanceDraftStore(context).clear() }
    @After fun cleanup() { AttendanceDraftStore(context).clear() }
    private fun input(text: String = "Belum selesai") = AttendanceInput("ON_LEAVE", text, "", "", "Izin singkat", true, 1.0, 2.0, 3L)
    private fun save(store: AttendanceDraftStore, owner: String = "owner-a", date: String = "2026-12-10", value: AttendanceInput = input()) {
        store.save(owner, date, value, store.revision(owner, date))
    }

    @Test fun newStoreKeepsPartialTextNeverConsentOrLocationAndIsolatesOwnerDate() {
        save(AttendanceDraftStore(context))
        val loaded = AttendanceDraftStore(context).load("owner-a", "2026-12-10")!!
        assertEquals("Belum selesai", loaded.activity)
        assertFalse(loaded.confirmed)
        assertNull(loaded.latitude); assertNull(loaded.longitude); assertNull(loaded.locationElapsedMs)
        assertNull(AttendanceDraftStore(context).load("owner-b", "2026-12-10"))
        assertNull(AttendanceDraftStore(context).load("owner-a", "2026-12-11"))
        assertFalse(prefs.all.toString().contains("Belum selesai"))
        assertFalse(prefs.all.toString().contains("owner-a"))
    }

    @Test fun staleRevisionCannotOverwriteNewerTextAcrossStoreInstances() {
        val old = AttendanceDraftStore(context)
        val newer = AttendanceDraftStore(context)
        val revision = old.revision("owner-a", "2026-12-10")
        save(newer, value = input("Terbaru"))
        old.save("owner-a", "2026-12-10", input("Lama"), revision)
        assertEquals("Terbaru", newer.load("owner-a", "2026-12-10")!!.activity)
    }

    @Test fun clearInvalidatesAlreadyQueuedWriterAndAllowsNewStore() {
        val old = AttendanceDraftStore(context)
        val revision = old.revision("owner-a", "2026-12-10")
        AttendanceDraftStore(context).clear()
        old.save("owner-a", "2026-12-10", input(), revision)
        assertTrue(prefs.all.isEmpty())
        save(AttendanceDraftStore(context))
        assertNotNull(AttendanceDraftStore(context).load("owner-a", "2026-12-10"))
    }

    @Test fun twentyDraftLimitAndFiveThousandCharacterLimit() {
        val store = AttendanceDraftStore(context)
        repeat(21) { save(store, owner = "owner-$it") }
        assertEquals(20, prefs.all.size)
        save(store, value = input("x".repeat(5000)))
        try { save(store, value = input("x".repeat(5001))); fail("Oversized field accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals(5000, store.load("owner-a", "2026-12-10")!!.activity.length)
    }

    @Test fun corruptedCiphertextFailsWithoutWipingOrOverwritingAnything() {
        val store = AttendanceDraftStore(context)
        save(store)
        val key = prefs.all.keys.single()
        prefs.edit().putString(key, "broken ciphertext").commit()
        val before = prefs.all
        try { store.load("owner-a", "2026-12-10"); fail("Corrupt ciphertext accepted") } catch (_: org.json.JSONException) { }
        try { save(store, owner = "owner-b"); fail("Corruption silently overwritten") } catch (_: org.json.JSONException) { }
        assertEquals(before, prefs.all)
    }
}
