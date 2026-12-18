package app.coda.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * LX Music custom-source host implemented on a hidden WebView JS engine.
 * Protocol: globalThis.lx { EVENT_NAMES, version, env, currentScriptInfo,
 * request(url, options, callback), send(event, data), on(event, handler),
 * utils { crypto, buffer, zlib } }. Sources only resolve musicUrl/lyric/pic;
 * search is done by the app itself.
 */
class LxEngine(private val appContext: Context) {
    /** Called when the WebView renderer dies / engine becomes unusable. */
    @Volatile var onEngineDied: ((String) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private var webView: WebView? = null

    @Volatile var scriptName: String = ""
    @Volatile var sources: JSONObject = JSONObject()
    @Volatile private var loaded = false

    private data class Pending(
        val resume: (String) -> Unit,
        val fail: (Throwable) -> Unit,
    )
    private val pending = ConcurrentHashMap<Int, Pending>()
    private var nextId = 1
    @Volatile private var initedCallback: ((Result<JSONObject>) -> Unit)? = null

    private inner class Bridge {
        @JavascriptInterface
        fun inited(json: String) {
            val obj = runCatching { JSONObject(json) }.getOrElse { JSONObject() }
            sources = obj.optJSONObject("sources") ?: JSONObject()
            loaded = true
            main.post { initedCallback?.invoke(Result.success(sources)) }
        }

        @JavascriptInterface
        fun result(id: Int, json: String) {
            pending.remove(id)?.let { p -> main.post { p.resume(json) } }
        }

        @JavascriptInterface
        fun error(id: Int, message: String) {
            pending.remove(id)?.let { p ->
                main.post { p.fail(Exception(message.ifBlank { "音源脚本出错" })) }
            }
        }

        @JavascriptInterface
        fun httpRequest(id: Int, url: String, optionsJson: String) {
            io.execute {
                try {
                    val opt = runCatching { JSONObject(optionsJson) }.getOrElse { JSONObject() }
                    val method = opt.optString("method", "get").uppercase()
                    val headers = mutableMapOf<String, String>()
                    opt.optJSONObject("headers")?.let { h ->
                        h.keys().forEach { k -> headers[k] = h.optString(k) }
                    }
                    var body: String? = null
                    val rawBody = opt.opt("body")
                    val form = opt.optJSONObject("form") ?: opt.optJSONObject("formData")
                    when {
                        form != null -> {
                            body = form.keys().asSequence().joinToString("&") { k ->
                                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(form.optString(k), "UTF-8")}"
                            }
                            if (headers.keys.none { it.equals("Content-Type", true) }) {
                                headers["Content-Type"] = "application/x-www-form-urlencoded"
                            }
                        }
                        rawBody is JSONObject || rawBody is org.json.JSONArray -> {
                            val ct = headers.entries.firstOrNull {
                                it.key.equals("Content-Type", true)
                            }?.value ?: ""
                            if (ct.contains("json", true)) {
                                body = rawBody.toString()
                            } else if (rawBody is JSONObject) {
                                body = rawBody.keys().asSequence().joinToString("&") { k ->
                                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(rawBody.optString(k), "UTF-8")}"
                                }
                                if (ct.isEmpty()) headers["Content-Type"] = "application/x-www-form-urlencoded"
                            } else body = rawBody.toString()
                        }
                        rawBody != null && rawBody != JSONObject.NULL -> body = rawBody.toString()
                    }
                    val timeout = opt.optInt("timeout", 15000).coerceIn(1000, 60000)
                    val resp = Http.request(url, method, headers, body, timeout)
                    val respJson = JSONObject().apply {
                        put("statusCode", resp.status)
                        put("statusMessage", "")
                        put("headers", JSONObject(resp.headers as Map<*, *>))
                        put("body", resp.body)
                        put("bodyB64", Base64.encodeToString(resp.bytes, Base64.NO_WRAP))
                    }
                    eval("__lxReqCb($id, null, ${JSONObject.quote(respJson.toString())})")
                } catch (e: Throwable) {
                    eval("__lxReqCb($id, ${JSONObject.quote(e.message ?: "network error")}, null)")
                }
            }
        }

        @JavascriptInterface
        fun md5(text: String): String = runCatching {
            MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault("")

        @JavascriptInterface
        fun randomBytesB64(size: Int): String = runCatching {
            val bytes = ByteArray(size.coerceIn(0, 4096))
            SecureRandom().nextBytes(bytes)
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun aesEncryptB64(dataB64: String, mode: String, keyB64: String, ivB64: String): String = runCatching {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val key = Base64.decode(keyB64, Base64.DEFAULT)
            val iv = if (ivB64.isEmpty()) ByteArray(0) else Base64.decode(ivB64, Base64.DEFAULT)
            val m = mode.lowercase()
            val transformation = when {
                m.contains("ecb") -> "AES/ECB/PKCS5Padding"
                m.contains("cfb") -> "AES/CFB/NoPadding"
                m.contains("ofb") -> "AES/OFB/NoPadding"
                m.contains("ctr") -> "AES/CTR/NoPadding"
                else -> "AES/CBC/PKCS5Padding"
            }
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(key, "AES")
            if (transformation.contains("ECB")) cipher.init(Cipher.ENCRYPT_MODE, keySpec)
            else cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv.copyOf(16)))
            Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun rsaEncryptB64(dataB64: String, pem: String): String = runCatching {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val keyText = pem.replace(Regex("-----\\w+ PUBLIC KEY-----"), "").replace("\\s".toRegex(), "")
            val keyBytes = Base64.decode(keyText, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, publicKey)
            val padded = ByteArray(128)
            System.arraycopy(data, 0, padded, 128 - data.size.coerceAtMost(128), data.size.coerceAtMost(128))
            Base64.encodeToString(cipher.doFinal(padded), Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun inflateB64(dataB64: String): String = runCatching {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val inflater = Inflater()
            inflater.setInput(data)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) break
                out.write(buf, 0, n)
            }
            inflater.end()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun deflateB64(dataB64: String): String = runCatching {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val deflater = Deflater()
            deflater.setInput(data)
            deflater.finish()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n == 0) break
                out.write(buf, 0, n)
            }
            deflater.end()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")

        @JavascriptInterface
        fun log(message: String) { /* script console, ignore */ }
    }

    init { main.post { ensureWebView() } }

    /** (Re)create the hidden WebView. Creation can throw on devices with a
     *  broken/missing WebView provider — never let that crash the app.
     *  A renderer-process crash (common under memory pressure mid-song)
     *  kills the whole app process unless onRenderProcessGone returns true. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): Boolean {
        if (webView != null) return true
        return runCatching {
            val wv = WebView(appContext.applicationContext)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = false
            wv.webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(
                    view: WebView?, detail: RenderProcessGoneDetail?,
                ): Boolean {
                    // Renderer died: fail in-flight calls, drop the WebView
                    // so the next load() recreates it, keep the app alive.
                    loaded = false
                    val err = Exception("音源引擎进程崩溃，已自动恢复，请重试播放")
                    pending.values.forEach { p -> main.post { p.fail(err) } }
                    pending.clear()
                    if (webView === view) webView = null
                    runCatching { view?.destroy() }
                    main.post { onEngineDied?.invoke(err.message ?: "") }
                    return true
                }
            }
            wv.addJavascriptInterface(Bridge(), "CodaBridge")
            wv.loadDataWithBaseURL("about:blank", "<html><body></body></html>", "text/html", "utf-8", null)
            webView = wv
            true
        }.getOrElse {
            CrashLog.record(appContext, "lx-webview", it, fatal = false)
            false
        }
    }

    private fun eval(js: String) {
        main.post {
            if (webView == null) ensureWebView()
            runCatching { webView?.evaluateJavascript(js, null) }
        }
    }

    fun supports(source: String, action: String): Boolean {
        val s = sources.optJSONObject(source) ?: return false
        val actions = s.optJSONArray("actions") ?: return false
        for (i in 0 until actions.length()) if (actions.optString(i) == action) return true
        return false
    }

    fun qualitys(source: String): List<String> {
        val arr = sources.optJSONObject(source)?.optJSONArray("qualitys") ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it) }
    }

    suspend fun load(script: String, info: LxScriptInfo): JSONObject {
        val ready = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            ensureWebView()
        }
        if (!ready) throw Exception("WebView 不可用，音源引擎无法启动")
        loaded = false
        scriptName = info.name
        val header = JSONObject().apply {
            put("name", info.name); put("description", info.description)
            put("version", info.version); put("author", info.author)
            put("homepage", ""); put("rawScript", script)
        }
        val bootstrap = BOOTSTRAP.replace("__SCRIPT_INFO__", header.toString())
        return withTimeout(20_000) {
            suspendCancellableCoroutine { cont ->
                initedCallback = { result ->
                    if (cont.isActive) {
                        result.fold(
                            onSuccess = { cont.resume(it) },
                            onFailure = { cont.resumeWithException(it) },
                        )
                    }
                }
                // give the WebView a moment to exist on first use
                main.postDelayed({
                    eval(bootstrap)
                    eval(
                        "try{ (function(){ $script\n })(); }catch(e){ CodaBridge.error(-1, String(e&&e.message||e)); }"
                    )
                    // if script never sends inited, surface an error
                    main.postDelayed({
                        if (!loaded && cont.isActive) {
                            cont.resumeWithException(Exception("音源脚本未完成初始化（无 inited）"))
                        }
                    }, 12_000)
                }, 300)
            }
        }
    }

    /** Call the script request handler; returns raw JSON string of the result. */
    suspend fun call(source: String, action: String, type: String?, song: Song): String {
        if (!loaded) throw Exception("音源未加载")
        val id = synchronized(this) { nextId++ }
        val payload = JSONObject().apply {
            put("source", source)
            put("action", action)
            put("info", JSONObject().apply {
                put("type", type ?: JSONObject.NULL)
                put("musicInfo", song.toMusicInfo(type ?: "320k"))
            })
        }
        return withTimeout(25_000) {
            suspendCancellableCoroutine { cont ->
                pending[id] = Pending(
                    resume = { if (cont.isActive) cont.resume(it) },
                    fail = { if (cont.isActive) cont.resumeWithException(it) },
                )
                eval("__lxCall($id, ${JSONObject.quote(payload.toString())})")
            }
        }
    }

    data class Link(val url: String, val headers: Map<String, String> = emptyMap())

    suspend fun musicUrl(song: Song, quality: String): Link {
        val q = pickQuality(song.source, quality)
        val raw = call(song.source, "musicUrl", q, song)
        // Scripts return either a plain URL string (wrapped as {value})
        // or an object like {url, headers} / {value:{url,headers}}.
        var url = ""
        var headers: Map<String, String> = emptyMap()
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        if (obj != null) {
            val valueObj = obj.optJSONObject("value")
            url = when {
                obj.optString("url").startsWith("http") -> obj.optString("url")
                valueObj != null -> valueObj.optString("url")
                else -> obj.optString("value")
            }
            val h = obj.optJSONObject("headers") ?: valueObj?.optJSONObject("headers")
            if (h != null) {
                headers = h.keys().asSequence()
                    .associateWith { k -> h.optString(k) }
                    .filterValues { it.isNotEmpty() }
            }
        } else {
            url = raw.trim().trim('"')
        }
        if (!url.startsWith("http")) throw Exception("音源未返回可播放链接")
        return Link(url, headers)
    }

    suspend fun lyric(song: Song): String? {
        if (!supports(song.source, "lyric")) return null
        val raw = call(song.source, "lyric", "music", song)
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val inner = obj.optJSONObject("value") ?: obj
        return inner.optString("lyric").ifEmpty { null }
    }

    private fun pickQuality(source: String, wanted: String): String {
        val available = qualitys(source)
        if (available.isEmpty() || wanted in available) return wanted
        val order = listOf("128k", "320k", "flac", "flac24bit", "hires")
        val wantedIdx = order.indexOf(wanted).coerceAtLeast(0)
        // highest available not above wanted, else lowest available
        val below = available.filter { order.indexOf(it) in 0..wantedIdx }
            .maxByOrNull { order.indexOf(it) }
        return below ?: available.minByOrNull { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
            ?: wanted
    }

    companion object {
        private val BOOTSTRAP = """
(function(){
  var reqCbs = {}; var reqSeq = 1; var handler = null; var initedSent = false;
  function b64ToBytes(b64){ var bin = atob(b64); var arr = new Uint8Array(bin.length);
    for (var i=0;i<bin.length;i++) arr[i]=bin.charCodeAt(i); return decorate(arr); }
  function bytesToB64(arr){ var bin=''; var CH=0x8000;
    for (var i=0;i<arr.length;i+=CH){ bin += String.fromCharCode.apply(null, arr.subarray(i, Math.min(i+CH, arr.length))); }
    return btoa(bin); }
  function decorate(arr){
    arr.toString = function(format){
      format = (format||'utf8').toLowerCase();
      if (format==='hex'){ var s=''; for(var i=0;i<arr.length;i++) s+=('0'+arr[i].toString(16)).slice(-2); return s; }
      if (format==='base64') return bytesToB64(arr);
      if (format==='binary'){ var s=''; for(var i=0;i<arr.length;i++) s+=String.fromCharCode(arr[i]); return s; }
      return new TextDecoder('utf-8').decode(arr);
    };
    return arr;
  }
  function toBytes(data){
    if (data instanceof Uint8Array) return data;
    if (Array.isArray(data)) return decorate(new Uint8Array(data));
    if (typeof data === 'string') return decorate(new TextEncoder().encode(data));
    if (data && data.buffer instanceof ArrayBuffer) return decorate(new Uint8Array(data.buffer));
    return decorate(new Uint8Array(0));
  }
  globalThis.__lxReqCb = function(id, err, respJson){
    var cb = reqCbs[id]; if (!cb) return; delete reqCbs[id];
    if (err) { cb(new Error(err), null, null); return; }
    var resp = JSON.parse(respJson);
    var body = resp.body;
    try { body = JSON.parse(resp.body); } catch(e) {}
    resp.body = body;
    resp.raw = b64ToBytes(resp.bodyB64 || '');
    resp.bytes = resp.raw;
    cb(null, resp, body);
  };
  globalThis.__lxCall = function(id, payloadJson){
    if (!handler) { CodaBridge.error(id, '音源脚本未注册 request 处理器'); return; }
    var payload = JSON.parse(payloadJson);
    Promise.resolve().then(function(){ return handler.call(globalThis.lx, payload); })
      .then(function(r){
        if (typeof r === 'string') CodaBridge.result(id, JSON.stringify({value: r}));
        else CodaBridge.result(id, JSON.stringify(r == null ? {} : r));
      }, function(e){ CodaBridge.error(id, String(e && e.message || e)); });
  };
  var lx = {
    EVENT_NAMES: { request: 'request', inited: 'inited', updateAlert: 'updateAlert' },
    version: '2.0.0',
    env: 'mobile',
    currentScriptInfo: __SCRIPT_INFO__,
    request: function(url, options, callback){
      if (typeof options === 'function') { callback = options; options = {}; }
      var id = reqSeq++;
      reqCbs[id] = callback;
      CodaBridge.httpRequest(id, String(url), JSON.stringify(options || {}));
      return function(){ delete reqCbs[id]; };
    },
    send: function(eventName, data){
      if (eventName === 'inited') {
        if (initedSent) return Promise.reject(new Error('inited already sent'));
        initedSent = true;
        CodaBridge.inited(JSON.stringify(data || {}));
        return Promise.resolve();
      }
      if (eventName === 'updateAlert') return Promise.resolve();
      return Promise.reject(new Error('The event is not supported: ' + eventName));
    },
    on: function(eventName, h){
      if (eventName !== 'request') return Promise.reject(new Error('The event is not supported: ' + eventName));
      handler = h;
      return Promise.resolve();
    },
    utils: {
      crypto: {
        md5: function(str){ return CodaBridge.md5(String(str)); },
        randomBytes: function(size){ return b64ToBytes(CodaBridge.randomBytesB64(size|0)); },
        aesEncrypt: function(buffer, mode, key, iv){
          return b64ToBytes(CodaBridge.aesEncryptB64(
            bytesToB64(toBytes(buffer)), String(mode),
            bytesToB64(toBytes(key)), iv ? bytesToB64(toBytes(iv)) : ''));
        },
        rsaEncrypt: function(buffer, key){
          return b64ToBytes(CodaBridge.rsaEncryptB64(bytesToB64(toBytes(buffer)), String(key)));
        }
      },
      buffer: {
        from: function(data, encoding){
          if (typeof data === 'string') {
            encoding = (encoding || 'utf8').toLowerCase();
            if (encoding === 'hex') {
              var arr = new Uint8Array(data.length/2);
              for (var i=0;i<arr.length;i++) arr[i]=parseInt(data.substr(i*2,2),16);
              return decorate(arr);
            }
            if (encoding === 'base64') return b64ToBytes(data);
            return decorate(new TextEncoder().encode(data));
          }
          return toBytes(data);
        },
        bufToString: function(buf, format){ return decorate(toBytes(buf)).toString(format); }
      },
      zlib: {
        inflate: function(buf){ return Promise.resolve(b64ToBytes(CodaBridge.inflateB64(bytesToB64(toBytes(buf))))); },
        deflate: function(data){ return Promise.resolve(b64ToBytes(CodaBridge.deflateB64(bytesToB64(toBytes(data))))); }
      }
    }
  };
  globalThis.lx = lx;
  globalThis.console = { log: function(){}, info: function(){}, warn: function(){}, error: function(){} };
})();
""".trimIndent()
    }
}
