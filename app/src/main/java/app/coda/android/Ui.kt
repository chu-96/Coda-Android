package app.coda.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private val coverCache = ConcurrentHashMap<String, Bitmap>()

@Composable
fun rememberCover(url: String): Bitmap? {
    val state by produceState<Bitmap?>(initialValue = coverCache[url], url) {
        if (url.isEmpty()) { value = null; return@produceState }
        coverCache[url]?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Http.request(url, timeoutMs = 10000).bytes
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    val scaled = if (bmp.width > 600) {
                        Bitmap.createScaledBitmap(bmp, 600, 600 * bmp.height / bmp.width, true)
                    } else bmp
                    coverCache[url] = scaled
                    scaled
                } else null
            }.getOrNull()
        }
    }
    return state
}

@Composable
fun Cover(url: String, size: Int, corner: Int = 8) {
    val bmp = rememberCover(url)
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(corner.dp))
            .background(Color(0xFF2A2A33)),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text("♪", color = Color.White.copy(alpha = 0.6f), fontSize = (size / 2).sp)
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    state: AppState,
    isCurrent: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song.img, 52)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onBackground,
            )
            Text(
                listOf(song.singer, song.albumName).filter { it.isNotEmpty() }.joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (song.interval.isNotEmpty()) {
            Text(song.interval, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { state.toggleFavorite(song) }) {
            Text(if (state.isFavorite(song)) "♥" else "♡", fontSize = 18.sp)
        }
        TextButton(onClick = { state.addToQueue(song) }) { Text("＋", fontSize = 18.sp) }
    }
}

@Composable
fun SearchScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        Text(
            "Coda", fontSize = 32.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp),
        )
        Text(
            "好的音乐，没有围墙", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.keyword,
                onValueChange = { state.keyword = it },
                placeholder = { Text("搜歌曲 / 歌手") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { state.search() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { state.search() }) { Text("搜索") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((id, label) in MusicApi.platforms) {
                FilterChip(
                    selected = state.platform == id,
                    onClick = {
                        state.platform = id
                        if (state.keyword.isNotBlank()) state.search()
                    },
                    label = { Text(label) },
                )
            }
        }
        if (!state.lxReady) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("还没导入音源：网易云可直接听，QQ/酷我/酷狗需要 LX 音源取链。")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { state.importScriptUrl(DIALEN_URL) }) {
                        Text("一键导入 Dialen 音源")
                    }
                }
            }
        }
        if (state.searching) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            if (state.results.isEmpty() && state.recent.isNotEmpty()) {
                item {
                    Text("最近播放", fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(16.dp))
                }
                items(state.recent.take(20), key = { "r" + it.key }) { song ->
                    SongRow(song, state, state.current?.key == song.key) {
                        state.playFromList(state.recent.toList(), state.recent.indexOf(song))
                    }
                }
            }
            itemsIndexed(state.results, key = { _, s -> s.key }) { index, song ->
                SongRow(song, state, state.current?.key == song.key) {
                    state.playFromList(state.results.toList(), index)
                }
            }
            if (state.results.isNotEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = {
                            state.searchPage += 1
                            state.search(resetPage = false)
                        }) { Text("加载更多") }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(state: AppState) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("资料库", fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(16.dp))
        }
        item { SectionTitle("收藏 (${state.favorites.size})") }
        if (state.favorites.isEmpty()) item { EmptyHint("点歌曲右边的 ♡ 收藏") }
        itemsIndexed(state.favorites, key = { _, s -> "f" + s.key }) { index, song ->
            SongRow(song, state, state.current?.key == song.key) {
                state.playFromList(state.favorites.toList(), index)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle("最近播放 (${state.recent.size})") }
                if (state.recent.isNotEmpty()) {
                    TextButton(onClick = { state.clearRecent() }) { Text("清空") }
                }
            }
        }
        if (state.recent.isEmpty()) item { EmptyHint("听过的歌会出现在这里") }
        itemsIndexed(state.recent, key = { _, s -> "r" + s.key }) { index, song ->
            SongRow(song, state, state.current?.key == song.key) {
                state.playFromList(state.recent.toList(), index)
            }
        }
        item { SectionTitle("播放队列 (${state.queue.size})") }
        if (state.queue.isEmpty()) item { EmptyHint("队列是空的") }
        itemsIndexed(state.queue, key = { i, s -> "q$i" + s.key }) { index, song ->
            SongRow(song, state, index == state.queueIndex) { state.playAt(index) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 18.sp,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}

@Composable
fun EmptyHint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

const val DIALEN_URL = "https://gcore.jsdelivr.net/gh/liuyunss/LX-source@master/dialen.js"

@Composable
fun SourcesScreen(state: AppState, onPickFile: () -> Unit) {
    var urlInput by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text("音源", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(state.lxStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("音质", fontWeight = FontWeight.Bold)
                Row(
                    Modifier.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (q in listOf("128k", "320k", "flac", "flac24bit")) {
                        FilterChip(
                            selected = state.quality == q,
                            onClick = { state.updateQuality(q) },
                            label = { Text(q) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { state.importScriptUrl(DIALEN_URL) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("一键导入 Dialen 音源（网易/QQ/酷狗等）") }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = urlInput, onValueChange = { urlInput = it },
                    placeholder = { Text("LX 音源 .js 链接") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { state.importScriptUrl(urlInput.trim()) }) {
                        Text("从链接导入")
                    }
                    OutlinedButton(onClick = onPickFile) { Text("从文件导入") }
                }
                Spacer(Modifier.height(16.dp))
                Text("已导入 (${state.scripts.size})", fontWeight = FontWeight.Bold)
            }
        }
        items(state.scripts, key = { it.id }) { info ->
            val active = info.id == state.activeScriptId && state.lxReady
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                ),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        info.name + if (info.version.isNotEmpty()) "  v${info.version}" else "",
                        fontWeight = FontWeight.Bold,
                    )
                    if (info.description.isNotEmpty()) {
                        Text(info.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val srcNames = remember(info.sourcesJson) {
                        runCatching {
                            org.json.JSONObject(info.sourcesJson).keys().asSequence()
                                .joinToString(" / ")
                        }.getOrDefault("")
                    }
                    if (srcNames.isNotEmpty()) {
                        Text("支持平台：$srcNames", style = MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        if (!active) {
                            TextButton(onClick = { state.activateScript(info) }) { Text("启用") }
                        } else {
                            Text("使用中", Modifier.padding(8.dp),
                                color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(onClick = { state.deleteScript(info) }) { Text("删除") }
                    }
                }
            }
        }
        item {
            Text(
                "兼容 LX Music 自定义音源脚本协议。音源只负责取播放链接，搜索由 App 内置平台接口完成。VIP 歌曲能否播放取决于音源与你的账号权益。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
fun MiniPlayer(state: AppState) {
    val song = state.current ?: return
    val progress = if (state.durationMs > 0)
        state.positionMs.toFloat() / state.durationMs else 0f
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { state.showNowPlaying = true }
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.15f))) {
            Box(
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(2.dp)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(song.img, 44)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium)
                Text(song.singer, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.busy) CircularProgressIndicator(Modifier.size(22.dp))
            TextButton(onClick = { state.togglePlay() }) {
                Text(if (state.isPlaying) "⏸" else "▶", fontSize = 22.sp)
            }
            TextButton(onClick = { state.next() }) { Text("⏭", fontSize = 20.sp) }
        }
    }
}

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun NowPlayingScreen(state: AppState) {
    val song = state.current
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    val cover = rememberCover(song?.img ?: "")
    val paletteColors by produceState(
        initialValue = listOf(Color(0xFF1B2A4A), Color(0xFF101014), Color(0xFF2A1B3A)),
        cover,
    ) {
        value = withContext(Dispatchers.Default) {
            if (cover == null) listOf(Color(0xFF1B2A4A), Color(0xFF101014), Color(0xFF2A1B3A))
            else {
                val p = Palette.from(cover).generate()
                listOf(
                    Color(p.getVibrantColor(0xFF1B2A4A.toInt())),
                    Color(p.getDarkVibrantColor(0xFF101014.toInt())),
                    Color(p.getMutedColor(0xFF2A1B3A.toInt())),
                )
            }
        }
    }
    val transition = rememberInfiniteTransition(label = "flow")
    val shift by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(12000, easing = LinearEasing), RepeatMode.Reverse),
        label = "shift",
    )
    val brush = Brush.linearGradient(
        colors = paletteColors,
        start = Offset(shift * 600f, 0f),
        end = Offset(600f - shift * 600f, 1200f),
    )

    Column(
        Modifier.fillMaxSize().background(brush).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { state.showNowPlaying = false }) {
                Text("⌄", fontSize = 26.sp, color = Color.White)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showQueue = !showQueue; showLyrics = false }) {
                Text("队列", color = Color.White)
            }
            TextButton(onClick = { showLyrics = !showLyrics; showQueue = false }) {
                Text("歌词", color = Color.White)
            }
        }
        if (song == null) {
            Spacer(Modifier.height(80.dp))
            Text("还没有在播放", color = Color.White)
            return@Column
        }
        when {
            showQueue -> {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(state.queue, key = { i, s -> "nq$i" + s.key }) { index, s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { state.playAt(index) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (index == state.queueIndex) "▶ " else "",
                                color = Color.White,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(s.name, color = Color.White, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (index == state.queueIndex)
                                        FontWeight.Bold else FontWeight.Normal)
                                Text(s.singer, color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
            showLyrics -> {
                LyricsView(state, Modifier.weight(1f))
            }
            else -> {
                Spacer(Modifier.height(24.dp))
                Box(
                    Modifier.size(300.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (cover != null) {
                        Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop)
                    } else Text("♪", fontSize = 80.sp, color = Color.White.copy(alpha = 0.6f))
                }
                Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(song.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(song.singer, color = Color.White.copy(alpha = 0.75f), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        var scrubbing by remember(song.key) { mutableStateOf<Float?>(null) }
        val progress = scrubbing ?: if (state.durationMs > 0)
            state.positionMs.toFloat() / state.durationMs else 0f
        Slider(
            value = progress.coerceIn(0f, 1f),
            onValueChange = { scrubbing = it },
            onValueChangeFinished = {
                scrubbing?.let { state.seekTo((it * state.durationMs).toLong()) }
                scrubbing = null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(fmtTime(state.positionMs), color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            Text(fmtTime(state.durationMs), color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall)
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { state.shuffle = !state.shuffle }) {
                Text("🔀", fontSize = 18.sp,
                    color = if (state.shuffle) Color.Yellow else Color.White.copy(alpha = 0.6f))
            }
            TextButton(onClick = { state.previous() }) {
                Text("⏮", fontSize = 28.sp, color = Color.White)
            }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Color.White)
                    .clickable { state.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                if (state.busy) CircularProgressIndicator(Modifier.size(28.dp))
                else Text(if (state.isPlaying) "⏸" else "▶", fontSize = 30.sp, color = Color.Black)
            }
            TextButton(onClick = { state.next() }) {
                Text("⏭", fontSize = 28.sp, color = Color.White)
            }
            TextButton(onClick = { state.repeatMode = (state.repeatMode + 1) % 3 }) {
                Text(
                    when (state.repeatMode) { 2 -> "🔂"; else -> "🔁" },
                    fontSize = 18.sp,
                    color = if (state.repeatMode > 0) Color.Yellow else Color.White.copy(alpha = 0.6f),
                )
            }
        }
        TextButton(onClick = { state.toggleFavorite(song) }) {
            Text(if (state.isFavorite(song)) "♥ 已收藏" else "♡ 收藏", color = Color.White)
        }
    }
}

@Composable
fun LyricsView(state: AppState, modifier: Modifier = Modifier) {
    val lines = state.lyrics
    if (state.lyricsLoading) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }
    if (lines.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("暂无歌词", color = Color.White.copy(alpha = 0.7f))
        }
        return
    }
    val currentIdx = lines.indexOfLast { it.timeMs <= state.positionMs }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    LaunchedEffect(currentIdx) {
        if (currentIdx > 2) listState.animateScrollToItem(currentIdx - 2)
    }
    LazyColumn(modifier.fillMaxWidth(), state = listState) {
        itemsIndexed(lines, key = { i, l -> "$i-${l.timeMs}" }) { index, line ->
            val active = index == currentIdx
            // pseudo word-level progress within the active line
            val nextTime = lines.getOrNull(index + 1)?.timeMs ?: (line.timeMs + 4000)
            val frac = if (active && nextTime > line.timeMs)
                ((state.positionMs - line.timeMs).toFloat() / (nextTime - line.timeMs))
                    .coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 12.dp)) {
                Text(
                    line.text,
                    fontSize = if (active) 20.sp else 16.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = Color.White.copy(alpha = if (active) 0.35f else 0.45f),
                )
                if (active) {
                    Text(
                        line.text,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.fillMaxWidth(frac.coerceAtLeast(0.01f)),
                        maxLines = 2, overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}
