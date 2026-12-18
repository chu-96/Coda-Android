package app.coda.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF8AB4FF),
                    background = Color(0xFF101014),
                    surface = Color(0xFF17171E),
                    surfaceVariant = Color(0xFF23232E),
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
                state.pollPosition()
                delay(500)
            }
        }

        val filePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    try {
                        val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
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

        if (state.showNowPlaying) {
            NowPlayingScreen(state)
            return
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    MiniPlayer(state)
                    NavigationBar {
                        NavigationBarItem(
                            selected = state.tab == 0,
                            onClick = { state.tab = 0 },
                            icon = { Text("🔍") },
                            label = { Text("搜索") },
                        )
                        NavigationBarItem(
                            selected = state.tab == 1,
                            onClick = { state.tab = 1 },
                            icon = { Text("♡") },
                            label = { Text("资料库") },
                        )
                        NavigationBarItem(
                            selected = state.tab == 2,
                            onClick = { state.tab = 2 },
                            icon = { Text("♪") },
                            label = { Text("音源") },
                        )
                    }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                when (state.tab) {
                    0 -> SearchScreen(state)
                    1 -> LibraryScreen(state)
                    else -> SourcesScreen(state) {
                        filePicker.launch(arrayOf("*/*"))
                    }
                }
            }
        }
    }
}
