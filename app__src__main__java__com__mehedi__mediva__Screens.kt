@file:OptIn(ExperimentalMaterial3Api::class)

package com.mehedi.mediva

import android.content.Intent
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

var isBn by mutableStateOf(true)
fun tr(en: String, bn: String) = if (isBn) bn else en

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1048576.0)

@Composable
fun Home(onOpen: (Tool) -> Unit, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Header() }
        items(Tool.values().toList()) { ToolCard(it, onOpen) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("📄 PDF ⇄ DOCX", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(tr("Coming in the next update", "পরের আপডেটে আসছে"), fontSize = 13.sp)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { AboutCard() }
    }
}

@Composable
private fun Header() {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF6C5CE7), Color(0xFF00CEC9))))
            .padding(20.dp)
    ) {
        Column {
            Text("Mediva", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                tr("Convert, trim, mute & compress — offline & free", "কনভার্ট, ট্রিম, মিউট ও কম্প্রেস — অফলাইন ও ফ্রি"),
                color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = isBn, onClick = { isBn = true }, label = { Text("বাংলা") })
                FilterChip(selected = !isBn, onClick = { isBn = false }, label = { Text("English") })
            }
        }
    }
}

@Composable
private fun ToolCard(t: Tool, onOpen: (Tool) -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(t.c1), Color(t.c2))))
            .clickable { onOpen(t) }.padding(14.dp)
    ) {
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(t.emoji, fontSize = 30.sp)
            Text(tr(t.en, t.bn), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(tr(t.descEn, t.descBn), color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun AboutCard() {
    val uri = LocalUriHandler.current
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(tr("About", "অ্যাপ সম্পর্কে"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(tr("Developed by Md. Mehedi Hasan", "তৈরি করেছেন: Md. Mehedi Hasan"), fontSize = 14.sp)
            Row {
                TextButton(onClick = { uri.openUri("mailto:mehedisub59@gmail.com") }) { Text("Email") }
                TextButton(onClick = { uri.openUri("https://facebook.com/mehedi.am") }) { Text("Facebook") }
                TextButton(onClick = { uri.openUri("https://github.com/mehedi059") }) { Text("GitHub") }
            }
            Text("Mediva v1.0.0 • MIT License • Free & ad-free", fontSize = 12.sp)
        }
    }
}

@Composable
fun ToolScreen(tool: Tool, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<Picked?>(null) }
    var range by remember { mutableStateOf(0f..1f) }
    var parts by remember { mutableFloatStateOf(2f) }
    var target by remember { mutableStateOf("") }
    var kbps by remember { mutableIntStateOf(192) }
    var progress by remember { mutableFloatStateOf(0f) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Out>>(emptyList()) }
    var job by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val p = withContext(Dispatchers.IO) { Engine.inspect(ctx, uri) }
                picked = p
                range = 0f..maxOf(p.durationMs, 1L).toFloat()
                results = emptyList(); error = null
                target = maxOf(1, (p.size / 1048576 / 2).toInt()).toString()
            } catch (e: Exception) { error = e.message }
        }
    }

    val isRange = tool == Tool.VIDEO_TRIM || tool == Tool.AUDIO_TRIM || tool == Tool.AUDIO_MUTE
    val isCompress = tool == Tool.VIDEO_COMPRESS || tool == Tool.AUDIO_COMPRESS
    val usesKbps = tool == Tool.VIDEO_TO_MP3 || tool == Tool.AUDIO_TRIM || tool == Tool.AUDIO_MUTE || tool == Tool.AUDIO_SPLIT

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← " + tr("Back", "ফিরে যান")) }
        }
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(tool.c1), Color(tool.c2)))).padding(18.dp)
        ) {
            Column {
                Text(tool.emoji, fontSize = 34.sp)
                Text(tr(tool.en, tool.bn), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(tr(tool.descEn, tool.descBn), color = Color.White.copy(alpha = 0.9f))
            }
        }

        Button(onClick = { picker.launch(if (tool.video) "video/*" else "audio/*") }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text(if (picked == null) tr("Choose a file", "ফাইল বাছাই করুন") else tr("Choose another file", "অন্য ফাইল বাছাই করুন"))
        }

        val p = picked
        if (p != null) {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(p.name, fontWeight = FontWeight.Bold)
                    Text(fmt(p.durationMs) + " • " + mb(p.size) + if (p.width > 0) " • ${p.width}×${p.height}" else "")
                }
            }

            if (isRange) {
                val label = if (tool == Tool.AUDIO_MUTE) tr("Part to mute", "যে অংশ মিউট হবে") else tr("Keep this part", "এই অংশ রাখুন")
                Text("$label: ${fmt(range.start.toLong())} – ${fmt(range.endInclusive.toLong())}", fontWeight = FontWeight.SemiBold)
                RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..maxOf(p.durationMs, 1L).toFloat(), enabled = !running)
            }
            if (tool == Tool.AUDIO_SPLIT) {
                val n = parts.toInt()
                Text(tr("Parts: $n (each about ${fmt(p.durationMs / n)})", "ভাগ: $n টি (প্রতিটি প্রায় ${fmt(p.durationMs / n)})"), fontWeight = FontWeight.SemiBold)
                Slider(value = parts, onValueChange = { parts = it }, valueRange = 2f..10f, steps = 7, enabled = !running)
            }
            if (isCompress) {
                OutlinedTextField(
                    value = target, onValueChange = { target = it.filter(Char::isDigit).take(4) },
                    label = { Text(tr("Target size (MB)", "টার্গেট সাইজ (MB)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, enabled = !running, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 20, 25).forEach { v -> FilterChip(selected = target == v.toString(), onClick = { target = v.toString() }, label = { Text("$v") }) }
                }
                Text(
                    tr("Smaller sizes lower the quality a little. Very small targets look blurry.", "সাইজ যত ছোট, কোয়ালিটি তত একটু কমে। অনেক ছোট টার্গেটে ঝাপসা হতে পারে।"),
                    fontSize = 12.sp
                )
            }
            if (usesKbps) {
                Text(tr("MP3 quality", "MP3 কোয়ালিটি"), fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(128, 192, 256, 320).forEach { v -> FilterChip(selected = kbps == v, onClick = { kbps = v }, label = { Text("$v kbps") }) }
                }
            }

            if (!running) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val tmb = target.toIntOrNull() ?: 0
                        if (isCompress && (tmb <= 0 || tmb * 1048576L >= p.size)) {
                            error = tr("Enter a target smaller than the original (${mb(p.size)}).", "অরিজিনালের (${mb(p.size)}) চেয়ে ছোট সাইজ দিন।")
                        } else if (isRange && tool != Tool.AUDIO_MUTE && range.endInclusive - range.start < 500f) {
                            error = tr("Selected part is too short.", "বাছাই করা অংশ খুব ছোট।")
                        } else {
                            job = scope.launch {
                                running = true; error = null; results = emptyList(); progress = 0f
                                try {
                                    val prm = Params(range.start.toLong(), range.endInclusive.toLong(), parts.toInt(), tmb, kbps)
                                    results = Engine.process(ctx, tool, p, prm) { progress = it }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    error = e.message ?: e.toString()
                                } finally { running = false }
                            }
                        }
                    }
                ) { Text(tr("Start", "শুরু করুন")) }
            } else {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("${(progress * 100).toInt()}%  " + tr("Keep the app open…", "অ্যাপ খোলা রাখুন…"))
                OutlinedButton(onClick = { job?.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel", "বাতিল")) }
            }
        }

        error?.let {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE3E3))) {
                Text("⚠️ $it", Modifier.padding(14.dp), color = Color(0xFF7A0000))
            }
        }

        if (results.isNotEmpty()) {
            val mime = if (tool.video) "video/*" else "audio/*"
            Text("✅ " + tr("Done! Saved in ${if (tool.video) "Movies" else "Music"}/Mediva", "সম্পন্ন! ${if (tool.video) "Movies" else "Music"}/Mediva ফোল্ডারে সেভ হয়েছে"), fontWeight = FontWeight.Bold)
            results.forEach { o ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(o.name, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                try {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(o.uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                } catch (e: Exception) { Toast.makeText(ctx, tr("No app to open this", "খোলার অ্যাপ নেই"), Toast.LENGTH_SHORT).show() }
                            }) { Text(tr("Open", "খুলুন")) }
                            OutlinedButton(onClick = {
                                val s = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, o.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
