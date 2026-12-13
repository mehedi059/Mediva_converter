@file:OptIn(ExperimentalMaterial3Api::class)

package com.mehedi.mediva

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Tool screen

@Composable
fun ToolScreen(tool: Tool, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var picks by remember { mutableStateOf<List<Picked>>(emptyList()) }
    var range by remember { mutableStateOf(0f..1f) }
    var parts by remember { mutableFloatStateOf(2f) }
    var target by remember { mutableStateOf("") }
    var kbps by remember { mutableStateOf(Prefs.kbps) }
    var fmt by remember { mutableStateOf(if (tool == Tool.IMAGE_CONVERT) "png" else "jpg") }
    var widthTxt by remember { mutableStateOf("") }
    var strength by remember { mutableStateOf(85) }
    var msg by remember { mutableStateOf<String?>(null) }

    val isImage = tool.cat == Cat.IMAGE
    val isDenoise = tool == Tool.AUDIO_DENOISE || tool == Tool.VIDEO_DENOISE
    val isRange = tool == Tool.VIDEO_TRIM || tool == Tool.AUDIO_TRIM || tool == Tool.AUDIO_MUTE
    val isCompressAV = tool == Tool.VIDEO_COMPRESS || tool == Tool.AUDIO_COMPRESS
    val usesKbps = tool == Tool.VIDEO_TO_MP3 || tool == Tool.AUDIO_TO_MP3 || tool == Tool.AUDIO_TRIM || tool == Tool.AUDIO_MUTE || tool == Tool.AUDIO_SPLIT || tool == Tool.AUDIO_DENOISE
    val mine = Tasks.current == tool
    val running = Tasks.running
    val pv = remember(picks.firstOrNull()?.uri) { if (isRange && picks.isNotEmpty()) Preview(ctx, picks[0].uri) else null }
    DisposableEffect(pv) { onDispose { pv?.release() } }

    fun onPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { uris.map { Engine.inspect(ctx, it, tool.cat) } }
                val p = list[0]
                if (tool == Tool.DOCX_TO_PDF && !p.name.lowercase().endsWith(".docx")) {
                    msg = tr("Please choose a .docx file.", "একটা .docx ফাইল বাছাই করুন।"); return@launch
                }
                picks = list
                range = 0f..maxOf(p.durationMs, 1L).toFloat()
                if (!Tasks.running) Tasks.clear()
                msg = null
                target = if (tool == Tool.VIDEO_TRIM || tool == Tool.AUDIO_TRIM) "" else if (isImage) maxOf(20, (p.size / 1024 / 2).toInt()).toString() else maxOf(1, (p.size / 1048576 / 2).toInt()).toString()
                widthTxt = (p.width / 2).toString()
            } catch (e: Exception) { msg = e.message ?: e.toString() }
        }
    }

    val single = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) onPicked(listOf(u)) }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { l -> onPicked(l) }

    fun begin() {
        pv?.player?.pause()
        val tn = target.toIntOrNull() ?: 0
        val prm = Params(
            startMs = range.start.toLong(), endMs = range.endInclusive.toLong(), parts = parts.toInt(),
            targetMb = if (isImage) 0 else tn, kbps = kbps,
            targetKb = if (isImage) tn else 0, fmt = fmt, width = widthTxt.toIntOrNull() ?: 0, strength = strength
        )
        Tasks.start(ctx, tool, picks, prm)
    }

    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }

    fun tryStart() {
        val p = picks.firstOrNull() ?: return
        val tn = target.toIntOrNull() ?: 0
        val err: String? = when {
            isCompressAV && (tn <= 0 || tn * 1048576L >= p.size) -> tr("Enter a target smaller than the original (${mb(p.size)}).", "অরিজিনালের (${mb(p.size)}) চেয়ে ছোট সাইজ দিন।")
            tool == Tool.IMAGE_COMPRESS && (tn <= 0 || tn * 1024L >= p.size) -> tr("Enter a target smaller than the original (${mb(p.size)}).", "অরিজিনালের (${mb(p.size)}) চেয়ে ছোট সাইজ দিন।")
            tool == Tool.IMAGE_RESIZE && (widthTxt.toIntOrNull() ?: 0) < 16 -> tr("Enter a valid width.", "সঠিক প্রস্থ (width) দিন।")
            isRange && tool != Tool.AUDIO_MUTE && range.endInclusive - range.start < 500f -> tr("Selected part is too short.", "বাছাই করা অংশ খুব ছোট।")
            else -> null
        }
        if (err != null) { msg = err; return }
        msg = null
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else begin()
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) { Text("← " + tr("Back", "ফিরে যান")) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(catBrush(tool.cat)).padding(18.dp)) {
            Column {
                Text(tool.emoji, fontSize = 34.sp)
                Text(tr(tool.en, tool.bn), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(tr(tool.dEn, tool.dBn), color = Color.White.copy(alpha = 0.92f))
            }
        }

        Button(
            onClick = { if (isImage) multi.launch(tool.mime) else single.launch(tool.mime) },
            enabled = !running, modifier = Modifier.fillMaxWidth()
        ) { Text(if (picks.isEmpty()) tr("Choose file", "ফাইল বাছাই করুন") else tr("Choose another", "অন্য ফাইল বাছাই করুন")) }

        val p = picks.firstOrNull()
        if (p != null) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp)) {
                    if (picks.size > 1) {
                        Text(tr("${picks.size} images", "${picks.size}টি ছবি"), fontWeight = FontWeight.Bold)
                        Text(mb(picks.sumOf { it.size }))
                    } else {
                        Text(p.name, fontWeight = FontWeight.Bold)
                        val dim = if (p.width > 0) " • ${p.width}×${p.height}" else ""
                        val du = if (p.durationMs > 0) fmtT(p.durationMs.toFloat()) + " • " else ""
                        Text(du + mb(p.size) + dim)
                    }
                }
            }

            if (isRange) {
                val mute = tool == Tool.AUDIO_MUTE
                if (pv != null) {
                    TrimPlayer(
                        pv = pv, isVideo = tool.cat == Cat.VIDEO, dur = p.durationMs, range = range, onRange = { range = it },
                        setStartText = if (mute) tr("Mute from here", "মিউট শুরু এখানে") else tr("Start here", "শুরু এখানে"),
                        setEndText = if (mute) tr("Mute to here", "মিউট শেষ এখানে") else tr("End here", "শেষ এখানে")
                    )
                }
                TrimEditor(
                    dur = p.durationMs, range = range, onRange = { range = it }, enabled = !running,
                    startLabel = if (mute) tr("Mute from", "মিউট শুরু") else tr("Start", "শুরু"),
                    endLabel = if (mute) tr("Mute to", "মিউট শেষ") else tr("End", "শেষ"),
                    onScrub = { pv?.seek(it.toLong()) }
                )
                if (tool == Tool.VIDEO_TRIM || tool == Tool.AUDIO_TRIM) {
                    val sel = (range.endInclusive - range.start).coerceAtLeast(0f)
                    val est = if (p.durationMs > 0) p.size / 1048576f * sel / p.durationMs else 0f
                    TrimSizeCard(estMb = est, target = target, onTarget = { target = it }, enabled = !running)
                }
            }
            if (tool == Tool.AUDIO_SPLIT) {
                val n = parts.toInt()
                Text(tr("Parts: $n (each about ${fmtT((p.durationMs / n).toFloat())})", "ভাগ: $n টি (প্রতিটি প্রায় ${fmtT((p.durationMs / n).toFloat())})"), fontWeight = FontWeight.SemiBold)
                Slider(value = parts, onValueChange = { parts = it }, valueRange = 2f..10f, steps = 7, enabled = !running)
            }
            if (isCompressAV || tool == Tool.IMAGE_COMPRESS) {
                val unit = if (isImage) "KB" else "MB"
                OutlinedTextField(
                    value = target, onValueChange = { target = it.filter(Char::isDigit).take(5) },
                    label = { Text(tr("Target size ($unit)", "টার্গেট সাইজ ($unit)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, enabled = !running, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (isImage) listOf(100, 200, 500, 1000) else listOf(10, 15, 20, 25)).forEach { v ->
                        FilterChip(selected = target == v.toString(), onClick = { target = v.toString() }, label = { Text("$v") })
                    }
                }
                Text(tr("Smaller sizes lower the quality a little. Very small targets look blurry.", "সাইজ যত ছোট, কোয়ালিটি তত একটু কমে। অনেক ছোট টার্গেটে ঝাপসা হতে পারে।"), fontSize = 12.sp)
            }
            if (tool == Tool.IMAGE_COMPRESS) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("jpg" to "JPG", "webp" to "WebP").forEach { (k, l) -> FilterChip(selected = fmt == k, onClick = { fmt = k }, label = { Text(l) }) }
                }
            }
            if (tool == Tool.IMAGE_CONVERT) {
                Text(tr("Convert to", "যেটায় কনভার্ট হবে"), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("jpg" to "JPG", "png" to "PNG", "webp" to "WebP").forEach { (k, l) -> FilterChip(selected = fmt == k, onClick = { fmt = k }, label = { Text(l) }) }
                }
            }
            if (tool == Tool.IMAGE_RESIZE) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(75, 50, 25).forEach { pct ->
                        FilterChip(selected = false, onClick = { widthTxt = (p.width * pct / 100).toString() }, label = { Text("$pct%") })
                    }
                }
                OutlinedTextField(
                    value = widthTxt, onValueChange = { widthTxt = it.filter(Char::isDigit).take(5) },
                    label = { Text(tr("Width (px) — height follows automatically", "প্রস্থ (px) — উচ্চতা নিজে ঠিক হবে")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, enabled = !running, modifier = Modifier.fillMaxWidth()
                )
            }
            if (tool == Tool.IMAGE_BG) {
                Text(tr("Needs internet the first time (model download). Result is a transparent PNG.", "প্রথমবার ইন্টারনেট লাগবে (মডেল ডাউনলোড)। ফলাফল স্বচ্ছ PNG।"), fontSize = 12.sp)
            }
            if (tool == Tool.DOCX_TO_PDF) {
                Text(tr("Basic conversion: text, headings, tables, images. Complex layouts may differ.", "বেসিক কনভার্সন: লেখা, হেডিং, টেবিল, ছবি। জটিল ডিজাইনে অমিল হতে পারে।"), fontSize = 12.sp)
            }
            if (isDenoise) DenoiseOptions(strength = strength, onStrength = { strength = it }, enabled = !running)
            if (usesKbps) {
                Text(tr("MP3 quality", "MP3 কোয়ালিটি"), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(128, 192, 256, 320).forEach { v -> FilterChip(selected = kbps == v, onClick = { kbps = v }, label = { Text("$v") }) }
                }
            }

            if (!(running && mine)) {
                Button(onClick = { tryStart() }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
                    Text(if (running) tr("Another task is running", "অন্য একটা কাজ চলছে") else tr("Start", "শুরু করুন"))
                }
            }
        }

        if (running && mine) {
            LinearProgressIndicator(progress = { Tasks.progress }, modifier = Modifier.fillMaxWidth())
            Text("${(Tasks.progress * 100).toInt()}%  " + tr("You can go back or use other apps. It keeps running.", "আপনি হোমে ফিরতে বা অন্য অ্যাপ চালাতে পারেন। কাজ চলতে থাকবে।"))
            OutlinedButton(onClick = { Tasks.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel", "বাতিল")) }
        }

        (msg ?: if (mine) Tasks.error else null)?.let {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE3E3))) {
                Text("⚠️ $it", Modifier.padding(14.dp), color = Color(0xFF7A0000))
            }
        }

        if (mine && !running) Tasks.note?.let {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) { Text("ℹ️ $it", Modifier.padding(14.dp), fontSize = 13.sp) }
        }

        if (mine && !running && Tasks.results.isNotEmpty()) {
            val first = Tasks.results[0]
            Text("✅ " + tr("Done! Saved to ", "সম্পন্ন! সেভ হয়েছে: ") + if (Prefs.dir(first.cat()).isEmpty()) first.cat().folder else tr("your chosen folder", "আপনার বাছাই করা ফোল্ডারে"), fontWeight = FontWeight.Bold)
            Tasks.results.forEach { o ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(o.name, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                try {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(o.uri, o.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                } catch (e: Exception) { Toast.makeText(ctx, tr("No app to open this", "খোলার অ্যাপ নেই"), Toast.LENGTH_SHORT).show() }
                            }) { Text(tr("Open", "খুলুন")) }
                            OutlinedButton(onClick = {
                                val s = Intent(Intent.ACTION_SEND).setType(o.mime).putExtra(Intent.EXTRA_STREAM, o.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                ctx.startActivity(Intent.createChooser(s, null))
                            }) { Text(tr("Share", "শেয়ার")) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun Out.cat(): Cat = when {
    mime.startsWith("video") -> Cat.VIDEO
    mime.startsWith("audio") -> Cat.AUDIO
    mime.startsWith("image") -> Cat.IMAGE
    else -> Cat.DOC
}

