package app.coda.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PageBottomPad = PaddingValues(bottom = 196.dp)

@Composable
fun PageTopBar(title: String, onBack: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(IconKind.ChevronDown, onClick = onBack, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Playlist / album / artist / local playlist page, cover-tinted glass header. */
@Composable
fun CollectionPage(state: AppState, info: CollectionInfo) {
    val songs = state.pageSongs
    val cover = rememberCover(info.cover)
    Box(Modifier.fillMaxSize()) {
        AmbientBackground(cover)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PageBottomPad) {
            item {
                PageTopBar(
                    when (info.kind) {
                        "album" -> "专辑"; "artist" -> "歌手"; "toplist" -> "排行榜"
                        "local" -> "我的歌单"; else -> "歌单"
                    },
                    onBack = { state.closePage() },
                ) {
                    if (info.kind != "local") {
                        GlassIconButton(
                            if (state.isSavedCollection(info)) IconKind.HeartFilled
                            else IconKind.Heart,
                            onClick = { state.toggleSaveCollection(info) },
                            size = 40.dp, iconSize = 19.dp,
                            tint = if (state.isSavedCollection(info))
                                Color(0xFFFF6B8A) else Color.White,
                        )
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(10.dp))
                    Cover(
                        info.cover,
                        if (info.kind == "artist") 190.dp else 228.dp,
                        if (info.kind == "artist") 95.dp else 22.dp,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(info.name, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                        color = TextPrimary, textAlign = TextAlign.Center, lineHeight = 31.sp)
                    if (info.subtitle.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(info.subtitle, fontSize = 15.sp, color = TextSecondary,
                            textAlign = TextAlign.Center)
                    }
                    val meta = listOf(
                        if (info.trackCount > 0) "${info.trackCount} 首" else "",
                        if (info.playCount > 0) "播放 ${fmtCount(info.playCount)}" else "",
                    ).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(meta, style = CodaType.Caption, color = TextTertiary)
                    }
                    if (info.description.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            info.description.trim(), fontSize = 13.sp, lineHeight = 19.sp,
                            color = TextSecondary, textAlign = TextAlign.Center,
                            maxLines = 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.glass(corner = 18.dp, alpha = 0.08f)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton("▶ 播放全部", primary = true, onClick = {
                            if (songs.isNotEmpty()) state.playFromList(songs, 0)
                        })
                        GlassButton("随机播放", onClick = {
                            if (songs.isNotEmpty()) {
                                state.shuffle = true
                                state.playFromList(songs, songs.indices.random())
                            }
                        })
                        GlassButton("下载", onClick = { state.downloadAll(songs) })
                    }
                    Spacer(Modifier.height(18.dp))
                }
            }
            if (state.pageLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(40.dp),
                        contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
            } else if (songs.isEmpty()) {
                item { EmptyHint("这里还没有歌曲") }
            }
            itemsIndexed(songs, key = { i, s -> "c$i" + s.key }) { index, song ->
                SongRow(song, state, state.current?.key == song.key, index = index) {
                    state.playFromList(songs, index)
                }
            }
            if (info.kind == "local") {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        GlassButton("删除这个歌单", onClick = {
                            state.localPlaylists.firstOrNull { it.id == info.id }
                                ?.let { state.deleteLocalPlaylist(it) }
                            state.closePage()
                        })
                    }
                }
            }
        }
    }
}

// ---------- listening report ----------

@Composable
fun ReportPage(state: AppState) {
    val records = state.records
    val now = System.currentTimeMillis()
    val dayMs = 24L * 3600 * 1000
    fun since(days: Long) = records.filter { now - it.startedAt <= days * dayMs }
    val week = since(7)
    val month = since(30)
    val totalSec = records.sumOf { it.listenedSec }
    fun fmtDur(sec: Long): String = when {
        sec >= 3600 -> "%.1f 小时".format(sec / 3600.0)
        sec >= 60 -> "${sec / 60} 分钟"
        else -> "$sec 秒"
    }
    val topSongs = remember(records.size) {
        records.groupBy { it.songKey }.values
            .map { g -> g.first() to g.size }
            .sortedByDescending { it.second }.take(10)
    }
    val topArtists = remember(records.size) {
        records.groupBy { it.singer }.entries
            .map { it.key to it.value.size }
            .sortedByDescending { it.second }.take(8)
    }
    val maxArtist = topArtists.maxOfOrNull { it.second } ?: 1

    Box(Modifier.fillMaxSize()) {
        AmbientBackground(rememberCover(state.current?.img ?: ""))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PageBottomPad) {
            item { PageTopBar("听歌报告", onBack = { state.showReport = false }) }
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text("你的音乐时光", style = CodaType.LargeTitle, color = TextPrimary)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        @Composable
                        fun big(modifier: Modifier, label: String, value: String) {
                            Column(
                                modifier.glass(corner = 24.dp, alpha = 0.12f)
                                    .padding(18.dp)
                            ) {
                                Text(value, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                                    color = TextPrimary)
                                Spacer(Modifier.height(3.dp))
                                Text(label, style = CodaType.Caption, color = TextSecondary)
                            }
                        }
                        big(Modifier.weight(1f), "累计聆听", fmtDur(totalSec))
                        big(Modifier.weight(1f), "播放次数", "${records.size}")
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        @Composable
                        fun small(modifier: Modifier, label: String, list: List<PlayRecord>) {
                            Column(
                                modifier.glass(corner = 24.dp, alpha = 0.09f)
                                    .padding(18.dp)
                            ) {
                                Text("${list.size} 首", fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold, color = TextPrimary)
                                Spacer(Modifier.height(3.dp))
                                Text("$label · ${fmtDur(list.sumOf { it.listenedSec })}",
                                    style = CodaType.Caption, color = TextSecondary)
                            }
                        }
                        small(Modifier.weight(1f), "最近一周", week)
                        small(Modifier.weight(1f), "最近一月", month)
                    }
                }
            }
            if (records.isEmpty()) {
                item { EmptyHint("多听几首，这里会生成你的听歌报告") }
            }
            if (topArtists.isNotEmpty()) {
                item { SectionHeader("常听歌手") }
                itemsIndexed(topArtists, key = { i, it -> "ta$i" + it.first }) { _, (artist, count) ->
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Row {
                            Text(artist.ifEmpty { "未知歌手" }, fontSize = 15.sp,
                                color = TextPrimary, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$count 次", style = CodaType.Caption, color = TextSecondary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier.fillMaxWidth().height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.14f))
                        ) {
                            Box(
                                Modifier.fillMaxWidth(count.toFloat() / maxArtist)
                                    .height(6.dp).clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFF7DD3FC), Color(0xFFF0ABFC))
                                        )
                                    )
                            )
                        }
                    }
                }
            }
            if (topSongs.isNotEmpty()) {
                item { SectionHeader("常听歌曲") }
                itemsIndexed(topSongs, key = { i, it -> "ts$i" + it.first.songKey }) { index, (rec, count) ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${index + 1}", color = TextTertiary, fontSize = 14.sp,
                            modifier = Modifier.width(30.dp))
                        Cover(rec.img, 50.dp, 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(rec.name, style = CodaType.SongName, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rec.singer, style = CodaType.Caption, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("$count 次", style = CodaType.Caption, color = TextSecondary)
                    }
                }
            }
        }
    }
}

// ---------- downloads ----------

@Composable
fun DownloadsPage(state: AppState) {
    Box(Modifier.fillMaxSize()) {
        AmbientBackground(rememberCover(state.current?.img ?: ""))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PageBottomPad) {
            item { PageTopBar("离线下载", onBack = { state.showDownloads = false }) }
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text("已下载 ${state.downloads.size} 首", style = CodaType.LargeTitle,
                        color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text("下载的歌曲断网也能播，播放时优先走本地文件。",
                        color = TextSecondary, fontSize = 14.sp)
                    if (state.downloads.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        GlassButton("▶ 播放全部", primary = true, onClick = {
                            state.playFromList(state.downloads.toList(), 0)
                        })
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            if (state.downloads.isEmpty()) {
                item { EmptyHint("在歌曲菜单或正在播放页点「下载」，歌曲会出现在这里") }
            }
            itemsIndexed(state.downloads, key = { _, s -> "d" + s.key }) { index, song ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SongRow(song, state, state.current?.key == song.key) {
                            state.playFromList(state.downloads.toList(), index)
                        }
                    }
                    GlassIconButton(IconKind.Close, onClick = { state.deleteDownload(song) },
                        size = 34.dp, iconSize = 14.dp, tint = TextSecondary)
                    Spacer(Modifier.width(14.dp))
                }
            }
        }
    }
}

// ---------- official charts （排行榜） ----------

@Composable
fun ToplistsPage(state: AppState) {
    androidx.compose.runtime.LaunchedEffect(Unit) { state.loadToplists() }
    Box(Modifier.fillMaxSize()) {
        AmbientBackground(rememberCover(state.current?.img ?: ""))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PageBottomPad) {
            item { PageTopBar("排行榜", onBack = { state.showToplists = false }) }
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text("官方榜单", style = CodaType.LargeTitle, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text("飙升、新歌、原创、热歌等网易云官方榜，点开可播放全部。",
                        color = TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                }
            }
            if (state.toplistsLoading && state.toplists.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(40.dp),
                        contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
            }
            itemsIndexed(state.toplists, key = { i, it -> "chart$i" + it.key }) { _, chart ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                        .glass(corner = 22.dp, alpha = 0.10f)
                        .clickable { state.openCollection(chart) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(chart.cover, 64.dp, 14.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(chart.name, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                            color = TextPrimary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val meta = listOf(
                            chart.subtitle,
                            if (chart.trackCount > 0) "${chart.trackCount} 首" else "",
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(meta, style = CodaType.Caption, color = TextSecondary)
                        }
                        if (chart.description.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(chart.description.trim(), fontSize = 13.sp,
                                color = TextTertiary, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                        }
                    }
                    Text("›", fontSize = 22.sp, color = TextTertiary)
                }
            }
        }
    }
}
