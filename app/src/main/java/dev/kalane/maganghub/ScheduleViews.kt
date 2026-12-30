package dev.kalane.maganghub

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Building blocks of the automatic sending screen: flat surfaces, hairline lists and small corners in both app styles,
 * with the shared colours and icons and a 4/8dp rhythm.
 */
internal object ScheduleViews {
    private val indonesian = Locale.forLanguageTag("id-ID")
    private val month = DateTimeFormatter.ofPattern("MMM", indonesian)
    val link: Int get() = if (NativeUi.mono) NativeUi.color("#0759D8", "#8AB8FF") else NativeUi.BLUE

    private fun dp(context: Context, value: Int) = NativeUi.dp(context, value)

    /** Little width for the text size: side decorations and extra columns make room for words. */
    fun compact(context: Context): Boolean = context.resources.configuration.let { it.screenWidthDp / it.fontScale < 240 }

    fun card(context: Context, padding: Int = 16): LinearLayout = NativeUi.column(context).apply {
        setPadding(dp(context, padding), dp(context, padding), dp(context, padding), dp(context, padding))
        background = NativeUi.background(NativeUi.SURFACE, NativeUi.CARD_RADIUS, context, if (NativeUi.mono) null else NativeUi.BORDER)
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }

    /** Card for [rows]; the rows bring their own padding so a press fills the full width. */
    fun list(context: Context): LinearLayout = card(context, 0).apply { clipToOutline = true }

    fun textButton(context: Context, label: String, color: Int, run: () -> Unit): Button = NativeUi.button(context, label, false, run).apply {
        textSize = 15f
        setTextColor(color)
        background = null
        minWidth = dp(context, 48); minimumWidth = dp(context, 48)
        minHeight = dp(context, 48); minimumHeight = dp(context, 48)
        setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
        NativeUi.interactive(this, NativeUi.CONTROL_RADIUS)
        layoutParams = LinearLayout.LayoutParams(-2, -2)
    }

    /** Short state in its own words and colour. */
    fun tag(context: Context, state: DatedState): View {
        val (fg, bg) = NativeUi.tone(state.tone)
        return NativeUi.text(context, state.label, 13, if (state.tone == "info") link else fg, true).apply {
            background = NativeUi.background(bg, NativeUi.TAG_RADIUS, context)
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
        }
    }

    /** Calendar leaf with day and month; grows with the font instead of clipping. */
    fun dateTile(context: Context, date: LocalDate): View = NativeUi.column(context).apply {
        gravity = Gravity.CENTER
        minimumWidth = dp(context, 44)
        addView(NativeUi.text(context, date.dayOfMonth.toString(), 20, NativeUi.INK, true).apply { gravity = Gravity.CENTER })
        addView(NativeUi.text(context, date.format(month), 13, NativeUi.MUTED).apply { gravity = Gravity.CENTER })
        layoutParams = LinearLayout.LayoutParams(-2, -2)
    }

    fun glyph(context: Context, icon: String, color: Int = NativeUi.MUTED): View = NativeUi.icon(context, icon, color, 22)

    /**
     * One tappable line of a [list]: optional lead, title, detail and state, then a value, a chevron or a selection mark.
     * [selected] turns the line into a choice.
     */
    fun row(context: Context, lead: View?, title: String, detail: String = "", state: DatedState? = null, trail: String = "",
        color: Int = NativeUi.INK, selected: Boolean? = null, action: () -> Unit): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(context, 56)
        setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
        if (lead != null && !compact(context)) addView(lead, LinearLayout.LayoutParams(lead.layoutParams.width, lead.layoutParams.height).apply { rightMargin = dp(context, 14) })
        addView(NativeUi.column(context).apply {
            addView(NativeUi.text(context, title, 16, color, state != null || selected == true))
            if (detail.isNotEmpty()) addView(NativeUi.text(context, detail, 14, NativeUi.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
            state?.let { addView(tag(context, it), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(context, 8) }) }
            if (trail.isNotEmpty() && compact(context)) addView(NativeUi.text(context, trail, 16, link, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        fun end(view: View, size: Int) = addView(view, LinearLayout.LayoutParams(size, size).apply { leftMargin = dp(context, 12) })
        when {
            selected == true -> end(NativeUi.icon(context, "check-circle", link), dp(context, 24))
            selected == false -> end(NativeUi.icon(context, "circle", NativeUi.CONTROL_BORDER), dp(context, 24))
            trail.isNotEmpty() -> if (!compact(context)) end(NativeUi.text(context, trail, 16, link, true), -2)
            color == NativeUi.INK -> end(NativeUi.icon(context, "chevron", NativeUi.MUTED), dp(context, 18))
        }
        contentDescription = listOf(title, detail, state?.label.orEmpty(), trail).filter { it.isNotEmpty() }.joinToString(". ")
        isSelected = selected == true
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        NativeUi.interactive(this, 0, (if (selected == null) Button::class.java else android.widget.RadioButton::class.java).name)
        // Full-width lines keep their place while pressed.
        stateListAnimator = null
        setOnClickListener { if (isEnabled) action() }
    }

    /** Fills a [list] with [rows], separated by hairlines. */
    fun rows(parent: LinearLayout, rows: List<View>) {
        val context = parent.context
        parent.removeAllViews()
        rows.forEachIndexed { index, row ->
            if (index > 0) parent.addView(View(context).apply { setBackgroundColor(NativeUi.BORDER) },
                LinearLayout.LayoutParams(-1, dp(context, 1).coerceAtLeast(1)).apply { leftMargin = dp(context, 16); rightMargin = dp(context, 16) })
            parent.addView(row)
        }
    }

    fun hint(context: Context, value: String): View = NativeUi.text(context, value, 15, NativeUi.MUTED).apply {
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }

    /** Section title with an optional text action at its end, or below it when large text needs the width. */
    fun section(context: Context, title: String, action: String = "", tag: String = "", run: () -> Unit = {}): LinearLayout = LinearLayout(context).apply {
        val narrow = compact(context)
        orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (narrow) Gravity.START else Gravity.CENTER_VERTICAL
        minimumHeight = dp(context, 48)
        addView(NativeUi.text(context, title, 18, NativeUi.INK, true), if (narrow) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
        if (action.isNotEmpty()) addView(textButton(context, action, link, run).apply { this.tag = tag })
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 16) }
    }

    /** Tinted note with an icon; tappable when [action] is given. */
    fun banner(context: Context, tone: String, icon: String, title: String, detail: String, action: (() -> Unit)? = null): LinearLayout = LinearLayout(context).apply {
        val (fg, bg) = NativeUi.tone(tone)
        val color = when (tone) { "info" -> link; "neutral" -> NativeUi.INK; else -> fg }
        background = NativeUi.background(if (tone == "neutral") NativeUi.BLUE_TINT else bg, NativeUi.CARD_RADIUS, context)
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        if (!compact(context)) addView(NativeUi.icon(context, icon, color), LinearLayout.LayoutParams(dp(context, 22), dp(context, 22)).apply { rightMargin = dp(context, 12) })
        addView(NativeUi.column(context).apply {
            addView(NativeUi.text(context, title, 15, color, true))
            if (detail.isNotEmpty()) addView(NativeUi.text(context, detail, 14, NativeUi.INK), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 12) }
        if (action != null) {
            gravity = Gravity.CENTER_VERTICAL
            addView(NativeUi.icon(context, "chevron", color), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply { leftMargin = dp(context, 10) })
            contentDescription = listOf(title, detail).filter { it.isNotEmpty() }.joinToString(". ")
            NativeUi.interactive(this, NativeUi.CARD_RADIUS)
            setOnClickListener { action() }
        }
    }

    /** Result of the last action, tinted by its meaning. */
    fun message(context: Context, tone: String): GradientDrawable = NativeUi.background(if (tone == "neutral") NativeUi.BLUE_TINT else NativeUi.tone(tone).second, NativeUi.CONTROL_RADIUS, context)

    /** What today needs: state, report, time, and the one action that moves it on. */
    fun today(context: Context, label: String, state: DatedState?, title: String, time: String, note: String): LinearLayout = card(context).apply {
        addView(NativeUi.text(context, label, 14, NativeUi.MUTED))
        addView(NativeUi.text(context, title, if (compact(context)) 18 else 20, NativeUi.INK, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 6) })
        state?.let { addView(tag(context, it), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(context, 10) }) }
        if (time.isNotEmpty()) addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (!compact(context)) addView(NativeUi.icon(context, "clock", NativeUi.MUTED), LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply { rightMargin = dp(context, 8) })
            addView(NativeUi.text(context, time, 15, NativeUi.INK), LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 12) })
        if (note.isNotEmpty()) addView(NativeUi.text(context, note, 14, NativeUi.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 8) })
    }

    /** Selectable day or time; selection shows as fill, weight and spoken state. */
    fun cell(context: Context, top: String, main: String, selected: Boolean, enabled: Boolean, spoken: String, action: () -> Unit): LinearLayout = NativeUi.column(context).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(context, if (top.isEmpty()) 48 else 60)
        setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8))
        background = NativeUi.background(if (selected) NativeUi.BRAND else NativeUi.SURFACE, NativeUi.CONTROL_RADIUS, context, if (selected) null else NativeUi.CONTROL_BORDER)
        if (top.isNotEmpty()) addView(NativeUi.text(context, top, 12, if (selected) NativeUi.ON_BLUE else NativeUi.MUTED).apply { gravity = Gravity.CENTER })
        addView(NativeUi.text(context, main, if (top.isEmpty()) 15 else 17, if (selected) NativeUi.ON_BLUE else NativeUi.INK, true).apply { gravity = Gravity.CENTER })
        contentDescription = spoken
        tag = spoken
        isSelected = selected
        isEnabled = enabled
        alpha = if (enabled) 1f else .4f
        NativeUi.interactive(this, NativeUi.CONTROL_RADIUS, android.widget.RadioButton::class.java.name)
        setOnClickListener { if (isEnabled) action() }
    }

    /** Four equal columns, or two when large text needs the width. */
    fun grid(parent: LinearLayout, cells: List<View>) {
        val context = parent.context
        val columns = if (context.resources.configuration.let { it.screenWidthDp / it.fontScale < 300 }) 2 else 4
        parent.removeAllViews()
        cells.chunked(columns).forEachIndexed { index, chunk ->
            parent.addView(LinearLayout(context).apply {
                chunk.forEachIndexed { column, cell -> addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { if (column > 0) leftMargin = dp(context, 8) }) }
                repeat(columns - chunk.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(context, 8) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (index > 0) topMargin = dp(context, 8) })
        }
    }
}
