package app.coda.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Song(
    val source: String,          // wy / tx / kw / kg / mg
    val songmid: String,
    val name: String,
    val singer: String,
    val albumName: String = "",
    val albumId: String = "",
    val img: String = "",
    val durationSec: Int = 0,
    val hash: String = "",
    val strMediaMid: String = "",
    val albumMid: String = "",
    val songId: Long = 0,
    val copyrightId: String = "",
) {
    val key: String get() = "$source:$songmid"
    val interval: String
        get() = if (durationSec > 0) "%02d:%02d".format(durationSec / 60, durationSec % 60) else ""

    fun toJson(): JSONObject = JSONObject().apply {
        put("source", source); put("songmid", songmid); put("name", name)
        put("singer", singer); put("albumName", albumName); put("albumId", albumId)
        put("img", img); put("durationSec", durationSec); put("hash", hash)
        put("strMediaMid", strMediaMid); put("albumMid", albumMid)
        put("songId", songId); put("copyrightId", copyrightId)
    }

    /** LX protocol musicInfo (old shape) */
    fun toMusicInfo(quality: String): JSONObject = JSONObject().apply {
        put("name", name)
        put("singer", singer)
        put("source", source)
        put("songmid", songmid)
        put("interval", if (interval.isEmpty()) JSONObject.NULL else interval)
        put("albumName", albumName)
        put("img", img)
        put("albumId", albumId)
        put("typeUrl", JSONObject())
        val types = JSONArray()
        val typeMap = JSONObject()
        for (q in listOf("128k", "320k", "flac", "flac24bit")) {
            types.put(JSONObject().put("type", q).put("size", JSONObject.NULL).apply {
                if (hash.isNotEmpty()) put("hash", hash)
            })
            typeMap.put(q, JSONObject().put("size", JSONObject.NULL).apply {
                if (hash.isNotEmpty()) put("hash", hash)
            })
        }
        put("types", types)
        put("_types", typeMap)
        if (hash.isNotEmpty()) put("hash", hash)
        if (strMediaMid.isNotEmpty()) put("strMediaMid", strMediaMid)
        if (albumMid.isNotEmpty()) put("albumMid", albumMid)
        if (songId != 0L) put("songId", songId)
        if (copyrightId.isNotEmpty()) put("copyrightId", copyrightId)
    }

    companion object {
        fun fromJson(o: JSONObject): Song = Song(
            source = o.optString("source"), songmid = o.optString("songmid"),
            name = o.optString("name"), singer = o.optString("singer"),
            albumName = o.optString("albumName"), albumId = o.optString("albumId"),
            img = o.optString("img"), durationSec = o.optInt("durationSec"),
            hash = o.optString("hash"), strMediaMid = o.optString("strMediaMid"),
            albumMid = o.optString("albumMid"), songId = o.optLong("songId"),
            copyrightId = o.optString("copyrightId"),
        )
    }
}

data class LxScriptInfo(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val fileName: String,
    var sourcesJson: String = "{}",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("version", version)
        put("author", author); put("description", description)
        put("fileName", fileName); put("sourcesJson", sourcesJson)
    }
    companion object {
        fun fromJson(o: JSONObject) = LxScriptInfo(
            o.optString("id"), o.optString("name"), o.optString("version"),
            o.optString("author"), o.optString("description"),
            o.optString("fileName"), o.optString("sourcesJson", "{}"),
        )
    }
}

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("coda", Context.MODE_PRIVATE)
    private val scriptDir = File(context.filesDir, "scripts").apply { mkdirs() }

    var quality: String
        get() = prefs.getString("quality", "320k") ?: "320k"
        set(v) = prefs.edit().putString("quality", v).apply()

    var activeScriptId: String
        get() = prefs.getString("activeScript", "") ?: ""
        set(v) = prefs.edit().putString("activeScript", v).apply()

    fun loadSongs(key: String): MutableList<Song> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) out.add(Song.fromJson(arr.getJSONObject(i)))
        return out
    }

    fun saveSongs(key: String, songs: List<Song>) {
        val arr = JSONArray()
        songs.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun loadScripts(): MutableList<LxScriptInfo> {
        val raw = prefs.getString("scripts", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val out = mutableListOf<LxScriptInfo>()
        for (i in 0 until arr.length()) out.add(LxScriptInfo.fromJson(arr.getJSONObject(i)))
        return out
    }

    fun saveScripts(scripts: List<LxScriptInfo>) {
        val arr = JSONArray()
        scripts.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("scripts", arr.toString()).apply()
    }

    fun writeScript(fileName: String, text: String) {
        File(scriptDir, fileName).writeText(text)
    }

    fun readScript(fileName: String): String? =
        File(scriptDir, fileName).takeIf { it.exists() }?.readText()

    fun deleteScript(fileName: String) {
        File(scriptDir, fileName).delete()
    }
}

fun parseScriptHeader(script: String): Map<String, String> {
    val out = mutableMapOf<String, String>()
    val head = script.take(4000)
    val comment = Regex("""/\*([\s\S]*?)\*/""").find(head)?.groupValues?.get(1) ?: return out
    for (line in comment.lines()) {
        val m = Regex("""@(\w+)\s+(.+)""").find(line.trim().trimStart('*').trim()) ?: continue
        out[m.groupValues[1]] = m.groupValues[2].trim()
    }
    return out
}
