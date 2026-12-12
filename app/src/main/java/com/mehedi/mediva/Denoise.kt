@file:OptIn(ExperimentalMaterial3Api::class)

package com.mehedi.mediva

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Native RNNoise (built from source by CMake). Missing library means offline noise removal is unavailable. */
object Rnn {
    val ok: Boolean = try { System.loadLibrary("rnnoisejni"); true } catch (_: Throwable) { false }
    external fun open(): Int
    external fun process(pcm: ShortArray, len: Int, strength: Float, gateDb: Float, focusDb: Float)
    external fun close()
}

object Denoise {
    private const val SR = 48000
    var focus by mutableStateOf(false)

    fun readFully(ins: InputStream, b: ByteArray): Int {
        var t = 0
        while (t < b.size) { val n = ins.read(b, t, b.size - t); if (n < 0) break; t += n }
        return t
    }

    suspend fun run(ctx: Context, tool: Tool, p: Picked, prm: Params, prog: (Float) -> Unit): List<Out> =
        withContext(Dispatchers.Default) {
            val dir = File(ctx.cacheDir, "work").apply { mkdirs() }
            fun tmp(ext: String) = File(dir, "t${System.nanoTime()}.$ext")
            val isVideo = tool == Tool.VIDEO_DENOISE
            val base = p.name.substringBeforeLast('.').take(60)
            val strength = (prm.strength / 100f).coerceIn(0.3f, 1f)
            var clean: File? = null
            Tasks.note = null

            val user = Prefs.onlineUser.trim()
            val pass = Prefs.onlinePass
            if (user.isNotEmpty() && pass.isNotEmpty()) {
                if (!Updater.online(ctx)) {
                    Tasks.note = tr("No internet, so it was cleaned offline on your phone. Turn on WiFi or mobile data to try online AI.",
                        "ইন্টারনেট ছিল না, তাই ফোনেই অফলাইনে পরিষ্কার করা হয়েছে। অনলাইন এআই চেষ্টা করতে ওয়াইফাই বা ডাটা চালু করুন।")
                } else try {
                    val up = tmp("mp3")
                    Engine.encodeMp3(ctx, p.uri, up, 0, p.durationMs, -1, -1, 128) { prog(it * 0.08f) }
                    val res = Auphonic.denoise(up, user, pass) { prog(0.08f + it * 0.42f) }
                    up.delete()
                    if (!isVideo) {
                        val o = Engine.save(ctx, res, "${base}_clean.mp3", "audio/mpeg", Cat.AUDIO)
                        Tasks.note = tr("Cleaned with online AI.", "অনলাইন এআই দিয়ে পরিষ্কার করা হয়েছে।")
                        return@withContext listOf(o)
                    }
                    val pcm = tmp("pcm")
                    toPcm48(ctx, Uri.fromFile(res), pcm) { prog(0.5f + it * 0.1f) }
                    res.delete()
                    clean = pcm
                    Tasks.note = tr("Sound cleaned with online AI.", "সাউন্ড অনলাইন এআই দিয়ে পরিষ্কার করা হয়েছে।")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Tasks.note = tr("Online AI did not work (", "অনলাইন এআই কাজ করেনি (") + (e.message ?: "") +
                        tr("), so it was cleaned offline on your phone.", ")। তাই ফোনেই অফলাইনে পরিষ্কার করা হয়েছে।")
                }
            } else {
                Tasks.note = tr("Cleaned offline on your phone. For online AI, add a free Auphonic account in Settings.",
                    "ফোনেই অফলাইনে পরিষ্কার করা হয়েছে। অনলাইন এআই চাইলে সেটিংসে ফ্রি Auphonic অ্যাকাউন্ট যোগ করুন।")
            }

            if (clean == null) {
                if (!Rnn.ok) error(tr("The offline noise engine is not available in this build.", "এই ভার্সনে অফলাইন নয়েজ ইঞ্জিন নেই।"))
                val raw = tmp("pcm")
                toPcm48(ctx, p.uri, raw) { prog(it * 0.3f) }
                val lvl = prm.strength
                val mix = if (lvl >= 85) 1f else 0.85f
                val gateDb = when { lvl >= 100 -> 30f; lvl >= 85 -> 20f; else -> 10f }
                val focusDb = if (!focus) 0f else when { lvl >= 100 -> 12f; lvl >= 85 -> 15f; else -> 20f }
                val passes = if (lvl >= 100) 2 else 1
                var cur = raw
                for (k in 0 until passes) {
                    val nxt = tmp("pcm")
                    denoisePcm(cur, nxt, mix, if (k == 0) gateDb else 0f, if (k == 0) focusDb else 0f) { prog(0.3f + (k + it) / passes * 0.3f) }
                    cur.delete()
                    cur = nxt
                }
                clean = cur
            }
            val cl = clean!!
            if (!isVideo) {
                val f = tmp("mp3")
                pcmToMp3(cl, f, prm.kbps) { prog(0.6f + it * 0.4f) }
                cl.delete()
                listOf(Engine.save(ctx, f, "${base}_clean.mp3", "audio/mpeg", Cat.AUDIO))
            } else {
                val aac = tmp("m4a")
                Mux.pcmToAac(cl, aac) { prog(0.6f + it * 0.2f) }
                cl.delete()
                val outF = tmp("mp4")
                Mux.remux(ctx, p.uri, aac, outF) { prog(0.8f + it * 0.2f) }
                aac.delete()
                listOf(Engine.save(ctx, outF, "${base}_clean.mp4", "video/mp4", Cat.VIDEO))
            }
        }

    // ---- decode any audio to 48 kHz mono 16-bit PCM (raw file) ----
    private suspend fun toPcm48(ctx: Context, uri: Uri, out: File, prog: (Float) -> Unit) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                if ((ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; break }
            }
            if (track < 0) error(tr("This file has no audio.", "এই ফাইলে অডিও নেই।"))
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var srcPos = 0.0
            var carry = 0f
            out.outputStream().buffered(1 shl 16).use { os ->
                while (!outDone) {
                    currentCoroutineContext().ensureActive()
                    if (!inDone) {
                        val ib = codec.dequeueInputBuffer(10_000)
                        if (ib >= 0) {
                            val buf = codec.getInputBuffer(ib)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) { codec.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else { codec.queueInputBuffer(ib, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val ob = codec.dequeueOutputBuffer(info, 10_000)
                    if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (ob >= 0) {
                        if (info.size > 0) {
                            val bb = codec.getOutputBuffer(ob)!!
                            bb.position(info.offset); bb.limit(info.offset + info.size)
                            val sh = bb.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val n = sh.remaining() / ch
                            val v = FloatArray(n + 1)
                            v[0] = carry
                            for (i in 0 until n) { var s = 0f; for (c in 0 until ch) s += sh.get(); v[i + 1] = s / ch }
                            val r = sr / SR.toDouble()
                            val ob2 = ByteBuffer.allocate(((n / r) + 8).toInt() * 2).order(ByteOrder.LITTLE_ENDIAN)
                            while (srcPos < n) {
                                val i = srcPos.toInt()
                                val fr = (srcPos - i).toFloat()
                                val a = v[i]; val b = v[i + 1]
                                ob2.putShort((a + (b - a) * fr).toInt().coerceIn(-32768, 32767).toShort())
                                srcPos += r
                            }
                            srcPos -= n
                            carry = v[n]
                            os.write(ob2.array(), 0, ob2.position())
                            if (durUs > 0) prog((info.presentationTimeUs.toFloat() / durUs).coerceIn(0f, 1f))
                        }
                        codec.releaseOutputBuffer(ob, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                }
            }
            prog(1f)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    // ---- run RNNoise over the PCM file ----
    private suspend fun denoisePcm(inF: File, outF: File, strength: Float, gateDb: Float, focusDb: Float, prog: (Float) -> Unit) {
        val total = inF.length().coerceAtLeast(1)
        if (Rnn.open() < 0) error("noise engine init failed")
        try {
            inF.inputStream().buffered(1 shl 16).use { ins ->
                outF.outputStream().buffered(1 shl 16).use { os ->
                    val bytes = ByteArray(480 * 100 * 2)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = readFully(ins, bytes)
                        if (n <= 0) break
                        val samples = n / 2
                        val padded = ((samples + 479) / 480) * 480
                        val sh = ShortArray(padded)
                        ByteBuffer.wrap(bytes, 0, samples * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sh, 0, samples)
                        Rnn.process(sh, padded, strength, gateDb, focusDb)
                        val ob = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until samples) ob.putShort(sh[i])
                        os.write(ob.array())
                        done += n
                        prog((done.toFloat() / total).coerceIn(0f, 1f))
                        if (n < bytes.size) break
                    }
                }
            }
        } finally { Rnn.close() }
    }

    // ---- PCM -> MP3 ----
    private suspend fun pcmToMp3(pcm: File, out: File, kbps: Int, prog: (Float) -> Unit) {
        if (Lame.init(SR, 1, kbps, 3) < 0) error("MP3 encoder init failed")
        try {
            val total = pcm.length().coerceAtLeast(1)
            pcm.inputStream().buffered(1 shl 16).use { ins ->
                out.outputStream().buffered(1 shl 16).use { os ->
                    val bytes = ByteArray(4800 * 2)
                    val mp3 = ByteArray((4800 * 1.25 + 7200).toInt())
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = readFully(ins, bytes)
                        if (n <= 0) break
                        val s = n / 2
                        val sh = ShortArray(s)
                        ByteBuffer.wrap(bytes, 0, s * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sh)
                        val w = Lame.encode(sh, s, mp3)
                        if (w > 0) os.write(mp3, 0, w)
                        done += n
                        prog((done.toFloat() / total).coerceIn(0f, 1f))
                        if (n < bytes.size) break
                    }
                    val f = Lame.flush(mp3)
                    if (f > 0) os.write(mp3, 0, f)
                }
            }
        } finally { Lame.close() }
    }
}

@Composable
fun DenoiseOptions(strength: Int, onStrength: (Int) -> Unit, enabled: Boolean) {
    val ctx = LocalContext.current
    val hasAcc = Prefs.onlineUser.isNotBlank() && Prefs.onlinePass.isNotBlank()
    val online = Updater.online(ctx)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("How strong", "কতটা পরিষ্কার হবে"), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60 to tr("Light", "হালকা"), 85 to tr("Normal", "স্বাভাবিক"), 100 to tr("Strong", "কড়া")).forEach { (v, l) ->
                FilterChip(selected = strength == v, onClick = { onStrength(v) }, label = { Text(l) }, enabled = enabled)
            }
        }
        FilterChip(
            selected = Denoise.focus, onClick = { Denoise.focus = !Denoise.focus }, enabled = enabled,
            label = { Text(tr("Voice focus (keep the voice nearest the mic)", "কণ্ঠে ফোকাস (মাইকের সবচেয়ে কাছের কণ্ঠ রাখুন)")) }
        )
        Text(
            when {
                hasAcc && online -> tr("Online AI is tried first. If it fails, it cleans offline on your phone.", "আগে অনলাইন এআই চেষ্টা হবে। না হলে ফোনেই অফলাইনে পরিষ্কার হবে।")
                hasAcc -> tr("No internet. Turn on WiFi or mobile data for online AI, or it will clean offline on your phone.", "ইন্টারনেট নেই। অনলাইন এআই-এর জন্য ওয়াইফাই বা ডাটা চালু করুন, নাহলে ফোনেই অফলাইনে হবে।")
                else -> tr("Cleans on your phone (offline). For online AI, add a free Auphonic account in Settings.", "ফোনেই (অফলাইনে) পরিষ্কার হবে। অনলাইন এআই চাইলে সেটিংসে ফ্রি Auphonic অ্যাকাউন্ট দিন।")
            }, fontSize = 12.sp
        )
        Text(tr("Strong + Voice focus removes fan noise between words and quieter background voices. It cannot fully separate two voices of the same loudness.", "কড়া + কণ্ঠে ফোকাস দিলে কথার ফাঁকের ফ্যানের শব্দ আর দূরের/ক্ষীণ পেছনের কথা কমে। সমান জোরের দুটো কণ্ঠ পুরোপুরি আলাদা করতে পারে না।"), fontSize = 12.sp)
    }
}
