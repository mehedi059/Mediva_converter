@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.mehedi.mediva

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Xml
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/** Native LAME MP3 encoder (built from source by CMake). */
object Lame {
    init { System.loadLibrary("lamejni") }
    external fun init(rate: Int, ch: Int, kbps: Int, quality: Int): Int
    external fun encode(pcm: ShortArray, frames: Int, out: ByteArray): Int
    external fun flush(out: ByteArray): Int
    external fun close()
}

data class Picked(
    val uri: Uri, val name: String, val size: Long,
    val durationMs: Long, val width: Int, val height: Int
)

class Params(
    val startMs: Long, val endMs: Long, val parts: Int,
    val targetMb: Int, val kbps: Int,
    val targetKb: Int = 0, val fmt: String = "jpg", val width: Int = 0
)

data class Out(val uri: Uri, val name: String, val mime: String)

object Engine {

    fun inspect(ctx: Context, uri: Uri, cat: Cat): Picked {
        var name = "file"
        var size = 0L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0) size = c.getLong(s)
            }
        }
        var dur = 0L; var w = 0; var h = 0
        when (cat) {
            Cat.VIDEO, Cat.AUDIO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, uri)
                    dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                } finally { r.release() }
            }
            Cat.IMAGE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                w = o.outWidth; h = o.outHeight
            }
            Cat.DOC -> {}
        }
        return Picked(uri, name, size, dur, w, h)
    }

    suspend fun process(ctx: Context, tool: Tool, picks: List<Picked>, prm: Params, prog: (Float) -> Unit): List<Out> =
        when (tool.cat) {
            Cat.IMAGE -> Images.process(ctx, tool, picks, prm, prog)
            Cat.DOC -> Docx.convert(ctx, picks[0], prog)
            else -> av(ctx, tool, picks[0], prm, prog)
        }

    private suspend fun av(ctx: Context, tool: Tool, p: Picked, prm: Params, prog: (Float) -> Unit): List<Out> {
        val base = p.name.substringBeforeLast('.').take(60)
        val dir = File(ctx.cacheDir, "work").apply { mkdirs() }
        val outs = mutableListOf<Out>()
        fun tmp(ext: String) = File(dir, "t${System.nanoTime()}.$ext")
        val dur = p.durationMs
        if (dur <= 0) error(tr("Could not read this file's duration.", "ফাইলের দৈর্ঘ্য পড়া যায়নি।"))

        when (tool) {
            Tool.VIDEO_TO_MP3, Tool.AUDIO_TO_MP3 -> {
                val f = tmp("mp3")
                encodeMp3(ctx, p.uri, f, 0, dur, -1, -1, prm.kbps, prog)
                outs += save(ctx, f, "$base.mp3", "audio/mpeg", Cat.AUDIO)
            }
            Tool.AUDIO_TRIM -> {
                val f = tmp("mp3")
                encodeMp3(ctx, p.uri, f, prm.startMs, prm.endMs, -1, -1, prm.kbps, prog)
                outs += save(ctx, f, "${base}_trim.mp3", "audio/mpeg", Cat.AUDIO)
            }
            Tool.AUDIO_MUTE -> {
                val f = tmp("mp3")
                encodeMp3(ctx, p.uri, f, 0, dur, prm.startMs, prm.endMs, prm.kbps, prog)
                outs += save(ctx, f, "${base}_muted.mp3", "audio/mpeg", Cat.AUDIO)
            }
            Tool.AUDIO_SPLIT -> {
                val n = prm.parts
                val len = dur / n
                for (i in 0 until n) {
                    val s = i * len
                    val e = if (i == n - 1) dur else s + len
                    val f = tmp("mp3")
                    encodeMp3(ctx, p.uri, f, s, e, -1, -1, prm.kbps) { prog((i + it) / n) }
                    outs += save(ctx, f, "${base}_part${i + 1}.mp3", "audio/mpeg", Cat.AUDIO)
                }
            }
            Tool.AUDIO_COMPRESS -> {
                val kbps = ((prm.targetMb * 1024L * 1024 * 8 * 0.97) / (dur / 1000.0) / 1000).toInt()
                if (kbps < 32) error(tr("Target is too small for this audio length. Choose a bigger size.", "এই অডিওর জন্য টার্গেট সাইজ খুব ছোট। বড় সাইজ দিন।"))
                val f = tmp("mp3")
                encodeMp3(ctx, p.uri, f, 0, dur, -1, -1, minOf(kbps, 320), prog)
                outs += save(ctx, f, "${base}_small.mp3", "audio/mpeg", Cat.AUDIO)
            }
            Tool.VIDEO_TO_MP4 -> {
                val f = tmp("mp4")
                exportVideo(ctx, p.uri, f, null, null, false, null, null, prog)
                outs += save(ctx, f, "$base.mp4", "video/mp4", Cat.VIDEO)
            }
            Tool.VIDEO_TRIM -> {
                val f = tmp("mp4")
                exportVideo(ctx, p.uri, f, prm.startMs, prm.endMs, false, null, null, prog)
                outs += save(ctx, f, "${base}_trim.mp4", "video/mp4", Cat.VIDEO)
            }
            Tool.VIDEO_MUTE -> {
                val f = tmp("mp4")
                exportVideo(ctx, p.uri, f, null, null, true, null, null, prog)
                outs += save(ctx, f, "${base}_muted.mp4", "video/mp4", Cat.VIDEO)
            }
            Tool.VIDEO_COMPRESS -> {
                val totalBits = prm.targetMb * 1024.0 * 1024.0 * 8 * 0.92
                val vBps = (totalBits / (dur / 1000.0) - 128_000).toLong()
                if (vBps < 100_000) error(tr("Target is too small for this video length. Choose a bigger size.", "এই ভিডিওর জন্য টার্গেট সাইজ খুব ছোট। বড় সাইজ দিন।"))
                var height: Int? = null
                if (p.width > 0 && p.height > 240) {
                    val bpp = vBps / (p.width.toDouble() * p.height * 30.0)
                    if (bpp < 0.08) {
                        val s = sqrt(bpp / 0.08)
                        height = max(240, ((p.height * s).toInt() / 2) * 2)
                    }
                }
                val f = tmp("mp4")
                exportVideo(ctx, p.uri, f, null, null, false, vBps.toInt(), height, prog)
                outs += save(ctx, f, "${base}_small.mp4", "video/mp4", Cat.VIDEO)
            }
            else -> error("Unsupported tool")
        }
        return outs
    }

    // ---------- Video (Media3 Transformer) ----------
    private suspend fun exportVideo(
        ctx: Context, uri: Uri, out: File, clipS: Long?, clipE: Long?,
        removeAudio: Boolean, bitrate: Int?, height: Int?, prog: (Float) -> Unit
    ) = withContext(Dispatchers.Main) {
        val mib = MediaItem.Builder().setUri(uri)
        if (clipS != null && clipE != null) {
            mib.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clipS).setEndPositionMs(clipE).build()
            )
        }
        val fx: List<Effect> = if (height != null) listOf(Presentation.createForHeight(height)) else emptyList()
        val edited = EditedMediaItem.Builder(mib.build())
            .setRemoveAudio(removeAudio)
            .setEffects(Effects(emptyList(), fx))
            .build()

        suspendCancellableCoroutine<Unit> { cont ->
            val tb = Transformer.Builder(ctx)
            if (bitrate != null) {
                tb.setEncoderFactory(
                    DefaultEncoderFactory.Builder(ctx)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .build()
                )
            }
            val t = tb.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (cont.isActive) cont.resume(Unit)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }).build()
            val handler = Handler(Looper.getMainLooper())
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) prog(holder.progress / 100f)
                    handler.postDelayed(this, 400)
                }
            }
            t.start(edited, out.absolutePath)
            handler.post(poll)
            cont.invokeOnCancellation { handler.post { t.cancel() } }
        }
    }

    // ---------- Audio (decode -> LAME MP3) ----------
    private suspend fun encodeMp3(
        ctx: Context, uri: Uri, out: File, startMs: Long, endMs: Long,
        muteS: Long, muteE: Long, kbps: Int, prog: (Float) -> Unit
    ) = withContext(Dispatchers.Default) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var fos: FileOutputStream? = null
        var lameOpen = false
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (m.startsWith("audio/")) { track = i; break }
            }
            if (track < 0) error(tr("This file has no audio.", "এই ফাইলে অডিও নেই।"))
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()

            val startUs = startMs * 1000
            val endUs = endMs * 1000
            val muteSUs = muteS * 1000
            val muteEUs = muteE * 1000
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            fos = FileOutputStream(out)

            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var ch = 2
            var mp3 = ByteArray(0)

            fun openLame() {
                val f = codec.outputFormat
                val sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (ch > 2) error(tr("Only mono/stereo audio is supported.", "শুধু মনো/স্টেরিও অডিও সাপোর্ট করে।"))
                if (Lame.init(sr, ch, kbps, 3) < 0) error("MP3 encoder init failed")
                lameOpen = true
            }

            while (!outDone) {
                ensureActive()
                if (!inDone) {
                    val ib = codec.dequeueInputBuffer(10_000)
                    if (ib >= 0) {
                        val buf = codec.getInputBuffer(ib)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > endUs) {
                            codec.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(ib, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val ob = codec.dequeueOutputBuffer(info, 10_000)
                if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!lameOpen) openLame()
                } else if (ob >= 0) {
                    val pts = info.presentationTimeUs
                    if (info.size > 0 && pts >= startUs && pts < endUs) {
                        if (!lameOpen) openLame()
                        val bb = codec.getOutputBuffer(ob)!!
                        bb.position(info.offset)
                        bb.limit(info.offset + info.size)
                        val shorts = ShortArray(info.size / 2)
                        bb.order(ByteOrder.nativeOrder()).asShortBuffer().get(shorts)
                        if (muteS >= 0 && pts >= muteSUs && pts < muteEUs) shorts.fill(0)
                        val frames = shorts.size / ch
                        val need = (frames * 1.25 + 7200).toInt()
                        if (mp3.size < need) mp3 = ByteArray(need)
                        val n = Lame.encode(shorts, frames, mp3)
                        if (n > 0) fos.write(mp3, 0, n)
                        prog(((pts - startUs).toFloat() / (endUs - startUs).coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                    codec.releaseOutputBuffer(ob, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || pts >= endUs) outDone = true
                }
            }
            if (lameOpen) {
                if (mp3.size < 8192) mp3 = ByteArray(8192)
                val n = Lame.flush(mp3)
                if (n > 0) fos.write(mp3, 0, n)
            }
            prog(1f)
        } finally {
            if (lameOpen) Lame.close()
            try { fos?.close() } catch (_: Exception) {}
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    // ---------- Save: custom folder (Settings) or default Mediva folder ----------
    suspend fun save(ctx: Context, f: File, name: String, mime: String, cat: Cat): Out =
        withContext(Dispatchers.IO) {
            val custom = Prefs.dir(cat)
            if (custom.isNotEmpty()) {
                try {
                    val tree = DocumentFile.fromTreeUri(ctx, Uri.parse(custom))
                    val df = tree?.createFile(mime, name)
                    if (df != null) {
                        ctx.contentResolver.openOutputStream(df.uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
                        f.delete()
                        return@withContext Out(df.uri, df.name ?: name, mime)
                    }
                } catch (_: Exception) { /* fall back to default folder */ }
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, cat.folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val coll = when (cat) {
                Cat.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                Cat.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                Cat.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                Cat.DOC -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val uri = ctx.contentResolver.insert(coll, values) ?: error("Could not create output file")
            ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
            f.delete()
            Out(uri, name, mime)
        }
}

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
 
