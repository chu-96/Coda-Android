package app.coda.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 13+: without POST_NOTIFICATIONS the playback foreground
        // notification is hidden and some OEM builds kill the service.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001
            )
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF8AB4FF),
                    background = Color(0xFF08090E),
                    surface = Color(0xFF14161F),
                    surfaceVariant = Color(0xFF23232E),
                    onBackground = Color.White,
                    onSurface = Color.White,
                )
            ) {
                CodaApp()
            }
        }
    }

    @Composable
    private fun CodaApp() {
        val scope = rememberCoroutineScope()
        val state = remember { AppState(applicationContext, scope) }
        val snackbar = remember { SnackbarHostState() }

        LaunchedEffect(state.message) {
            state.message?.let {
                snackbar.showSnackbar(it)
                state.message = null
            }
        }
        LaunchedEffect(Unit) {
            while (true) {
                runCatching { state.pollPosition() }
                delay(250)
            }
        }

        val filePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    try {
                        val text = kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO
                        ) {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                                ?: throw Exception("读不到文件")
                        }
                        state.importScriptText(text, "导入的音源")
                    } catch (e: Exception) {
                        state.toast("导入失败：${e.message}")
                    }
                }
            }
        }

        BackHandler(state.showNowPlaying) { state.showNowPlaying = false }
        BackHandler(!state.showNowPlaying && state.pageStack.isNotEmpty()) {
            state.closePage()
        }
        BackHandler(!state.showNowPlaying && state.pageStack.isEmpty() &&
            (state.showReport || state.showDownloads || state.showToplists)) {
            state.showReport = false
            state.showDownloads = false
            state.showToplists = false
        }

        Box(Modifier.fillMaxSize()) {
            AmbientBackground(rememberCover(state.current?.img ?: ""))

            when (state.tab) {
                0 -> ExploreScreen(state)
                1 -> SearchScreen(state)
                2 -> LibraryScreen(state)
                else -> SourcesScreen(state) { filePicker.launch(arrayOf("*/*")) }
            }

            if (state.showReport) ReportPage(state)
            if (state.showDownloads) DownloadsPage(state)
            if (state.showToplists) ToplistsPage(state)

            // Collection detail must render LAST (topmost): opening a chart
            // from ToplistsPage pushes onto pageStack while showToplists is
            // still true, so rendering the detail first buried it under the
            // chart list and taps looked like they did nothing.
            state.pageStack.lastOrNull()?.let { info ->
                CollectionPage(state, info)
            }

            // floating glass dock: mini player + tab pill
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            ) {
                MiniPlayer(state)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.padding(horizontal = 14.dp).fillMaxWidth()
                        .glass(corner = 50.dp, alpha = 0.14f, borderAlpha = 0.28f,
                            elevation = 16.dp)
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    val tabs = listOf(
                        Triple(0, IconKind.Note, "推荐"),
                        Triple(1, IconKind.Search, "搜索"),
                        Triple(2, IconKind.Library, "资料库"),
                        Triple(3, IconKind.Lyrics, "音源"),
                    )
                    tabs.forEach { (index, icon, label) ->
                        val selected = state.tab == index &&
                            state.pageStack.isEmpty() &&
                            !state.showReport && !state.showDownloads
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) Color.White.copy(alpha = 0.92f)
                                    else Color.Transparent
                                )
                                .clickable(interaction, indication = null) {
                                    state.tab = index
                                    state.pageStack.clear()
                                    state.showReport = false
                                    state.showDownloads = false
                                    state.showToplists = false
                                }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            GlassIcon(
                                icon, Modifier.size(21.dp),
                                if (selected) Color(0xFF101014) else TextSecondary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                label, fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold
                                else FontWeight.Normal,
                                color = if (selected) Color(0xFF101014) else TextSecondary,
                            )
                        }
                    }
                }
            }

            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 190.dp),
            ) { data ->
                Snackbar(
                    containerColor = Color.White.copy(alpha = 0.92f),
                    contentColor = Color(0xFF101014),
                    shape = RoundedCornerShape(50),
                ) { Text(data.visuals.message) }
            }

            AnimatedVisibility(
                visible = state.showNowPlaying,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            ) {
                NowPlayingScreen(state)
            }
        }
    }
}
