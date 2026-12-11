package com.mehedi.mediva

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer

object Mux {
    private const val SR = 48000

    // ---- PCM -> AAC (.m4a) ----
    suspend fun pcmToAac(pcm: File, out: File, prog: (Float) -> Unit) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var started = false
        try {
            val info = MediaCodec.BufferInfo()
            val total = pcm.length().coerceAtLeast(1)
            var inDone = false
            var outDone = false
            var samplesIn = 0L
            pcm.inputStream().buffered(1 shl 16).use { ins ->
                val chunk = ByteArray(4096)
                while (!outDone) {
                    currentCoroutineContext().ensureActive()
                    if (!inDone) {
                        val ib = enc.dequeueInputBuffer(10_000)
                        if (ib >= 0) {
                            val buf = enc.getInputBuffer(ib)!!
                            buf.clear()
                            val n = Denoise.readFully(ins, chunk)
                            val pts = samplesIn * 1_000_000L / SR
                            if (n <= 0) { enc.queueInputBuffer(ib, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else {
                                buf.put(chunk, 0, n)
                                enc.queueInputBuffer(ib, 0, n, pts, 0)
                                samplesIn += n / 2
                                prog((samplesIn * 2f / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                    val ob = enc.dequeueOutputBuffer(info, 10_000)
                    if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(enc.outputFormat)
                        mux.start()
                        started = true
                    } else if (ob >= 0) {
                        val data = enc.getOutputBuffer(ob)!!
                        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                        if (info.size > 0 && started) {
                            data.position(info.offset); data.limit(info.offset + info.size)
                            mux.writeSampleData(track, data, info)
                        }
                        enc.releaseOutputBuffer(ob, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                }
            }
        } finally {
            try { enc.stop() } catch (_: Exception) {}
            enc.release()
            try { if (started) mux.stop() } catch (_: Exception) {}
            mux.release()
        }
    }

    // ---- copy the original video as-is and put the cleaned audio in ----
    suspend fun remux(ctx: Context, videoUri: Uri, audio: File, out: File, prog: (Float) -> Unit) {
        val vx = MediaExtractor()
        val ax = MediaExtractor()
        var mux: MediaMuxer? = null
        var started = false
        try {
            vx.setDataSource(ctx, videoUri, null)
            ax.setDataSource(audio.absolutePath)
            var vt = -1
            for (i in 0 until vx.trackCount) {
                if ((vx.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) { vt = i; break }
            }
            if (vt < 0) error(tr("This file has no video.", "এই ফাইলে ভিডিও নেই।"))
            vx.selectTrack(vt)
            ax.selectTrack(0)
            val vf = vx.getTrackFormat(vt)
            val af = ax.getTrackFormat(0)
            val durUs = if (vf.containsKey(MediaFormat.KEY_DURATION)) vf.getLong(MediaFormat.KEY_DURATION) else 0L
            val m = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, videoUri)
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot != 0) m.setOrientationHint(rot)
            } finally { r.release() }
            val vo = try { m.addTrack(vf) } catch (e: Exception) {
                throw IllegalStateException(tr("This video format cannot be repacked. First use Video → Convert to MP4, then try again.",
                    "এই ভিডিও ফরম্যাট এখানে বসানো যায় না। আগে ভিডিও → MP4 কনভার্ট করে নিয়ে আবার চেষ্টা করুন।"))
            }
            val ao = m.addTrack(af)
            m.start()
            started = true
            val maxIn = maxOf(if (vf.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) vf.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0, 4 shl 20)
            val buf = ByteBuffer.allocate(maxIn)
            val info = MediaCodec.BufferInfo()
            while (true) {
                currentCoroutineContext().ensureActive()
                val vtm = vx.sampleTime
                val atm = ax.sampleTime
                if (vtm < 0 && atm < 0) break
                val useV = vtm >= 0 && (atm < 0 || vtm <= atm)
                val src = if (useV) vx else ax
                val dst = if (useV) vo else ao
                buf.clear()
                val n = src.readSampleData(buf, 0)
                if (n < 0) { src.advance(); continue }
                val flags = if ((src.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, n, src.sampleTime, flags)
                m.writeSampleData(dst, buf, info)
                src.advance()
                if (useV && durUs > 0) prog((vtm.toFloat() / durUs).coerceIn(0f, 1f))
            }
            prog(1f)
        } finally {
            try { if (started) mux?.stop() } catch (_: Exception) {}
            try { mux?.release() } catch (_: Exception) {}
            vx.release(); ax.release()
        }
    }
}
