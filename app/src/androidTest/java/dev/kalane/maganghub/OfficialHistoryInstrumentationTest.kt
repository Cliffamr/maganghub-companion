package dev.kalane.maganghub

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class OfficialHistoryInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun isolateAccount() {
        SessionVault(context).clear()
        assertFalse("Fixture tidak boleh mempunyai sesi akun resmi", SessionVault(context).hasSession())
    }

    @After
    fun clearAccount() {
        SessionVault(context).clear()
    }

    @Test
    fun officialPeriodCalendarMatchesParticipantReferenceWithoutAccountOrApi() {
        // Reflection keeps this test compilable before the period/snapshot APIs exist.
        // The first feature assertion must be an assertion failure, not a build error.
        val snapshot = fixtureSnapshot()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val render = activity.javaClass.declaredMethods.firstOrNull {
                    it.name.substringBefore('$') == "renderHistorySnapshot" &&
                        it.parameterTypes.contentEquals(arrayOf(snapshot.javaClass))
                }
                assertNotNull("HistoryActivity.renderHistorySnapshot(snapshot) belum tersedia", render)
                render!!.isAccessible = true
                render.invoke(activity, snapshot)

                val root = activity.window.decorView
                assertNotNull("Periode magang, bukan bulan kalender", text(root, "Periode 1"))
                assertNotNull("Rentang resmi lintas bulan harus persis", text(root, "16 Nov 2026 - 15 Des 2026"))
                assertTrue("Riwayat wajib native, tanpa WebView", views(root).none { it is WebView })

                var date = LocalDate.parse("2026-11-16")
                val end = LocalDate.parse("2026-12-15")
                while (!date.isAfter(end)) {
                    assertNotNull("Tanggal periode hilang: $date", dayCell(root, date.toString()))
                    date = date.plusDays(1)
                }
                assertTrue("Tanggal sebelum periode tidak boleh menjadi sel kalender", dayCell(root, "2026-11-15") == null)
                assertTrue("Tanggal setelah periode tidak boleh menjadi sel kalender", dayCell(root, "2026-12-16") == null)

                for (label in listOf(
                    "Hadir disetujui", "Izin disetujui", "Tidak Hadir", "Kehadiran Ditolak",
                    "Perlu Tindakan Anda", "Menunggu Tindakan Mentor", "Belum Diisi", "Hari Libur"
                )) assertNotNull("Legenda peserta hilang: $label", text(root, label))

                val selected = dayCell(root, "2026-12-10")!!
                val description = selected.contentDescription.toString()
                assertTrue("Tanggal hari ini harus mempunyai status selected native", selected.isSelected)
                assertTrue("Pembaca layar harus mengetahui tanggal terpilih", description.contains("dipilih", ignoreCase = true))
                assertTrue("COMPLETED/SUBMITTED bukan persetujuan mentor", description.contains("Menunggu", ignoreCase = true))
                assertFalse("Laporan terkirim tidak boleh disebut disetujui", description.contains("disetujui", ignoreCase = true))
                assertTrue("Persetujuan 8 Desember berbeda dari pengiriman 10 Desember",
                    dayCell(root, "2026-12-08")!!.contentDescription.toString().contains("Hadir disetujui", ignoreCase = true))
                assertTrue("Izin disetujui memakai status peserta yang tepat",
                    dayCell(root, "2026-12-07")!!.contentDescription.toString().contains("Izin disetujui", ignoreCase = true))
                assertTrue("Sabtu libur berasal dari off_days fixture, bukan asumsi global",
                    dayCell(root, "2026-12-12")!!.contentDescription.toString().contains("Hari Libur", ignoreCase = true))
                assertTrue("Minggu libur berasal dari off_days fixture",
                    dayCell(root, "2026-12-13")!!.contentDescription.toString().contains("Hari Libur", ignoreCase = true))
                assertTrue("Tanggal tanpa catatan harus tetap Belum Diisi",
                    dayCell(root, "2026-12-09")!!.contentDescription.toString().contains("Belum Diisi", ignoreCase = true))
                assertFalse("Jangan tampilkan enum APPROVED sebagai kartu status laporan",
                    views(root).filterIsInstance<TextView>().any { it.text.toString().contains("APPROVED") })
            }
            instrumentation.waitForIdleSync()
            saveScreenshot()

            // November's 16 must open November 16, never December 16.
            val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
            try {
                scenario.onActivity { activity ->
                    val cell = dayCell(activity.window.decorView, "2026-11-16")!!
                    assertTrue("Sel tanggal harus dapat dibuka", cell.isClickable)
                    assertTrue(cell.performClick())
                }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 3_000)
                assertNotNull("Tanggal lintas bulan harus membuka detail native", opened)
                try {
                    assertEquals("2026-11-16", opened!!.intent.getStringExtra(AttendanceActivity.EXTRA_DATE))
                } finally {
                    instrumentation.runOnMainSync { opened?.finish() }
                }
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    private fun fixtureSnapshot(): Any {
        // All records are test-only reference fixtures; no account identifiers or credentials.
        val snapshotType = requiredType("AttendanceHistorySnapshot")
        val periodType = requiredType("AttendancePeriod")
        val periodConstructor = periodType.getConstructor(String::class.java, String::class.java)
        val periods = listOf(
            periodConstructor.newInstance("2026-11-16", "2026-12-15"),
            periodConstructor.newInstance("2026-12-16", "2027-01-15")
        )
        val dayConstructor = AttendanceDay::class.java.constructors.firstOrNull {
            !it.isSynthetic && it.parameterTypes.contentEquals(Array(5) { String::class.java })
        }
        assertNotNull("AttendanceDay memerlukan trailing approvalStatus terpisah dari logState", dayConstructor)
        fun day(date: String, status: String, approval: String, log: String = ""): AttendanceDay =
            dayConstructor!!.newInstance(date, status, log, "Catatan fixture pengujian", approval) as AttendanceDay

        val approved = listOf(
            "2026-11-16", "2026-11-17", "2026-11-18", "2026-11-19", "2026-11-20",
            "2026-11-23", "2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27",
            "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-08"
        ).map { day(it, "PRESENT", "APPROVED", "APPROVED") }
        val days = approved + listOf(
            day("2026-11-30", "ON_LEAVE", "APPROVED"),
            day("2026-12-07", "ON_LEAVE", "APPROVED"),
            day("2026-12-10", "PRESENT", "SUBMITTED", "COMPLETED")
        )
        val profile = JSONObject()
            .put("user_type", "peserta")
            .put("internship_start_date", "2026-11-16T00:00:00.000Z")
            .put("internship_end_date", "2027-01-15T00:00:00.000Z")
            .put("off_days", JSONArray(listOf("SATURDAY", "SUNDAY")))
        return snapshotType.getConstructor(
            List::class.java, Int::class.javaPrimitiveType!!, JSONObject::class.java,
            String::class.java, List::class.java, Set::class.java, Long::class.javaPrimitiveType!!
        ).newInstance(periods, 0, profile, "2026-12-10", days, emptySet<String>(), AppState(context).sessionVersion)
    }

    private fun requiredType(name: String): Class<*> {
        val type = try { Class.forName("dev.kalane.maganghub.$name") }
        catch (_: ClassNotFoundException) { null }
        assertTrue("$name API periode resmi belum tersedia", type != null)
        return type!!
    }

    private fun views(view: View): List<View> {
        if (view.visibility != View.VISIBLE) return emptyList()
        val result = mutableListOf(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) result.addAll(views(view.getChildAt(index)))
        return result
    }

    private fun text(root: View, value: String): TextView? = views(root)
        .filterIsInstance<TextView>().firstOrNull { it.text.toString() == value }

    // Accessible calendar cells identify the full ISO date, not just an ambiguous day number.
    private fun dayCell(root: View, date: String): View? = views(root).firstOrNull {
        it.contentDescription?.toString()?.contains(date) == true &&
            text(it, LocalDate.parse(date).dayOfMonth.toString()) != null
    }

    private fun saveScreenshot() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val path = "/sdcard/Download/official-history-fixture.png"
        for (command in listOf("mkdir -p /sdcard/Download", "rm -f $path", "screencap -p $path")) {
            automation.executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        }
        val size = automation.executeShellCommand("stat -c %s $path").use {
            ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().toString(Charsets.UTF_8).trim().toLongOrNull()
        }
        assertTrue("Screenshot fixture harus tersedia bagi CI: $path", size != null && size > 0L)
    }
}
