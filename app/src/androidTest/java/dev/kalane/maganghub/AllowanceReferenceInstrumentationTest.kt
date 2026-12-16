package dev.kalane.maganghub

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture-only rendering: no resume, credentials, network, submission or private reference identity. */
@RunWith(AndroidJUnit4::class)
class AllowanceReferenceInstrumentationTest {
    private val periods = listOf(
        AllowancePeriod("2030-01-31", "2030-02-27"),
        AllowancePeriod("2030-02-28", "2030-03-30"),
        AllowancePeriod("2030-03-31", "2030-04-02")
    )

    @Test fun readinessUsesGroupedSectionsAndCompactAccessiblePeriodArrows() {
        val rows = listOf(
            AllowanceRow("Mentor: persetujuan kehadiran", "Belum selesai; perlu tindakan Mentor."),
            AllowanceRow("Mentor: evaluasi bulanan", "Evaluasi belum dapat dipastikan."),
            AllowanceRow("Survei peserta", "Jawaban belum dapat dipastikan"),
            AllowanceRow("Rekening", "Belum lengkap; lengkapi di MagangHub resmi."),
            AllowanceRow("Perjanjian magang", "Lengkap menurut data resmi."),
            AllowanceRow("Persyaratan perlu ditinjau: FIXTURE_UNKNOWN", "Persyaratan sintetis perlu ditinjau."),
            AllowanceRow("Jendela pengajuan", "Waktu pengajuan belum dapat dipastikan.")
        )
        val snapshot = AllowanceSnapshot("participant-fixture", 0L, periods, 1,
            "Kesiapan belum dapat dipastikan. Pengajuan dilakukan Mentor; halaman ini hanya baca-saja.", rows, false)
        render(snapshot, largeFont = true) { activity, all ->
            // First assertion intentionally RED on ed478e4: the reference heading is absent.
            val heading = label(all, "Kesiapan pengajuan pembayaran uang saku")
            label(all, "Periode 2 dari 3")
            val range = label(all, "2030-02-28 - 2030-03-30")
            assertTrue("Rentang periode harus boleh membungkus", range.maxLines > 1)
            assertNull("Rentang periode tidak boleh dipotong", range.ellipsize)
            // Detached construction does not apply an Activity's real display/font override.
            // Actual320dp/font200% reflow is verified by UiLayoutEvidenceInstrumentationTest.
            assertTrue("Full range must be laid out", range.lineCount > 0)
            assertEquals("No range characters may be omitted", range.text.length, range.layout.getLineEnd(range.lineCount - 1))
            assertTrue("Full range height", range.layout.height <= range.height - range.compoundPaddingTop - range.compoundPaddingBottom + 2)
            for (line in 0 until range.lineCount) {
                assertEquals(0, range.layout.getEllipsisCount(line))
                assertTrue("Range must fit its measured width", range.layout.getLineWidth(line) <= range.width - range.compoundPaddingLeft - range.compoundPaddingRight + 2)
            }
            val window = label(all, "Jendela pengajuan")
            val readiness = rows.dropLast(1).flatMap { listOf(label(all, it.title), label(all, it.detail)) }
            val section = ancestors(heading).firstOrNull { group ->
                val children = views(group)
                readiness.all { it in children } && window !in children
            }
            assertNotNull("Persyaratan terkait harus satu kelompok, bukan kartu per baris", section)
            assertTrue("Pesan ketidakpastian tetap dalam kelompok kesiapan", views(section!!).any {
                it is TextView && it.text.toString().contains(snapshot.message)
            })
            assertNotNull("Jendela pengajuan harus kelompok tersendiri", ancestors(window).firstOrNull { group ->
                val children = views(group)
                label(all, rows.last().detail) in children && heading !in children && readiness.none { it in children }
            })
            val arrows = listOf("Periode sebelumnya", "Periode berikutnya").map { description ->
                val arrow = all.singleOrNull { it.contentDescription?.toString() == description && it.isClickable }
                assertNotNull("Panah periode wajib punya nama aksesibel: $description", arrow)
                arrow!!
                assertEquals(NativeUi.dp(activity, 48), arrow.width)
                assertEquals(NativeUi.dp(activity, 48), arrow.height)
                assertTrue(arrow.isEnabled)
                assertTrue(arrow.isFocusable)
                assertEquals(Button::class.java.name, arrow.createAccessibilityNodeInfo().className.toString())
                assertTrue("Feedback fokus/tekan native tetap ada", arrow.foreground?.isStateful == true)
                assertFalse("Bukan tombol teks lebar", views(arrow).filterIsInstance<TextView>().any {
                    it.text.toString() in listOf("Periode sebelumnya", "Periode berikutnya")
                })
                arrow
            }
            assertSame("Dua panah berada pada baris kompak yang sama", arrows[0].parent, arrows[1].parent)
            assertTrue("Panah tidak ditumpuk vertikal", arrows[0].top < arrows[1].bottom && arrows[1].top < arrows[0].bottom)
            assertTrue("Urutan sebelumnya lalu berikutnya", arrows[0].right <= arrows[1].left)
            assertReadOnly(all)
        }
    }

    @Test fun submittedClaimRetainsEveryParsedRowWithoutExposingRawBankOrAmount() {
        val transport = object : AttendanceTransport {
            override fun execute(r: AttendanceRequest): AttendanceResponse {
                assertEquals("GET", r.method)
                assertNull(r.body)
                return AttendanceResponse(200, when (r.path) {
                    "/users/me" -> """{"data":{"id":"participant-fixture","user_type":"peserta","schedule_id":"schedule-fixture","internship_start_date":"2030-01-31","internship_end_date":"2030-04-02"}}"""
                    "/payment/claims" -> """{"data":[{"id":"claim-fixture"}],"total":1}"""
                    "/payment/claims/claim-fixture" -> """{"data":{"id":"claim-fixture","submitted_at":"2030-02-27T09:00:00+07:00","total_working_days":2,"payable_days":1,"amount":987654321,"bank_account_snapshot":{"bank_name":"BANK-FIXTURE","account_number":"000012345678","account_holder_name":"PENERIMA SINTETIS"},"calculation_snapshot":{"attendance":{"present_dates":["2030-02-01"],"missing_dates":["2030-02-02"]}}}}"""
                    else -> throw AssertionError("Forbidden fixture path ${r.path}")
                })
            }
        }
        val snapshot = AllowanceRepository(transport).load("2030-01-31", "2030-02-27")
        assertTrue("Fixture harus benar-benar memuat detail rekening", snapshot.rows.any { it.detail.contains("•••• 5678") })
        assertTrue(snapshot.rows.any { it.title == "Tanggal hadir" })
        render(snapshot) { activity, all ->
            label(all, "Pembayaran uang saku telah diajukan")
            label(all, "Diajukan oleh Mentor pada 27 Februari 2030 pukul 09.00 WIB")
            label(all, "1 dari 2 hari dibayar")
            label(all, "50%")
            label(all, "Rekening penerima")
            assertFalse("Tanggal tertutup sampai kategori diketuk", all.filterIsInstance<TextView>().any { it.text.toString() == "2 Februari 2030" })
            val missing = all.single { it.contentDescription?.toString() == "Tanpa catatan kehadiran: 1 hari, ketuk untuk melihat tanggal" }
            assertTrue(missing.isClickable && missing.height >= NativeUi.dp(activity, 48))
            missing.performClick()
            val decor = activity.window.decorView
            decor.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
            decor.layout(0, 0, decor.width, decor.height)
            label(views(decor), "2 Februari 2030")
            val exposed = all.joinToString("\n") { view ->
                listOfNotNull((view as? TextView)?.text, view.contentDescription).joinToString("\n")
            }
            assertTrue(exposed.contains("BANK-FIXTURE"))
            assertTrue(exposed.contains("•••• 5678"))
            assertFalse(exposed.contains("000012345678"))
            assertFalse(exposed.contains("987654321"))
            assertFalse(exposed.contains("Rp"))
            assertFalse(exposed.contains("uang diterima", ignoreCase = true))
            assertReadOnly(all)
        }
    }

    private fun assertReadOnly(all: List<View>) {
        assertFalse(all.any { it is WebView || it is EditText })
        assertFalse(all.filter { it.isClickable }.any { view ->
            val name = "${(view as? TextView)?.text?.toString().orEmpty()} ${view.contentDescription?.toString().orEmpty()}"
            name.contains("Ajukan", true) || name.contains("Preview", true) || name.contains("Transfer", true)
        })
    }

    private fun label(all: List<View>, value: String): TextView {
        val found = all.filterIsInstance<TextView>().firstOrNull { it.text.toString() == value }
        assertNotNull("Teks wajib tampil: $value", found)
        return found!!
    }

    private fun ancestors(view: View): List<ViewGroup> = generateSequence(view.parent as? ViewGroup) {
        it.parent as? ViewGroup
    }.toList()

    @Suppress("DEPRECATION")
    private fun render(snapshot: AllowanceSnapshot, largeFont: Boolean = false, check: (AllowanceActivity, List<View>) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val context = if (largeFont) target.createConfigurationContext(Configuration(target.resources.configuration).apply { fontScale = 2f }) else target
        instrumentation.runOnMainSync {
            val clazz = AllowanceActivity::class.java
            val info = ActivityInfo().apply { applicationInfo = context.applicationInfo; name = clazz.name; packageName = context.packageName }
            val activity = instrumentation.newActivity(clazz, context, null, target.applicationContext as Application,
                Intent(context, clazz), info, "Uang Saku", null, null, null) as AllowanceActivity
            instrumentation.callActivityOnCreate(activity, null)
            try {
                activity.renderAllowance(snapshot)
                // Deterministic detached fixture layout, not attached-device responsive evidence.
                val decor = activity.window.decorView
                val width = NativeUi.dp(activity, 320)
                val height = NativeUi.dp(activity, 900)
                decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, width, height)
                check(activity, views(decor))
            } finally { instrumentation.callActivityOnDestroy(activity) }
        }
    }

    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}
