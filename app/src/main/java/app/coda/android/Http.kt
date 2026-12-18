package app.coda.android

import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Http {
    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    data class Resp(
        val status: Int,
        val headers: Map<String, String>,
        val body: String,
        val bytes: ByteArray,
    )

    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Int = 15000,
        followRedirects: Boolean = true,
        maxBytes: Int = 24 * 1024 * 1024,
    ): Resp {
        var current = url
        var m = method.uppercase()
        var payload = body
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.requestMethod = m
            conn.setRequestProperty("User-Agent", UA)
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (payload != null && m != "GET" && m != "HEAD") {
                conn.doOutput = true
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload) }
            }
            val status = conn.responseCode
            val respHeaders = mutableMapOf<String, String>()
            for ((k, v) in conn.headerFields) {
                if (k != null && v.isNotEmpty()) respHeaders[k.lowercase()] = v.joinToString(", ")
            }
            if (followRedirects && status in 301..308 && status != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (!loc.isNullOrBlank()) {
                    current = URL(URL(current), loc).toString()
                    if (status == 303 || ((status == 301 || status == 302) && m == "POST")) {
                        m = "GET"; payload = null
                    }
                    return@repeat
                }
            }
            val stream = if (status in 200..399) conn.inputStream else conn.errorStream
            // Bounded read: an unbounded readBytes() on a big audio/image
            // response OOM-killed the app mid-song.
            val bytes = if (stream == null) ByteArray(0) else stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw Exception("响应过大")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            conn.disconnect()
            return Resp(status, respHeaders, String(bytes, Charsets.UTF_8), bytes)
        }
        throw Exception("重定向过多")
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val r = request(url, headers = headers)
        if (r.status !in 200..299) throw Exception("HTTP ${r.status}")
        return r.body
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun json(url: String, headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(get(url, headers))
}

/** Stream a (possibly large) audio file to disk without holding it in RAM. */
fun Http.downloadTo(
    url: String,
    dest: java.io.File,
    timeoutMs: Int = 60000,
    headers: Map<String, String> = emptyMap(),
): Long {
    var current = url
    repeat(6) {
        val conn = URL(current).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("User-Agent", UA)
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        val status = conn.responseCode
        if (status in 301..308 && status != 304) {
            val loc = conn.getHeaderField("Location")
            conn.disconnect()
            if (!loc.isNullOrBlank()) { current = URL(URL(current), loc).toString(); return@repeat }
        }
        if (status !in 200..299) { conn.disconnect(); throw Exception("HTTP $status") }
        var total = 0L
        conn.inputStream.use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 300L * 1024 * 1024) throw Exception("文件过大")
                    out.write(buf, 0, n)
                }
            }
        }
        conn.disconnect()
        return total
    }
    throw Exception("重定向过多")
}
