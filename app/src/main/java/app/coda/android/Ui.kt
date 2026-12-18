package app.coda.android

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs

const val DIALEN_URL = "https://gcore.jsdelivr.net/gh/liuyunss/LX-source@master/dialen.js"

private val BottomPad = PaddingValues(bottom = 196.dp)

fun fmtCount(n: Long): String = when {
    n >= 100_000_000 -> "%.1f亿".format(n / 100_000_000.0)
    n >= 10_000 -> "%.1f万".format(n / 10_000.0)
    n > 0 -> n.toString()
    else -> ""
}

// ---------- shared pieces ----------

@Composable
fun PlayingBars(modifier: Modifier = Modifier, color: Color = Color.White) {
    val transition = rememberInfiniteTransition(label = "bars")
    val tState = transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "barsT",
    )
    Canvas(modifier.size(width = 16.dp, height = 14.dp)) {
        val t = tState.value
        val heights = listOf(0.45f + 0.5f * t, 0.95f - 0.55f * t, 0.6f + 0.35f * (1f - t))
        heights.forEachIndexed { i, hf ->
            val bw = size.width * 0.2f
            val x = i * size.width * 0.38f
            val hgt = size.height * hf
            drawRoundRect(
                color, Offset(x, size.height - hgt), Size(bw, hgt),
                CornerRadius(bw / 2),
            )
        }
    }
}

@Composable
fun GlassChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .then(
                if (selected) Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                else Modifier.glass(corner = 50.dp, alpha = 0.08f, elevation = 4.dp)
            )
            .clickable(interaction, indication = null) { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            label, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color(0xFF101014) else TextPrimary,
        )
    }
}

@Composable
fun GlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(
                if (primary) Modifier.clip(RoundedCornerShape(50))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF7DD3FC), Color(0xFFA78BFA), Color(0xFFF0ABFC))
                        )
                    )
                else Modifier.glass(corner = 50.dp, alpha = 0.12f, elevation = 6.dp)
            )
            .clickable(interaction, indication = null) { onClick() }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
fun SongRow(
    song: Song,
    state: AppState,
    isCurrent: Boolean = false,
    index: Int? = null,
    onClick: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .clickable(interaction, indication = null) { onClick() }
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                if (isCurrent && state.isPlaying) PlayingBars()
                else Text(
                    "${index + 1}", fontSize = 14.sp,
                    color = if (isCurrent) TextPrimary else TextTertiary,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Box {
            Cover(song.img, 54.dp, 12.dp)
            if (isCurrent && index == null) {
                Box(
                    Modifier.size(54.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) { if (state.isPlaying) PlayingBars() }
            }
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name, style = CodaType.SongName, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = TextPrimary,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                listOf(song.singer, song.albumName).filter { it.isNotEmpty() }
                    .joinToString(" · "),
                style = CodaType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = TextSecondary,
            )
        }
        if (state.isDownloaded(song)) {
            Text("↓", color = TextTertiary, fontSize = 13.sp)
            Spacer(Modifier.width(6.dp))
        }
        if (song.interval.isNotEmpty()) {
            Text(song.interval, style = CodaType.Caption, color = TextTertiary)
            Spacer(Modifier.width(4.dp))
        }
        GlassIconButton(
            if (state.isFavorite(song)) IconKind.HeartFilled else IconKind.Heart,
            onClick = { state.toggleFavorite(song) },
            size = 36.dp, iconSize = 17.dp,
            tint = if (state.isFavorite(song)) Color(0xFFFF6B8A) else TextSecondary,
        )
        Spacer(Modifier.width(6.dp))
        GlassIconButton(
            IconKind.Plus, onClick = { showMenu = true },
            size = 36.dp, iconSize = 16.dp, tint = TextSecondary,
        )
    }
    if (showMenu) {
        SongMenuDialog(song, state) { showMenu = false }
    }
}

@Composable
fun SongMenuDialog(song: Song, state: AppState, onDismiss: () -> Unit) {
    var showPlaylists by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).glass(corner = 28.dp, alpha = 0.16f).padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(song.img, 52.dp, 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.name, style = CodaType.SongName, color = TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.singer, style = CodaType.Caption, color = TextSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            @Composable
            fun item(label: String, action: () -> Unit) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { action() }
                        .padding(horizontal = 12.dp, vertical = 13.dp)
                ) { Text(label, fontSize = 16.sp, color = TextPrimary) }
            }
            if (!showPlaylists) {
                item("下一首播放") {
                    val idx = state.queueIndex
                    state.queue.removeAll { it.key == song.key }
                    state.queue.add((idx + 1).coerceIn(0, state.queue.size), song)
                    state.toast("已设为下一首"); onDismiss()
                }
                item("加入播放队列") { state.addToQueue(song); onDismiss() }
                item(if (state.isFavorite(song)) "取消收藏" else "收藏到喜欢") {
                    state.toggleFavorite(song); onDismiss()
                }
                item("加入我的歌单…") { showPlaylists = true }
                item(if (state.isDownloaded(song)) "已下载（离线可播）" else "下载离线听") {
                    state.downloadSong(song); onDismiss()
                }
                item("查看专辑") { onDismiss(); state.openAlbumOf(song) }
                item("查看歌手") { onDismiss(); state.openArtistOf(song) }
            } else {
                Text("加入歌单", style = CodaType.Section, color = TextPrimary,
                    modifier = Modifier.padding(12.dp))
                state.localPlaylists.forEach { pl ->
                    item("${pl.name}（${pl.songs.size} 首）") {
                        state.addToLocalPlaylist(pl, song); onDismiss()
                    }
                }
                item("＋ 新建歌单并加入") {
                    val pl = state.createLocalPlaylist("")
                    state.addToLocalPlaylist(pl, song); onDismiss()
                }
            }
        }
    }
}

@Composable
fun CollectionCard(
    info: CollectionInfo,
    width: androidx.compose.ui.unit.Dp = 148.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier.width(width).clickable(interaction, indication = null) { onClick() }
    ) {
        Box {
            Cover(info.cover, width, 18.dp)
            if (info.playCount > 0) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(8.dp)
                        .glass(corner = 50.dp, alpha = 0.22f, elevation = 2.dp)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("▶ ${fmtCount(info.playCount)}", fontSize = 11.sp, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(info.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        if (info.subtitle.isNotEmpty()) {
            Text(info.subtitle, style = CodaType.Caption, color = TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Cover Flow: horizontal covers with 3D rotation + reflection feel. */
@Composable
fun CoverFlow(items: List<CollectionInfo>, state: AppState, onItemClick: ((CollectionInfo) -> Unit)? = null) {
    if (items.isEmpty()) return
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 90.dp),
        horizontalArrangement = Arrangement.spacedBy((-26).dp),
        modifier = Modifier.fillMaxWidth().height(252.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(items, key = { i, it -> "cf$i" + it.key }) { index, info ->
            val layout = listState.layoutInfo
            val itemInfo = layout.visibleItemsInfo.firstOrNull { it.index == index }
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
            val itemCenter = itemInfo?.let { it.offset + it.size / 2f } ?: viewportCenter
            val frac = if (layout.viewportEndOffset > 0)
                ((itemCenter - viewportCenter) / layout.viewportEndOffset).coerceIn(-1f, 1f)
            else 0f
            val interaction = remember { MutableInteractionSource() }
            Column(
                Modifier.width(176.dp)
                    .graphicsLayer {
                        rotationY = -frac * 52f
                        scaleX = 1f - abs(frac) * 0.16f
                        scaleY = 1f - abs(frac) * 0.16f
                        cameraDistance = 14f * density.density
                        alpha = 1f - abs(frac) * 0.35f
                    }
                    .clickable(interaction, indication = null) { onItemClick?.invoke(info) ?: state.openCollection(info) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Cover(info.cover, 176.dp, 16.dp)
                // reflection
                Box(
                    Modifier.width(176.dp).height(34.dp).clip(RectangleShape)
                ) {
                    Box(Modifier.graphicsLayer(scaleY = -1f, alpha = 0.22f)) {
                        Cover(info.cover, 176.dp, 16.dp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    info.name, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = TextPrimary.copy(alpha = 1f - abs(frac) * 0.5f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String = "") {
    Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
        Text(title, style = CodaType.LargeTitle, color = TextPrimary)
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 15.sp, color = TextSecondary)
        }
    }
}

// ---------- explore ----------

@Composable
fun ExploreScreen(state: AppState) {
    LaunchedEffect(Unit) {
        if (state.recommended.isEmpty()) state.loadExplore()
        state.loadToplists()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = BottomPad) {
        item { ScreenHeader("推荐", "好的音乐，没有围墙") }
        if (state.exploreLoading && state.recommended.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }
        if (state.recommended.isNotEmpty()) {
            item { SectionHeader("为你推荐") }
            item { CoverFlow(state.recommended, state) }
        }
        if (state.newSongs.isNotEmpty()) {
            item { SectionHeader("新歌速递") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(state.newSongs.take(12), key = { i, it -> "ns$i" + it.key }) { _, song ->
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            Modifier.width(128.dp)
                                .clickable(interaction, indication = null) {
                                    state.playFromList(state.newSongs.toList(),
                                        state.newSongs.indexOf(song))
                                }
                        ) {
                            Cover(song.img, 128.dp, 16.dp)
                            Spacer(Modifier.height(7.dp))
                            Text(song.name, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                color = TextPrimary, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(song.singer, style = CodaType.Caption, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item {
            SectionHeader("排行榜") {
                Text("全部榜单 ›", color = TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .clickable { state.showToplists = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        item {
            if (state.toplists.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(28.dp),
                    contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(state.toplists.take(10),
                        key = { i, it -> "top$i" + it.key }) { _, chart ->
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            Modifier.width(128.dp)
                                .clickable(interaction, indication = null) {
                                    state.openCollection(chart)
                                }
                        ) {
                            Box {
                                Cover(chart.cover, 128.dp, 16.dp)
                                Box(
                                    Modifier.align(Alignment.BottomStart).padding(8.dp)
                                        .glass(corner = 50.dp, alpha = 0.22f, elevation = 2.dp)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(chart.name, fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold, color = Color.White,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(chart.name, fontSize = 13.sp,
                                fontWeight = FontWeight.Medium, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(chart.subtitle.ifEmpty { "官方榜单" },
                                style = CodaType.Caption, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item { SectionHeader("探索歌单") }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExploreApi.categories.forEach { cat ->
                    GlassChip(cat, state.exploreCategory == cat) { state.loadCategory(cat) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        val rows = state.categoryPlaylists.chunked(2)
        itemsIndexed(rows, key = { i, it -> "row$i" + it.first().key }) { _, row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                row.forEach { info ->
                    Box(Modifier.weight(1f)) {
                        CollectionCard(info, width = 170.dp) { state.openCollection(info) }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (!state.lxReady) {
            item {
                Column(
                    Modifier.padding(20.dp).glass(corner = 24.dp, alpha = 0.12f).padding(18.dp)
                ) {
                    Text("导入音源，解锁全部平台", style = CodaType.Section, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text("网易云可直接听；QQ / 酷我 / 酷狗需要 LX 音源取链。",
                        color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(14.dp))
                    GlassButton("一键导入 Dialen 音源", primary = true,
                        onClick = { state.importScriptUrl(DIALEN_URL) })
                }
            }
        }
    }
}

// ---------- search ----------

@Composable
fun SearchScreen(state: AppState) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = BottomPad) {
        item { ScreenHeader("搜索") }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().glass(corner = 50.dp, alpha = 0.13f)
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassIcon(IconKind.Search, Modifier.size(19.dp), TextSecondary)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (state.keyword.isEmpty()) {
                            Text("歌曲、歌手、专辑、歌单", color = TextTertiary, fontSize = 16.sp)
                        }
                        BasicTextField(
                            value = state.keyword,
                            onValueChange = { state.keyword = it },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { state.search() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.keyword.isNotEmpty()) {
                        GlassIconButton(IconKind.Close, onClick = {
                            state.keyword = ""; state.results.clear(); state.aggregate = null
                        }, size = 30.dp, iconSize = 14.dp, tint = TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((id, label) in MusicApi.platforms) {
                        GlassChip(label, state.platform == id) {
                            state.platform = id
                            if (state.keyword.isNotBlank()) state.search()
                        }
                    }
                }
            }
        }
        if (state.searching) {
            item {
                Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }
        val agg = state.aggregate
        if (agg != null && agg.artists.isNotEmpty()) {
            item { SectionHeader("歌手") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(agg.artists, key = { i, it -> "ar$i" + it.key }) { _, artist ->
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            Modifier.width(92.dp)
                                .clickable(interaction, indication = null) {
                                    state.openCollection(artist)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Cover(artist.cover, 92.dp, 46.dp)
                            Spacer(Modifier.height(7.dp))
                            Text(artist.name, fontSize = 13.sp, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (agg != null && agg.albums.isNotEmpty()) {
            item { SectionHeader("专辑") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(agg.albums, key = { i, it -> "al$i" + it.key }) { _, album ->
                        CollectionCard(album, 132.dp) { state.openCollection(album) }
                    }
                }
            }
        }
        if (agg != null && agg.playlists.isNotEmpty()) {
            item { SectionHeader("歌单") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(agg.playlists, key = { i, it -> "pl$i" + it.key }) { _, pl ->
                        CollectionCard(pl, 132.dp) { state.openCollection(pl) }
                    }
                }
            }
        }
        if (state.results.isNotEmpty()) {
            item { SectionHeader("歌曲") }
            itemsIndexed(state.results, key = { i, s -> "sr$i" + s.key }) { index, song ->
                SongRow(song, state, state.current?.key == song.key) {
                    state.playFromList(state.results.toList(), index)
                }
            }
            item {
                Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    GlassButton("加载更多", onClick = {
                        state.searchPage += 1
                        state.search(resetPage = false)
                    })
                }
            }
        } else if (!state.searching && state.recent.isNotEmpty()) {
            item { SectionHeader("最近播放") }
            item { CoverFlow(
                state.recent.take(10).map {
                    CollectionInfo(it.songmid, "song", it.name, it.img, it.singer,
                        source = it.source)
                }, state) { info ->
                    val idx = state.recent.indexOfFirst {
                        it.songmid == info.id && it.source == info.source
                    }
                    if (idx >= 0) state.playFromList(state.recent.toList(), idx)
                } }
            itemsIndexed(state.recent.take(20), key = { i, s -> "r$i" + s.key }) { index, song ->
                SongRow(song, state, state.current?.key == song.key) {
                    state.playFromList(state.recent.toList(), index)
                }
            }
        }
    }
}

// ---------- library ----------

@Composable
fun LibraryScreen(state: AppState) {
    var showCreate by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = BottomPad) {
        item { ScreenHeader("资料库") }
        item {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                @Composable
                fun stat(modifier: Modifier, label: String, value: String, action: () -> Unit) {
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier.glass(corner = 22.dp, alpha = 0.11f)
                            .clickable(interaction, indication = null) { action() }
                            .padding(16.dp)
                    ) {
                        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                            color = TextPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text(label, style = CodaType.Caption, color = TextSecondary)
                    }
                }
                stat(Modifier.weight(1f), "喜欢", "${state.favorites.size}") {}
                stat(Modifier.weight(1f), "下载", "${state.downloads.size}") { state.showDownloads = true }
                stat(Modifier.weight(1f), "听歌报告", "${state.records.size} 首") { state.showReport = true }
            }
        }
        item {
            SectionHeader("我的歌单") {
                GlassButton("＋ 新建", onClick = { showCreate = true })
            }
        }
        if (state.localPlaylists.isEmpty()) {
            item { EmptyHint("点歌曲右边的 ＋，把歌加入你的歌单") }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(state.localPlaylists, key = { i, it -> "lp$i" + it.id }) { _, pl ->
                        CollectionCard(
                            CollectionInfo(pl.id, "local", pl.name, pl.cover,
                                "${pl.songs.size} 首", trackCount = pl.songs.size),
                            132.dp,
                        ) {
                            state.openCollection(CollectionInfo(
                                pl.id, "local", pl.name, pl.cover, "${pl.songs.size} 首"))
                        }
                    }
                }
            }
        }
        if (state.savedCollections.isNotEmpty()) {
            item { SectionHeader("收藏的歌单与专辑") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(state.savedCollections, key = { i, it -> "sc$i" + it.key }) { _, info ->
                        CollectionCard(info, 132.dp) { state.openCollection(info) }
                    }
                }
            }
        }
        item { SectionHeader("喜欢的音乐") }
        if (state.favorites.isEmpty()) item { EmptyHint("点歌曲右边的 ♡ 收藏") }
        itemsIndexed(state.favorites, key = { i, s -> "f$i" + s.key }) { index, song ->
            SongRow(song, state, state.current?.key == song.key) {
                state.playFromList(state.favorites.toList(), index)
            }
        }
        item {
            SectionHeader("最近播放") {
                if (state.recent.isNotEmpty()) {
                    Text("清空", color = TextSecondary, fontSize = 14.sp,
                        modifier = Modifier.clickable { state.clearRecent() }
                            .padding(8.dp))
                }
            }
        }
        if (state.recent.isEmpty()) item { EmptyHint("听过的歌会出现在这里") }
        itemsIndexed(state.recent, key = { i, s -> "r$i" + s.key }) { index, song ->
            SongRow(song, state, state.current?.key == song.key) {
                state.playFromList(state.recent.toList(), index)
            }
        }
        item { SectionHeader("播放队列") }
        if (state.queue.isEmpty()) item { EmptyHint("队列是空的") }
        itemsIndexed(state.queue, key = { i, s -> "q$i" + s.key }) { index, song ->
            SongRow(song, state, index == state.queueIndex, index = index) {
                state.playAt(index)
            }
        }
    }
    if (showCreate) {
        var name by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showCreate = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).glass(corner = 28.dp, alpha = 0.16f).padding(22.dp)) {
                Text("新建歌单", style = CodaType.Title, color = TextPrimary)
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.fillMaxWidth().glass(corner = 16.dp, alpha = 0.10f)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    if (name.isEmpty()) Text("歌单名称", color = TextTertiary, fontSize = 16.sp)
                    BasicTextField(
                        value = name, onValueChange = { name = it }, singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("取消", onClick = { showCreate = false },
                        modifier = Modifier.weight(1f))
                    GlassButton("创建", primary = true, onClick = {
                        state.createLocalPlaylist(name); showCreate = false
                    }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(text, color = TextSecondary, fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
}

// ---------- sources ----------

@Composable
fun SourcesScreen(state: AppState, onPickFile: () -> Unit) {
    var urlInput by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = BottomPad) {
        item { ScreenHeader("音源", state.lxStatus) }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(18.dp))
                Text("音质", style = CodaType.Section, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (q in listOf("128k", "320k", "flac", "flac24bit")) {
                        GlassChip(q, state.quality == q) { state.updateQuality(q) }
                    }
                }
                Spacer(Modifier.height(26.dp))
                Text("AutoMix 交叉淡化", style = CodaType.Section, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text("歌曲结尾自动淡出并衔接下一首。", color = TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((sec, label) in listOf(0 to "关闭", 3 to "3 秒", 5 to "5 秒", 8 to "8 秒")) {
                        GlassChip(label, state.crossfadeSec == sec) { state.setCrossfade(sec) }
                    }
                }
                Spacer(Modifier.height(26.dp))
                Text("插件音源", style = CodaType.Section, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                GlassButton("一键导入 Dialen 音源", primary = true,
                    onClick = { state.importScriptUrl(DIALEN_URL) },
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().glass(corner = 50.dp, alpha = 0.10f)
                        .padding(horizontal = 18.dp, vertical = 15.dp)
                ) {
                    if (urlInput.isEmpty()) {
                        Text("LX 音源 .js 链接", color = TextTertiary, fontSize = 15.sp)
                    }
                    BasicTextField(
                        value = urlInput, onValueChange = { urlInput = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("从链接导入",
                        onClick = { state.importScriptUrl(urlInput.trim()) },
                        modifier = Modifier.weight(1f))
                    GlassButton("从文件导入", onClick = onPickFile,
                        modifier = Modifier.weight(1f))
                }
            }
        }
        item { SectionHeader("已导入 (${state.scripts.size})") }
        itemsIndexed(state.scripts, key = { i, it -> "js$i" + it.id }) { _, info ->
            val active = info.id == state.activeScriptId && state.lxReady
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                    .glass(corner = 22.dp, alpha = if (active) 0.18f else 0.09f)
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info.name + if (info.version.isNotEmpty()) "  v${info.version}" else "",
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        color = TextPrimary, modifier = Modifier.weight(1f),
                    )
                    if (active) {
                        Box(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(Color(0xFF34D399).copy(alpha = 0.25f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("使用中", fontSize = 12.sp, color = Color(0xFF6EE7B7)) }
                    }
                }
                if (info.description.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(info.description, style = CodaType.Caption, color = TextSecondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val srcNames = remember(info.sourcesJson) {
                    runCatching {
                        org.json.JSONObject(info.sourcesJson).keys().asSequence()
                            .joinToString(" / ")
                    }.getOrDefault("")
                }
                if (srcNames.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("支持平台：$srcNames", style = CodaType.Caption, color = TextTertiary)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!active) {
                        GlassButton("启用", onClick = { state.activateScript(info) })
                    }
                    GlassButton("删除", onClick = { state.deleteScript(info) })
                }
            }
        }
        item {
            // Crash log visibility: after a mid-song crash the summary shows
            // here so it can be screenshotted / copied for diagnosis.
            LaunchedEffect(Unit) { state.refreshCrashLog() }
            val summary = state.crashSummary
            if (summary != null) {
                val clipboard = LocalClipboardManager.current
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                        .glass(corner = 22.dp, alpha = 0.14f)
                        .padding(18.dp)
                ) {
                    Text("最近崩溃日志", fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp, color = Color(0xFFFCA5A5))
                    Spacer(Modifier.height(8.dp))
                    Text(summary, fontSize = 11.sp, lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace, color = TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton("复制崩溃日志", onClick = {
                            clipboard.setText(AnnotatedString(state.crashLogFull()))
                            state.toast("已复制，粘贴发给开发者即可")
                        })
                        GlassButton("清除", onClick = { state.clearCrashLog() })
                    }
                }
            }
        }
        item {
            Text(
                "兼容 LX Music 自定义音源脚本协议。音源只负责取播放链接，搜索由 App 内置平台接口完成。VIP 歌曲能否播放取决于音源与你的账号权益。",
                style = CodaType.Caption, color = TextTertiary, lineHeight = 19.sp,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

// ---------- floating mini player ----------

@Composable
fun MiniPlayer(state: AppState) {
    val song = state.current ?: return
    val progress = if (state.durationMs > 0)
        state.positionMs.toFloat() / state.durationMs else 0f
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp)
            .glass(corner = 26.dp, alpha = 0.16f, borderAlpha = 0.30f, elevation = 18.dp)
            .clickable(interaction, indication = null) { state.showNowPlaying = true }
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(song.img, 46.dp, 12.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                    Text(song.singer, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = CodaType.Caption, color = TextSecondary)
                }
                if (state.busy) {
                    CircularProgressIndicator(
                        Modifier.size(22.dp).padding(end = 2.dp),
                        color = Color.White, strokeWidth = 2.dp,
                    )
                }
                GlassIconButton(
                    if (state.isPlaying) IconKind.Pause else IconKind.Play,
                    onClick = { state.togglePlay() },
                    size = 44.dp, iconSize = 21.dp, filled = true,
                )
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    IconKind.Next, onClick = { state.next() },
                    size = 40.dp, iconSize = 19.dp,
                )
            }
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f))
            ) {
                Box(
                    Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF7DD3FC), Color(0xFFF0ABFC))
                            )
                        )
                )
            }
            Spacer(Modifier.height(9.dp))
        }
    }
}
