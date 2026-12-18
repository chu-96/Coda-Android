package app.coda.android

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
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
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build()
        )
        instance = this
        playerInstance = player
        onServiceReady?.invoke(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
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
        .setUri(url)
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

val Player.isPlayingSafe: Boolean get() = playWhenReady && playbackState != Player.STATE_ENDED
