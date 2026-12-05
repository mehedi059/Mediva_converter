package com.mehedi.mediva

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min

/** Basic offline DOCX -> PDF: text (bold/italic/underline/size/alignment), headings, bullets, tables, images. */
object Docx {

    private class Run(val text: String, val bold: Boolean, val italic: Boolean, val under: Boolean, val size: Float)
    private class Para(
        val runs: MutableList<Run> = mutableListOf(), var align: Int = 0,
        var bullet: Boolean = false, var head: Int = 0, val imgs: MutableList<ByteArray> = mutableListOf()
    )
    private class Table(val rows: MutableList<MutableList<MutableList<Para>>> = mutableListOf())

    private class Pager(val doc: PdfDocument) {
        val w = 595; val h = 842; val m = 56f
        var n = 0
        lateinit var page: PdfDocument.Page
        lateinit var c: Canvas
        var y = m
        fun newPage() {
            if (n > 0) doc.finishPage(page)
            n++
            page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create())
            c = page.canvas
            y = m
        }
        fun bottom() = h - m
        fun finish() { if (n > 0) doc.finishPage(page) }
    }

    suspend fun convert(ctx: Context, p: Picked, prog: (Float) -> Unit): List<Out> = withContext(Dispatchers.Default) {
        val files = HashMap<String, ByteArray>()
        ctx.contentResolver.openInputStream(p.uri)!!.use { ins ->
            ZipInputStream(ins).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    val n = e.name
                    if (n == "word/document.xml" || n == "word/_rels/document.xml.rels" || n.startsWith("word/media/")) files[n] = z.readBytes()
                    e = z.nextEntry
                }
            }
        }
        val docXml = files["word/document.xml"] ?: error(tr("This is not a valid DOCX file.", "এটা সঠিক DOCX ফাইল নয়।"))
        prog(0.1f)
        val rels = HashMap<String, String>()
        files["word/_rels/document.xml.rels"]?.let { b ->
            val xp = Xml.newPullParser(); xp.setInput(ByteArrayInputStream(b), "UTF-8")
            var ev = xp.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && xp.name == "Relationship") {
                    val id = xp.getAttributeValue(null, "Id"); val t = xp.getAttributeValue(null, "Target")
                    if (id != null && t != null) rels[id] = "word/" + t.removePrefix("/word/")
                }
                ev = xp.next()
            }
        }
        val blocks = parse(docXml, rels, files)
        prog(0.4f)

        val doc = PdfDocument()
        val pg = Pager(doc)
        pg.newPage()
        val contentW = pg.w - 2 * pg.m
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        val border = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.6f; color = Color.GRAY }

        blocks.forEachIndexed { idx, b ->
            when (b) {
                is Para -> {
                    val sb = spannable(b)
                    if (sb.isEmpty()) {
                        pg.y += 8f
                        if (pg.y > pg.bottom()) pg.newPage()
                    } else {
                        val layout = layoutOf(sb, paint, contentW.toInt(), b.align)
                        drawLayout(pg, layout, pg.m)
                        pg.y += 5f
                    }
                    for (img in b.imgs) drawImage(pg, img, contentW)
                }
                is Table -> {
                    val ncol = max(1, b.rows.maxOfOrNull { it.size } ?: 1)
                    val colW = contentW / ncol
                    for (row in b.rows) {
                        val layouts = row.map { cellParas ->
                            val sb = SpannableStringBuilder()
                            cellParas.forEach { sb.append(spannable(it)); sb.append("\n") }
                            layoutOf(sb, paint, max(20, (colW - 8).toInt()), 0)
                        }
                        val h = min(700f, (layouts.maxOfOrNull { it.height } ?: 12) + 8f)
                        if (pg.y + h > pg.bottom() && pg.y > pg.m) pg.newPage()
                        val top = pg.y
                        layouts.forEachIndexed { i, l ->
                            val x = pg.m + i * colW
                            pg.c.drawRect(x, top, x + colW, top + h, border)
                            pg.c.save()
                            pg.c.translate(x + 4, top + 4)
                            pg.c.clipRect(0f, 0f, colW - 8, h - 8)
                            l.draw(pg.c)
                            pg.c.restore()
                        }
                        pg.y += h
                    }
                    pg.y += 8f
                }
            }
            prog(0.4f + 0.55f * (idx + 1) / blocks.size)
        }
        pg.finish()
        val f = File(File(ctx.cacheDir, "work").apply { mkdirs() }, "t${System.nanoTime()}.pdf")
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
        prog(1f)
        listOf(Engine.save(ctx, f, p.name.substringBeforeLast('.') + ".pdf", "application/pdf", Cat.DOC))
    }

    private fun spannable(p: Para): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        if (p.bullet) sb.append("•  ")
        val headScale = when (p.head) { 1 -> 1.8f; 2 -> 1.5f; 3 -> 1.25f; else -> 1f }
        for (r in p.runs) {
            val s = sb.length
            sb.append(r.text)
            val e = sb.length
            if (e == s) continue
            val bold = r.bold || p.head > 0
            val style = when { bold && r.italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; r.italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
            if (style != Typeface.NORMAL) sb.setSpan(StyleSpan(style), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (r.under) sb.setSpan(UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val size = if (r.size > 0) r.size else 11f * headScale
            if (size != 11f) sb.setSpan(RelativeSizeSpan(size / 11f), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun layoutOf(sb: CharSequence, paint: TextPaint, width: Int, align: Int): StaticLayout {
        val a = when (align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
        val b = StaticLayout.Builder.obtain(sb, 0, sb.length, paint, width)
            .setAlignment(a).setLineSpacing(1.5f, 1f).setIncludePad(false)
        if (align == 3 && Build.VERSION.SDK_INT >= 26) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        return b.build()
    }

    private fun drawLayout(pg: Pager, layout: StaticLayout, x: Float) {
        var line = 0
        while (line < layout.lineCount) {
            val avail = pg.bottom() - pg.y
            var end = line
            while (end + 1 < layout.lineCount && layout.getLineBottom(end + 1) - layout.getLineTop(line) <= avail) end++
            if (layout.getLineBottom(end) - layout.getLineTop(line) > avail && pg.y > pg.m) { pg.newPage(); continue }
            val top = layout.getLineTop(line)
            val bot = layout.getLineBottom(end)
            pg.c.save()
            pg.c.translate(x, pg.y - top)
            pg.c.clipRect(0f, top.toFloat(), layout.width.toFloat(), bot.toFloat())
            layout.draw(pg.c)
            pg.c.restore()
            pg.y += (bot - top)
            line = end + 1
            if (line < layout.lineCount) pg.newPage()
        }
    }

    private fun drawImage(pg: Pager, bytes: ByteArray, contentW: Float) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return
        var sample = 1
        while (max(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
        val bmp: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        val sc = min(contentW / bmp.width, 420f / bmp.height).coerceAtMost(1.5f)
        val w = bmp.width * sc
        val h = bmp.height * sc
        if (pg.y + h > pg.bottom() && pg.y > pg.m) pg.newPage()
        pg.c.drawBitmap(bmp, null, RectF(pg.m, pg.y, pg.m + w, pg.y + h), Paint(Paint.FILTER_BITMAP_FLAG))
        pg.y += h + 6f
        bmp.recycle()
    }

    private fun on(xp: XmlPullParser): Boolean {
        val v = xp.getAttributeValue(null, "w:val")
        return v == null || (v != "0" && v != "false")
    }

    private fun parse(xml: ByteArray, rels: Map<String, String>, media: Map<String, ByteArray>): List<Any> {
        val xp = Xml.newPullParser(); xp.setInput(ByteArrayInputStream(xml), "UTF-8")
        val blocks = mutableListOf<Any>()
        var depth = 0
        var table: Table? = null
        var row: MutableList<MutableList<Para>>? = null
        var cell: MutableList<Para>? = null
        var para: Para? = null
        var inPPr = false; var inRun = false
        var bold = false; var italic = false; var under = false; var sz = 0f
        val rt = StringBuilder()
        var ev = xp.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (xp.name) {
                    "w:tbl" -> { depth++; if (depth == 1) table = Table() }
                    "w:tr" -> if (depth == 1) { row = mutableListOf(); table!!.rows.add(row!!) }
                    "w:tc" -> if (depth == 1) { cell = mutableListOf(); row!!.add(cell!!) }
                    "w:p" -> para = Para()
                    "w:pPr" -> inPPr = true
                    "w:jc" -> if (inPPr) para?.align = when (xp.getAttributeValue(null, "w:val")) { "center" -> 1; "right", "end" -> 2; "both" -> 3; else -> 0 }
                    "w:pStyle" -> if (inPPr) {
                        val s = (xp.getAttributeValue(null, "w:val") ?: "").lowercase()
                        para?.head = when { s.startsWith("heading1") || s == "title" -> 1; s.startsWith("heading2") -> 2; s.startsWith("heading3") -> 3; else -> 0 }
                    }
                    "w:numPr" -> if (inPPr) para?.bullet = true
                    "w:r" -> { inRun = true; bold = false; italic = false; under = false; sz = 0f; rt.setLength(0) }
                    "w:b" -> if (!inPPr && inRun) bold = on(xp)
                    "w:i" -> if (!inPPr && inRun) italic = on(xp)
                    "w:u" -> if (!inPPr && inRun) under = xp.getAttributeValue(null, "w:val") != "none"
                    "w:sz" -> if (!inPPr && inRun) sz = (xp.getAttributeValue(null, "w:val")?.toFloatOrNull() ?: 0f) / 2f
                    "w:t" -> rt.append(xp.nextText())
                    "w:tab" -> if (inRun) rt.append("    ")
                    "w:br", "w:cr" -> if (inRun) rt.append("\n")
                    "a:blip" -> {
                        val id = xp.getAttributeValue(null, "r:embed")
                        val bytes = rels[id]?.let { media[it] }
                        if (bytes != null) para?.imgs?.add(bytes)
                    }
                }
            } else if (ev == XmlPullParser.END_TAG) {
                when (xp.name) {
                    "w:pPr" -> inPPr = false
                    "w:r" -> { if (rt.isNotEmpty()) para?.runs?.add(Run(rt.toString(), bold, italic, under, sz)); inRun = false; rt.setLength(0) }
                    "w:p" -> {
                        val pp = para
                        if (pp != null) { if (depth >= 1) cell?.add(pp) else blocks.add(pp) }
                        para = null
                    }
                    "w:tc" -> if (depth == 1) cell = null
                    "w:tr" -> if (depth == 1) row = null
                    "w:tbl" -> {
                        if (depth == 1 && table != null) { blocks.add(table!!); table = null }
                        depth--
                    }
                }
            }
            ev = xp.next()
        }
        return blocks
    }
}
