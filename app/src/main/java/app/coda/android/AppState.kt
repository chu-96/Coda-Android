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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

class AppState(private val context: Context, parentScope: CoroutineScope) {
    // Own supervised scope: an uncaught exception in any launch (incl.
    // Errors that catch(Exception) misses) must toast + log, not crash.
    val scope: CoroutineScope = CoroutineScope(
        parentScope.coroutineContext + SupervisorJob() +
            CoroutineExceptionHandler { _, e ->
                if (e !is CancellationException) {
                    CrashLog.record(context, "coroutine", e, fatal = false)
                    message = "出错了：${e.message ?: e.javaClass.simpleName}"
                    busy = false; searching = false
                }
            }
    )
    val store = Store(context)
    val lx = LxEngine(context)

    var tab by mutableIntStateOf(0) // 0 search, 1 library, 2 sources
    var showNowPlaying by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var crashSummary by mutableStateOf(CrashLog.summary(context))
    fun refreshCrashLog() { crashSummary = CrashLog.summary(context) }
    fun crashLogFull(): String = CrashLog.full(context)
    fun clearCrashLog() { CrashLog.clear(context); crashSummary = null }
    var busy by mutableStateOf(false)

    // search
    var keyword by mutableStateOf("")
    var platform by mutableStateOf("wy")
    val results = mutableStateListOf<Song>()
    var searching by mutableStateOf(false)
    var searchPage by mutableIntStateOf(1)

    // library
    val favorites = mutableStateListOf<Song>().apply { addAll(runCatching { store.loadSongs("favorites") }.getOrDefault(emptyList())) }
    val recent = mutableStateListOf<Song>().apply { addAll(runCatching { store.loadSongs("recent") }.getOrDefault(emptyList())) }
    val queue = mutableStateListOf<Song>()
    var queueIndex by mutableIntStateOf(-1)

    // scripts
    val scripts = mutableStateListOf<LxScriptInfo>().apply { addAll(runCatching { store.loadScripts() }.getOrDefault(emptyList())) }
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

    // explore / collections
    var exploreLoading by mutableStateOf(false)
    val recommended = mutableStateListOf<CollectionInfo>()
    val newSongs = mutableStateListOf<Song>()
    var exploreCategory by mutableStateOf("全部")
    val categoryPlaylists = mutableStateListOf<CollectionInfo>()
    var aggregate by mutableStateOf<ExploreApi.Aggregate?>(null)

    // navigation stack of collection pages
    val pageStack = mutableStateListOf<CollectionInfo>()
    var pageSongs by mutableStateOf<List<Song>>(emptyList())
    var pageLoading by mutableStateOf(false)
    var showReport by mutableStateOf(false)
    var showDownloads by mutableStateOf(false)
    var showToplists by mutableStateOf(false)
    val toplists = mutableStateListOf<CollectionInfo>()
    var toplistsLoading by mutableStateOf(false)

    // comments
    val comments = mutableStateListOf<SongComment>()
    var commentsLoading by mutableStateOf(false)
    var commentPage by mutableIntStateOf(1)

    // local playlists / saved / downloads / stats
    val localPlaylists = mutableStateListOf<LocalPlaylist>()
        .apply { addAll(runCatching { store.loadLocalPlaylists() }.getOrDefault(emptyList())) }
    val savedCollections = mutableStateListOf<CollectionInfo>()
        .apply { addAll(runCatching { store.loadSavedCollections() }.getOrDefault(emptyList())) }
    val downloads = mutableStateListOf<Song>().apply { addAll(runCatching { store.loadDownloads() }.getOrDefault(emptyList())) }
    val downloading = mutableStateListOf<String>()
    val records = mutableStateListOf<PlayRecord>().apply { addAll(runCatching { store.loadRecords() }.getOrDefault(emptyList())) }
    var crossfadeSec by mutableIntStateOf(store.crossfadeSec)
    private var crossfadeTriggeredFor: String? = null
    private var lastPollPos = 0L
    private var lastRecordSave = 0L

    private var player: ExoPlayer? = null
    private var resolveJob: Job? = null
    private var lyricJob: Job? = null
    private var crossfadeJob: Job? = null
    private var retryCount = 0
    private var retryForKey: String? = null

    init {
        lx.onEngineDied = { msg ->
            lxReady = false
            lxStatus = msg
            toast(msg)
            // auto-reload the active script into a fresh WebView
            scripts.firstOrNull { it.id == activeScriptId }?.let { info ->
                scope.launch { runCatching { loadScript(info, silent = true) } }
            }
        }
        val active = scripts.firstOrNull { it.id == activeScriptId }
        if (active != null) {
            scope.launch { runCatching { loadScript(active, silent = true) } }
        }
    }

    fun toast(msg: String) { message = msg }

    private var serviceStarting = false
    private val pendingPlayerCallbacks = mutableListOf<(ExoPlayer) -> Unit>()

    private fun ensurePlayer(onReady: (ExoPlayer) -> Unit) {
        PlaybackService.playerInstance?.let {
            attachPlayer(it)
            onReady(it)
            return
        }
        // Queue callbacks instead of overwriting onServiceReady, and start
        // the service only once: repeated startForegroundService() calls
        // each re-arm Android's 5s startForeground deadline.
        pendingPlayerCallbacks += onReady
        if (serviceStarting || PlaybackService.instance != null) return
        serviceStarting = true
        PlaybackService.onServiceReady = { p ->
            serviceStarting = false
            attachPlayer(p)
            val callbacks = pendingPlayerCallbacks.toList()
            pendingPlayerCallbacks.clear()
            callbacks.forEach { runCatching { it(p) } }
        }
        runCatching {
            ContextCompat.startForegroundService(
                context, Intent(context, PlaybackService::class.java)
            )
        }.onFailure {
            serviceStarting = false
            pendingPlayerCallbacks.clear()
            CrashLog.record(context, "fgs", it, fatal = false)
            toast("播放服务启动失败：${it.message}")
            busy = false
        }
        // Watchdog: if the service died before signalling ready, don't
        // wedge ensurePlayer forever.
        scope.launch {
            kotlinx.coroutines.delay(8_000)
            if (serviceStarting && PlaybackService.playerInstance == null) {
                serviceStarting = false
                pendingPlayerCallbacks.clear()
                busy = false
                toast("播放服务启动超时，请重试")
            }
        }
    }

    private var listenerAttached = false
    private fun attachPlayer(p: ExoPlayer) {
        player = p
        if (listenerAttached) return
        listenerAttached = true
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                runCatching {
                    isPlaying = p.isPlayingSafe
                    if (state == Player.STATE_READY) retryCount = 0
                    if (state == Player.STATE_ENDED) onTrackEnded()
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // URL expired / network drop mid-song: re-resolve and resume
                // at the same position, up to 2 retries per track.
                val song = current
                val pos = runCatching { p.currentPosition }.getOrDefault(0L)
                if (song != null && retryCount < 2) {
                    retryCount++
                    retryForKey = song.key
                    toast("播放中断，正在重试（$retryCount/2）…")
                    scope.launch {
                        kotlinx.coroutines.delay(800L * retryCount)
                        if (current?.key != song.key) return@launch
                        runCatching {
                            val url = resolveUrl(song)
                            ensurePlayer { np ->
                                np.setMediaItem(mediaItemFor(song, url))
                                np.prepare()
                                if (pos > 0) np.seekTo(pos)
                                np.play()
                                isPlaying = true
                            }
                        }.onFailure {
                            toast("播放失败：${error.errorCodeName}，换个音源或音质试试")
                            isPlaying = false
                        }
                    }
                } else {
                    toast("播放失败：${error.errorCodeName}，换个音源或音质试试")
                    isPlaying = false
                }
            }
        })
    }

    fun pollPosition() {
        // Never let the 200ms poll crash the app (e.g. player released when
        // the service was stopped by the system / notification swipe).
        if (player != null && PlaybackService.playerInstance !== player) {
            player = PlaybackService.playerInstance
            listenerAttached = false
            player?.let { attachPlayer(it) }
        }
        runCatching { pollPositionInner() }
    }

    private fun pollPositionInner() {
        player?.let { p ->
            positionMs = p.currentPosition.coerceAtLeast(0)
            durationMs = p.duration.let { d -> if (d > 0) d else 0L }
            isPlaying = p.isPlayingSafe
            // listening stats: credit real elapsed playback
            if (p.isPlayingSafe && lastPollPos > 0) {
                val delta = positionMs - lastPollPos
                if (delta in 1..3000) {
                    records.lastOrNull()?.let { rec ->
                        if (rec.songKey == current?.key) {
                            rec.listenedSec += delta / 1000
                            val now = System.currentTimeMillis()
                            if (now - lastRecordSave > 15000) {
                                lastRecordSave = now
                                val snapshot = records.toList()
                                scope.launch(Dispatchers.IO) {
                                    runCatching { store.saveRecords(snapshot) }
                                }
                            }
                        }
                    }
                }
            }
            lastPollPos = positionMs
            // AutoMix-lite: crossfade into the next track
            val remain = durationMs - positionMs
            if (crossfadeSec > 0 && p.isPlayingSafe && durationMs > 30_000 &&
                positionMs > durationMs / 2 &&
                remain in 1..(crossfadeSec * 1000L) &&
                crossfadeTriggeredFor != current?.key && queue.size > 1 &&
                crossfadeJob?.isActive != true
            ) {
                crossfadeTriggeredFor = current?.key
                val fromKey = current?.key
                crossfadeJob = scope.launch {
                    try {
                        val steps = 10
                        for (i in steps downTo 1) {
                            if (current?.key != fromKey) return@launch
                            player?.volume = i.toFloat() / steps
                            kotlinx.coroutines.delay((crossfadeSec * 1000L) / steps)
                        }
                        if (current?.key != fromKey || player?.isPlayingSafe != true) {
                            return@launch
                        }
                        crossfadeJob = null // next()->playAt must not cancel us
                        next()
                        for (i in 1..steps) {
                            player?.volume = i.toFloat() / steps
                            kotlinx.coroutines.delay(120)
                        }
                    } finally {
                        runCatching { player?.volume = 1f }
                    }
                }
            }
        }
    }

    fun setCrossfade(sec: Int) {
        crossfadeSec = sec
        store.crossfadeSec = sec
        if (sec == 0) {
            crossfadeJob?.cancel(); crossfadeJob = null
            runCatching { player?.volume = 1f }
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
                if (resetPage) {
                    results.clear()
                    aggregate = null
                    scope.launch {
                        aggregate = runCatching {
                            withContext(Dispatchers.IO) {
                                ExploreApi.aggregateSearch(keyword.trim())
                            }
                        }.getOrNull()
                    }
                }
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
        comments.clear(); commentPage = 1
        lastPollPos = 0
        crossfadeJob?.cancel(); crossfadeJob = null
        if (retryForKey != song.key) retryCount = 0
        runCatching { player?.volume = 1f }
        records.add(PlayRecord(song.key, song.name, song.singer, song.img,
            System.currentTimeMillis()))
        while (records.size > 2000) records.removeAt(0)
        val snapshot = records.toList()
        scope.launch(Dispatchers.IO) { runCatching { store.saveRecords(snapshot) } }
        addRecent(song)
        loadLyrics(song)
        resolveJob?.cancel()
        busy = true
        resolveJob = scope.launch {
            try {
                val url = resolveUrl(song)
                if (current?.key != song.key) return@launch
                ensurePlayer { p ->
                    runCatching {
                        p.setMediaItem(mediaItemFor(song, url))
                        p.prepare()
                        p.play()
                        isPlaying = true
                    }.onFailure { toast("播放失败：${it.message}") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                CrashLog.record(context, "resolve", e, fatal = false)
                toast((e.message ?: "取链失败").lineSequence().first().take(40))
                isPlaying = false
            } finally {
                busy = false
            }
        }
    }

    fun downloadFile(song: Song): File =
        File(File(context.filesDir, "downloads").apply { mkdirs() },
            song.key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".audio")

    fun isDownloaded(song: Song): Boolean =
        downloadFile(song).let { it.exists() && it.length() > 0 }

    /**
     * Resolve a playable URL with layered fallbacks:
     * local file -> LX source for the song's own platform -> cross-platform
     * match (NetEase, then QQ/Kuwo/Kugou) resolved via LX -> NetEase outer
     * link. Aggregate sources fail with a wall of per-source errors; the
     * user only ever sees one short line, details go to the crash log.
     */
    private suspend fun resolveUrl(song: Song): String {
        downloadFile(song).let { if (it.exists() && it.length() > 0) return it.absolutePath }
        val failures = mutableListOf<String>()

        suspend fun tryLx(target: Song): String? {
            if (!lxReady || !lx.supports(target.source, "musicUrl")) return null
            return try {
                val link = lx.musicUrl(target, quality)
                PlaybackService.registerHeaders(link.url, link.headers)
                link.url
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add("${target.source}: ${e.message?.lineSequence()?.firstOrNull()}")
                null
            }
        }

        tryLx(song)?.let { return it }

        // Cross-platform: find the same recording elsewhere and resolve
        // that. NetEase first (outer-link fallback exists), then QQ/Kuwo/Kugou.
        var matchedWy: Song? = null
        if (lxReady) {
            for (platform in listOf("wy", "tx", "kw", "kg")) {
                if (platform == song.source) continue
                val match = withContext(Dispatchers.IO) {
                    runCatching { matchOnPlatform(song, platform) }.getOrNull()
                } ?: continue
                if (platform == "wy") matchedWy = match
                tryLx(match)?.let { return it }
            }
        }

        // Last resort: NetEase outer link (original or matched recording).
        MusicApi.builtinUrl(song)?.let { return it }
        matchedWy?.let { MusicApi.builtinUrl(it)?.let { url -> return url } }

        if (failures.isNotEmpty()) {
            CrashLog.record(
                context, "resolve-fail",
                Exception(failures.joinToString(" | ").take(500)), fatal = false,
            )
        }
        throw Exception(
            if (!lxReady) "先在音源页导入音源再播放"
            else "这首歌暂时播不了，换一首或换个音源试试"
        )
    }

    /** Fuzzy same-recording search on another platform. Blocking; call on IO. */
    private fun matchOnPlatform(song: Song, platform: String): Song? {
        val cleanTitle = cleanForMatch(song.name)
        if (cleanTitle.isEmpty()) return null
        val firstSinger = song.singer.split('、', '/', '&', ',', '，')
            .firstOrNull()?.trim().orEmpty()
        val queries = listOf(
            listOf(cleanTitle, firstSinger).filter { it.isNotEmpty() }.joinToString(" "),
            cleanTitle,
        ).distinct()
        var best: Song? = null
        var bestScore = 0
        for (q in queries) {
            val candidates = runCatching { MusicApi.search(platform, q, 1) }
                .getOrDefault(emptyList())
            for (c in candidates) {
                val score = matchScore(song, c)
                if (score > bestScore) { bestScore = score; best = c }
            }
            if (bestScore >= 80) break
        }
        return if (bestScore >= 55) best else null
    }

    private fun matchScore(orig: Song, cand: Song): Int {
        val a = cleanForMatch(orig.name)
        val b = cleanForMatch(cand.name)
        if (a.isEmpty() || b.isEmpty()) return 0
        var score = when {
            a == b -> 50
            a.contains(b) || b.contains(a) -> 32
            else -> return 0
        }
        val singersA = orig.singer.split('、', '/', '&', ',', '，')
            .map { cleanForMatch(it) }.filter { it.isNotEmpty() }
        val singersB = cand.singer.split('、', '/', '&', ',', '，')
            .map { cleanForMatch(it) }.filter { it.isNotEmpty() }
        score += when {
            singersA.any { it in singersB } -> 30
            singersA.any { x -> singersB.any { y -> x.contains(y) || y.contains(x) } } -> 16
            singersA.isEmpty() || singersB.isEmpty() -> 8
            else -> 0
        }
        score += when {
            orig.durationSec <= 0 || cand.durationSec <= 0 -> 8
            else -> when (kotlin.math.abs(orig.durationSec - cand.durationSec)) {
                in 0..3 -> 20
                in 4..8 -> 12
                in 9..15 -> 5
                else -> 0
            }
        }
        return score
    }

    /** Strip version tags / feat. / punctuation so titles compare cleanly. */
    private fun cleanForMatch(raw: String): String = raw
        .replace(Regex("""[（(【\[][^）)】\]]*[）)】\]]"""), " ")
        .replace(Regex("""(?i)\bfeat\.?\b.*$"""), " ")
        .replace(Regex("""(?i)\b(live|remix|伴奏|纯音乐|dj版|sped up|slowed)\b"""), " ")
        .lowercase()
        .replace(Regex("""[\s\-_·・:：'’"“”.,，。!！?？~～|/\\]+"""), "")
        .trim()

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
        runCatching {
            if (p.isPlayingSafe) {
                crossfadeJob?.cancel(); crossfadeJob = null
                p.volume = 1f
                p.pause(); isPlaying = false
            } else {
                if (p.playbackState == Player.STATE_IDLE && current != null) playAt(queueIndex)
                else if (p.playbackState == Player.STATE_ENDED && current != null) playAt(queueIndex)
                else { p.play(); isPlaying = true }
            }
        }.onFailure { current?.let { playAt(queueIndex.coerceAtLeast(0)) } }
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
        crossfadeTriggeredFor = null
        runCatching { player?.seekTo(ms.coerceAtLeast(0)) }
        positionMs = ms.coerceAtLeast(0)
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
                val bundle = withContext(Dispatchers.IO) {
                    runCatching { ExploreApi.lyricBundle(song) }.getOrNull()
                }
                if (raw.isNullOrBlank()) raw = bundle?.raw
                if (current?.key == song.key) {
                    lyrics = if (raw.isNullOrBlank()) emptyList()
                    else mergeLyrics(parseLrc(raw), bundle?.translation, bundle?.romaji)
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

    // ---- explore ----

    fun loadExplore() {
        if (exploreLoading) return
        exploreLoading = true
        scope.launch {
            try {
                val (rec, fresh, cat) = withContext(Dispatchers.IO) {
                    Triple(
                        runCatching { ExploreApi.recommendedPlaylists() }.getOrDefault(emptyList()),
                        runCatching { ExploreApi.newSongs() }.getOrDefault(emptyList()),
                        runCatching { ExploreApi.categoryPlaylists(exploreCategory) }
                            .getOrDefault(emptyList()),
                    )
                }
                recommended.clear(); recommended.addAll(rec)
                newSongs.clear(); newSongs.addAll(fresh)
                categoryPlaylists.clear(); categoryPlaylists.addAll(cat)
            } catch (e: Exception) {
                // keep whatever already loaded
            } finally { exploreLoading = false }
        }
    }

    fun loadCategory(cat: String) {
        exploreCategory = cat
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { ExploreApi.categoryPlaylists(cat) }.getOrDefault(emptyList())
            }
            if (exploreCategory == cat) {
                categoryPlaylists.clear(); categoryPlaylists.addAll(list)
            }
        }
    }

    fun loadToplists() {
        if (toplistsLoading || toplists.isNotEmpty()) return
        toplistsLoading = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    runCatching { ExploreApi.toplists() }.getOrDefault(emptyList())
                }
                toplists.clear()
                toplists.addAll(list.ifEmpty { ExploreApi.fallbackToplists() })
            } catch (e: Exception) {
                if (toplists.isEmpty()) toplists.addAll(ExploreApi.fallbackToplists())
            } finally { toplistsLoading = false }
        }
    }

    // ---- collection pages ----

    fun openCollection(info: CollectionInfo) {
        pageStack.add(info)
        pageSongs = emptyList()
        if (info.kind == "local") {
            val local = localPlaylists.firstOrNull { it.id == info.id }
            pageSongs = local?.songs?.toList() ?: emptyList()
            return
        }
        pageLoading = true
        scope.launch {
            try {
                val (detail, songs) = withContext(Dispatchers.IO) {
                    ExploreApi.collectionDetail(info)
                }
                if (pageStack.lastOrNull()?.key == info.key) {
                    pageStack[pageStack.lastIndex] = detail
                    pageSongs = songs
                    if (songs.isEmpty()) toast("这个榜单暂时没拉到歌曲，稍后再试")
                }
            } catch (e: Exception) {
                toast("打开失败：${e.message}")
            } finally { pageLoading = false }
        }
    }

    fun openAlbumOf(song: Song) {
        if (song.source == "wy" && song.albumId.isNotEmpty()) {
            openCollection(CollectionInfo(
                id = song.albumId, kind = "album", name = song.albumName,
                cover = song.img, subtitle = song.singer,
            ))
        } else {
            keyword = song.albumName.ifEmpty { song.name }
            platform = song.source
            tab = 1
            search()
        }
    }

    fun openArtistOf(song: Song) {
        scope.launch {
            val artist = withContext(Dispatchers.IO) {
                runCatching { ExploreApi.aggregateSearch(song.singer).artists.firstOrNull() }
                    .getOrNull()
            }
            if (artist != null) openCollection(artist)
            else {
                keyword = song.singer; platform = song.source; tab = 1; search()
            }
        }
    }

    fun closePage() {
        if (pageStack.isNotEmpty()) pageStack.removeAt(pageStack.lastIndex)
        pageSongs = emptyList()
    }

    fun toggleSaveCollection(info: CollectionInfo) {
        val idx = savedCollections.indexOfFirst { it.key == info.key }
        if (idx >= 0) { savedCollections.removeAt(idx); toast("已取消收藏歌单") }
        else { savedCollections.add(0, info); toast("已收藏到资料库") }
        store.saveSavedCollections(savedCollections)
    }

    fun isSavedCollection(info: CollectionInfo): Boolean =
        savedCollections.any { it.key == info.key }

    // ---- local playlists ----

    fun createLocalPlaylist(name: String): LocalPlaylist {
        val pl = LocalPlaylist(
            id = System.currentTimeMillis().toString(),
            name = name.ifBlank { "我的歌单 ${localPlaylists.size + 1}" },
        )
        localPlaylists.add(0, pl)
        store.saveLocalPlaylists(localPlaylists)
        return pl
    }

    fun addToLocalPlaylist(pl: LocalPlaylist, song: Song) {
        if (pl.songs.none { it.key == song.key }) pl.songs.add(song)
        store.saveLocalPlaylists(localPlaylists)
        toast("已加入「${pl.name}」")
    }

    fun deleteLocalPlaylist(pl: LocalPlaylist) {
        localPlaylists.removeAll { it.id == pl.id }
        store.saveLocalPlaylists(localPlaylists)
    }

    // ---- comments ----

    fun loadComments(reset: Boolean = true) {
        val song = current ?: return
        if (commentsLoading) return
        if (reset) { commentPage = 1; comments.clear() }
        commentsLoading = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    runCatching { ExploreApi.comments(song, commentPage) }
                        .getOrDefault(emptyList())
                }
                comments.addAll(list)
                if (list.isEmpty() && reset) {
                    toast(if (song.source == "wy") "暂无评论" else "评论目前只支持网易云歌曲")
                }
            } finally { commentsLoading = false }
        }
    }

    // ---- downloads ----

    fun downloadSong(song: Song) {
        if (isDownloaded(song)) { toast("已下载"); return }
        if (song.key in downloading) return
        downloading.add(song.key)
        scope.launch {
            try {
                val url = resolveUrl(song)
                withContext(Dispatchers.IO) {
                    // stream to disk: whole-file-in-RAM OOM-crashed on FLAC
                    val tmp = java.io.File(downloadFile(song).path + ".part")
                    val n = Http.downloadTo(url, tmp, headers = PlaybackService.headersFor(url))
                    if (n < 1024) { tmp.delete(); throw Exception("下载内容异常") }
                    tmp.renameTo(downloadFile(song))
                }
                if (downloads.none { it.key == song.key }) downloads.add(0, song)
                store.saveDownloads(downloads)
                toast("已下载「${song.name}」")
            } catch (e: Exception) {
                toast("下载失败，换个音源试试")
            } finally { downloading.remove(song.key) }
        }
    }

    fun deleteDownload(song: Song) {
        downloadFile(song).delete()
        downloads.removeAll { it.key == song.key }
        store.saveDownloads(downloads)
    }

    fun downloadAll(songs: List<Song>) {
        songs.take(50).forEach { downloadSong(it) }
        toast("开始下载 ${minOf(songs.size, 50)} 首")
    }
}
