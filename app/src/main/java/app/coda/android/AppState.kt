package app.coda.android

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.random.Random

class AppState(private val context: Context, val scope: CoroutineScope) {
    val store = Store(context)
    val lx = LxEngine(context)

    var tab by mutableIntStateOf(0) // 0 search, 1 library, 2 sources
    var showNowPlaying by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    // search
    var keyword by mutableStateOf("")
    var platform by mutableStateOf("wy")
    val results = mutableStateListOf<Song>()
    var searching by mutableStateOf(false)
    var searchPage by mutableIntStateOf(1)

    // library
    val favorites = mutableStateListOf<Song>().apply { addAll(store.loadSongs("favorites")) }
    val recent = mutableStateListOf<Song>().apply { addAll(store.loadSongs("recent")) }
    val queue = mutableStateListOf<Song>()
    var queueIndex by mutableIntStateOf(-1)

    // scripts
    val scripts = mutableStateListOf<LxScriptInfo>().apply { addAll(store.loadScripts()) }
    var activeScriptId by mutableStateOf(store.activeScriptId)
    var quality by mutableStateOf(store.quality)
    var lxReady by mutableStateOf(false)
    var lxStatus by mutableStateOf("未导入音源")

    // playback
    var current by mutableStateOf<Song?>(null)
    var isPlaying by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(0) // 0 off, 1 all, 2 one
    var lyrics by mutableStateOf<List<LyricLine>>(emptyList())
    var lyricsLoading by mutableStateOf(false)

    private var player: ExoPlayer? = null
    private var resolveJob: Job? = null
    private var lyricJob: Job? = null

    init {
        val active = scripts.firstOrNull { it.id == activeScriptId }
        if (active != null) {
            scope.launch { runCatching { loadScript(active, silent = true) } }
        }
    }

    fun toast(msg: String) { message = msg }

    private fun ensurePlayer(onReady: (ExoPlayer) -> Unit) {
        PlaybackService.playerInstance?.let {
            attachPlayer(it)
            onReady(it)
            return
        }
        PlaybackService.onServiceReady = { p ->
            attachPlayer(p)
            onReady(p)
        }
        ContextCompat.startForegroundService(
            context, Intent(context, PlaybackService::class.java)
        )
    }

    private var listenerAttached = false
    private fun attachPlayer(p: ExoPlayer) {
        player = p
        if (listenerAttached) return
        listenerAttached = true
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                isPlaying = p.isPlayingSafe
                if (state == Player.STATE_ENDED) onTrackEnded()
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                toast("播放失败：${error.errorCodeName}，换个音源或音质试试")
                isPlaying = false
            }
        })
    }

    fun pollPosition() {
        player?.let {
            positionMs = it.currentPosition.coerceAtLeast(0)
            durationMs = it.duration.let { d -> if (d > 0) d else 0L }
            isPlaying = it.isPlayingSafe
        }
    }

    fun search(resetPage: Boolean = true) {
        if (keyword.isBlank()) return
        if (resetPage) searchPage = 1
        searching = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    MusicApi.search(platform, keyword.trim(), searchPage)
                }
                if (resetPage) results.clear()
                results.addAll(list)
                if (list.isEmpty()) toast("没搜到，换个关键词或平台")
            } catch (e: Exception) {
                toast("搜索失败：${e.message}")
            } finally {
                searching = false
            }
        }
    }

    fun playFromList(list: List<Song>, index: Int) {
        queue.clear(); queue.addAll(list)
        playAt(index)
    }

    fun playSong(song: Song) {
        val idx = queue.indexOfFirst { it.key == song.key }
        if (idx >= 0) playAt(idx) else {
            queue.clear(); queue.add(song); playAt(0)
        }
    }

    fun addToQueue(song: Song) {
        if (queue.none { it.key == song.key }) queue.add(song)
        toast("已加入队列")
    }

    fun playAt(index: Int) {
        if (index !in queue.indices) return
        queueIndex = index
        val song = queue[index]
        current = song
        lyrics = emptyList()
        addRecent(song)
        loadLyrics(song)
        resolveJob?.cancel()
        busy = true
        resolveJob = scope.launch {
            try {
                val url = resolveUrl(song)
                ensurePlayer { p ->
                    p.setMediaItem(mediaItemFor(song, url))
                    p.prepare()
                    p.play()
                    isPlaying = true
                }
            } catch (e: Exception) {
                toast(e.message ?: "取链失败")
                isPlaying = false
            } finally {
                busy = false
            }
        }
    }

    private suspend fun resolveUrl(song: Song): String {
        var lxError: String? = null
        if (lxReady && lx.supports(song.source, "musicUrl")) {
            try {
                return lx.musicUrl(song, quality)
            } catch (e: Exception) {
                lxError = e.message
            }
        }
        MusicApi.builtinUrl(song)?.let { return it }
        throw Exception(
            when {
                lxError != null -> "音源取链失败：$lxError"
                !lxReady -> "这个平台需要先导入 LX 音源（音源页可一键导入 Dialen）"
                else -> "当前音源不支持这个平台，换个音源试试"
            }
        )
    }

    private fun onTrackEnded() {
        when {
            repeatMode == 2 -> playAt(queueIndex)
            queue.isEmpty() -> isPlaying = false
            shuffle -> playAt(Random.nextInt(queue.size))
            queueIndex + 1 < queue.size -> playAt(queueIndex + 1)
            repeatMode == 1 -> playAt(0)
            else -> isPlaying = false
        }
    }

    fun togglePlay() {
        val p = player
        if (p == null) {
            current?.let { playSong(it) }
            return
        }
        if (p.isPlayingSafe) { p.pause(); isPlaying = false }
        else {
            if (p.playbackState == Player.STATE_IDLE && current != null) playAt(queueIndex)
            else { p.play(); isPlaying = true }
        }
    }

    fun next() {
        if (queue.isEmpty()) return
        val idx = if (shuffle) Random.nextInt(queue.size)
        else (queueIndex + 1).mod(queue.size)
        playAt(idx)
    }

    fun previous() {
        if (queue.isEmpty()) return
        if (positionMs > 3000) { player?.seekTo(0); return }
        playAt((queueIndex - 1).mod(queue.size))
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms)
        positionMs = ms
    }

    fun toggleFavorite(song: Song) {
        val idx = favorites.indexOfFirst { it.key == song.key }
        if (idx >= 0) { favorites.removeAt(idx); toast("已取消收藏") }
        else { favorites.add(0, song); toast("已收藏") }
        store.saveSongs("favorites", favorites)
    }

    fun isFavorite(song: Song?): Boolean =
        song != null && favorites.any { it.key == song.key }

    private fun addRecent(song: Song) {
        recent.removeAll { it.key == song.key }
        recent.add(0, song)
        while (recent.size > 100) recent.removeAt(recent.lastIndex)
        store.saveSongs("recent", recent)
    }

    fun clearRecent() {
        recent.clear(); store.saveSongs("recent", recent)
    }

    private fun loadLyrics(song: Song) {
        lyricJob?.cancel()
        lyricsLoading = true
        lyricJob = scope.launch {
            try {
                var raw: String? = null
                if (lxReady) raw = runCatching { lx.lyric(song) }.getOrNull()
                if (raw.isNullOrBlank()) {
                    raw = withContext(Dispatchers.IO) { MusicApi.lyric(song) }
                }
                if (current?.key == song.key) {
                    lyrics = if (raw.isNullOrBlank()) emptyList() else parseLrc(raw)
                }
            } catch (e: Exception) {
                if (current?.key == song.key) lyrics = emptyList()
            } finally {
                lyricsLoading = false
            }
        }
    }

    // ---- LX scripts ----

    suspend fun loadScript(info: LxScriptInfo, silent: Boolean = false) {
        val text = store.readScript(info.fileName)
            ?: throw Exception("音源文件不存在")
        lxStatus = "加载 ${info.name}…"
        val sources = lx.load(text, info)
        info.sourcesJson = sources.toString()
        store.saveScripts(scripts)
        activeScriptId = info.id
        store.activeScriptId = info.id
        lxReady = true
        val names = sources.keys().asSequence().joinToString(" / ")
        lxStatus = "${info.name} 已启用（$names）"
        if (!silent) toast(lxStatus)
    }

    fun activateScript(info: LxScriptInfo) {
        scope.launch {
            try { loadScript(info) }
            catch (e: Exception) {
                lxReady = false
                lxStatus = "加载失败：${e.message}"
                toast(lxStatus)
            }
        }
    }

    fun importScriptText(text: String, fallbackName: String) {
        if (text.length > 5_000_000) { toast("音源文件过大"); return }
        val header = parseScriptHeader(text)
        val name = header["name"]?.ifBlank { null } ?: fallbackName
        val id = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        val fileName = "$id.js"
        store.writeScript(fileName, text)
        val info = LxScriptInfo(
            id = id, name = name,
            version = header["version"] ?: "",
            author = header["author"] ?: "",
            description = header["description"] ?: "",
            fileName = fileName,
        )
        scripts.removeAll { it.id == id }
        scripts.add(0, info)
        store.saveScripts(scripts)
        activateScript(info)
    }

    fun importScriptUrl(url: String) {
        if (!url.startsWith("http")) { toast("链接不对"); return }
        busy = true
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { Http.get(url) }
                importScriptText(text, url.substringAfterLast('/').removeSuffix(".js"))
            } catch (e: Exception) {
                toast("导入失败：${e.message}")
            } finally { busy = false }
        }
    }

    fun deleteScript(info: LxScriptInfo) {
        scripts.removeAll { it.id == info.id }
        store.deleteScript(info.fileName)
        store.saveScripts(scripts)
        if (activeScriptId == info.id) {
            activeScriptId = ""; store.activeScriptId = ""
            lxReady = false; lxStatus = "未导入音源"
        }
    }

    fun updateQuality(q: String) {
        quality = q; store.quality = q
    }
}
