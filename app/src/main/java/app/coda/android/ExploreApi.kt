package app.coda.android

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Explore / collection / comment APIs. NetEase public endpoints are the
 * backbone (recommendations, categories, playlist/album/artist pages,
 * comments); other platforms fall back to search-based collections.
 */
object ExploreApi {
    private val wyHeaders = mapOf("Referer" to "https://music.163.com")

    val categories = listOf(
        "全部", "华语", "欧美", "日语", "韩语", "粤语",
        "流行", "摇滚", "民谣", "电子", "说唱", "爵士",
        "古典", "轻音乐", "ACG", "治愈", "运动", "夜晚",
    )

    private fun https(u: String) = u.replace("http://", "https://")

    private fun wySong(s: JSONObject): Song {
        val artists = s.optJSONArray("artists") ?: s.optJSONArray("ar")
        val singer = buildString {
            if (artists != null) for (j in 0 until artists.length()) {
                if (j > 0) append("、")
                append(artists.getJSONObject(j).optString("name"))
            }
        }
        val album = s.optJSONObject("album") ?: s.optJSONObject("al")
        return Song(
            source = "wy",
            songmid = s.optLong("id").toString(),
            name = s.optString("name"),
            singer = singer,
            albumName = album?.optString("name") ?: "",
            albumId = album?.optLong("id")?.toString() ?: "",
            img = https(album?.optString("picUrl") ?: ""),
            durationSec = ((s.optLong("duration").takeIf { it > 0 }
                ?: s.optLong("dt")) / 1000).toInt(),
        )
    }

    private fun wySongs(arr: JSONArray?): List<Song> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            if (s.optLong("id") != 0L) out.add(wySong(s))
        }
        return out
    }

    // ---- recommendations ----

    fun recommendedPlaylists(limit: Int = 12): List<CollectionInfo> {
        val json = Http.json(
            "https://music.163.com/api/personalized/playlist?limit=$limit", wyHeaders)
        val arr = json.optJSONArray("result") ?: return emptyList()
        val out = mutableListOf<CollectionInfo>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            out.add(CollectionInfo(
                id = p.optLong("id").toString(), kind = "playlist",
                name = p.optString("name"), cover = https(p.optString("picUrl")),
                subtitle = p.optString("copywriter"),
                trackCount = p.optInt("trackCount"),
                playCount = p.optDouble("playCount").toLong(),
            ))
        }
        return out
    }

    fun newSongs(): List<Song> {
        val json = Http.json("https://music.163.com/api/personalized/newsong", wyHeaders)
        val arr = json.optJSONArray("result") ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until arr.length()) {
            val song = arr.getJSONObject(i).optJSONObject("song") ?: continue
            out.add(wySong(song))
        }
        return out
    }

    fun categoryPlaylists(cat: String, limit: Int = 30): List<CollectionInfo> {
        val json = Http.json(
            "https://music.163.com/api/playlist/list?cat=${Http.enc(cat)}&order=hot&limit=$limit&offset=0",
            wyHeaders)
        val arr = json.optJSONArray("playlists") ?: return emptyList()
        val out = mutableListOf<CollectionInfo>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val tags = p.optJSONArray("tags")
            val tagText = buildString {
                if (tags != null) for (j in 0 until tags.length()) {
                    if (j > 0) append(" · ")
                    append(tags.optString(j))
                }
            }
            out.add(CollectionInfo(
                id = p.optLong("id").toString(), kind = "playlist",
                name = p.optString("name"), cover = https(p.optString("coverImgUrl")),
                subtitle = tagText, description = p.optString("description"),
                trackCount = p.optInt("trackCount"),
                playCount = p.optDouble("playCount").toLong(),
            ))
        }
        return out
    }

    // ---- collection detail ----

    /** Returns (info-with-description, songs). */
    fun collectionDetail(info: CollectionInfo): Pair<CollectionInfo, List<Song>> =
        when (info.kind) {
            "playlist", "toplist" -> playlistDetail(info)
            "album" -> albumDetail(info)
            "artist" -> artistDetail(info)
            else -> info to emptyList()
        }

    private fun playlistDetail(info: CollectionInfo): Pair<CollectionInfo, List<Song>> {
        val json = Http.json(
            "https://music.163.com/api/playlist/detail?id=${info.id}", wyHeaders)
        var result = json.optJSONObject("result")
        var songs = wySongs(result?.optJSONArray("tracks"))
        if (songs.isEmpty()) {
            // Some charts/playlists return no tracks on the legacy endpoint;
            // fall back to the v3 detail endpoint instead of an empty page.
            runCatching {
                val v3 = Http.json(
                    "https://music.163.com/api/v3/playlist/detail?id=${info.id}", wyHeaders)
                val pl = v3.optJSONObject("playlist")
                val v3Songs = wySongs(pl?.optJSONArray("tracks"))
                if (v3Songs.isNotEmpty()) { result = pl; songs = v3Songs }
            }
        }
        if (result == null) return info to songs
        val creator = result?.optJSONObject("creator")?.optString("nickname") ?: ""
        return info.copy(
            name = (result?.optString("name") ?: "").ifEmpty { info.name },
            cover = https(result?.optString("coverImgUrl") ?: "").ifEmpty { info.cover },
            subtitle = if (creator.isNotEmpty()) "by $creator" else info.subtitle,
            description = result?.optString("description") ?: "",
            trackCount = songs.size,
            playCount = result?.optDouble("playCount")?.toLong() ?: 0L,
        ) to songs
    }

    private fun albumDetail(info: CollectionInfo): Pair<CollectionInfo, List<Song>> {
        runCatching {
            val json = Http.json("https://music.163.com/api/album/${info.id}", wyHeaders)
            val album = json.optJSONObject("album")
            val songs = wySongs(json.optJSONArray("songs"))
            if (album != null && songs.isNotEmpty()) {
                val artist = album.optJSONObject("artist")?.optString("name") ?: info.subtitle
                return info.copy(
                    name = album.optString("name").ifEmpty { info.name },
                    cover = https(album.optString("picUrl")).ifEmpty { info.cover },
                    subtitle = artist,
                    description = album.optString("description"),
                    trackCount = songs.size,
                ) to songs
            }
        }
        // Fallback (album endpoint is risk-controlled in some networks):
        // search the album name and keep matching tracks.
        val found = MusicApi.search("wy", "${info.name} ${info.subtitle}".trim(), 1)
            .filter { it.albumName.contains(info.name) || info.name.contains(it.albumName) }
        return info.copy(trackCount = found.size) to
            found.ifEmpty { MusicApi.search("wy", info.name, 1) }
    }

    private fun artistDetail(info: CollectionInfo): Pair<CollectionInfo, List<Song>> {
        val json = Http.json("https://music.163.com/api/artist/${info.id}", wyHeaders)
        val artist = json.optJSONObject("artist")
        val songs = wySongs(json.optJSONArray("hotSongs"))
        val alias = artist?.optJSONArray("alias")?.optString(0) ?: ""
        return info.copy(
            name = artist?.optString("name")?.ifEmpty { info.name } ?: info.name,
            cover = https(artist?.optString("picUrl") ?: "").ifEmpty { info.cover },
            subtitle = alias,
            description = artist?.optString("briefDesc") ?: "",
            trackCount = artist?.optInt("musicSize") ?: songs.size,
        ) to songs
    }

    // ---- aggregate search (NetEase types) ----

    data class Aggregate(
        val albums: List<CollectionInfo>,
        val artists: List<CollectionInfo>,
        val playlists: List<CollectionInfo>,
    )

    fun aggregateSearch(keyword: String): Aggregate {
        fun query(type: Int): JSONObject? = runCatching {
            Http.json(
                "https://music.163.com/api/v1/search/get?s=${Http.enc(keyword)}&type=$type&offset=0&limit=12",
                wyHeaders,
            ).optJSONObject("result")
        }.getOrNull()

        val albums = mutableListOf<CollectionInfo>()
        query(10)?.optJSONArray("albums")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                albums.add(CollectionInfo(
                    id = a.optLong("id").toString(), kind = "album",
                    name = a.optString("name"), cover = https(a.optString("picUrl")),
                    subtitle = a.optJSONObject("artist")?.optString("name") ?: "",
                    trackCount = a.optInt("size"),
                ))
            }
        }
        val artists = mutableListOf<CollectionInfo>()
        query(100)?.optJSONArray("artists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                artists.add(CollectionInfo(
                    id = a.optLong("id").toString(), kind = "artist",
                    name = a.optString("name"),
                    cover = https(a.optString("picUrl").ifEmpty { a.optString("img1v1Url") }),
                    subtitle = a.optJSONArray("alias")?.optString(0) ?: "",
                    trackCount = a.optInt("musicSize"),
                ))
            }
        }
        val playlists = mutableListOf<CollectionInfo>()
        query(1000)?.optJSONArray("playlists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                playlists.add(CollectionInfo(
                    id = p.optLong("id").toString(), kind = "playlist",
                    name = p.optString("name"), cover = https(p.optString("coverImgUrl")),
                    subtitle = p.optJSONObject("creator")?.optString("nickname") ?: "",
                    trackCount = p.optInt("trackCount"),
                    playCount = p.optDouble("playCount").toLong(),
                ))
            }
        }
        return Aggregate(albums, artists, playlists)
    }

    // ---- official charts （排行榜） ----

    fun toplists(): List<CollectionInfo> {
        val json = Http.json("https://music.163.com/api/toplist", wyHeaders)
        val arr = json.optJSONArray("list") ?: return emptyList()
        val out = mutableListOf<CollectionInfo>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            if (c.optLong("id") == 0L) continue
            out.add(CollectionInfo(
                id = c.optLong("id").toString(), kind = "toplist",
                name = c.optString("name"),
                cover = https(c.optString("coverImgUrl")),
                subtitle = c.optString("updateFrequency"),
                description = c.optString("description"),
                trackCount = c.optInt("trackCount"),
                playCount = c.optDouble("playCount").toLong(),
            ))
        }
        return out
    }

    /** The four main official charts, if the toplist endpoint is unreachable. */
    fun fallbackToplists(): List<CollectionInfo> = listOf(
        CollectionInfo("19723756", "toplist", "飙升榜", subtitle = "每日更新"),
        CollectionInfo("3779629", "toplist", "新歌榜", subtitle = "每日更新"),
        CollectionInfo("2884035", "toplist", "原创榜", subtitle = "每周四更新"),
        CollectionInfo("3778678", "toplist", "热歌榜", subtitle = "每日更新"),
    )

    // ---- comments ----

    fun comments(song: Song, page: Int = 1): List<SongComment> {
        if (song.source != "wy") return emptyList()
        val offset = (page - 1) * 20
        val json = Http.json(
            "https://music.163.com/api/v1/resource/comments/R_SO_4_${song.songmid}?limit=20&offset=$offset",
            wyHeaders)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val out = mutableListOf<SongComment>()
        fun addAll(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val user = c.optJSONObject("user")
                out.add(SongComment(
                    user = user?.optString("nickname") ?: "听众",
                    avatar = https(user?.optString("avatarUrl") ?: ""),
                    content = c.optString("content"),
                    likedCount = c.optLong("likedCount"),
                    timeText = c.optLong("time").takeIf { it > 0 }
                        ?.let { fmt.format(Date(it)) } ?: "",
                ))
            }
        }
        if (page == 1) addAll(json.optJSONArray("hotComments"))
        addAll(json.optJSONArray("comments"))
        return out.distinctBy { it.user + it.content }
    }

    // ---- lyrics with translation / romaji ----

    data class LyricBundle(val raw: String?, val translation: String?, val romaji: String?)

    fun lyricBundle(song: Song): LyricBundle {
        if (song.source == "wy") {
            runCatching {
                val json = Http.json(
                    "https://music.163.com/api/song/lyric?id=${song.songmid}&lv=1&tv=1&rv=1",
                    wyHeaders)
                return LyricBundle(
                    raw = json.optJSONObject("lrc")?.optString("lyric"),
                    translation = json.optJSONObject("tlyric")?.optString("lyric"),
                    romaji = json.optJSONObject("romalrc")?.optString("lyric"),
                )
            }
        }
        return LyricBundle(MusicApi.lyric(song), null, null)
    }
}
