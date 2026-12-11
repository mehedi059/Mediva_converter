package com.mehedi.mediva

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** Online AI noise removal through a free Auphonic account. Any failure makes the app fall back to offline cleaning. */
object Auphonic {
    private const val BASE = "https://auphonic.com"

    private fun auth(user: String, pass: String) =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(), Base64.NO_WRAP)

    private fun get(url: String, a: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.setRequestProperty("Authorization", a)
        c.setRequestProperty("User-Agent", "Mediva")
        if (c.responseCode == 401) throw IllegalStateException(tr("wrong username or password", "ইউজারনেম বা পাসওয়ার্ড ভুল"))
        if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    suspend fun denoise(src: File, user: String, pass: String, prog: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val a = auth(user, pass)
        val bnd = "----mediva${System.nanoTime()}"
        fun field(n: String, v: String) = "--$bnd\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n"
        val head = (field("denoise", "true") + field("action", "start") + field("title", "Mediva") +
            "--$bnd\r\nContent-Disposition: form-data; name=\"input_file\"; filename=\"audio.mp3\"\r\nContent-Type: audio/mpeg\r\n\r\n").toByteArray()
        val tail = "\r\n--$bnd--\r\n".toByteArray()

        // 1) upload and start
        val c = URL("$BASE/api/simple/productions.json").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 20000; c.readTimeout = 120000
        c.setRequestProperty("Authorization", a)
        c.setRequestProperty("User-Agent", "Mediva")
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$bnd")
        c.setFixedLengthStreamingMode(head.size.toLong() + src.length() + tail.size)
        c.outputStream.use { os ->
            os.write(head)
            src.inputStream().use { ins ->
                val buf = ByteArray(32 * 1024)
                var sent = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val n = ins.read(buf)
                    if (n < 0) break
                    os.write(buf, 0, n)
                    sent += n
                    prog(0.3f * sent / src.length().coerceAtLeast(1))
                }
            }
            os.write(tail)
        }
        if (c.responseCode == 401) throw IllegalStateException(tr("wrong username or password", "ইউজারনেম বা পাসওয়ার্ড ভুল"))
        val body = (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
        val uuid = JSONObject(body).getJSONObject("data").getString("uuid")

        // 2) wait until the production is done
        var downloadUrl = ""
        var waited = 0
        while (waited < 1500) {
            coroutineContext.ensureActive()
            delay(5000); waited += 5
            val d = JSONObject(get("$BASE/api/production/$uuid.json", a)).getJSONObject("data")
            val status = d.optInt("status", -1)
            prog(0.3f + 0.6f * (1f - 1f / (1f + waited / 40f)))
            if (status == 2) throw IllegalStateException(d.optString("error_message", "processing error"))
            if (status == 3) {
                val outs = d.getJSONArray("output_files")
                for (i in 0 until outs.length()) {
                    val u = outs.getJSONObject(i).optString("download_url", "")
                    if (u.isNotEmpty()) { downloadUrl = u; break }
                }
                break
            }
        }
        if (downloadUrl.isEmpty()) throw IllegalStateException(tr("online service took too long", "অনলাইন সার্ভিস অনেক সময় নিচ্ছে"))

        // 3) download the cleaned file
        val dc = URL(downloadUrl).openConnection() as HttpURLConnection
        dc.connectTimeout = 20000; dc.readTimeout = 60000
        dc.setRequestProperty("Authorization", a)
        dc.setRequestProperty("User-Agent", "Mediva")
        if (dc.responseCode != 200) throw IllegalStateException("download HTTP ${dc.responseCode}")
        val out = File(src.parentFile, "auph_${System.nanoTime()}.mp3")
        dc.inputStream.use { ins -> out.outputStream().use { ins.copyTo(it) } }
        prog(1f)
        out
    }
}
