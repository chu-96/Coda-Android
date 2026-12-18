package app.coda.android

import org.json.JSONObject

object MusicApi {
    val platforms = listOf(
        "wy" to "网易云", "tx" to "QQ音乐", "kw" to "酷我", "kg" to "酷狗",
    )

    fun search(platform: String, keyword: String, page: Int = 1): List<Song> = when (platform) {
        "wy" -> searchWy(keyword, page)
        "tx" -> searchTx(keyword, page)
        "kw" -> searchKw(keyword, page)
        "kg" -> searchKg(keyword, page)
        else -> emptyList()
    }

    private fun searchWy(keyword: String, page: Int): List<Song> {
        val offset = (page - 1) * 30
        val url = "https://music.163.com/api/v1/search/get?s=${Http.enc(keyword)}&type=1&offset=$offset&limit=30"
        val json = Http.json(url, mapOf("Referer" to "https://music.163.com"))
        val songs = json.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until songs.length()) {
            val s = songs.getJSONObject(i)
            val artists = s.optJSONArray("artists")
            val singer = buildString {
                if (artists != null) for (j in 0 until artists.length()) {
                    if (j > 0) append("、")
                    append(artists.getJSONObject(j).optString("name"))
                }
            }
            val album = s.optJSONObject("album")
            out.add(
                Song(
                    source = "wy",
                    songmid = s.optLong("id").toString(),
                    name = s.optString("name"),
                    singer = singer,
                    albumName = album?.optString("name") ?: "",
                    albumId = album?.optLong("id")?.toString() ?: "",
                    img = (album?.optString("picUrl") ?: "").replace("http://", "https://"),
                    durationSec = (s.optLong("duration") / 1000).toInt(),
                )
            )
        }
        return out
    }

    private fun searchTx(keyword: String, page: Int): List<Song> {
        val legacy = runCatching { searchTxLegacy(keyword, page) }.getOrElse { emptyList() }
        if (legacy.isNotEmpty()) return legacy
        return searchTxMusicu(keyword, page)
    }

    private fun searchTxMusicu(keyword: String, page: Int): List<Song> {
        val payload = JSONObject().apply {
            put("comm", JSONObject().put("ct", 24).put("cv", 0))
            put("search", JSONObject().apply {
                put("method", "DoSearchForQQMusicDesktop")
                put("module", "music.search.SearchCgiService")
                put("param", JSONObject().apply {
                    put("num_per_page", 30); put("page_num", page)
                    put("query", keyword); put("search_type", 0)
                })
            })
        }
        val resp = Http.request(
            "https://u.y.qq.com/cgi-bin/musicu.fcg", "POST",
            mapOf("Referer" to "https://y.qq.com", "Content-Type" to "application/json"),
            payload.toString(),
        )
        val list = JSONObject(resp.body).optJSONObject("search")
            ?.optJSONObject("data")?.optJSONObject("body")
            ?.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val s = list.getJSONObject(i)
            val singers = s.optJSONArray("singer")
            val singer = buildString {
                if (singers != null) for (j in 0 until singers.length()) {
                    if (j > 0) append("、")
                    append(singers.getJSONObject(j).optString("name"))
                }
            }
            val album = s.optJSONObject("album")
            val albumMid = album?.optString("mid") ?: ""
            out.add(
                Song(
                    source = "tx",
                    songmid = s.optString("mid"),
                    name = s.optString("name"),
                    singer = singer,
                    albumName = album?.optString("name") ?: "",
                    albumId = album?.optLong("id")?.toString() ?: "",
                    img = if (albumMid.isNotEmpty())
                        "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else "",
                    durationSec = s.optInt("interval"),
                    strMediaMid = s.optJSONObject("file")?.optString("media_mid") ?: "",
                    albumMid = albumMid,
                    songId = s.optLong("id"),
                )
            )
        }
        return out
    }

    private fun searchTxLegacy(keyword: String, page: Int): List<Song> {
        val url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&n=30&p=$page&w=${Http.enc(keyword)}&cr=1&g_tk=5381"
        val json = Http.json(url, mapOf("Referer" to "https://y.qq.com"))
        val list = json.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
            ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val s = list.getJSONObject(i)
            val singers = s.optJSONArray("singer")
            val singer = buildString {
                if (singers != null) for (j in 0 until singers.length()) {
                    if (j > 0) append("、")
                    append(singers.getJSONObject(j).optString("name"))
                }
            }
            val albumMid = s.optString("albummid")
            out.add(
                Song(
                    source = "tx",
                    songmid = s.optString("songmid"),
                    name = s.optString("songname"),
                    singer = singer,
                    albumName = s.optString("albumname"),
                    albumId = s.optLong("albumid").toString(),
                    img = if (albumMid.isNotEmpty())
                        "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else "",
                    durationSec = s.optInt("interval"),
                    strMediaMid = s.optString("strMediaMid"),
                    albumMid = albumMid,
                    songId = s.optLong("songid"),
                )
            )
        }
        return out
    }

    private fun searchKw(keyword: String, page: Int): List<Song> {
        val pn = page - 1
        val url = "http://search.kuwo.cn/r.s?all=${Http.enc(keyword)}&ft=music&itemset=web_2013&client=kt&pn=$pn&rn=30&rformat=json&encoding=utf8"
        val text = Http.get(url)
        val json = JSONObject(text)
        val list = json.optJSONArray("abslist") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until list.length()) {
            val s = list.getJSONObject(i)
            val rid = s.optString("MUSICRID").removePrefix("MUSIC_")
            val pic = s.optString("web_albumpic_short")
            out.add(
                Song(
                    source = "kw",
                    songmid = rid,
                    name = cleanHtml(s.optString("SONGNAME")),
                    singer = cleanHtml(s.optString("ARTIST")),
                    albumName = cleanHtml(s.optString("ALBUM")),
                    albumId = s.optString("ALBUMID"),
                    img = if (pic.isNotEmpty()) "https://img1.kuwo.cn/star/albumcover/$pic" else "",
                    durationSec = s.optString("DURATION").toIntOrNull() ?: 0,
                )
            )
        }
        return out
    }

    private fun searchKg(keyword: String, page: Int): List<Song> {
        val primary = runCatching { searchKgMobile(keyword, page) }.getOrElse { emptyList() }
        if (primary.isNotEmpty()) return primary
        val url = "https://songsearch.kugou.com/song_search_v2?keyword=${Http.enc(keyword)}&page=$page&pagesize=30&platform=WebFilter"
        val json = Http.json(url, mapOf("Referer" to "https://www.kugou.com"))
        val lists = json.optJSONObject("data")?.optJSONArray("lists") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until lists.length()) {
            val s = lists.getJSONObject(i)
            val img = s.optString("Image").replace("{size}", "240")
            out.add(
                Song(
                    source = "kg",
                    songmid = s.optString("FileHash"),
                    name = cleanHtml(s.optString("SongName")),
                    singer = cleanHtml(s.optString("SingerName")),
                    albumName = cleanHtml(s.optString("AlbumName")),
                    albumId = s.optString("AlbumID"),
                    img = img,
                    durationSec = s.optInt("Duration"),
                    hash = s.optString("FileHash"),
                )
            )
        }
        return out
    }

    private fun searchKgMobile(keyword: String, page: Int): List<Song> {
        val url = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${Http.enc(keyword)}&page=$page&pagesize=30&showtype=1"
        val json = Http.json(url)
        val info = json.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until info.length()) {
            val s = info.getJSONObject(i)
            val img = s.optString("imgurl").replace("{size}", "240")
            out.add(
                Song(
                    source = "kg",
                    songmid = s.optString("hash"),
                    name = cleanHtml(s.optString("songname")),
                    singer = cleanHtml(s.optString("singername")),
                    albumName = cleanHtml(s.optString("album_name")),
                    albumId = s.optString("album_id"),
                    img = img,
                    durationSec = s.optInt("duration"),
                    hash = s.optString("hash"),
                )
            )
        }
        return out
    }

    private fun cleanHtml(s: String): String =
        s.replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").trim()

    /** Built-in fallback URL (NetEase outer link). Others need an LX source. */
    fun builtinUrl(song: Song): String? = when (song.source) {
        "wy" -> "https://music.163.com/song/media/outer/url?id=${song.songmid}.mp3"
        else -> null
    }

    fun lyric(song: Song): String? = try {
        when (song.source) {
            "wy" -> {
                val json = Http.json(
                    "https://music.163.com/api/song/lyric?id=${song.songmid}&lv=1&tv=1",
                    mapOf("Referer" to "https://music.163.com"),
                )
                json.optJSONObject("lrc")?.optString("lyric")
            }
            "tx" -> {
                val json = Http.json(
                    "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${song.songmid}&format=json&nobase64=1&g_tk=5381",
                    mapOf("Referer" to "https://y.qq.com/portal/player.html"),
                )
                json.optString("lyric").ifEmpty { null }
            }
            "kw" -> {
                val json = Http.json(
                    "http://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${song.songmid}",
                )
                val list = json.optJSONObject("data")?.optJSONArray("lrclist") ?: null
                if (list == null) null else buildString {
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        val t = item.optString("time").toDoubleOrNull() ?: continue
                        val mm = (t / 60).toInt(); val ss = t - mm * 60
                        append("[%02d:%05.2f]%s\n".format(mm, ss, item.optString("lineLyric")))
                    }
                }
            }
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}

data class LyricWord(val startMs: Long, val text: String)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val translation: String = "",
    val romaji: String = "",
)

/** Parses LRC, keeping <mm:ss.xx> word timings when present (enhanced LRC / TTML-style). */
fun parseLrc(raw: String): List<LyricLine> {
    val out = mutableListOf<LyricLine>()
    val timeRe = Regex("""\[(\d{1,3}):(\d{1,2}(?:\.\d{1,3})?)]""")
    val wordRe = Regex("""<(\d{1,3}):(\d{1,2}(?:\.\d{1,3})?)>([^<]*)""")
    for (line in raw.lineSequence().take(3000)) {
        val matches = timeRe.findAll(line).toList()
        if (matches.isEmpty()) continue
        val body = line.replace(timeRe, "")
        val words = wordRe.findAll(body).map { m ->
            LyricWord(
                (m.groupValues[1].toLong() * 60_000 + m.groupValues[2].toDouble() * 1000).toLong(),
                m.groupValues[3],
            )
        }.filter { it.text.isNotEmpty() }.toList()
        val text = body.replace(Regex("""<\d{1,3}:\d{1,2}(?:\.\d{1,3})?>"""), "").trim()
        if (text.isEmpty()) continue
        for (m in matches) {
            val t = (m.groupValues[1].toLong() * 60_000 +
                m.groupValues[2].toDouble() * 1000).toLong()
            out.add(LyricLine(t, text, if (matches.size == 1) words else emptyList()))
        }
    }
    return out.sortedBy { it.timeMs }
}

/** Merges translation / romaji LRC into the main lines by nearest timestamp. */
fun mergeLyrics(
    main: List<LyricLine>,
    translationRaw: String?,
    romajiRaw: String?,
): List<LyricLine> {
    if (main.isEmpty()) return main
    val trans = translationRaw?.let { parseLrc(it) } ?: emptyList()
    val roma = romajiRaw?.let { parseLrc(it) } ?: emptyList()
    if (trans.isEmpty() && roma.isEmpty()) return main
    fun nearest(list: List<LyricLine>, t: Long): String {
        var best: LyricLine? = null
        var bestDiff = Long.MAX_VALUE
        for (l in list) {
            val d = kotlin.math.abs(l.timeMs - t)
            if (d < bestDiff) { bestDiff = d; best = l }
        }
        return if (best != null && bestDiff <= 800) best.text else ""
    }
    return main.map { line ->
        line.copy(
            translation = nearest(trans, line.timeMs),
            romaji = nearest(roma, line.timeMs),
        )
    }
}
