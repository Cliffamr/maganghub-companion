package dev.kalane.maganghub

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** First-party palette, with accessible secondary/control tokens from the approved UI audit. */
object NativeUi {
    /** Corners shared by both styles: cards and panels, then buttons, fields and choices, then small labels. */
    const val CARD_RADIUS = 14
    const val CONTROL_RADIUS = 10
    const val TAG_RADIUS = 6
    /** Mono values apply under the "Monokrom" style; they default to the classic pair. */
    fun color(light: String, dark: String, monoLight: String = light, monoDark: String = dark): Int =
        Color.parseColor(if (AppTheme.mono) { if (AppTheme.dark) monoDark else monoLight } else if (AppTheme.dark) dark else light)
    val mono: Boolean get() = AppTheme.mono
    /** Page titles; slightly larger under mono, which has no colour to mark them. */
    val TITLE_SIZE: Int get() = if (mono) 26 else 24
    val PAGE get() = color("#E9EEF5", "#0B1220", "#F2F2F7", "#000000")
    /** Bottom of the page gradient; MUTED text keeps >= 4.5:1 on it. */
    val PAGE_END get() = color("#ECE8F8", "#18163A", "#F2F2F7", "#000000")
    /** Middle of the page gradient (teal tint); MUTED text keeps >= 4.5:1 on it too. */
    val PAGE_MID get() = color("#E2F1F2", "#0C2030", "#F2F2F7", "#000000")
    /** Short motion only when the system allows animations ("Hapus animasi" turns it off). */
    val motion: Boolean get() = android.animation.ValueAnimator.areAnimatorsEnabled()
    val SURFACE get() = color("#FFFFFF", "#16213A", "#FFFFFF", "#1C1C1E")
    val INK get() = color("#101828", "#F1F5FB", "#000000", "#FFFFFF")
    val MUTED get() = color("#596579", "#B4C0D2", "#636366", "#A1A1A6")
    val BLUE get() = color("#0759D8", "#8AB8FF")
    val BRAND = Color.parseColor("#0759D8")
    val ON_BLUE = Color.WHITE
    val BORDER get() = color("#DCE5F3", "#2A3A57", "#E5E5EA", "#2C2C2E")
    val CONTROL_BORDER get() = color("#7B8799", "#8292A8", "#8E8E93", "#8E8E93")
    /** Mono: a neutral grey fill; blue text on it keeps >= 4.5:1 in both modes. */
    val BLUE_TINT get() = color("#EDF4FF", "#1C2F55", "#E5E5EA", "#2C2C2E")
    val GREEN get() = color("#15803D", "#72D9A1")
    val GREEN_TINT get() = color("#E9F8EE", "#17392D")
    val DANGER get() = color("#B42318", "#FF9A91")
    val DANGER_TINT get() = color("#FEECEA", "#3E1B19")
    val WARNING_TINT get() = color("#FFF3E6", "#3A2A12")
    val WARNING get() = color("#B44B0B", "#FFD18A")
    /** Hero end colour: indigo; white text keeps >= 4.5:1 across the hero gradient. */
    val HERO_END = Color.parseColor("#4F46E5")
    /** Menu accents (blue, teal, violet, orange, green, rose) as foreground/tint pairs with >= 4.5:1. */
    val ACCENTS get() = listOf(
        BLUE to BLUE_TINT,
        color("#0F766E", "#5EE0CF") to color("#E3F6F3", "#123A3F"),
        color("#6D28D9", "#C4B5FD") to color("#F1EAFE", "#2B2552"),
        color("#B45309", "#FCC27A") to color("#FFF3E6", "#3A2A12"),
        color("#15803D", "#72D9A1") to color("#E9F8EE", "#17392D"),
        color("#BE123C", "#FDA4BB") to color("#FDEBF0", "#3F1C2A")
    )
    fun accent(index: Int): Pair<Int, Int> = if (mono) INK to BLUE_TINT else ACCENTS.let { it[Math.floorMod(index, it.size)] }
    /** Keep policy colors Android-free; only native rendering adapts their presentation. */
    fun statusColor(status: ReportStatus): Int = if (!AppTheme.dark) status.color else when (status.key) {
        "approved", "approvedLeave" -> GREEN
        "absent", "rejected" -> DANGER
        "pending", "revisionSubmitted" -> BLUE
        "revision" -> WARNING
        "holiday" -> INK
        else -> MUTED
    }
    fun dp(context: Context, n: Int): Int = (context.resources.displayMetrics.density * n).toInt()
    fun text(context: Context, value: String, size: Int = 16, color: Int = INK, bold: Boolean = false): TextView = TextView(context).apply {
        text = value; textSize = size.toFloat(); setTextColor(color); includeFontPadding = false
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        setLineSpacing(dp(context, 3).toFloat(), 1.05f)
    }
    fun column(context: Context): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun pageHeader(context: Context, title: String, backTag: String = "screen-back", onBack: () -> Unit): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(android.widget.FrameLayout(context).apply {
            tag = backTag
            contentDescription = "Kembali"
            isClickable = true
            interactive(this)
            addView(icon(context, "back", INK), android.widget.FrameLayout.LayoutParams(dp(context, 24), dp(context, 24), Gravity.CENTER))
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)).apply { rightMargin = dp(context, 8) })
        addView(text(context, title, TITLE_SIZE, INK, true), LinearLayout.LayoutParams(0, -2, 1f))
    }
    /** Soft blue page backdrop the glass surfaces sit on. */
    fun pageBackground(): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(PAGE, PAGE_MID, PAGE_END))
    /** Light glass: mostly opaque fill (text contrast unchanged) with a bright rim instead of a grey border. */
    fun glass(context: Context, radius: Int = CARD_RADIUS): GradientDrawable =
        if (mono) background(SURFACE, radius, context)
        else background(color("#E6FFFFFF", "#E616213A"), radius, context, color("#CCFFFFFF", "#14FFFFFF"))
    fun card(context: Context): LinearLayout = column(context).apply {
        val p = dp(context, 18); setPadding(p, p, p, p)
        background = glass(context)
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }
    /** Primary action surface: flat brand blue. */
    fun primaryBackground(context: Context): GradientDrawable = background(BRAND, CONTROL_RADIUS, context)
    /** "Hari Ini" hero: brand blue to indigo; buttons keep the plain blue primary gradient. */
    fun heroBackground(context: Context, radius: Int = CARD_RADIUS): GradientDrawable =
        // Mono: flat graphite in both modes; white text keeps >= 11:1.
        GradientDrawable(GradientDrawable.Orientation.TL_BR, if (mono) intArrayOf(Color.parseColor("#2C2C2E"), Color.parseColor("#2C2C2E")) else intArrayOf(BRAND, HERO_END)).apply { cornerRadius = dp(context, radius).toFloat() }
    /** Status pill; tone is info, success, warning, danger or neutral. Text and tint keep >= 4.5:1. */
    internal fun tone(tone: String): Pair<Int, Int> = when (tone) {
        "success" -> GREEN to GREEN_TINT
        "warning" -> WARNING to WARNING_TINT
        "danger" -> DANGER to DANGER_TINT
        "neutral" -> MUTED to BORDER
        else -> BLUE to BLUE_TINT
    }
    fun chip(context: Context, label: String, tone: String = "info", glyph: String? = null): LinearLayout {
        val (fg, bg) = tone(tone)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 8), dp(context, 5), dp(context, 10), dp(context, 5))
            background = background(bg, TAG_RADIUS, context)
            glyph?.let { addView(icon(context, it, fg, 14), LinearLayout.LayoutParams(dp(context, 14), dp(context, 14)).apply { rightMargin = dp(context, 6) }) }
            addView(text(context, label, 12, fg, true))
        }
    }
    /** Section heading with a short brand accent, so groups read as groups. */
    fun sectionTitle(context: Context, label: String): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        if (!mono) addView(View(context).apply { background = background(BRAND, 99, context) }, LinearLayout.LayoutParams(dp(context, 4), dp(context, 20)).apply { rightMargin = dp(context, 10) })
        addView(text(context, label, 20, INK, true), LinearLayout.LayoutParams(0, -2, 1f))
    }
    /** Counts as two-column tiles: big number, small label; a zero stays neutral so only real issues draw colour. */
    fun statGrid(context: Context, items: List<Triple<String, Int, String>>): LinearLayout = column(context).apply {
        items.chunked(2).forEachIndexed { row, pair ->
            addView(LinearLayout(context).apply {
                pair.forEachIndexed { i, (label, value, kind) ->
                    val (fg, bg) = tone(if (value == 0) "neutral" else kind)
                    addView(column(context).apply {
                        setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                        background = background(bg, CONTROL_RADIUS, context)
                        contentDescription = "$label: $value"
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                        addView(text(context, value.toString(), if (mono) 32 else 26, fg, true))
                        addView(text(context, label, 13, INK), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
                    }, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i == 0) rightMargin = dp(context, 10) })
                }
                if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { if (row > 0) topMargin = dp(context, 10) })
        }
    }
    /** Read-only label/value pair; the value wraps instead of clipping at 320dp or large fonts. */
    fun infoRow(context: Context, label: String, value: String): LinearLayout = column(context).apply {
        setPadding(0, dp(context, 8), 0, dp(context, 8))
        addView(text(context, label, 13, MUTED))
        addView(text(context, value, 16, INK, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) })
    }
    fun button(context: Context, label: String, primary: Boolean = true, action: () -> Unit): Button = Button(context).apply {
        text = label; isAllCaps = false; textSize = 16f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        minHeight = dp(context, 52); minimumHeight = dp(context, 52)
        setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(if (primary) ON_BLUE else MUTED, if (primary) ON_BLUE else if (mono) INK else BLUE)
        ))
        // Primary: flat brand blue. Secondary: tonal fill instead of a heavy outline.
        background = if (primary) primaryBackground(context) else background(BLUE_TINT, CONTROL_RADIUS, context, if (mono) null else BORDER)
        backgroundTintList = null
        stateListAnimator = null
        elevation = 0f
        interactive(this)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 12) }
        setOnClickListener { action() }
    }
    /** Foreground preserves the caller's status surface while exposing pressed/focused targets. */
    /** [press] false keeps only the focus ring: for tabs whose moving pill is already the press feedback. */
    fun interactive(view: View, radius: Int = CONTROL_RADIUS, role: String = Button::class.java.name, press: Boolean = true) {
        val context = view.context
        val focus = if (AppTheme.dark) Color.WHITE else Color.BLACK
        val focused = background(Color.TRANSPARENT, radius, context, focus).apply { setStroke(dp(context, 2).coerceAtLeast(2), focus) }
        val states = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), background(Color.TRANSPARENT, radius, context))
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), background(color("#1F000000", "#33FFFFFF"), radius, context))
            addState(intArrayOf(android.R.attr.state_hovered), background(color("#14000000", "#22FFFFFF"), radius, context))
            addState(intArrayOf(), background(Color.TRANSPARENT, radius, context))
        }
        view.foreground = if (!press) StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), background(Color.TRANSPARENT, radius, context))
        } else RippleDrawable(ColorStateList.valueOf(color("#260759D8", "#338AB8FF", "#1F000000", "#33FFFFFF")), states, background(Color.WHITE, radius, context))
        view.isFocusable = true
        // Pressed buttons sink slightly; skipped for text fields and when system animations are off.
        if (press && motion && role != android.widget.EditText::class.java.name) view.stateListAnimator = android.animation.StateListAnimator().apply {
            fun scale(to: Float) = android.animation.AnimatorSet().apply {
                playTogether(android.animation.ObjectAnimator.ofFloat(view, View.SCALE_X, to), android.animation.ObjectAnimator.ofFloat(view, View.SCALE_Y, to))
                duration = 120
            }
            addState(intArrayOf(android.R.attr.state_pressed), scale(.97f))
            addState(intArrayOf(), scale(1f))
        }
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        view.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = role
                info.isSelected = host.isSelected
            }
        })
    }
    /** Compact shared period navigation; callbacks receive the absolute zero-based index. */
    fun periodSelector(context: Context, index: Int, total: Int, start: String, end: String, onSelect: (Int) -> Unit): LinearLayout = column(context).apply {
        val valid = total > 0 && index in 0 until total
        val controls = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun arrow(previous: Boolean): View = android.widget.FrameLayout(context).apply {
            contentDescription = if (previous) "Periode sebelumnya" else "Periode berikutnya"
            isEnabled = valid && if (previous) index > 0 else index < total - 1
            alpha = if (isEnabled) 1f else .38f
            background = background(SURFACE, CONTROL_RADIUS, context, CONTROL_BORDER)
            interactive(this)
            addView(icon(context, if (previous) "back" else "chevron"), android.widget.FrameLayout.LayoutParams(dp(context, 20), dp(context, 20), Gravity.CENTER))
            setOnClickListener { if (isEnabled) onSelect(index + if (previous) -1 else 1) }
        }
        controls.addView(arrow(true), LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
        controls.addView(text(context, "Periode ${if (valid) index + 1 else 0} dari $total", 16, INK, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 8), 0, dp(context, 8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(arrow(false), LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
        addView(controls, LinearLayout.LayoutParams(-1, -2))
        addView(text(context, "$start - $end", 14, MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 8), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
    }
    val TABS = listOf("Beranda" to "home", "Riwayat" to "history", "Perkembangan" to "progress", "Akun" to "account")
    /** The tabs; tap one, or slide along them and lift to switch. */
    fun navigation(context: Context, selected: String, onSelect: (String) -> Unit): LinearLayout = TabBar(context, selected, onSelect)
    /** [scroll] over a solid tab bar that reaches the screen's bottom edge, behind the system gesture area. */
    fun tabbedPage(context: Context, scroll: View, tabs: View): LinearLayout = column(context).apply {
        background = pageBackground()
        val bar = column(context).apply {
            tag = "tab-bar"
            setBackgroundColor(if (mono) PAGE else SURFACE)
            addView(View(context).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, dp(context, 1).coerceAtLeast(1)))
            addView(tabs, LinearLayout.LayoutParams(-1, -2))
        }
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(bar, LinearLayout.LayoutParams(-1, -2))
        setOnApplyWindowInsetsListener { view, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, 0); bar.setPadding(0, 0, 0, bars.bottom)
            } else @Suppress("DEPRECATION") {
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, 0); bar.setPadding(0, 0, 0, insets.systemWindowInsetBottom)
            }
            insets
        }
    }
    private fun selectedTab(context: Context) = background(BLUE_TINT, CONTROL_RADIUS, context)
    private class TabBar(context: Context, selected: String, private val onSelect: (String) -> Unit) : LinearLayout(context) {
        private val current = TABS.indexOfFirst { it.first == selected }
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var dragging = false
        private var hovered = current
        init {
            setPadding(dp(context, 8), 0, dp(context, 8), 0)
            TABS.forEachIndexed { index, (label, glyph) ->
                val on = index == current
                val item = column(context).apply { gravity = Gravity.CENTER; isClickable = true; isFocusable = true; contentDescription = label; setPadding(dp(context, 3), dp(context, 5), dp(context, 3), dp(context, 5)) }
                item.isSelected = on
                item.minimumHeight = dp(context, 64)
                // The highlight follows the finger, so a second pressed fill would read as a double highlight.
                interactive(item, press = false)
                val tile = column(context).apply { gravity = Gravity.CENTER; if (on) background = selectedTab(context) }
                val ink = if (!on) MUTED else if (mono) INK else BLUE
                tile.addView(icon(context, glyph, ink, 23))
                item.addView(tile, LayoutParams(dp(context, 56), dp(context, 32)))
                item.addView(space(context, 3)); item.addView(text(context, label, 12, ink, on).apply {
                    gravity = Gravity.CENTER; maxLines = 1
                    // "Perkembangan" must stay one line in a narrow cell; shrink instead of wrapping.
                    setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }, LayoutParams(-1, -2))
                item.setOnClickListener { onSelect(label) }
                addView(item, LayoutParams(0, -2, 1f))
            }
        }
        private fun index(x: Float) = navIndex(x - paddingLeft, width - paddingLeft - paddingRight, TABS.size)
        private fun highlight(target: Int) {
            if (target == hovered) return
            hovered = target
            for (i in 0 until childCount) {
                val tile = (getChildAt(i) as ViewGroup).getChildAt(0)
                tile.background = if (i == target) selectedTab(context) else null
                if (motion) tile.animate().scaleX(if (i == target) 1.08f else 1f).scaleY(if (i == target) 1.08f else 1f).setDuration(120).start()
            }
            if (dragging) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        // Only a horizontal slide past touch slop is taken over; taps and TalkBack still reach each tab.
        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downX = e.x; dragging = false; highlight(index(e.x)) }
                android.view.MotionEvent.ACTION_MOVE -> if (!dragging && kotlin.math.abs(e.x - downX) > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    highlight(index(e.x))
                }
                // A tap lifted off the bar makes no click, so the highlight returns to the open tab.
                android.view.MotionEvent.ACTION_UP -> if (!dragging && (e.y < -slop || e.y > height + slop)) highlight(current)
                android.view.MotionEvent.ACTION_CANCEL -> if (!dragging) highlight(current)
            }
            return dragging
        }
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (!dragging) {
                // A touch on the bar's own padding reaches no tab: keep receiving it, then restore the highlight.
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) highlight(current)
                return super.onTouchEvent(e) || e.actionMasked == android.view.MotionEvent.ACTION_DOWN
            }
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> highlight(index(e.x))
                android.view.MotionEvent.ACTION_UP -> {
                    val target = index(e.x)
                    dragging = false
                    if (target != current) onSelect(TABS[target].first) else highlight(current)
                }
                android.view.MotionEvent.ACTION_CANCEL -> { dragging = false; highlight(current) }
            }
            return true
        }
    }
    fun space(context: Context, height: Int): View = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(context, height)) }
    fun background(color: Int, radius: Int = 12, context: Context, border: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(context, radius).toFloat()
        border?.let { setStroke(dp(context, 1).coerceAtLeast(1), it) }
    }
    fun icon(context: Context, kind: String, color: Int = BLUE, size: Int = 24): View = LineIcon(context, kind, color).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private class LineIcon(context: Context, val kind: String, val tint: Int) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        override fun onDraw(c: Canvas) {
            super.onDraw(c); c.save(); c.scale(width / 24f, height / 24f)
            fun line(x: Float, y: Float, a: Float, b: Float) = c.drawLine(x, y, a, b, p)
            fun path(vararg xy: Float) { val v = Path(); v.moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) v.lineTo(xy[i], xy[i+1]); c.drawPath(v, p) }
            when (kind) {
                "home" -> { path(3f,10f,12f,3f,21f,10f); path(5f,9f,5f,21f,10f,21f,10f,15f,14f,15f,14f,21f,19f,21f,19f,9f) }
                "calendar", "history" -> { c.drawRoundRect(4f,5f,20f,21f,2f,2f,p); line(4f,10f,20f,10f); line(8f,3f,8f,7f); line(16f,3f,16f,7f); line(8f,14f,10f,14f); line(14f,14f,16f,14f); line(8f,17f,10f,17f) }
                "document", "check" -> { c.drawRoundRect(5f,4f,19f,21f,2f,2f,p); c.drawRoundRect(9f,2f,15f,7f,1f,1f,p); path(8f,14f,11f,17f,16f,11f) }
                "clock" -> { c.drawCircle(12f,12f,9f,p); path(12f,6f,12f,12f,16f,14f) }
                "account" -> { c.drawCircle(12f,7f,4f,p); c.drawArc(4f,12f,20f,26f,180f,180f,false,p) }
                "bell" -> { path(5f,17f,7f,14f,7f,9f,9f,5f,15f,5f,17f,9f,17f,14f,19f,17f,5f,17f); c.drawArc(10f,17f,14f,22f,0f,180f,false,p) }
                "location" -> { val v = Path(); v.moveTo(12f,22f); v.cubicTo(4f,13f,3f,10f,6f,5f); v.cubicTo(9f,0f,18f,2f,19f,8f); v.cubicTo(21f,13f,17f,17f,12f,22f); c.drawPath(v,p); c.drawCircle(12f,9f,3f,p) }
                "chevron" -> path(9f,5f,16f,12f,9f,19f)
                "back" -> { path(15f,5f,8f,12f,15f,19f); line(8f,12f,21f,12f) }
                "warning" -> { c.drawCircle(12f,12f,9f,p); line(12f,7f,12f,13f); line(12f,17f,12f,17.1f) }
                "refresh" -> { c.drawArc(4f,4f,20f,20f,35f,290f,false,p); path(20f,4f,20f,10f,14f,10f) }
                "check-circle" -> { c.drawCircle(12f,12f,9f,p); path(8f,12.5f,11f,15.5f,16f,9f) }
                "alert" -> { path(12f,3f,22f,20f,2f,20f,12f,3f); line(12f,9f,12f,14f); line(12f,17f,12f,17.1f) }
                "edit" -> { path(4f,20f,4f,16f,16f,4f,20f,8f,8f,20f,4f,20f); line(13f,7f,17f,11f) }
                "send" -> { path(3f,11f,21f,3f,13f,21f,11f,13f,3f,11f); line(11f,13f,21f,3f) }
                "calendar-check" -> { c.drawRoundRect(4f,5f,20f,21f,2f,2f,p); line(4f,10f,20f,10f); line(8f,3f,8f,7f); line(16f,3f,16f,7f); path(8.5f,15.5f,11f,18f,15.5f,13f) }
                "progress" -> { line(5f,20f,5f,12f); line(12f,20f,12f,5f); line(19f,20f,19f,9f) }
                "bank" -> { path(3f,9f,12f,4f,21f,9f,3f,9f); line(6f,12f,6f,18f); line(12f,12f,12f,18f); line(18f,12f,18f,18f); line(3f,21f,21f,21f) }
                "trash" -> { line(4f,7f,20f,7f); path(9f,7f,9f,4f,15f,4f,15f,7f); path(6f,7f,7f,21f,17f,21f,18f,7f); line(10f,11f,10f,17f); line(14f,11f,14f,17f) }
                "upload" -> { path(4f,15f,4f,20f,20f,20f,20f,15f); line(12f,15f,12f,4f); path(7.5f,8.5f,12f,4f,16.5f,8.5f) }
                "download" -> { path(4f,15f,4f,20f,20f,20f,20f,15f); line(12f,4f,12f,15f); path(7.5f,10.5f,12f,15f,16.5f,10.5f) }
                "sliders" -> { line(4f,8f,13f,8f); line(19f,8f,20f,8f); c.drawCircle(16f,8f,3f,p); line(4f,16f,5f,16f); line(11f,16f,20f,16f); c.drawCircle(8f,16f,3f,p) }
                "close" -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
                else -> c.drawCircle(12f,12f,8f,p)
            }
            c.restore()
        }
    }
}

/** Finger x inside the capsule to a tab index; positions past either edge clamp to the edge tab. */
internal fun navIndex(x: Float, width: Int, count: Int): Int =
    if (width <= 0 || count <= 0) 0 else (x * count / width).toInt().coerceIn(0, count - 1)
