package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Offline native participant manual; packaged public images/PDF, never a web or authenticated API fallback. */
class ParticipantGuideActivity : ParticipantScreenActivity() {
    override val screenTitle = "Panduan Peserta"
    private lateinit var guide: ParticipantGuide
    private lateinit var content: LinearLayout
    private var query = ""
    private var topic = "pengantar"
    private var mode = "topic"
    private var pdfDialog: AlertDialog? = null
    private var pdfRenderer: PdfRenderer? = null
    private var pdfDescriptor: ParcelFileDescriptor? = null
    private var pdfBitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString("guide.query") ?: ""
        topic = savedInstanceState?.getString("guide.topic") ?: "pengantar"
        mode = savedInstanceState?.getString("guide.mode") ?: "topic"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("guide.query", query); outState.putString("guide.topic", topic); outState.putString("guide.mode", mode)
        super.onSaveInstanceState(outState)
    }

    override fun reload() {
        heading()
        try {
            if (!::guide.isInitialized) guide = ParticipantGuide(assets.open("participant-guide.json").bufferedReader().use { it.readText() })
            message("Peserta · Versi ${guide.version} · Sumber: panduan resmi Monev. Teks, gambar, dan PDF tersedia tanpa koneksi.")
            val search = EditText(this).apply {
                hint = "Cari judul atau isi panduan"; contentDescription = hint; isSingleLine = true
                setText(query)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s?.toString().orEmpty(); mode = if (query.isBlank()) "topic" else "results"
                        if (::content.isInitialized) renderContent()
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }
            body.addView(search, LinearLayout.LayoutParams(-1, dp(56)))
            body.addView(NativeUi.button(this, "Daftar topik", false) {
                AlertDialog.Builder(this).setTitle("Daftar topik").setItems(guide.topics.map { label(it) }.toTypedArray()) { _, index ->
                    openTopic(guide.topics[index].id)
                }.setNegativeButton("Tutup", null).show()
            })
            body.addView(NativeUi.button(this, "Lihat panduan lengkap", false) { mode = "all"; hideKeyboard(); renderContent() })
            body.addView(NativeUi.button(this, "Unduh PDF", false) { showPdf() })
            content = NativeUi.column(this)
            body.addView(content)
            renderContent()
        } catch (_: Exception) {
            message("Panduan belum dapat dibuka. Berkas panduan tidak tersedia atau rusak.")
            body.addView(NativeUi.button(this, "Coba lagi", false) { reload() })
        }
    }

    private fun label(value: ParticipantGuide.Topic): String = if (value.group.isBlank()) value.title else "${value.group}: ${value.title}"
    private fun hideKeyboard() { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(body.windowToken, 0) }
    private fun openTopic(id: String) { topic = id; mode = "topic"; hideKeyboard(); renderContent(); scrollTop() }
    private fun scrollTop() { (body.parent as? ScrollView)?.post { (body.parent as? ScrollView)?.smoothScrollTo(0, 0) } }

    private fun renderContent() {
        content.removeAllViews()
        if (query.isNotBlank() && mode != "results") {
            content.addView(NativeUi.button(this, "Kembali ke hasil pencarian", false) { mode = "results"; renderContent(); scrollTop() })
        }
        when (mode) {
            "results" -> {
                val hits = guide.search(query)
                content.addView(NativeUi.text(this, "${hits.size} hasil pencarian", 18, bold = true))
                if (hits.isEmpty()) content.addView(NativeUi.text(this, "Tidak ada topik yang cocok. Coba kata kunci lain."))
                for (hit in hits) {
                    val card = NativeUi.card(this)
                    card.addView(NativeUi.text(this, label(hit.topic), 18, bold = true).apply { text = highlighted(label(hit.topic)) })
                    card.addView(NativeUi.text(this, hit.excerpt).apply { text = highlighted(hit.excerpt) })
                    card.addView(NativeUi.button(this, "Buka topik: ${hit.topic.title}", false) { openTopic(hit.topic.id) })
                    content.addView(card); content.addView(NativeUi.space(this, 12))
                }
            }
            "all" -> {
                content.addView(NativeUi.text(this, "Panduan lengkap", 22, bold = true))
                guide.topics.forEach { renderDocument(it.content) }
            }
            else -> {
                val index = guide.topics.indexOfFirst { it.id == topic }.coerceAtLeast(0)
                val current = guide.topics[index]
                content.addView(NativeUi.text(this, "Topik ${index + 1} dari ${guide.topics.size} · ${label(current)}", 16, NativeUi.MUTED))
                renderDocument(current.content)
                content.addView(NativeUi.button(this, "Sebelumnya", false) { openTopic(guide.topics[index - 1].id) }.apply { isEnabled = index > 0 })
                content.addView(NativeUi.button(this, "Berikutnya", false) { openTopic(guide.topics[index + 1].id) }.apply { isEnabled = index < guide.topics.lastIndex })
            }
        }
    }

    private fun highlighted(value: String): CharSequence = SpannableStringBuilder(value).apply {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }
        if (words.isNotEmpty()) Regex(words.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE).findAll(value).forEach {
            setSpan(BackgroundColorSpan(Color.rgb(255, 231, 141)), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.ForegroundColorSpan(Color.BLACK), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun inline(value: String): CharSequence {
        val result = SpannableStringBuilder()
        val bold = Regex("\\*\\*(.+?)\\*\\*")
        var end = 0
        bold.findAll(value).forEach {
            result.append(value.substring(end, it.range.first))
            val start = result.length; result.append(it.groupValues[1])
            result.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            end = it.range.last + 1
        }
        result.append(value.substring(end))
        val highlighted = highlighted(result.toString()) as Spanned
        highlighted.getSpans(0, highlighted.length, BackgroundColorSpan::class.java).forEach {
            result.setSpan(it, highlighted.getSpanStart(it), highlighted.getSpanEnd(it), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return result
    }

    private fun renderDocument(markdown: String) {
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isEmpty()) return
            content.addView(NativeUi.text(this, "").apply { text = inline(paragraph.joinToString(" ")); setTextIsSelectable(true) })
            content.addView(NativeUi.space(this, 12)); paragraph.clear()
        }
        for (line in markdown.lines()) {
            val image = Regex("^!\\[([^]]*)]\\(([^)]+)\\)$").matchEntire(line.trim())
            val heading = Regex("^(#{1,3})\\s+(.+)$").matchEntire(line)
            when {
                line.isBlank() -> flush()
                image != null -> {
                    flush()
                    val alt = image.groupValues[1]; val path = image.groupValues[2]
                    val bytes = guide.imageBytes(path)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 2 })
                    val thumbnail = ImageView(this).apply {
                        setImageBitmap(bitmap); adjustViewBounds = true; maxHeight = dp(280); scaleType = ImageView.ScaleType.FIT_CENTER
                        contentDescription = "$alt. Pilih untuk memperbesar."; isFocusable = true
                        setOnClickListener { showImage(alt, path) }
                    }
                    content.addView(thumbnail, LinearLayout.LayoutParams(-1, -2))
                    content.addView(NativeUi.button(this, "Perbesar gambar: $alt", false) { showImage(alt, path) })
                    content.addView(NativeUi.space(this, 12))
                }
                heading != null -> {
                    flush()
                    content.addView(NativeUi.text(this, heading.groupValues[2], if (heading.groupValues[1] == "#") 24 else 20, bold = true).apply {
                        text = highlighted(heading.groupValues[2]); androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                    })
                    content.addView(NativeUi.space(this, 12))
                }
                Regex("^\\s*(?:\\d+\\.|[-*])\\s+").containsMatchIn(line) -> { flush(); paragraph += line; flush() }
                else -> paragraph += line
            }
        }
        flush()
    }

    private fun showImage(alt: String, path: String) {
        try {
            val bytes = guide.imageBytes(path)
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            val layout = NativeUi.column(this)
            var scale = 1f
            val image = ImageView(this).apply { setImageBitmap(bitmap); contentDescription = alt; adjustViewBounds = true }
            val width = resources.displayMetrics.widthPixels - dp(64)
            fun resize(factor: Float) {
                scale = factor.coerceIn(1f, 5f)
                image.layoutParams = android.widget.FrameLayout.LayoutParams((width * scale).toInt(), (width * scale * bitmap.height / bitmap.width).toInt())
            }
            val vertical = ScrollView(this).apply { addView(image) }
            layout.addView(HorizontalScrollView(this).apply { addView(vertical) }, LinearLayout.LayoutParams(-1, dp(320)))
            resize(1f)
            val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean { resize(scale * detector.scaleFactor); return true }
            })
            image.setOnTouchListener { _, event -> detector.onTouchEvent(event); event.pointerCount > 1 }
            layout.addView(NativeUi.button(this, "Perbesar", false) { resize(scale * 1.5f) })
            layout.addView(NativeUi.button(this, "Perkecil", false) { resize(scale / 1.5f) })
            AlertDialog.Builder(this).setTitle(alt).setView(layout).setPositiveButton("Tutup", null).create().apply {
                setOnDismissListener { image.setImageDrawable(null); bitmap.recycle() }; show()
            }
        } catch (_: Exception) { Toast.makeText(this, "Gambar panduan tidak dapat dibuka.", Toast.LENGTH_LONG).show() }
    }

    private fun showPdf() {
        try {
            val file = File(cacheDir, "panduan-peserta.pdf").apply { writeBytes(guide.pdfBytes()) }
            pdfDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pdfRenderer = PdfRenderer(pdfDescriptor!!)
            val renderer = pdfRenderer!!
            var page = 0
            val layout = NativeUi.column(this)
            val label = NativeUi.text(this, "", 16).apply { gravity = Gravity.CENTER }
            val image = ImageView(this).apply { contentDescription = "Halaman PDF Panduan Peserta"; adjustViewBounds = true }
            val previous = NativeUi.button(this, "Halaman sebelumnya", false) { page--; renderPdfPage(page, image, label) }
            val next = NativeUi.button(this, "Halaman berikutnya", false) { page++; renderPdfPage(page, image, label) }
            fun update() { previous.isEnabled = page > 0; next.isEnabled = page < renderer.pageCount - 1 }
            previous.setOnClickListener { page--; renderPdfPage(page, image, label); update() }
            next.setOnClickListener { page++; renderPdfPage(page, image, label); update() }
            layout.addView(label)
            layout.addView(ScrollView(this).apply { addView(image) }, LinearLayout.LayoutParams(-1, dp(320)))
            layout.addView(previous); layout.addView(next)
            layout.addView(NativeUi.button(this, "Simpan PDF", false) {
                try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/pdf"; putExtra(Intent.EXTRA_TITLE, "panduan-peserta.pdf")
                }, 410) } catch (_: Exception) { Toast.makeText(this, "Pemilih berkas tidak tersedia.", Toast.LENGTH_LONG).show() }
            })
            renderPdfPage(page, image, label); update()
            pdfDialog = AlertDialog.Builder(this).setTitle("PDF resmi Peserta").setView(layout).setPositiveButton("Tutup", null).create().apply {
                setOnDismissListener { image.setImageDrawable(null); closePdf() }; show()
            }
        } catch (_: Exception) { closePdf(); Toast.makeText(this, "PDF panduan tidak dapat dibuka.", Toast.LENGTH_LONG).show() }
    }

    private fun renderPdfPage(index: Int, image: ImageView, label: TextView) {
        val renderer = pdfRenderer ?: return
        renderer.openPage(index).use { page ->
            val width = resources.displayMetrics.widthPixels.coerceAtMost(1440)
            val bitmap = Bitmap.createBitmap(width, (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE); page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            image.setImageBitmap(bitmap); pdfBitmap?.recycle(); pdfBitmap = bitmap
        }
        label.text = "Halaman ${index + 1} dari ${renderer.pageCount}"
    }

    @Deprecated("Android activity result callback retained for API 26 support")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 410 || resultCode != RESULT_OK) return
        try {
            val uri = data?.data ?: error("Berkas belum dipilih")
            require(uri.scheme == "content")
            requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(guide.pdfBytes()) }
            Toast.makeText(this, "PDF panduan disimpan.", Toast.LENGTH_LONG).show()
        } catch (_: Exception) { Toast.makeText(this, "PDF belum dapat disimpan. Coba pilih berkas lain.", Toast.LENGTH_LONG).show() }
    }

    private fun closePdf() { pdfRenderer?.close(); pdfRenderer = null; pdfDescriptor?.close(); pdfDescriptor = null; pdfBitmap?.recycle(); pdfBitmap = null }
    override fun onDestroy() { pdfDialog?.dismiss(); closePdf(); super.onDestroy() }
}
