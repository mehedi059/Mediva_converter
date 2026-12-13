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

fun mb(bytes: Long) = if (bytes >= 1048576) "%.1f MB".format(bytes / 1048576.0) else "%d KB".format(bytes / 1024)

fun fmtT(ms: Float): String {
    val t = (ms / 100f).roundToInt()
    val tenth = t % 10
    val s = (t / 10) % 60
    val m = (t / 600) % 60
    val h = t / 36000
    return if (h > 0) "%d:%02d:%02d.%d".format(h, m, s, tenth) else "%d:%02d.%d".format(m, s, tenth)
}

fun parseT(str: String): Float? {
    val t = str.trim().replace(',', '.').map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")
    if (t.isEmpty()) return null
    val parts = t.split(':')
    if (parts.size > 3) return null
    var sec = 0.0
    for (p in parts) { val v = p.toDoubleOrNull() ?: return null; sec = sec * 60 + v }
    return (sec * 1000).toFloat()
}

fun catBrush(c: Cat) = Brush.linearGradient(listOf(Color(c.c1), Color(c.c2)))

// ---------------------------------------------------------------- Home

@Composable
fun Home(onCat: (Cat) -> Unit, onTool: (Tool) -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (Updater.state == Updater.St.IDLE) Updater.check(ctx, false) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2), modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF6C5CE7), Color(0xFF00CEC9)))).padding(20.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mediva", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                        Text(tr("Video • Audio • Image • Document — offline & free", "ভিডিও • অডিও • ইমেজ • ডকুমেন্ট — অফলাইন ও ফ্রি"), color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp)
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.92f))
                            .clickable { onSettings() }.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⚙️", fontSize = 24.sp)
                            Text(tr("Settings", "সেটিংস"), fontSize = 11.sp, color = Color(0xFF3B3B58), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { TaskBanner(onTool) }
        item(span = { GridItemSpan(maxLineSpan) }) { UpdateCard(false) }
        items(Cat.values().toList()) { c ->
            Box(
                Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(22.dp))
                    .background(catBrush(c)).clickable { onCat(c) }.padding(16.dp)
            ) {
                Column(Modifier.align(Alignment.BottomStart)) {
                    Text(c.emoji, fontSize = 38.sp)
                    Text(tr(c.en, c.bn), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(tr(c.dEn, c.dBn), color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, maxLines = 3)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { AboutCard() }
    }
}

@Composable
private fun TaskBanner(onTool: (Tool) -> Unit) {
    val t = Tasks.current ?: return
    if (!Tasks.running && Tasks.results.isEmpty() && Tasks.error == null) return
    Card(Modifier.fillMaxWidth().clickable { onTool(t) }, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp)) {
            val name = tr(t.en, t.bn)
            if (Tasks.running) {
                Text("⏳ $name — ${(Tasks.progress * 100).toInt()}%", fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { Tasks.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Text(tr("Running in background. Tap to open.", "ব্যাকগ্রাউন্ডে চলছে। খুলতে ট্যাপ করুন।"), fontSize = 12.sp)
            } else if (Tasks.error != null) {
                Text("⚠️ $name — " + tr("failed", "ব্যর্থ"), fontWeight = FontWeight.Bold)
            } else {
                Text("✅ $name — " + tr("done. Tap to open.", "সম্পন্ন। খুলতে ট্যাপ করুন।"), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AboutCard() {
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
            Text("Mediva v" + Updater.currentName(LocalContext.current) + " • MIT License • Free & ad-free", fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------- Category

@Composable
fun CategoryScreen(cat: Cat, onTool: (Tool) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("← " + tr("Back", "ফিরে যান")) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(catBrush(cat)).padding(20.dp)) {
            Column {
                Text(cat.emoji, fontSize = 38.sp)
                Text(tr(cat.en, cat.bn), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(tr(cat.dEn, cat.dBn), color = Color.White.copy(alpha = 0.92f))
            }
        }
        Tool.values().filter { it.cat == cat }.forEach { t ->
            Card(Modifier.fillMaxWidth().clickable { onTool(t) }, shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.emoji, fontSize = 30.sp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(tr(t.en, t.bn), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(tr(t.dEn, t.dBn), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Trim editor (typed time + zoom)

@Composable
fun TrimEditor(
    dur: Long, range: ClosedFloatingPointRange<Float>, onRange: (ClosedFloatingPointRange<Float>) -> Unit,
    startLabel: String, endLabel: String, enabled: Boolean,
    onScrub: (Float) -> Unit = {}
) {
    val d = dur.toFloat().coerceAtLeast(1f)
    val maxZoom = (d / 1500f).coerceIn(1f, 120f)
    var zoom by remember { mutableFloatStateOf(1f) }
    var viewStart by remember { mutableFloatStateOf(0f) }
    val len = d / zoom
    val vs = viewStart.coerceIn(0f, (d - len).coerceAtLeast(0f))
    val ve = vs + len
    var sTxt by remember { mutableStateOf(fmtT(range.start)) }
    var eTxt by remember { mutableStateOf(fmtT(range.endInclusive)) }
    LaunchedEffect(range.start) { val q = parseT(sTxt); if (q == null || abs(q - range.start) > 60f) sTxt = fmtT(range.start) }
    LaunchedEffect(range.endInclusive) { val q = parseT(eTxt); if (q == null || abs(q - range.endInclusive) > 60f) eTxt = fmtT(range.endInclusive) }

    fun setStart(v: Float) { val s0 = v.coerceIn(0f, range.endInclusive); onRange(s0..range.endInclusive); onScrub(s0) }
    fun setEnd(v: Float) { val e0 = v.coerceIn(range.start, d); onRange(range.start..e0); onScrub(e0) }
    fun zoomTo(z: Float, center: Float) {
        zoom = z.coerceIn(1f, maxZoom)
        val l = d / zoom
        viewStart = (center - l / 2).coerceIn(0f, (d - l).coerceAtLeast(0f))
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = sTxt, onValueChange = { t -> sTxt = t; parseT(t)?.let { setStart(it) } },
                label = { Text(startLabel) }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )
            OutlinedTextField(
                value = eTxt, onValueChange = { t -> eTxt = t; parseT(t)?.let { setEnd(it) } },
                label = { Text(endLabel) }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )
        }
        Text(tr("Type minutes:seconds (e.g. 1:05.5) or just seconds.", "মিনিট:সেকেন্ড লিখুন (যেমন 1:05.5) অথবা শুধু সেকেন্ড।"), fontSize = 12.sp)
        listOf(true, false).forEach { isStart ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isStart) startLabel else endLabel, fontSize = 12.sp, modifier = Modifier.weight(1.2f))
                listOf(-1000f to "−1s", -100f to "−0.1", 100f to "+0.1", 1000f to "+1s").forEach { (delta, label) ->
                    OutlinedButton(
                        onClick = { if (isStart) setStart(range.start + delta) else setEnd(range.endInclusive + delta) },
                        enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.weight(1f)
                    ) { Text(label, fontSize = 12.sp) }
                }
            }
        }
        if (maxZoom > 1.05f) {
            Text(tr("Zoom", "জুম") + ": %.1fx".format(zoom), fontWeight = FontWeight.SemiBold)
            Slider(value = zoom, onValueChange = { zoomTo(it, vs + len / 2) }, valueRange = 1f..maxZoom, enabled = enabled)
            if (zoom > 1.05f) {
                Text(tr("Move the zoomed window", "জুম করা অংশ সরান"), fontSize = 12.sp)
                Slider(value = vs, onValueChange = { viewStart = it }, valueRange = 0f..(d - len), enabled = enabled)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { zoomTo(minOf(maxZoom, 25f), range.start) }, enabled = enabled) { Text("🔍 " + tr("Start", "শুরু")) }
                OutlinedButton(onClick = { zoomTo(minOf(maxZoom, 25f), range.endInclusive) }, enabled = enabled) { Text("🔍 " + tr("End", "শেষ")) }
                OutlinedButton(onClick = { zoomTo(1f, d / 2) }, enabled = enabled) { Text("1x") }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(fmtT(vs), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(fmtT(ve), fontSize = 12.sp)
        }
        val shown = range.start.coerceIn(vs, ve)..range.endInclusive.coerceIn(vs, ve)
        RangeSlider(
            value = shown, valueRange = vs..ve, enabled = enabled,
            onValueChange = { nr ->
                var s = range.start; var e = range.endInclusive; var moved = -1f
                if (abs(nr.start - shown.start) > 0.5f) { s = nr.start; moved = s }
                if (abs(nr.endInclusive - shown.endInclusive) > 0.5f) { e = nr.endInclusive; moved = e }
                if (s > e) { val x = s; s = e; e = x }
                onRange(s..e)
                if (moved >= 0f) onScrub(moved)
            }
        )
        Text(tr("Selected: ", "বাছাই: ") + fmtT(range.start) + " – " + fmtT(range.endInclusive) + "  (" + fmtT(range.endInclusive - range.start) + ")", fontWeight = FontWeight.SemiBold)
    }
}

