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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Cat?>(null) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val c = pending
        if (uri != null && c != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: Exception) {}
            Prefs.setDir(c, uri.toString())
        }
        pending = null
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("← " + tr("Back", "ফিরে যান")) }
        Text("⚙️ " + tr("Settings", "সেটিংস"), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)

        Text(tr("Language", "ভাষা"), fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = Prefs.lang == "bn", onClick = { Prefs.setLang("bn") }, label = { Text("বাংলা") })
            FilterChip(selected = Prefs.lang == "en", onClick = { Prefs.setLang("en") }, label = { Text("English") })
        }

        Text(tr("Theme", "থিম"), fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to tr("System", "সিস্টেম"), "light" to tr("Light", "লাইট"), "dark" to tr("Dark", "ডার্ক")).forEach { (k, l) ->
                FilterChip(selected = Prefs.theme == k, onClick = { Prefs.setTheme(k) }, label = { Text(l) })
            }
        }

        Text(tr("Default MP3 quality (kbps)", "ডিফল্ট MP3 কোয়ালিটি (kbps)"), fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(128, 192, 256, 320).forEach { v -> FilterChip(selected = Prefs.kbps == v, onClick = { Prefs.setKbps(v) }, label = { Text("$v") }) }
        }

        Text(tr("Save location", "ফাইল সেভের জায়গা"), fontWeight = FontWeight.Bold)
        Text(tr("Default stays unless you change it. On Android you cannot pick the top-level Download folder; pick or create a folder inside it.", "না বদলালে ডিফল্ট ফোল্ডারেই সেভ হবে। Android-এ সরাসরি Download ফোল্ডার বাছা যায় না; তার ভেতরে ফোল্ডার বাছুন বা বানান।"), fontSize = 12.sp)
        Cat.values().forEach { c ->
            val cur = Prefs.dir(c)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(c.emoji + " " + tr(c.en, c.bn), fontWeight = FontWeight.SemiBold)
                    Text(if (cur.isEmpty()) tr("Default: ", "ডিফল্ট: ") + c.folder else (Uri.parse(cur).lastPathSegment ?: cur), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pending = c; tree.launch(null) }) { Text(tr("Change", "বদলান")) }
                        if (cur.isNotEmpty()) OutlinedButton(onClick = { Prefs.setDir(c, "") }) { Text(tr("Use default", "ডিফল্ট")) }
                    }
                }
            }
        }
        Text(tr("Online AI noise removal (optional)", "অনলাইন এআই নয়েজ রিমুভ (ঐচ্ছিক)"), fontWeight = FontWeight.Bold)
        Text(tr("Free Auphonic account (about 2 hours free per month). If it fails or there is no internet, Mediva cleans offline on your phone. Saved only on this phone.",
            "ফ্রি Auphonic অ্যাকাউন্ট (মাসে প্রায় ২ ঘণ্টা ফ্রি)। কাজ না করলে বা ইন্টারনেট না থাকলে Mediva ফোনেই অফলাইনে করবে। শুধু এই ফোনেই সেভ থাকে।"), fontSize = 12.sp)
        OutlinedTextField(
            value = Prefs.onlineUser, onValueChange = { Prefs.setOnline(it, Prefs.onlinePass) },
            label = { Text("Auphonic username") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = Prefs.onlinePass, onValueChange = { Prefs.setOnline(Prefs.onlineUser, it) },
            label = { Text("Auphonic password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
        )

        Text(tr("App update", "অ্যাপ আপডেট"), fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Current version: ", "বর্তমান ভার্সন: ") + Updater.currentName(ctx), fontSize = 13.sp)
                Button(onClick = { Updater.check(ctx, true) }) { Text(tr("Check for updates", "আপডেট আছে কি দেখুন")) }
                UpdateCard(true)
            }
        }
        AboutCard()
        Spacer(Modifier.height(24.dp))
    }
}
