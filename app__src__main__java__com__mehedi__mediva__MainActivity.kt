package com.mehedi.mediva

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

sealed interface Screen {
    data object Home : Screen
    data class Category(val cat: Cat) : Screen
    data class ToolS(val tool: Tool) : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        enableEdgeToEdge()
        setContent {
            val dark = when (Prefs.theme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(
                    primary = Color(0xFFA29BFE), secondary = Color(0xFF55EFC4),
                    background = Color(0xFF12121A), surface = Color(0xFF1C1C28)
                ) else lightColorScheme(
                    primary = Color(0xFF6C5CE7), secondary = Color(0xFF00B894),
                    background = Color(0xFFF7F7FB), surface = Color.White
                )
            ) {
                var screen by remember { mutableStateOf<Screen>(Screen.Home) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val m = Modifier.safeDrawingPadding()
                    when (val s = screen) {
                        Screen.Home -> {
                            DoubleBackExit()
                            Home(
                                onCat = { screen = Screen.Category(it) },
                                onTool = { screen = Screen.ToolS(it) },
                                onSettings = { screen = Screen.Settings },
                                modifier = m
                            )
                        }
                        is Screen.Category -> CategoryScreen(s.cat, onTool = { screen = Screen.ToolS(it) }, onBack = { screen = Screen.Home }, modifier = m)
                        is Screen.ToolS -> ToolScreen(s.tool, onBack = { screen = Screen.Category(s.tool.cat) }, modifier = m)
                        Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Home }, modifier = m)
                    }
                }
            }
        }
    }
}

enum class Cat(
    val emoji: String, val en: String, val bn: String,
    val dEn: String, val dBn: String, val c1: Long, val c2: Long,
    val folder: String
) {
    VIDEO("🎬", "Video", "ভিডিও", "Convert, trim, mute, compress", "কনভার্ট, ট্রিম, মিউট, কম্প্রেস", 0xFF6C5CE7, 0xFF74B9FF, "Movies/Mediva"),
    AUDIO("🎵", "Audio", "অডিও", "MP3, trim, mute, split, compress", "MP3, ট্রিম, মিউট, স্প্লিট, কম্প্রেস", 0xFFD63031, 0xFFFD79A8, "Music/Mediva"),
    IMAGE("🖼️", "Image", "ইমেজ", "Compress, resize, convert, remove background", "কম্প্রেস, রিসাইজ, কনভার্ট, ব্যাকগ্রাউন্ড রিমুভ", 0xFF00B894, 0xFF55EFC4, "Pictures/Mediva"),
    DOC("📄", "Document", "ডকুমেন্ট", "DOCX to PDF", "DOCX থেকে PDF", 0xFFE17055, 0xFFFDCB6E, "Documents/Mediva")
}

enum class Tool(
    val cat: Cat, val emoji: String, val en: String, val bn: String,
    val dEn: String, val dBn: String, val mime: String
) {
    VIDEO_TO_MP3(Cat.VIDEO, "🎵", "Video to MP3", "ভিডিও থেকে MP3", "Any video format to MP3", "যেকোনো ভিডিও থেকে MP3", "video/*"),
    VIDEO_TO_MP4(Cat.VIDEO, "🎞️", "Convert to MP4", "MP4 কনভার্ট", "Any video format to MP4", "যেকোনো ভিডিও থেকে MP4", "video/*"),
    VIDEO_TRIM(Cat.VIDEO, "✂️", "Trim Video", "ভিডিও ট্রিম", "Cut start & end precisely", "শুরু ও শেষ নিখুঁতভাবে কাটুন", "video/*"),
    VIDEO_MUTE(Cat.VIDEO, "🔇", "Mute Video", "ভিডিও মিউট", "Remove the sound", "ভিডিওর সাউন্ড বাদ দিন", "video/*"),
    VIDEO_COMPRESS(Cat.VIDEO, "📦", "Compress Video", "ভিডিও কম্প্রেস", "Reach a target size", "পছন্দের সাইজে আনুন", "video/*"),
    VIDEO_DENOISE(Cat.VIDEO, "🧹", "Noise Removal", "নয়েজ রিমুভ", "Clean the sound of the video", "ভিডিওর সাউন্ডের নয়েজ পরিষ্কার করুন", "video/*"),

    AUDIO_TO_MP3(Cat.AUDIO, "🎶", "Convert to MP3", "MP3 কনভার্ট", "Any audio format to MP3", "যেকোনো অডিও থেকে MP3", "audio/*"),
    AUDIO_TRIM(Cat.AUDIO, "✂️", "Trim Audio", "অডিও ট্রিম", "Cut start & end precisely", "শুরু ও শেষ নিখুঁতভাবে কাটুন", "audio/*"),
    AUDIO_MUTE(Cat.AUDIO, "🔕", "Mute Audio Part", "অডিও মিউট", "Silence a section", "একটা অংশ নীরব করুন", "audio/*"),
    AUDIO_SPLIT(Cat.AUDIO, "🔀", "Split Audio", "অডিও স্প্লিট", "Cut into equal parts", "সমান ভাগে ভাগ করুন", "audio/*"),
    AUDIO_COMPRESS(Cat.AUDIO, "📉", "Compress Audio", "অডিও কম্প্রেস", "Reach a target size", "পছন্দের সাইজে আনুন", "audio/*"),
    AUDIO_DENOISE(Cat.AUDIO, "🧹", "Noise Removal", "নয়েজ রিমুভ", "Clean background noise", "ব্যাকগ্রাউন্ড নয়েজ পরিষ্কার করুন", "audio/*"),

    IMAGE_COMPRESS(Cat.IMAGE, "📦", "Compress Image", "ছবি কম্প্রেস", "Reach a target size in KB", "KB-তে পছন্দের সাইজে আনুন", "image/*"),
    IMAGE_RESIZE(Cat.IMAGE, "📐", "Resize Image", "ছবি রিসাইজ", "Change width & height", "প্রস্থ ও উচ্চতা বদলান", "image/*"),
    IMAGE_CONVERT(Cat.IMAGE, "🔁", "Convert Format", "ফরম্যাট বদলান", "JPG, PNG, WebP", "JPG, PNG, WebP", "image/*"),
    IMAGE_BG(Cat.IMAGE, "🪄", "Remove Background", "ব্যাকগ্রাউন্ড রিমুভ", "Transparent PNG", "স্বচ্ছ PNG বানান", "image/*"),
    IMAGE_TO_PDF(Cat.IMAGE, "📑", "Images to PDF", "ছবি থেকে PDF", "Many images, one PDF", "অনেক ছবি এক PDF-এ", "image/*"),

    DOCX_TO_PDF(Cat.DOC, "📄", "DOCX to PDF", "DOCX থেকে PDF", "Basic offline conversion", "বেসিক অফলাইন কনভার্সন", "*/*")
}

object Prefs {
    private var sp: SharedPreferences? = null
    var lang by mutableStateOf("bn")
    var theme by mutableStateOf("system")
    var kbps by mutableIntStateOf(192)
    var onlineUser by mutableStateOf("")
    var onlinePass by mutableStateOf("")
    val dirs = mutableStateMapOf<String, String>()

    fun init(ctx: Context) {
        if (sp != null) return
        val s = ctx.applicationContext.getSharedPreferences("mediva", Context.MODE_PRIVATE)
        sp = s
        lang = s.getString("lang", "bn") ?: "bn"
        theme = s.getString("theme", "system") ?: "system"
        kbps = s.getInt("kbps", 192)
        onlineUser = s.getString("online_user", "") ?: ""
        onlinePass = s.getString("online_pass", "") ?: ""
        Cat.values().forEach { dirs[it.name] = s.getString("dir_" + it.name, "") ?: "" }
    }

    @JvmName("applyLang") fun setLang(v: String) { lang = v; sp?.edit()?.putString("lang", v)?.apply() }
    @JvmName("applyTheme") fun setTheme(v: String) { theme = v; sp?.edit()?.putString("theme", v)?.apply() }
    @JvmName("applyKbps") fun setKbps(v: Int) { kbps = v; sp?.edit()?.putInt("kbps", v)?.apply() }
    fun setOnline(u: String, p: String) { onlineUser = u; onlinePass = p; sp?.edit()?.putString("online_user", u)?.putString("online_pass", p)?.apply() }
    fun dir(c: Cat): String = dirs[c.name] ?: ""
    fun setDir(c: Cat, v: String) { dirs[c.name] = v; sp?.edit()?.putString("dir_" + c.name, v)?.apply() }
}

val isBn: Boolean get() = Prefs.lang == "bn"
fun tr(en: String, bn: String) = if (isBn) bn else en

/** Shared state of the running/last task. Lives as long as the app process lives. */
object Tasks {
    var running by mutableStateOf(false)
    var current by mutableStateOf<Tool?>(null)
    var progress by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<Out>>(emptyList())
    var note by mutableStateOf<String?>(null)
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun clear() {
        if (running) return
        results = emptyList(); error = null; progress = 0f; current = null; note = null
    }

    fun cancel() { job?.cancel() }

    fun start(ctx: Context, tool: Tool, picks: List<Picked>, prm: Params) {
        if (running) return
        val app = ctx.applicationContext
        running = true; error = null; results = emptyList(); progress = 0f; current = tool; note = null
        app.startForegroundService(Intent(app, TaskService::class.java))
        job = scope.launch {
            try {
                results = Engine.process(app, tool, picks, prm) { progress = it }
            } catch (e: CancellationException) {
                error = tr("Cancelled.", "বাতিল করা হয়েছে।")
            } catch (e: Throwable) {
                error = e.message ?: e.toString()
            } finally {
                running = false
            }
        }
    }
}

/** Keeps the process alive (with a notification) while a task runs in the background. */
class TaskService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val channel = "mediva_tasks"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channel, "Mediva", NotificationManager.IMPORTANCE_LOW))
        val first = build(tr("Working…", "কাজ চলছে…"), 0, true)
        if (Build.VERSION.SDK_INT >= 35) startForeground(1, first, 0x2000)
        else startForeground(1, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.launch {
            while (Tasks.running) {
                val t = Tasks.current
                val p = (Tasks.progress * 100).toInt().coerceIn(0, 100)
                val name = if (t != null) tr(t.en, t.bn) else "Mediva"
                nm.notify(1, build("$name  $p%", p, true))
                delay(800)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            val ok = Tasks.error == null
            nm.notify(2, build(if (ok) tr("Done! Tap to open.", "সম্পন্ন! খুলতে ট্যাপ করুন।") else tr("Task failed.", "কাজ ব্যর্থ হয়েছে।"), 0, false))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(text: String, p: Int, ongoing: Boolean): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Mediva")
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
            .setContentIntent(pi)
        if (ongoing) b.setProgress(100, p, false)
        return b.build()
    }

    override fun onDestroy() {
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }
}

@Composable
fun DoubleBackExit() {
    val ctx = LocalContext.current
    var last by remember { mutableStateOf(0L) }
    BackHandler {
        val now = SystemClock.elapsedRealtime()
        if (now - last < 2000) (ctx as? Activity)?.finish()
        else {
            last = now
            Toast.makeText(ctx, tr("Press back again to exit", "বের হতে আবার ব্যাক চাপুন"), Toast.LENGTH_SHORT).show()
        }
    }
}
