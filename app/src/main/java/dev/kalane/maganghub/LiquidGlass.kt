package dev.kalane.maganghub

import android.annotation.TargetApi
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/**
 * "Kaca monokrom" dock: blurs what scrolls beneath it (Android 12+), then a neutral tint, a bright top-left rim
 * and a soft top sheen. Older Android or software rendering gets a denser tint without blur.
 * [source] must be a sibling, never an ancestor, or drawing it here would recurse.
 */
internal class LiquidGlass(context: Context, private val source: View) : FrameLayout(context) {
    private val radius = NativeUi.dp(context, 30).toFloat()
    private val blur = NativeUi.dp(context, 24).toFloat()
    private val layer: BlurLayer? = if (Build.VERSION.SDK_INT >= 31) BlurLayer() else null
    private val rect = RectF()
    private val tint = Paint()
    private val sheen = Paint()
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = NativeUi.dp(context, 1).coerceAtLeast(1).toFloat() }
    private val from = IntArray(2)
    private val to = IntArray(2)
    private val refresh = ViewTreeObserver.OnScrollChangedListener { invalidate() }
    private val relayout = ViewTreeObserver.OnGlobalLayoutListener { invalidate() }
    /** True when the frame behind is really blurred; tests read it. */
    val blurring: Boolean get() = layer != null && isHardwareAccelerated

    init {
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        clipToOutline = true
        elevation = NativeUi.dp(context, if (AppTheme.dark) 0 else 6).toFloat()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(refresh)
        viewTreeObserver.addOnGlobalLayoutListener(relayout)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnScrollChangedListener(refresh)
        viewTreeObserver.removeOnGlobalLayoutListener(relayout)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val half = rim.strokeWidth / 2
        rect.set(half, half, w - half, h - half)
        rim.shader = LinearGradient(0f, 0f, w * .7f, h.toFloat(), GlassTint.rim(AppTheme.dark), 0, Shader.TileMode.CLAMP)
        sheen.shader = LinearGradient(0f, 0f, 0f, h * .55f, GlassTint.sheen(AppTheme.dark), 0, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated && width > 0 && height > 0) layer?.draw(canvas)
        tint.color = GlassTint.tint(AppTheme.dark, blurring)
        canvas.drawPaint(tint)
        canvas.drawPaint(sheen)
        canvas.drawRoundRect(rect, radius, radius, rim)
    }

    @TargetApi(31)
    private inner class BlurLayer {
        private val node = RenderNode("liquid-glass")
        fun draw(canvas: Canvas) {
            node.setPosition(0, 0, width, height)
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
            val recording = node.beginRecording(width, height)
            recording.drawColor(NativeUi.PAGE)
            source.getLocationInWindow(from); getLocationInWindow(to)
            // A ScrollView's own scroll is applied by its parent when drawn, so undo it here.
            recording.translate((from[0] - to[0] - source.scrollX).toFloat(), (from[1] - to[1] - source.scrollY).toFloat())
            source.draw(recording)
            node.endRecording()
            canvas.drawRenderNode(node)
        }
    }
}

/** Pure colour rules for the glass, kept Android-free so the contrast check runs on the JVM. */
internal object GlassTint {
    /** 78% neutral tint over a blur, 92% when nothing is blurred. */
    fun tint(dark: Boolean, blurred: Boolean): Int = ((if (blurred) 0xC7 else 0xEB) shl 24) or (if (dark) 0x141414 else 0xF5F5F5)
    fun rim(dark: Boolean): Int = if (dark) 0x66FFFFFF else 0xFFFFFFFF.toInt()
    fun sheen(dark: Boolean): Int = if (dark) 0x14FFFFFF else 0x66FFFFFF
    /** Selected tab pill: solid, so its label contrast never depends on what is behind the glass. */
    fun pill(dark: Boolean): Int = if (dark) 0xFF3A3A3C.toInt() else 0xFFFFFFFF.toInt()

    /** Source-over blend of [top] (with alpha) onto an opaque [bottom]. */
    fun over(top: Int, bottom: Int): Int {
        val a = (top ushr 24) / 255.0
        fun ch(shift: Int) = (((top shr shift) and 0xFF) * a + ((bottom shr shift) and 0xFF) * (1 - a)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int): Double {
            fun ch(shift: Int): Double { val v = ((c shr shift) and 0xFF) / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
        }
        val (hi, lo) = lum(a).let { x -> lum(b).let { y -> maxOf(x, y) to minOf(x, y) } }
        return (hi + 0.05) / (lo + 0.05)
    }
}
