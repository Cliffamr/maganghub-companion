package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.os.ParcelFileDescriptor
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit screenshot matrix only. No session, live transport, location or business mutations. */
@RunWith(AndroidJUnit4::class)
class UiLayoutEvidenceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()

    @Test fun captureNativeLayoutAtRequestedWidthAndFont() {
        assumeTrue(args.getString("ui_matrix") == "true")
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        AutoSubmitStore(context).clear()
        AttendanceDraftStore(context).clear()
        val requested = args.getString("layout_width")!!.toInt()
        val scale = args.getString("layout_font")!!.toFloat()
        val config = context.resources.configuration
        assertTrue("Actual width ${config.screenWidthDp} != $requested", kotlin.math.abs(config.screenWidthDp - requested) <= 2)
        assertEquals("Must exercise actual system font scale", scale, config.fontScale, 0.01f)
        val theme = args.getString("layout_theme") ?: "light"
        require(theme in listOf("light", "dark")) { "layout_theme must be light or dark" }
        val style = args.getString("layout_style") ?: "classic"
        require(style in listOf("classic", "mono")) { "layout_style must be classic or mono" }
        // Classic keeps its existing evidence names; mono captures get their own suffix.
        val suffix = "${requested}-${scale.toString().replace('.', '-')}-$theme" + if (style == "mono") "-mono" else ""
        try {
            assertTrue("Persist style before any Activity launches", AppTheme.setStyle(context, style))
            assertTrue("Persist appearance before any Activity launches", AppTheme.setMode(context, theme))
            assertEquals(theme, AppTheme.mode(context))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                scenario.onActivity { a ->
                    a.renderProfile(JSONObject().put("id", "ui-layout-fixture").put("user_type", "peserta")
                        .put("name", "Peserta pengujian tampilan").put("internship_company", companyFixture).put("job_role", roleFixture)
                        .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31"))
                    a.renderParticipantHome(ParticipantHome("ui-layout-fixture", "2026-12-11", false, true, emptyList(),
                        AppState(context).sessionVersion, hasAttendance = false, offDay = false, surveyBlocked = false))
                }
                settle()
                capture("ui-home-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                // A refresh keeps the verified status in view with its age, instead of a waiting screen.
                scenario.onActivity { a ->
                    val sampled = android.os.SystemClock.elapsedRealtime()
                    assertTrue(AppState(context).recordServerClock("""{"data":{"datetime":"2026-12-11T06:05:00Z","timezone":"Asia/Jakarta"}}""", sampled, sampled))
                    val profile = a.javaClass.getDeclaredField("profile").apply { isAccessible = true }.get(a) as JSONObject
                    val version = AppState(context).sessionVersion
                    a.showAccount(ParticipantAccount(profile, ParticipantHome("ui-layout-fixture", "2026-12-11", false, true, emptyList(), version,
                        hasAttendance = true, offDay = false, surveyBlocked = false, revisionCount = 0, pendingCount = 0), "", version, true), version, true)
                    refreshing(a, true)
                }
                settle(); capture("ui-home-refresh-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    assertFullText(a.window.decorView, "Laporan hari ini sudah diisi", "Dicek 13.05, sedang diperbarui…")
                    context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().remove("clock_json").commit()
                    refreshing(a, false)
                }
                scenario.onActivity { a -> a.javaClass.getDeclaredMethod("select", String::class.java).apply { isAccessible = true }.invoke(a, "Akun") }
                settle(); capture("ui-account-$suffix")
                scenario.onActivity { a -> assertFullText(a.window.decorView, companyFixture, roleFixture, "2026-12-01", "2026-12-31") }
                revealAndCapture(scenario, roleFixture, "ui-account-placement-$suffix")
                revealAndCapture(scenario, "Putus tautan akun", "ui-account-actions-$suffix")
                revealAndCapture(scenario, "Tema aplikasi", "ui-account-theme-$suffix")
                scenario.onActivity { a ->
                    var target: View = text(a.window.decorView, "Tema aplikasi")
                    while (!target.isClickable) target = target.parent as? View ?: throw AssertionError("Theme menu has no native click target")
                    assertTrue(target.performClick())
                }
                settle()
                val dialog = instrumentation.uiAutomation.rootInActiveWindow ?: throw AssertionError("Theme dialog missing")
                val nodes = accessibilityNodes(dialog)
                for (label in listOf("Tema aplikasi", "Sistem", "Terang", "Gelap", "Batal"))
                    assertTrue("Native theme choice missing: $label; actual=${nodes.mapNotNull { it.text?.toString() }}", nodes.any { it.text?.toString()?.equals(label, ignoreCase = true) == true })
                assertFalse("Theme dialog must not open hosted auth", nodes.any { it.className?.toString() == WebView::class.java.name })
                assertTrue("Current theme is checked", nodes.any { it.text?.toString() == (if (theme == "dark") "Gelap" else "Terang") && it.isChecked })
                assertEquals("Theme dialog is owned by the native app", context.packageName, dialog.packageName?.toString())
                capture("ui-theme-dialog-$suffix")
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                settle()
                assertEquals("Opening/cancelling choice must not change preference", theme, AppTheme.mode(context))
                scenario.onActivity { a -> assertActivityTheme(a, theme); assertFalse(a.isFinishing || a.isDestroyed) }
                assertFalse("Theme dialog must not authorize a session", SessionVault(context).hasSession())
            }
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                scenario.onActivity { a ->
                    a.renderHistorySnapshot(AttendanceHistorySnapshot(listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 0,
                        JSONObject().put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31"),
                        "2026-12-11", emptyList(), emptySet(), AppState(context).sessionVersion))
                }
                settle(); capture("ui-history-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    var dates = 0
                    fun inspect(view: View) {
                        if (view.isClickable && view.contentDescription?.toString()?.matches(Regex("2026-12-[0-9]{2}, (Senin|Selasa|Rabu|Kamis|Jumat|Sabtu|Minggu),.*")) == true) {
                            dates++
                            assertTrue("Calendar target width must remain44dp", view.width >= NativeUi.dp(a, 44))
                            assertTrue("Calendar target height must remain44dp", view.height >= NativeUi.dp(a, 44))
                        }
                        if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
                    }
                    inspect(a.window.decorView)
                    assertEquals("Every calendar date must be measured", 31, dates)
                }
            }
            captureReferenceScreens(suffix, theme)
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                scenario.onActivity { a -> a.renderSnapshot(AttendanceSnapshot("2026-12-11", JSONObject().put("user_type", "peserta"), null, null, null, false, true, "", AppState(context).sessionVersion)) }
                settle()
                scenario.onActivity { a ->
                    assertFalse("No location or review consent: send stays blocked", a.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
                    val input = a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY)
                    assertTrue("Input remains a real native editor", input.isEnabled)
                }
                capture("ui-attendance-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    a.findViewById<View>(AttendanceActivity.ID_SUBMIT).requestRectangleOnScreen(Rect(0, 0,
                        a.findViewById<View>(AttendanceActivity.ID_SUBMIT).width, a.findViewById<View>(AttendanceActivity.ID_SUBMIT).height), true)
                }
                settle(); capture("ui-attendance-actions-$suffix")
                if (requested == 360 && scale == 1f) {
                    scenario.onActivity { a ->
                        val field = a.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES)
                        field.requestFocus()
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        field.post { field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true) }
                    }
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                    var keyboard = false
                    while (!keyboard && android.os.SystemClock.elapsedRealtime() < deadline) {
                        settle()
                        scenario.onActivity { a -> keyboard = a.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true }
                        if (!keyboard) Thread.sleep(50)
                    }
                    settle()
                    capture("ui-attendance-ime-$suffix")
                    scenario.onActivity { a ->
                        val field = a.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES)
                        assertTrue("Actual software keyboard must be visible", field.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true)
                        val visible = Rect(); assertTrue("Focused input must remain visible above keyboard", field.getGlobalVisibleRect(visible))
                        val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                        assertTrue("Focused editor must retain typing area: visible=$visible; field=${field.width}x${field.height}; root=${root.width}x${root.height}; padding=${root.paddingTop}/${root.paddingBottom}; scroll=${root.scrollY}; ime=${root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())}", visible.height() >= NativeUi.dp(a, 44))
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                    }
                }
            }
            val datedText = "Isi sintetis untuk pengujian tampilan laporan bertanggal. ".repeat(3).trim()
            val sampled = android.os.SystemClock.elapsedRealtime()
            assertTrue(AppState(context).recordServerClock("""{"data":{"datetime":"2026-12-29T03:00:00Z","timezone":"Asia/Jakarta"}}""", sampled, sampled))
            AutoSubmitStore(context).saveDated(DatedReport("44444444-4444-4444-8444-444444444444", "2026-12-30", datedText, datedText, datedText,
                20 * 60, "Template sintetis dengan nama panjang untuk rapat dan dokumentasi layanan"))
            AutoSubmitStore(context).save(ReportTemplate("55555555-5555-4555-8555-555555555555", "Rapat mingguan", datedText, datedText, datedText))
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                settle()
                capture("ui-templates-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                val mode = AutoSubmitActivity::class.java
                scenario.onActivity { a -> mode.getDeclaredMethod("openDated", String::class.java).apply { isAccessible = true }.invoke(a, "2026-12-30") }
                settle()
                capture("ui-dated-report-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    mode.getDeclaredMethod("openPlanner", String::class.java).apply { isAccessible = true }.invoke(a, "55555555-5555-4555-8555-555555555555")
                }
                settle()
                capture("ui-planner-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    mode.getDeclaredMethod("openTemplate", ReportTemplate::class.java).apply { isAccessible = true }.invoke(a, null as Any?)
                }
                settle()
                capture("ui-template-editor-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                if (requested == 360 && scale == 1f) {
                    lateinit var field: EditText
                    scenario.onActivity { a ->
                        field = AutoSubmitActivity::class.java.getDeclaredField("obstaclesText").apply { isAccessible = true }.get(a) as EditText
                        field.requestFocus()
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                    }
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                    var keyboard = false
                    while (!keyboard && android.os.SystemClock.elapsedRealtime() < deadline) {
                        settle()
                        scenario.onActivity { keyboard = field.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true }
                        if (!keyboard) Thread.sleep(50)
                    }
                    settle(); capture("ui-templates-ime-$suffix")
                    scenario.onActivity { a ->
                        assertTrue("Actual template software keyboard must be visible", keyboard)
                        val visible = Rect()
                        assertTrue("Template focused editor must remain visible", field.getGlobalVisibleRect(visible))
                        assertTrue("Template editor must retain typing area", visible.height() >= NativeUi.dp(a, 44))
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                    }
                }
            }
            ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                settle()
                capture("ui-diagnostics-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView); assertCompactHeader(a) }
            }
            ActivityScenario.launch(ParticipantGuideActivity::class.java).use { scenario ->
                scenario.onActivity { a -> assertActivityTheme(a, theme) }
                settle()
                capture("ui-guide-$suffix")
                scenario.onActivity { a -> assertCompactHeader(a) }
            }
            assertFalse("Layout fixtures must never install a session", SessionVault(context).hasSession())
        } finally {
            val resetAppearance = AppTheme.setMode(context, "system") && AppTheme.setStyle(context, "classic")
            SessionVault(context).clear()
            AutoSubmitStore(context).clear()
            AttendanceDraftStore(context).clear()
            context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
            assertTrue("Reset fixture appearance to system", resetAppearance)
            assertEquals("system", AppTheme.mode(context))
        }
    }

    private val companyFixture = "Perusahaan sintetis untuk pengujian tampilan layanan dan pengembangan perangkat lunak, bukan penempatan nyata"
    private val roleFixture = "Posisi sintetis pengembangan dan dokumentasi layanan untuk pengujian teks panjang, bukan jabatan nyata"

    private fun refreshing(activity: MainActivity, value: Boolean) {
        activity.javaClass.getDeclaredField("loading").apply { isAccessible = true }.setBoolean(activity, value)
        activity.javaClass.getDeclaredField("statusReady").apply { isAccessible = true }.setBoolean(activity, !value)
        activity.javaClass.getDeclaredMethod("render").apply { isAccessible = true }.invoke(activity)
    }
    private fun assertActivityTheme(activity: Activity, theme: String) {
        assertEquals("Actual ${activity.javaClass.simpleName} resource uiMode must match $theme",
            if (theme == "dark") Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO,
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
    }
    private fun views(root: View): List<View> = listOf(root) + if (root is ViewGroup)
        (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun text(root: View, value: String): TextView = views(root).filterIsInstance<TextView>()
        .firstOrNull { it.text.toString() == value } ?: throw AssertionError("Full fixture label missing: $value")
    private fun assertFullText(root: View, vararg values: String) {
        assertVisibleTextBounds(root)
        for (value in values) {
            val label = text(root, value)
            val layout = label.layout ?: throw AssertionError("Fixture text not laid out: $value")
            assertNull("Fixture text must not ellipsize: $value", label.ellipsize)
            assertTrue("Fixture text must retain every character: $value", layout.lineCount > 0 && layout.getLineEnd(layout.lineCount - 1) == value.length)
            for (line in 0 until layout.lineCount) assertEquals("Fixture text must not hide ellipsis: $value", 0, layout.getEllipsisCount(line))
            assertTrue("Full fixture text height: $value", layout.height <= label.height - label.compoundPaddingTop - label.compoundPaddingBottom + 2)
        }
    }
    private fun <A : Activity> revealAndCapture(scenario: ActivityScenario<A>, value: String, name: String) {
        scenario.onActivity { a ->
            val label = text(a.window.decorView, value)
            label.requestRectangleOnScreen(Rect(0, 0, label.width, label.height), true)
        }
        settle()
        // Reachability is a user gesture contract, not a promise that every nested container
        // implements requestChildRectangleOnScreen. Keep full visibility assertions below.
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        for (attempt in 0 until 10) {
            var complete = false
            var missing = 0
            val viewport = Rect()
            scenario.onActivity { a ->
                val label = text(a.window.decorView, value)
                val visible = Rect()
                complete = label.getGlobalVisibleRect(visible) && visible.height() >= label.height - 1 && visible.width() >= label.width - 1
                var parent = label.parent
                while (parent is View && parent !is android.widget.ScrollView) parent = parent.parent
                assertTrue("Fixture belongs to a visible native scroll container", (parent as? View)?.getGlobalVisibleRect(viewport) == true)
                val xy = IntArray(2); label.getLocationOnScreen(xy)
                missing = xy[1] + label.height / 2 - viewport.centerY()
            }
            if (complete) break
            val x = viewport.centerX()
            // Drag by the distance that is still missing and hold before lifting. A fling jumps past the label on a long page
            // (320dp at font 2.0) and can swing over it until the attempts run out.
            val reach = (missing / 2).coerceIn(-viewport.height() / 4, viewport.height() / 4)
            val end = android.graphics.Point(x, viewport.centerY() - reach)
            assertTrue("Native scroll gesture dispatch", device.swipe(arrayOf(android.graphics.Point(x, viewport.centerY() + reach), end, end), 20))
            settle()
        }
        scenario.onActivity { a ->
            assertVisibleTextBounds(a.window.decorView)
            val label = text(a.window.decorView, value)
            if (label !is android.widget.Button) assertFullText(a.window.decorView, value)
            val visible = Rect()
            assertTrue("Final fixture label must be scroll reachable: $value", label.getGlobalVisibleRect(visible))
            assertTrue("Final fixture label must be fully visible: $value; $visible", visible.height() >= label.height - 1 && visible.width() >= label.width - 1)
        }
        capture(name)
    }
    private fun accessibilityNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(root) +
        (0 until root.childCount).flatMap { root.getChild(it)?.let(::accessibilityNodes) ?: emptyList() }
    private fun assertReadOnly(root: View) {
        val all = views(root)
        assertFalse("Reference screens remain native and read-only", all.any { it is EditText || it is WebView })
        assertFalse("Fixture must not expose payment mutations", all.filter { it.isClickable && it.isEnabled }.any {
            val name = "${(it as? TextView)?.text?.toString().orEmpty()} ${it.contentDescription?.toString().orEmpty()}"
            listOf("Ajukan", "Transfer", "Preview").any { verb -> name.contains(verb, true) }
        })
        assertFalse("No fixture authentication", SessionVault(context).hasSession())
    }
    private fun captureReferenceScreens(suffix: String, theme: String) {
        val periods = listOf(AttendancePeriod("2028-01-31", "2028-02-28"), AttendancePeriod("2028-02-29", "2028-03-28"))
        val materials = listOf(
            CurriculumMaterial("Materi teori sintetis pengenalan layanan dan perangkat untuk pengujian tampilan", "Teori", "Bulan ke-1", "1–5 hari", "Deskripsi teori sintetis yang harus tetap terbaca lengkap."),
            CurriculumMaterial("Materi praktik sintetis pencatatan layanan, inventaris dan dokumentasi untuk pengujian", "Praktik", "Bulan ke-1", "19–25 hari", "Deskripsi praktik sintetis yang harus tetap terbaca lengkap."))
        val focus = "Fokus sintetis pengujian"
        ActivityScenario.launch(CurriculumActivity::class.java).use { scenario ->
            settle()
            scenario.onActivity { it.renderCurriculum(CurriculumSnapshot(periods, 0, materials, focus, "READY", AppState(context).sessionVersion, true)) }
            settle()
            scenario.onActivity { a ->
                assertActivityTheme(a, theme); assertCompactHeader(a); assertReadOnly(a.window.decorView)
                val range = views(a.window.decorView).filterIsInstance<TextView>().single { it.text.contains(periods[0].start) && it.text.contains(periods[0].end) }
                assertFullText(a.window.decorView, range.text.toString(), "Periode 1 dari 2", "2 materi", "Teori", "Praktik", *materials.flatMap { listOf(it.subject, it.description, "${it.monthLabel} · ${it.durationLabel}") }.toTypedArray())
            }
            capture("ui-curriculum-$suffix")
            for ((index, material) in materials.withIndex()) revealAndCapture(scenario, material.subject, "ui-curriculum-module-$index-$suffix")
            revealAndCapture(scenario, focus, "ui-curriculum-end-$suffix")
        }
        val grades = listOf("Sangat Baik / SB", "Baik / B", "Nilai belum tersedia", "-", "Cukup / C", "Kurang / K", "Baik / B", "Sangat Baik / SB")
        val feedback = "Komentar mentor sintetis"
        val report = EvaluationReport(periods[0].start, periods[0].end, "2028-01", "Selesai", grades,
            listOf(EvaluationCurriculum(materials[0].subject, "Baik / B")), focus, feedback,
            "Diselesaikan oleh Mentor Sintetis pada 28 Februari 2028 pukul 15:15 WIB")
        ActivityScenario.launch(EvaluationActivity::class.java).use { scenario ->
            settle()
            scenario.onActivity { it.renderEvaluation(EvaluationSnapshot(periods, 0, listOf(report), report, "HIDDEN", null, "", "", AppState(context).sessionVersion, "2028-02-28")) }
            settle()
            scenario.onActivity { a ->
                assertActivityTheme(a, theme); assertCompactHeader(a); assertReadOnly(a.window.decorView)
                val range = views(a.window.decorView).filterIsInstance<TextView>().single { it.text.contains(periods[0].start) && it.text.contains(periods[0].end) }
                assertFullText(a.window.decorView, range.text.toString(), "Periode 1 dari 2", "Selesai", report.completion, *EvaluationText.gradeTitles.toTypedArray(), *grades.toTypedArray())
            }
            capture("ui-evaluation-$suffix")
            revealAndCapture(scenario, "Nilai belum tersedia", "ui-evaluation-grades-$suffix")
            revealAndCapture(scenario, feedback, "ui-evaluation-end-$suffix")
        }
        val rows = listOf(
            AllowanceRow("Mentor: persetujuan kehadiran", "Belum selesai; data sintetis, perlu tindakan Mentor."),
            AllowanceRow("Mentor: evaluasi bulanan", "Evaluasi belum dapat dipastikan; data sintetis."),
            AllowanceRow("Survei peserta", "Jawaban belum dapat dipastikan; data sintetis."),
            AllowanceRow("Rekening", "Belum lengkap; data sintetis, lengkapi di MagangHub resmi."),
            AllowanceRow("Perjanjian magang", "Belum dapat dipastikan; data sintetis."),
            AllowanceRow("Persyaratan perlu ditinjau: FIXTURE_UNKNOWN", "Persyaratan sintetis perlu ditinjau."),
            AllowanceRow("Jendela pengajuan", "Waktu pengajuan belum dapat dipastikan; data sintetis."))
        ActivityScenario.launch(AllowanceActivity::class.java).use { scenario ->
            settle()
            scenario.onActivity { it.renderAllowance(AllowanceSnapshot("ui-layout-fixture", AppState(context).sessionVersion,
                periods.map { period -> AllowancePeriod(period.start, period.end) }, 0,
                "Kesiapan sintetis belum dapat dipastikan. Pengajuan dilakukan Mentor; halaman ini hanya baca-saja.", rows, false)) }
            settle()
            scenario.onActivity { a ->
                assertActivityTheme(a, theme); assertCompactHeader(a); assertReadOnly(a.window.decorView)
                assertFullText(a.window.decorView, "Periode 1 dari 2", "${periods[0].start} - ${periods[0].end}", *rows.flatMap { listOf(it.title, it.detail) }.toTypedArray())
            }
            capture("ui-allowance-$suffix")
            revealAndCapture(scenario, rows[3].detail, "ui-allowance-status-$suffix")
            revealAndCapture(scenario, "Muat ulang", "ui-allowance-end-$suffix")
        }
        // The estimate with every kind of line: long source text, waiting and remaining days, and cuts.
        ActivityScenario.launch(AllowanceActivity::class.java).use { scenario ->
            settle()
            val basis = AllowanceBasis(20, 6, 2, 10, listOf(AllowanceCut("Kehadiran ditolak", 1), AllowanceCut(AllowanceSimulationPolicy.LEAVE_CUT, 1)))
            scenario.onActivity { it.renderAllowance(AllowanceSnapshot("ui-layout-fixture", AppState(context).sessionVersion,
                periods.map { period -> AllowancePeriod(period.start, period.end) }, 0, "Kesiapan sintetis", emptyList(), false,
                AllowanceCity("Kota Sintetis", 4_000_000), basis)) }
            settle()
            scenario.onActivity { a ->
                assertActivityTheme(a, theme); assertCompactHeader(a); assertReadOnly(a.window.decorView)
                assertFullText(a.window.decorView, "Simulasi uang saku", "Rp3.600.000", "Rp4.000.000", "Rp1.200.000", "Kehadiran ditolak, 1 hari", "Izin lebih dari 3 hari, 1 hari")
            }
            capture("ui-allowance-simulation-$suffix")
            revealAndCapture(scenario, "Potongan", "ui-allowance-simulation-cuts-$suffix")
        }
        val claimRows = listOf(
            AllowanceRow("Diajukan Mentor", "2028-02-27 13:55 WIB"), AllowanceRow("Total hari kerja", "4"), AllowanceRow("Hari dibayar", "3"),
            AllowanceRow("Hadir", "2"), AllowanceRow("Izin dibayar", "1"), AllowanceRow("Kehadiran belum tercatat", "1"),
            AllowanceRow("Hari tidak dibayar", "1"), AllowanceRow("Persentase hari dibayar", "75%"),
            AllowanceRow("Rekening snapshot saat diajukan", "BANK SINTETIS\n•••• 0000\nPENERIMA SINTETIS"),
            AllowanceRow("Tanggal hadir", "2028-02-01\n2028-02-02"), AllowanceRow("Tanggal izin dibayar", "2028-02-03"),
            AllowanceRow("Tanggal tidak hadir", "Tidak ada"), AllowanceRow("Tanggal belum tercatat", "2028-02-04"),
            AllowanceRow("Jadwal libur posisi", "2028-02-05\n2028-02-06"))
        ActivityScenario.launch(AllowanceActivity::class.java).use { scenario ->
            settle()
            scenario.onActivity { it.renderAllowance(AllowanceSnapshot("ui-layout-fixture", AppState(context).sessionVersion,
                periods.map { period -> AllowancePeriod(period.start, period.end) }, 0, "Pembayaran uang saku telah diajukan", claimRows, false)) }
            settle()
            scenario.onActivity { a ->
                assertActivityTheme(a, theme); assertCompactHeader(a); assertReadOnly(a.window.decorView)
                assertFullText(a.window.decorView, "Pembayaran uang saku telah diajukan", "3 dari 4 hari dibayar", "75%", "Rekening penerima", "•••• 0000")
            }
            capture("ui-allowance-claim-$suffix")
            revealAndCapture(scenario, "Rincian status per tanggal", "ui-allowance-claim-dates-$suffix")
            revealAndCapture(scenario, "Rekening penerima", "ui-allowance-claim-bank-$suffix")
        }
    }

    private fun settle() { instrumentation.waitForIdleSync(); Thread.sleep(150); instrumentation.waitForIdleSync() }
    private fun assertCompactHeader(activity: android.app.Activity) {
        val root = activity.window.decorView
        fun find(view: View): View? {
            if (view.contentDescription?.toString() == "Kembali" && view.isClickable) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        val back = find(root) ?: throw AssertionError("Accessible back icon missing")
        assertEquals("Back target width", NativeUi.dp(activity, 48), back.width)
        assertEquals("Back target height", NativeUi.dp(activity, 48), back.height)
        val row = back.parent as ViewGroup
        val title = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().single()
        assertTrue("Heading stays beside back", title.left >= back.right && title.right <= row.width)
        assertTrue("Heading wraps without clipping", title.layout.height <= title.height - title.compoundPaddingTop - title.compoundPaddingBottom + 2)
        val box = Rect()
        assertTrue("Back stays in visible header", back.getGlobalVisibleRect(box))
        assertEquals(back.height, box.height())
        assertEquals(android.widget.Button::class.java.name, back.createAccessibilityNodeInfo().className.toString())
    }
    private fun capture(name: String) {
        for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/$name.png")) {
            instrumentation.uiAutomation.executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        }
        val size = instrumentation.uiAutomation.executeShellCommand("stat -c %s /sdcard/Download/$name.png").use {
            ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim().toLongOrNull()
        }
        assertTrue("Screenshot missing", size != null && size > 0)
    }

    private fun assertVisibleTextBounds(root: View) {
        val width = root.width
        fun inspect(view: View) {
            if (view.visibility != View.VISIBLE || !view.isShown) return
            if (view is TextView && view !is EditText && view.text.isNotBlank() && view.width > 0) {
                val xy = IntArray(2); view.getLocationOnScreen(xy)
                assertTrue("Text escapes horizontal viewport: ${view.text}", xy[0] >= -1 && xy[0] + view.width <= width + 1)
                val layout = view.layout
                if (layout != null && layout.lineCount > 0 && view.maxLines != 1) {
                    assertTrue("Text clipped vertically: ${view.text}; size=${view.width}x${view.height}/${view.measuredHeight}; textHeight=${layout.height}; parent=${(view.parent as View).height}", layout.height <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom + 2)
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
        }
        inspect(root)
    }
}
