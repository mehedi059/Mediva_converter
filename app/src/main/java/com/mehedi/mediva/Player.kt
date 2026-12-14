@file:OptIn(ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)

package com.mehedi.mediva

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.roundToInt
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer

/** Plays the picked file so the user can listen/watch while choosing trim points. */
class Preview(ctx: Context, uri: Uri) {
    val player: ExoPlayer = ExoPlayer.Builder(ctx.applicationContext)
        .setAudioAttributes(AudioAttributes.DEFAULT, true)
        .build()
    var position by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    var ratio by mutableFloatStateOf(16f / 9f)
    private var stopAt = -1L
    private var alive = true
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!alive) return
            position = player.currentPosition
            if (stopAt >= 0 && position >= stopAt) { player.pause(); stopAt = -1 }
            playing = player.isPlaying
            handler.postDelayed(this, 80)
        }
    }

    init {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        handler.post(tick)
    }

    fun toggle() {
        if (player.isPlaying) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            stopAt = -1
            player.play()
        }
    }

    fun seek(ms: Long) {
        stopAt = -1
        player.seekTo(ms.coerceAtLeast(0))
        position = ms.coerceAtLeast(0)
    }

    fun playRange(s: Long, e: Long) {
        stopAt = e
        player.seekTo(s.coerceAtLeast(0))
        player.play()
    }

    fun release() {
        alive = false
        handler.removeCallbacks(tick)
        player.release()
    }
}

@Composable
fun TrimPlayer(
    pv: Preview, isVideo: Boolean, dur: Long,
    range: ClosedFloatingPointRange<Float>, onRange: (ClosedFloatingPointRange<Float>) -> Unit,
    setStartText: String, setEndText: String
) {
    val d = dur.toFloat().coerceAtLeast(1f)
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isVideo) {
                AndroidView(
                    factory = { c -> TextureView(c).also { pv.player.setVideoTextureView(it) } },
                    modifier = Modifier.fillMaxWidth().aspectRatio(pv.ratio.coerceIn(0.4f, 3f)).clip(RoundedCornerShape(12.dp))
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { pv.toggle() }) { Text(if (pv.playing) "⏸" else "▶", fontSize = 18.sp) }
                Text("   " + fmtT(pv.position.toFloat()) + " / " + fmtT(d), fontWeight = FontWeight.SemiBold)
            }
            Slider(
                value = pv.position.toFloat().coerceIn(0f, d),
                onValueChange = { pv.seek(it.toLong()) },
                valueRange = 0f..d
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { val p = pv.position.toFloat(); onRange(p..maxOf(p, range.endInclusive)) },
                    modifier = Modifier.weight(1f)
                ) { Text("⏱ $setStartText", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { val p = pv.position.toFloat(); onRange(minOf(p, range.start)..p) },
                    modifier = Modifier.weight(1f)
                ) { Text("🏁 $setEndText", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pv.playRange(range.start.toLong(), range.endInclusive.toLong()) },
                    modifier = Modifier.weight(1f)
                ) { Text("▶ " + tr("Play selection", "বাছাই অংশ শুনুন"), fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pv.playRange(range.start.toLong(), minOf(range.endInclusive, range.start + 3000f).toLong()) },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("First 3 s", "প্রথম ৩ সেকেন্ড"), fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { pv.playRange(maxOf(range.start, range.endInclusive - 3000f).toLong(), range.endInclusive.toLong()) },
                    modifier = Modifier.weight(1f)
                ) { Text(tr("Last 3 s", "শেষ ৩ সেকেন্ড"), fontSize = 12.sp) }
            }
        }
    }
}

/** Shows the estimated size of the trimmed part and lets the user pick a smaller target size. */
@Composable
fun TrimSizeCard(estMb: Float, target: String, onTarget: (String) -> Unit, enabled: Boolean) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("📏 " + tr("Selected part: about ", "বাছাই করা অংশ: প্রায় ") + "%.1f MB".format(estMb), fontWeight = FontWeight.Bold)
            Text(
                tr("Leave empty to keep the quality as it is. Or choose a size and the clip is compressed to it.",
                    "ফাঁকা রাখলে কোয়ালিটি যেমন আছে তেমন থাকবে। সাইজ দিলে ক্লিপটা ওই সাইজে কম্প্রেস হবে।"),
                fontSize = 12.sp
            )
            OutlinedTextField(
                value = target, onValueChange = { onTarget(it.filter(Char::isDigit).take(4)) },
                label = { Text(tr("Target size (MB) — optional", "টার্গেট সাইজ (MB) — ঐচ্ছিক")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(75, 50, 25).forEach { pct ->
                    val v = maxOf(1, (estMb * pct / 100f).roundToInt())
                    FilterChip(selected = target == v.toString(), onClick = { onTarget(v.toString()) }, enabled = enabled,
                        modifier = Modifier.weight(1f),
                        label = { Text("$pct% · ${v}MB", fontSize = 11.sp, maxLines = 1, softWrap = false) })
                }
            }
            FilterChip(selected = target.isEmpty(), onClick = { onTarget("") }, enabled = enabled,
                label = { Text(tr("Keep quality", "কোয়ালিটি রাখুন"), fontSize = 12.sp) })
        }
    }
}
