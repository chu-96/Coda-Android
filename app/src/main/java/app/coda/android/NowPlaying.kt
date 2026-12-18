package app.coda.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private enum class NpTab { Cover, Lyrics, Queue, Comments }

@Composable
fun NowPlayingScreen(state: AppState) {
    val song = state.current
    var tab by remember { mutableStateOf(NpTab.Cover) }
    val cover = rememberCover(song?.img ?: "")

    Box(Modifier.fillMaxSize()) {
        AmbientBackground(cover)
        Column(
            Modifier.fillMaxSize().statusBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(IconKind.ChevronDown,
                    onClick = { state.showNowPlaying = false }, size = 42.dp, iconSize = 21.dp)
                Spacer(Modifier.weight(1f))
                // segmented glass control
                Row(
                    Modifier.glass(corner = 50.dp, alpha = 0.10f, elevation = 6.dp)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val tabs = listOf(
                        NpTab.Cover to "封面", NpTab.Lyrics to "歌词",
                        NpTab.Comments to "评论", NpTab.Queue to "队列",
                    )
                    tabs.forEach { (t, label) ->
                        val interaction = remember { MutableInteractionSource() }
                        Box(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(
                                    if (tab == t) Color.White.copy(alpha = 0.92f)
                                    else Color.Transparent
                                )
                                .clickable(interaction, indication = null) {
                                    tab = t
                                    if (t == NpTab.Comments && state.comments.isEmpty()) {
                                        state.loadComments()
                                    }
                                }
                                .padding(horizontal = 15.dp, vertical = 8.dp)
                        ) {
                            Text(
                                label, fontSize = 13.sp,
                                fontWeight = if (tab == t) FontWeight.SemiBold
                                else FontWeight.Normal,
                                color = if (tab == t) Color(0xFF101014) else TextPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(42.dp))
            }

            if (song == null) {
                Spacer(Modifier.height(120.dp))
                Text("还没有在播放", color = TextSecondary, fontSize = 16.sp)
                return@Column
            }

            when (tab) {
                NpTab.Cover -> {
                    val scale by animateFloatAsState(
                        if (state.isPlaying) 1f else 0.93f, tween(500), label = "coverScale")
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(318.dp)
                            .graphicsLayer(scaleX = scale, scaleY = scale)
                            .shadow(36.dp, RoundedCornerShape(26.dp),
                                ambientColor = Color.Black.copy(alpha = 0.65f),
                                spotColor = Color.Black.copy(alpha = 0.65f))
                            .clip(RoundedCornerShape(26.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF2C3548), Color(0xFF171B28)))
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (cover != null) {
                            Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop)
                        } else {
                            GlassIcon(IconKind.Note, Modifier.size(90.dp),
                                Color.White.copy(alpha = 0.5f))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
                NpTab.Lyrics -> LyricsView(state, Modifier.weight(1f))
                NpTab.Queue -> QueueView(state, Modifier.weight(1f))
                NpTab.Comments -> CommentsView(state, Modifier.weight(1f))
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.name, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                        color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        listOf(song.singer, song.albumName).filter { it.isNotEmpty() }
                            .joinToString(" · "),
                        fontSize = 15.sp, color = TextSecondary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { state.openArtistOf(song) },
                    )
                }
                GlassIconButton(
                    if (state.isFavorite(song)) IconKind.HeartFilled else IconKind.Heart,
                    onClick = { state.toggleFavorite(song) },
                    size = 44.dp, iconSize = 20.dp,
                    tint = if (state.isFavorite(song)) Color(0xFFFF6B8A) else Color.White,
                )
            }
            Spacer(Modifier.height(10.dp))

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
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(fmtTime(state.positionMs), color = TextSecondary,
                    style = CodaType.Caption)
                Spacer(Modifier.weight(1f))
                Text(fmtTime(state.durationMs), color = TextSecondary,
                    style = CodaType.Caption)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToggleControl(IconKind.Shuffle, state.shuffle) {
                    state.shuffle = !state.shuffle
                }
                GlassIconButton(IconKind.Prev, onClick = { state.previous() },
                    size = 54.dp, iconSize = 27.dp)
                Box(contentAlignment = Alignment.Center) {
                    GlassIconButton(
                        if (state.isPlaying) IconKind.Pause else IconKind.Play,
                        onClick = { state.togglePlay() },
                        size = 76.dp, iconSize = 34.dp, filled = true,
                    )
                    if (state.busy) {
                        CircularProgressIndicator(
                            Modifier.size(84.dp), color = Color.White.copy(alpha = 0.7f),
                            strokeWidth = 2.dp,
                        )
                    }
                }
                GlassIconButton(IconKind.Next, onClick = { state.next() },
                    size = 54.dp, iconSize = 27.dp)
                ToggleControl(
                    if (state.repeatMode == 2) IconKind.RepeatOne else IconKind.Repeat,
                    state.repeatMode > 0,
                ) { state.repeatMode = (state.repeatMode + 1) % 3 }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ActionLabel(if (state.isDownloaded(song)) "已下载" else "下载") {
                    state.downloadSong(song)
                }
                ActionLabel("专辑") { state.openAlbumOf(song) }
                ActionLabel("歌手") { state.openArtistOf(song) }
                ActionLabel(
                    when (state.quality) {
                        "128k" -> "标准"; "320k" -> "高品质"
                        "flac" -> "无损"; else -> "Hi-Res"
                    }
                ) { state.toast("在音源页切换音质") }
            }
        }
    }
}

@Composable
private fun ToggleControl(kind: IconKind, on: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GlassIconButton(
            kind, onClick = onClick, size = 44.dp, iconSize = 21.dp,
            tint = if (on) Color.White else TextTertiary,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.size(5.dp).clip(CircleShape)
                .background(if (on) Color.White else Color.Transparent)
        )
    }
}

@Composable
private fun ActionLabel(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.glass(corner = 50.dp, alpha = 0.09f, elevation = 4.dp)
            .clickable(interaction, indication = null) { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(label, fontSize = 13.sp, color = TextPrimary)
    }
}

@Composable
fun QueueView(state: AppState, modifier: Modifier = Modifier) {
    if (state.queue.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("队列是空的", color = TextSecondary)
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(state.queueIndex) {
        if (state.queueIndex > 2) {
            runCatching { listState.animateScrollToItem(state.queueIndex - 2) }
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = listState) {
        itemsIndexed(state.queue, key = { i, s -> "nq$i" + s.key }) { index, s ->
            val active = index == state.queueIndex
            Row(
                Modifier.fillMaxWidth()
                    .then(
                        if (active) Modifier.glass(corner = 18.dp, alpha = 0.14f, elevation = 4.dp)
                        else Modifier
                    )
                    .clickable { state.playAt(index) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(s.img, 44.dp, 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name, color = TextPrimary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    Text(s.singer, color = TextSecondary, style = CodaType.Caption,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (active && state.isPlaying) PlayingBars()
                else if (s.interval.isNotEmpty()) {
                    Text(s.interval, color = TextTertiary, style = CodaType.Caption)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
fun CommentsView(state: AppState, modifier: Modifier = Modifier) {
    if (state.commentsLoading && state.comments.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }
    if (state.comments.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                if (state.current?.source == "wy") "暂无评论" else "评论目前只支持网易云歌曲",
                color = TextSecondary,
            )
        }
        return
    }
    LazyColumn(modifier.fillMaxWidth()) {
        itemsIndexed(state.comments, key = { i, it -> "cm$i" + it.user + it.content }) { _, c ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    .glass(corner = 20.dp, alpha = 0.08f, elevation = 4.dp)
                    .padding(14.dp)
            ) {
                Cover(c.avatar, 38.dp, 19.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(c.user, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            color = TextPrimary, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (c.likedCount > 0) {
                            Text("♥ ${fmtCount(c.likedCount)}", fontSize = 12.sp,
                                color = TextTertiary)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(c.content, fontSize = 14.sp, lineHeight = 20.sp, color = TextPrimary)
                    if (c.timeText.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(c.timeText, fontSize = 11.sp, color = TextTertiary)
                    }
                }
            }
        }
        item {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                GlassButton("加载更多评论", onClick = {
                    state.commentPage += 1
                    state.loadComments(reset = false)
                })
            }
        }
    }
}

// ---------- lyrics: word-level when timings exist, translation + romaji ----------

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
            Text("暂无歌词", color = TextSecondary)
        }
        return
    }
    val currentIdx = lines.indexOfLast { it.timeMs <= state.positionMs }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    LaunchedEffect(currentIdx) {
        if (currentIdx > 2) {
            runCatching { listState.animateScrollToItem(currentIdx - 2) }
        }
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(lines, key = { i, l -> "$i-${l.timeMs}" }) { index, line ->
                val active = index == currentIdx
                val distance = kotlin.math.abs(index - currentIdx)
                val alpha by animateColorAsState(
                    Color.White.copy(
                        alpha = when {
                            active -> 1f
                            distance == 1 -> 0.55f
                            distance == 2 -> 0.38f
                            else -> 0.26f
                        }
                    ), tween(350), label = "lyricAlpha",
                )
                val nextTime = lines.getOrNull(index + 1)?.timeMs ?: (line.timeMs + 4000)
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { state.seekTo(line.timeMs) }
                        .padding(vertical = 9.dp, horizontal = 6.dp)
                ) {
                    if (active && line.words.isNotEmpty()) {
                        // true word-by-word highlight
                        Row {
                            line.words.forEach { word ->
                                val sung = state.positionMs >= word.startMs
                                Text(
                                    word.text, fontSize = 23.sp, lineHeight = 30.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (sung) Color.White
                                    else Color.White.copy(alpha = 0.38f),
                                )
                            }
                        }
                    } else if (active) {
                        // flowing fill across the active line
                        val frac = if (nextTime > line.timeMs)
                            ((state.positionMs - line.timeMs).toFloat() /
                                (nextTime - line.timeMs)).coerceIn(0f, 1f) else 0f
                        Box {
                            Text(line.text, fontSize = 23.sp, lineHeight = 30.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.35f))
                            Text(
                                line.text, fontSize = 23.sp, lineHeight = 30.sp,
                                fontWeight = FontWeight.Bold, color = Color.White,
                                modifier = Modifier.fillMaxWidth(frac.coerceAtLeast(0.01f)),
                                maxLines = 3, overflow = TextOverflow.Clip,
                            )
                        }
                    } else {
                        Text(line.text, fontSize = 18.sp, lineHeight = 25.sp,
                            fontWeight = FontWeight.Medium, color = alpha)
                    }
                    if (line.translation.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            line.translation,
                            fontSize = if (active) 15.sp else 13.sp,
                            color = Color.White.copy(alpha = if (active) 0.72f else 0.34f),
                        )
                    }
                    if (line.romaji.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            line.romaji,
                            fontSize = if (active) 14.sp else 12.sp,
                            color = Color.White.copy(alpha = if (active) 0.6f else 0.3f),
                        )
                    }
                }
            }
        }
        // soft fade at both ends
        Box(
            Modifier.fillMaxWidth().height(44.dp).align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent)
                    )
                )
        )
        Box(
            Modifier.fillMaxWidth().height(44.dp).align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f))
                    )
                )
        )
    }
}
