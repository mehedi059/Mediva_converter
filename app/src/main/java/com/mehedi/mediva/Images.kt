package com.mehedi.mediva

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

object Images {

    private fun decode(ctx: Context, uri: Uri, maxSide: Int = 0, targetW: Int = 0): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (targetW > 0 && w > 0) {
                dec.setTargetSize(targetW, max(1, (h.toLong() * targetW / w).toInt()))
            } else if (maxSide > 0 && max(w, h) > maxSide) {
                val s = maxSide.toFloat() / max(w, h)
                dec.setTargetSize(max(1, (w * s).toInt()), max(1, (h * s).toInt()))
            }
        }
    }

    private fun format(f: String): Bitmap.CompressFormat = when (f) {
        "png" -> Bitmap.CompressFormat.PNG
        "webp" -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.JPEG
    }

    private fun mimeOf(f: String) = when (f) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
    private fun extOf(f: String) = if (f == "jpg") "jpg" else f

    private fun flatten(b: Bitmap): Bitmap {
        if (!b.hasAlpha()) return b
        val o = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(o)
        c.drawColor(Color.WHITE)
        c.drawBitmap(b, 0f, 0f, null)
        return o
    }

    private fun enc(b: Bitmap, f: String, q: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val src = if (f == "jpg") flatten(b) else b
        src.compress(format(f), q, bos)
        return bos.toByteArray()
    }

    suspend fun process(ctx: Context, tool: Tool, picks: List<Picked>, prm: Params, prog: (Float) -> Unit): List<Out> =
        withContext(Dispatchers.Default) {
            val outs = mutableListOf<Out>()
            val dir = File(ctx.cacheDir, "work").apply { mkdirs() }
            fun tmp(ext: String) = File(dir, "t${System.nanoTime()}.$ext")

            if (tool == Tool.IMAGE_TO_PDF) {
                val doc = PdfDocument()
                picks.forEachIndexed { i, p ->
                    ensureActive()
                    val bmp = decode(ctx, p.uri, 2000)
                    val land = bmp.width > bmp.height
                    val pw = if (land) 842 else 595
                    val ph = if (land) 595 else 842
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                    val c = page.canvas
                    c.drawColor(Color.WHITE)
                    val m = 24f
                    val sc = min((pw - 2 * m) / bmp.width, (ph - 2 * m) / bmp.height)
                    val w = bmp.width * sc
                    val h = bmp.height * sc
                    val l = (pw - w) / 2
                    val t = (ph - h) / 2
                    c.drawBitmap(bmp, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(page)
                    bmp.recycle()
                    prog((i + 1f) / picks.size)
                }
                val f = tmp("pdf")
                FileOutputStream(f).use { doc.writeTo(it) }
                doc.close()
                val nm = if (picks.size == 1) picks[0].name.substringBeforeLast('.') + ".pdf" else "images.pdf"
                outs += Engine.save(ctx, f, nm, "application/pdf", Cat.DOC)
                return@withContext outs
            }

            picks.forEachIndexed { i, p ->
                ensureActive()
                val base = p.name.substringBeforeLast('.').take(60)
                val srcExt = p.name.substringAfterLast('.', "jpg").lowercase()
                val srcFmt = when (srcExt) { "png" -> "png"; "webp" -> "webp"; else -> "jpg" }
                when (tool) {
                    Tool.IMAGE_COMPRESS -> {
                        val f = if (prm.fmt == "webp") "webp" else "jpg"
                        val target = prm.targetKb * 1024L
                        var cur = decode(ctx, p.uri)
                        var data: ByteArray? = null
                        for (attempt in 0 until 8) {
                            ensureActive()
                            var lo = 5; var hi = 95
                            var best: ByteArray? = null
                            while (lo <= hi) {
                                val mid = (lo + hi) / 2
                                val d = enc(cur, f, mid)
                                if (d.size <= target) { best = d; lo = mid + 1 } else hi = mid - 1
                            }
                            if (best != null) { data = best; break }
                            cur = Bitmap.createScaledBitmap(cur, max(16, (cur.width * 0.8f).toInt()), max(16, (cur.height * 0.8f).toInt()), true)
                        }
                        val bytes = data ?: enc(cur, f, 5)
                        val file = tmp(extOf(f)); file.writeBytes(bytes)
                        outs += Engine.save(ctx, file, "${base}_small.${extOf(f)}", mimeOf(f), Cat.IMAGE)
                    }
                    Tool.IMAGE_RESIZE -> {
                        val bmp = decode(ctx, p.uri, 0, prm.width)
                        val file = tmp(extOf(srcFmt)); file.writeBytes(enc(bmp, srcFmt, 92))
                        outs += Engine.save(ctx, file, "${base}_${bmp.width}x${bmp.height}.${extOf(srcFmt)}", mimeOf(srcFmt), Cat.IMAGE)
                    }
                    Tool.IMAGE_CONVERT -> {
                        val f = prm.fmt
                        val bmp = decode(ctx, p.uri)
                        val file = tmp(extOf(f)); file.writeBytes(enc(bmp, f, 95))
                        outs += Engine.save(ctx, file, "$base.${extOf(f)}", mimeOf(f), Cat.IMAGE)
                    }
                    Tool.IMAGE_BG -> {
                        val bmp = decode(ctx, p.uri, 2048)
                        val cut = cutout(bmp)
                        val file = tmp("png")
                        FileOutputStream(file).use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        outs += Engine.save(ctx, file, "${base}_nobg.png", "image/png", Cat.IMAGE)
                    }
                    else -> error("Unsupported tool")
                }
                prog((i + 1f) / picks.size)
            }
            outs
        }

    private suspend fun cutout(bmp: Bitmap): Bitmap {
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
        var last: Throwable? = null
        try {
            for (attempt in 0 until 4) {
                try {
                    return suspendCancellableCoroutine<Bitmap> { cont ->
                        seg.process(InputImage.fromBitmap(bmp, 0))
                            .addOnSuccessListener { r ->
                                val fb = r.foregroundBitmap
                                if (fb != null) cont.resume(fb) else cont.resumeWithException(IllegalStateException("empty result"))
                            }
                            .addOnFailureListener { e -> cont.resumeWithException(e) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                    delay(5000)
                }
            }
        } finally {
            seg.close()
        }
        throw IllegalStateException(
            tr("Background removal needs internet the first time (model download) and Google Play services. ",
                "ব্যাকগ্রাউন্ড রিমুভের জন্য প্রথমবার ইন্টারনেট (মডেল ডাউনলোড) ও Google Play services লাগে। ") + (last?.message ?: "")
        )
    }
}
