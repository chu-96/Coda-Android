package app.coda.android

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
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
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(Http.UA)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 90_000, 2_500, 5_000)
            .build()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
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
        @Volatile var instance: PlaybackService? = null
        @Volatile var playerInstance: ExoPlayer? = null
        @Volatile var onServiceReady: ((ExoPlayer) -> Unit)? = null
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
