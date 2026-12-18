package app.coda.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // CRITICAL: startForegroundService() gives us ~5s to call
        // startForeground(), otherwise Android kills the whole app with
        // ForegroundServiceDidNotStartInTimeException. Media3 only promotes
        // the service once playback/notification state requires it, which
        // may be too late (buffering, paused, permission denied...).
        // Promote immediately with a placeholder notification BEFORE
        // building ExoPlayer/MediaSession; Media3's provider later
        // replaces this notification (same id) with the media controls.
        if (!promoteToForeground()) {
            stopSelf()
            return
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(Http.UA)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 90_000, 2_500, 5_000)
            .build()
        // Many CDNs (Bilibili above all) 403 without a Referer. Inject
        // per-host Referer/UA at request time; headers a source script
        // explicitly supplied for this URL win over our defaults.
        val resolvingFactory = ResolvingDataSource.Factory(httpFactory) { spec: DataSpec ->
            val extra = headersFor(spec.uri.toString())
            if (extra.isEmpty()) spec
            else {
                val merged = LinkedHashMap<String, String>()
                merged.putAll(extra)
                merged.putAll(spec.httpRequestHeaders)
                spec.buildUpon().setHttpRequestHeaders(merged).build()
            }
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(pending)
            .build()
        runCatching {
            setMediaNotificationProvider(
                DefaultMediaNotificationProvider.Builder(this).build()
            )
        }
        instance = this
        playerInstance = player
        onServiceReady?.invoke(player)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every startForegroundService() call re-arms the 5s deadline,
        // even when the service is already running: re-promote first.
        if (!promoteToForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun promoteToForeground(): Boolean {
        return try {
            val manager = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager?.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID, "播放", NotificationManager.IMPORTANCE_LOW
                    ).apply { description = "Coda双开 播放控制" }
                )
            }
            val pending = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Coda双开")
                .setContentText("正在准备播放…")
                .setContentIntent(pending)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            runCatching { CrashLog.record(this, "fgs-promote", e, fatal = false) }
            false
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing from the notification; only stop when paused/idle.
        val p = session?.player
        if (p == null || !p.playWhenReady || p.playbackState == Player.STATE_IDLE ||
            p.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        runCatching {
            session?.run {
                player.release()
                release()
            }
        }
        session = null
        if (instance === this) instance = null
        playerInstance = null
        super.onDestroy()
    }

    companion object {
        // Same id as Media3 DefaultMediaNotificationProvider's default, so
        // its media notification replaces our placeholder in place.
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "coda_playback"
        @Volatile var instance: PlaybackService? = null
        @Volatile var playerInstance: ExoPlayer? = null
        @Volatile var onServiceReady: ((ExoPlayer) -> Unit)? = null

        /** Headers a source script returned alongside a play URL. */
        private val scriptHeaders =
            java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

        fun registerHeaders(url: String, headers: Map<String, String>) {
            if (headers.isNotEmpty()) scriptHeaders[url] = headers
        }

        /** Default request headers for known audio CDNs (anti-403). */
        fun headersFor(url: String): Map<String, String> {
            val host = runCatching { android.net.Uri.parse(url).host ?: "" }
                .getOrDefault("").lowercase()
            val defaults: Map<String, String> = when {
                host.contains("bilivideo") || host.contains("bilibili") ||
                    host.contains("hdslb") || host.startsWith("upos-") -> mapOf(
                    "Referer" to "https://www.bilibili.com/",
                    "User-Agent" to Http.UA,
                )
                host.contains("music.126") || host.contains("163.com") -> mapOf(
                    "Referer" to "https://music.163.com/",
                )
                host.contains("qq.com") || host.contains("gtimg") -> mapOf(
                    "Referer" to "https://y.qq.com/",
                )
                host.contains("kugou") -> mapOf(
                    "Referer" to "https://www.kugou.com/",
                )
                host.contains("kuwo") -> mapOf(
                    "Referer" to "https://www.kuwo.cn/",
                )
                host.contains("migu") -> mapOf(
                    "Referer" to "https://music.migu.cn/",
                )
                else -> emptyMap()
            }
            val fromScript = scriptHeaders[url] ?: emptyMap()
            if (fromScript.isEmpty()) return defaults
            val merged = LinkedHashMap<String, String>()
            merged.putAll(defaults)
            merged.putAll(fromScript)
            return merged
        }
    }
}

fun mediaItemFor(song: Song, url: String): MediaItem =
    MediaItem.Builder()
        .setUri(
            if (url.startsWith("/")) android.net.Uri.fromFile(java.io.File(url))
            else android.net.Uri.parse(url)
        )
        .setMediaId(song.key)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.name)
                .setArtist(song.singer)
                .setAlbumTitle(song.albumName)
                .apply {
                    if (song.img.isNotEmpty()) {
                        setArtworkUri(android.net.Uri.parse(song.img))
                    }
                }
                .build()
        )
        .build()

val Player.isPlayingSafe: Boolean get() = runCatching { playWhenReady && playbackState != Player.STATE_ENDED }.getOrDefault(false)
