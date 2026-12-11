package dev.kalane.maganghub

import android.content.Context
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Offline audit-003 contract. System width/font/theme matrix is configured by the runner. */
@RunWith(AndroidJUnit4::class)
class AccountReferenceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val company = "Perusahaan Sintetis Pengujian Tata Letak dengan Nama Sangat Panjang untuk Memastikan Seluruh Informasi Penempatan Tetap Terbaca"
    private val role = "Posisi Sintetis Pengujian Aksesibilitas dan Pengembangan Sistem Native dengan Uraian Panjang Tanpa Pemotongan"
    private val name = "Peserta Sintetis Referensi"
    private val phone = "Kontak sintetis, bukan nomor nyata"
    private val email = "fixture-account@example.invalid"
    private val menus = listOf("Masuk ke SIAPKerja", "Sinkronkan akun", "Panduan Pengguna", "Pengunduran Diri",
        "Pengingat perangkat", "Diagnosis aplikasi", "Privasi & tentang aplikasi", "Keluar akun resmi", "Putus tautan akun")
    private val fieldLabels = listOf("Telepon", "Perusahaan", "Posisi", "Lokasi Posisi", "Mulai magang", "Selesai magang")

    @Before fun reset() {
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun cleanup() { reset() }

    private fun fixture() = JSONObject().put("id", "account-reference-fixture").put("user_type", "peserta")
        .put("name", name).put("email", email).put("phone_number", phone)
        .put("internship_company", company).put("job_role", role)
        .put("internship_location_regency_name", "Wilayah Sintetis Pengujian")
        .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
        .put("participant_status", JSONObject().put("active_internship", true))

    @Test fun identityAndPlacementHaveSeparateSurfaces() {
        account { scenario ->
            settle(); capture("account-reference-identity")
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                val identity = surface(text(root, name), listOf(name, "Peserta Magang"))
                val placement = surface(text(root, company), listOf(company, role, "Perusahaan", "Posisi"))
                assertNotSame("Identitas dan penempatan tidak boleh berada dalam kartu yang sama", identity, placement)
                assertFalse("Kartu identitas tidak boleh membungkus kartu penempatan", inside(placement, identity))
                assertFalse("Kartu penempatan tidak boleh membungkus kartu identitas", inside(identity, placement))
                assertFalse("Nilai penempatan bukan isi kartu identitas", company in labels(identity))
                assertFalse("Identitas bukan isi kartu penempatan", name in labels(placement))
                assertTrue("Informasi Magang harus menjadi judul kartu penempatan", "Informasi Magang" in labels(placement))
                assertTrue("Status magang harus berada dalam konteks Informasi Magang", "Status" in labels(placement))
                val expected = ParticipantHomePresentation.label(fixture(), AppState(context).today())
                assertTrue("Status mengikuti kebijakan terverifikasi, bukan active_internship saja", expected in labels(placement))
                val avatar = views(identity).singleOrNull { it.contentDescription?.toString() == "Avatar peserta" }
                assertTrue("Tanpa foto remote, fallback inisial native tetap tersedia", avatar is TextView)
                assertTrue("Fallback memakai inisial identitas sintetis", (avatar as TextView).text.toString() in listOf("P", "PS", "PSR"))
                val a = Rect(); val b = Rect()
                identity.getDrawingRect(a); placement.getDrawingRect(b)
                (root as ViewGroup).offsetDescendantRectToMyCoords(identity, a); root.offsetDescendantRectToMyCoords(placement, b)
                assertTrue("Kartu penempatan harus terpisah secara visual setelah identitas", a.bottom < b.top)
            }
        }
    }

    @Test fun referenceHeadingPreservesEveryProfileLabelAndMenu() {
        account { scenario ->
            settle()
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertTrue("Judul terlihat Informasi Magang belum tersedia", "Informasi Magang" in labels(root))
                for (value in fieldLabels + listOf(name, email, phone, company, role, "Wilayah Sintetis Pengujian", "2026-12-01", "2026-12-31", "Peserta Magang")) {
                    assertTrue("Field profil asli hilang: $value", value in labels(root))
                }
                assertMenus(root)
                assertFalse("JSON internal bukan UI", labels(root).any { it.contains("participant_status") || it.contains("accessToken") })
            }
            for (menu in menus) {
                scenario.onActivity { activity -> reveal(text(activity.window.decorView, menu)) }
                settle()
                scenario.onActivity { activity ->
                    val label = text(activity.window.decorView, menu)
                    val rect = Rect()
                    assertTrue("Menu harus bisa digulir sampai terlihat: $menu", label.getGlobalVisibleRect(rect))
                    assertEquals("Menu tidak tertutup navigasi bawah: $menu", label.height, rect.height())
                }
            }
            capture("account-reference-menus")
        }
    }

    @Test fun longPlacementValuesReflowWithoutEllipsisOrFixedHeight() {
        account { scenario ->
            settle()
            for ((index, value) in listOf(company, role).withIndex()) {
                scenario.onActivity { activity -> reveal(text(activity.window.decorView, value)) }
                settle(); capture(if (index == 0) "account-reference-company" else "account-reference-role")
                scenario.onActivity { activity ->
                    val view = text(activity.window.decorView, value)
                    val layout = view.layout ?: throw AssertionError("Teks belum selesai layout: $value")
                    assertTrue("Nilai profil panjang harus membungkus", layout.lineCount > 1)
                    assertEquals("Teks wajib mengikuti tinggi isi", ViewGroup.LayoutParams.WRAP_CONTENT, view.layoutParams.height)
                    assertTrue("Teks tidak boleh terpotong vertikal", layout.height <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom + 2)
                    assertEquals("Seluruh karakter harus masuk layout", value.length, layout.getLineEnd(layout.lineCount - 1))
                    for (line in 0 until layout.lineCount) {
                        assertEquals("Tidak boleh ellipsis pada informasi penempatan", 0, layout.getEllipsisCount(line))
                        assertTrue("Baris tidak boleh melampaui ruang teks", layout.getLineWidth(line) <= view.width - view.compoundPaddingLeft - view.compoundPaddingRight + 2)
                    }
                    val point = IntArray(2); view.getLocationOnScreen(point)
                    val viewport = Rect(); assertTrue(activity.window.decorView.getGlobalVisibleRect(viewport))
                    assertTrue("Teks tidak boleh melampaui lebar layar", point[0] >= viewport.left && point[0] + view.width <= viewport.right)
                }
            }
        }
    }

    @Test fun profileFailureRemainsReadableAfterTabSwitchWithoutClaimingLoggedOut() {
        account { scenario ->
            val error = "Profil fixture belum dapat dimuat (HTTP 503). Periksa koneksi lalu sinkronkan kembali melalui tindakan yang tersedia."
            scenario.onActivity { activity ->
                activity.applyAccountFailure(AttendanceRepositoryException(error, retryable = true), AppState(context).sessionVersion)
                select(activity, "Perkembangan"); select(activity, "Akun")
            }
            settle()
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertTrue("Identitas terverifikasi sesi sama tetap ada pada error sementara", name in labels(root))
                assertTrue("Error lengkap tetap terlihat setelah berpindah tab", error in labels(root))
                assertMenus(root)
                activity.applyAccountFailure(AttendanceRepositoryException(error), AppState(context).sessionVersion)
                select(activity, "Perkembangan"); select(activity, "Akun")
            }
            settle(); capture("account-reference-profile-error")
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertTrue("Kegagalan profil bukan klaim logout", "Profil belum berhasil dimuat" in labels(root))
                assertFalse("Belum masuk" in labels(root))
                assertFalse("Identitas tidak terverifikasi tidak boleh dipertahankan", name in labels(root))
                val message = text(root, error)
                assertEquals("Error tetap dapat diumumkan", View.ACCESSIBILITY_LIVE_REGION_POLITE, message.accessibilityLiveRegion)
                assertMenus(root)
            }
        }
    }

    private fun account(block: (ActivityScenario<MainActivity>) -> Unit) {
        assertFalse("Fixture tidak memasang sesi autentikasi", SessionVault(context).hasSession())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.renderProfile(fixture()); select(activity, "Akun") }
            block(scenario)
        }
        assertFalse("Rendering fixture tidak boleh membuat sesi", SessionVault(context).hasSession())
    }
    private fun select(activity: MainActivity, page: String) {
        activity.javaClass.getDeclaredMethod("select", String::class.java).apply { isAccessible = true }.invoke(activity, page)
    }
    private fun assertMenus(root: View) {
        for (menu in menus) {
            var target: View? = text(root, menu)
            while (target != null && !target.isClickable) target = target.parent as? View
            assertTrue("Menu asli harus tetap aktif: $menu", target?.isEnabled == true)
        }
    }
    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun labels(root: View) = views(root).filterIsInstance<TextView>().map { it.text.toString() }
    private fun text(root: View, value: String) = views(root).filterIsInstance<TextView>().firstOrNull { it.text.toString() == value }
        ?: throw AssertionError("Teks terlihat hilang: $value")
    private fun surface(anchor: View, context: List<String>): ViewGroup {
        var parent = anchor.parent as? ViewGroup
        while (parent != null) {
            if (parent.background != null && labels(parent).containsAll(context)) return parent
            parent = parent.parent as? ViewGroup
        }
        throw AssertionError("Kartu dengan konteks terlihat tidak ditemukan: $context")
    }
    private fun inside(view: View, ancestor: View): Boolean {
        var parent = view.parent
        while (parent is View) { if (parent === ancestor) return true; parent = parent.parent }
        return false
    }
    private fun reveal(view: View) { view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true) }
    private fun settle() { instrumentation.waitForIdleSync(); Thread.sleep(150); instrumentation.waitForIdleSync() }
    private fun capture(name: String) {
        // Separate drained shell calls: screencap runs off the Activity main thread after layout.
        for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/$name.png")) {
            instrumentation.uiAutomation.executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        }
        val size = instrumentation.uiAutomation.executeShellCommand("stat -c %s /sdcard/Download/$name.png").use {
            ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim().toLongOrNull()
        }
        assertTrue("Screenshot fixture tidak tersimpan", size != null && size > 0)
    }
}
