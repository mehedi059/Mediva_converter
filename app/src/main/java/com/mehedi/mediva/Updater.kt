@file:OptIn(ExperimentalMaterial3Api::class)

package com.mehedi.mediva

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks GitHub Releases for a newer signed APK, downloads it and opens the system installer. */
object Updater {
    const val REPO = "mehedi059/Mediva_converter"

    enum class St { IDLE, CHECKING, UPTODATE, AVAILABLE, DOWNLOADING, READY, ERROR }

    var state by mutableStateOf(St.IDLE)
    var latestName by mutableStateOf("")
    var notes by mutableStateOf("")
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    private var apkUrl = ""
    private var apkFile: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val n = cm.activeNetwork ?: return false
        val c = cm.getNetworkCapabilities(n) ?: return false
        return c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun currentCode(ctx: Context): Long =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode } catch (_: Exception) { 0L }

    fun currentName(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Mediva-Updater")
        if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    /** Finds the real APK link of a release (works with any asset name, no API limit). */
    private fun findApk(tag: String): String {
        try {
            val c = URL("https://github.com/$REPO/releases/expanded_assets/$tag").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("User-Agent", "Mediva-Updater")
            if (c.responseCode == 200) {
                val html = c.inputStream.bufferedReader().use { it.readText() }
                val m = Regex("href=\"([^\"]*/releases/download/[^\"]*\\.apk)\"").find(html)
                if (m != null) {
                    val h = m.groupValues[1].replace("&amp;", "&")
                    return if (h.startsWith("http")) h else "https://github.com$h"
                }
            }
        } catch (_: Exception) {}
        return "https://github.com/$REPO/releases/download/$tag/Mediva.apk"
    }

    /** Checks the downloaded file before Android's installer sees it, so the real reason is shown. */
    private fun verify(ctx: Context, f: File): String? {
        if (!f.exists() || f.length() < 100_000)
            return tr("The downloaded file is incomplete or not an APK (", "ডাউনলোড করা ফাইল অসম্পূর্ণ বা APK নয় (") + (if (f.exists()) f.length() else 0) + " bytes)."
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(f.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: return tr("The downloaded file is not a valid APK. Try again.", "ডাউনলোড করা ফাইল সঠিক APK নয়। আবার চেষ্টা করুন।")
        if (info.packageName != ctx.packageName) return tr("This file belongs to a different app.", "এই ফাইল অন্য অ্যাপের।")
        if (info.longVersionCode <= currentCode(ctx)) return tr("This is not a newer version.", "এটা নতুন ভার্সন নয়।")
        try {
            val cur = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }
            val neu = info.signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }
            if (cur != null && neu != null && neu.isNotEmpty() && cur.toSet() != neu.toSet())
                return tr("This update is signed with a different key, so Android will not install it over this app. Uninstall once, install this version by hand; after that updates will work.",
                    "এই আপডেট অন্য সাইনিং কী দিয়ে সাইন করা, তাই Android এটা এই অ্যাপের ওপর বসাতে দেয় না। একবার আনইনস্টল করে এই ভার্সন হাতে ইনস্টল করুন, তারপর থেকে আপডেট কাজ করবে।")
        } catch (_: Exception) {}
        return null
    }

    fun check(ctx: Context, manual: Boolean) {
        if (state == St.CHECKING || state == St.DOWNLOADING) return
        val app = ctx.applicationContext
        if (!online(app)) {
            if (manual) {
                error = tr("Internet is needed. Turn on WiFi or mobile data.", "ইন্টারনেট প্রয়োজন। ওয়াইফাই বা মোবাইল ডাটা চালু করুন।")
                state = St.ERROR
            }
            return
        }
        state = St.CHECKING; error = null
        scope.launch {
            try {
                // Uses the normal github.com redirect (no API limit) to find the newest release tag.
                val c = URL("https://github.com/$REPO/releases/latest").openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000; c.readTimeout = 20000
                c.setRequestProperty("User-Agent", "Mediva-Updater")
                val rc = c.responseCode
                val loc = c.getHeaderField("Location") ?: ""
                c.disconnect()
                if (rc !in 300..399 || !loc.contains("/releases/tag/")) {
                    throw IllegalStateException(if (rc == 200 || rc == 404) "404" else "HTTP $rc")
                }
                val tag = loc.substringAfterLast('/')
                val num = tag.filter { it.isDigit() }.toLongOrNull() ?: 0L
                if (num > currentCode(app)) {
                    apkUrl = findApk(tag)
                    latestName = "Mediva 1.3." + (num - 100)
                    notes = ""
                    state = St.AVAILABLE
                } else state = St.UPTODATE
            } catch (e: Exception) {
                if (manual || state == St.CHECKING) {
                    error = if (e.message?.contains("404") == true)
                        tr("No release found. Make the repository Public and publish a release.", "কোনো রিলিজ পাওয়া যায়নি। রিপো Public করুন এবং একটা রিলিজ প্রকাশ করুন।")
                    else if (e.message?.contains("403") == true || e.message?.contains("429") == true)
                        tr("GitHub is busy right now. Try again a little later.", "GitHub এখন ব্যস্ত। একটু পরে আবার চেষ্টা করুন।")
                    else tr("Could not check for updates: ", "আপডেট দেখা যায়নি: ") + (e.message ?: "")
                    state = if (manual) St.ERROR else St.IDLE
                }
            }
        }
    }

    /** Uses Android's own download manager: it follows redirects, retries and resumes on weak mobile networks. */
    fun download(ctx: Context) {
        if (state != St.AVAILABLE) return
        val app = ctx.applicationContext
        state = St.DOWNLOADING; progress = 0f; error = null
        val dir = app.getExternalFilesDir(null) ?: app.cacheDir
        val f = File(dir, "Mediva-update.apk")
        if (f.exists()) f.delete()
        val dm = app.getSystemService(DownloadManager::class.java)
        val id = try {
            dm.enqueue(
                DownloadManager.Request(Uri.parse(apkUrl))
                    .setTitle("Mediva")
                    .setDescription(latestName)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setAllowedOverMetered(true)
                    .setAllowedOverRoaming(true)
                    .setDestinationUri(Uri.fromFile(f))
            )
        } catch (e: Exception) {
            error = tr("Download failed: ", "ডাউনলোড ব্যর্থ: ") + (e.message ?: ""); state = St.ERROR; return
        }
        scope.launch {
            var finished = false
            while (!finished) {
                delay(500)
                var status = -1; var done = 0L; var total = 0L; var reason = 0; var found = false
                dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                    if (c.moveToFirst()) {
                        found = true
                        status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    }
                }
                if (!found) {
                    error = tr("Download was cancelled.", "ডাউনলোড বাতিল হয়েছে।"); state = St.ERROR; finished = true
                } else if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                if (found && status == DownloadManager.STATUS_SUCCESSFUL) {
                    val bad = verify(app, f)
                    if (bad != null) { error = bad; state = St.ERROR } else { apkFile = f; state = St.READY }
                    finished = true
                } else if (found && status == DownloadManager.STATUS_FAILED) {
                    error = tr("Download failed (code $reason). Check your internet and try again.", "ডাউনলোড ব্যর্থ (কোড $reason)। ইন্টারনেট দেখে আবার চেষ্টা করুন।")
                    state = St.ERROR; finished = true
                }
            }
        }
    }

    fun install(ctx: Context) {
        val f = apkFile ?: return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
fun UpdateCard(showAlways: Boolean) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    when (Updater.state) {
        Updater.St.AVAILABLE -> Card(Modifier.fillMaxWidth(), shape = shape) {
            Column(Modifier.padding(14.dp)) {
                Text("🔄 " + tr("New version available: ", "নতুন আপডেট এসেছে: ") + Updater.latestName, fontWeight = FontWeight.Bold)
                if (Updater.notes.isNotBlank()) Text(Updater.notes.take(240), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Button(onClick = { Updater.download(ctx) }, modifier = Modifier.padding(top = 8.dp)) { Text(tr("Update now", "এখনই আপডেট করুন")) }
            }
        }
        Updater.St.DOWNLOADING -> Card(Modifier.fillMaxWidth(), shape = shape) {
            Column(Modifier.padding(14.dp)) {
                Text("⬇️ " + tr("Downloading update… ", "আপডেট ডাউনলোড হচ্ছে… ") + "${(Updater.progress * 100).toInt()}%", fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { Updater.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        Updater.St.READY -> Card(Modifier.fillMaxWidth(), shape = shape) {
            Column(Modifier.padding(14.dp)) {
                Text("✅ " + tr("Downloaded. Tap Install.", "ডাউনলোড শেষ। ইনস্টল চাপুন।"), fontWeight = FontWeight.Bold)
                Text(tr("If asked, allow Mediva to install apps, then come back and tap Install again.", "অনুমতি চাইলে দিন, তারপর ফিরে এসে আবার ইনস্টল চাপুন।"), fontSize = 12.sp)
                Button(onClick = { Updater.install(ctx) }, modifier = Modifier.padding(top = 8.dp)) { Text(tr("Install", "ইনস্টল করুন")) }
            }
        }
        Updater.St.CHECKING -> if (showAlways) Text(tr("Checking for updates…", "আপডেট দেখা হচ্ছে…"), fontSize = 13.sp)
        Updater.St.UPTODATE -> if (showAlways) Text("✅ " + tr("You have the latest version.", "আপনার অ্যাপ সর্বশেষ ভার্সনে আছে।"), fontSize = 13.sp)
        Updater.St.ERROR -> if (showAlways) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE3E3))) {
            Text("⚠️ " + (Updater.error ?: ""), Modifier.padding(14.dp), color = Color(0xFF7A0000))
        }
        Updater.St.IDLE -> {}
    }
}
