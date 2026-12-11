package dev.kalane.maganghub

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** No manifest edits, credentials, live API calls or participant mutations. */
@RunWith(AndroidJUnit4::class)
class AllowanceInstrumentationTest {
    private fun type(name: String): Class<*> = try { Class.forName("dev.kalane.maganghub.$name") }
        catch (_: ClassNotFoundException) { fail("Uang Saku native belum diimplementasikan: $name"); error("unreachable") }
    private fun snapshot(detail: Boolean): Any {
        val transport = object : AttendanceTransport {
            override fun execute(r: AttendanceRequest): AttendanceResponse {
                assertEquals("GET", r.method); assertNull(r.body)
                return AttendanceResponse(200, when (r.path) {
                    "/users/me" -> """{"data":{"id":"participant-fixture","user_type":"peserta","schedule_id":"schedule-fixture","internship_start_date":"2030-01-31","internship_end_date":"2030-04-02"}}"""
                    "/payment/claims" -> if (detail) """{"data":[{"id":"claim-fixture"}],"total":1}""" else """{"data":[],"total":0}"""
                    "/payment/claims/claim-fixture" -> """{"data":{"id":"claim-fixture","submitted_at":"2030-02-27T09:00:00+07:00","total_working_days":2,"payable_days":1,"amount":999999,"bank_account_snapshot":{"bank_name":"BANK-FIXTURE","account_number":"000012345678","account_holder_name":"PENERIMA SINTETIS"}}}"""
                    "/payment/claims/readiness" -> """{"data":{"ready":false,"blockers":[{"code":"ATTENDANCE_PENDING_APPROVAL"},{"code":"FIXTURE_UNKNOWN","message":"Fixture perlu ditinjau"}],"submission_window":{"is_open":false}}}"""
                    else -> throw AssertionError("Forbidden path ${r.path}")
                })
            }
        }
        val repo = type("AllowanceRepository").getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(transport)
        return repo.javaClass.getMethod("load", String::class.java, String::class.java).invoke(repo, "2030-01-31", "2030-02-27")
    }

    @Suppress("DEPRECATION")
    private fun render(s: Any, check: (List<View>) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val clazz = type("AllowanceActivity").asSubclass(Activity::class.java)
        instrumentation.runOnMainSync {
            // Exercise native view creation without requiring production navigation/manifest changes.
            val info = ActivityInfo().apply { applicationInfo = context.applicationInfo; name = clazz.name; packageName = context.packageName }
            val activity = instrumentation.newActivity(clazz, context, null, context.applicationContext as Application,
                Intent(context, clazz).putExtra("participant_id", "foreign-fixture").putExtra("claim_id", "foreign-claim"),
                info, "Uang Saku", null, null, null)
            instrumentation.callActivityOnCreate(activity, null)
            try {
                clazz.getDeclaredMethod("renderAllowance", type("AllowanceSnapshot")).invoke(activity, s)
                check(views(activity.window.decorView))
            } finally { instrumentation.callActivityOnDestroy(activity) }
        }
    }

    @Test fun submittedOwnClaimRendersNativeMaskedSnapshotNotTransferOrMoney() {
        render(snapshot(true)) { views ->
            val text = views.filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertTrue(text.contains("Pembayaran uang saku telah diajukan"))
            assertTrue(text.contains("BANK-FIXTURE")); assertTrue(text.contains("5678"))
            assertFalse(text.contains("000012345678")); assertFalse(text.contains("999999"))
            assertFalse(text.contains("uang diterima", true)); assertFalse(text.contains("Rp"))
            assertTrue(text.contains("Hari dibayar")); assertTrue(views.any { it.contentDescription?.toString() == "Periode berikutnya" })
            assertFalse(views.any { it is WebView || it is EditText })
            assertFalse(views.filterIsInstance<android.widget.Button>().any { it.text.toString().contains("Ajukan") || it.text.toString().contains("Preview") })
        }
    }

    @Test fun readinessRendersMentorBlockerUnknownUncertaintyAndReadOnlyControls() {
        render(snapshot(false)) { views ->
            val text = views.filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertTrue(text.contains("Mentor")); assertTrue(text.contains("Fixture perlu ditinjau"))
            assertTrue(text.contains("belum dapat dipastikan", true))
            assertFalse(views.any { it is WebView || it is EditText })
        }
    }

    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
}
