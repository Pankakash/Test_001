package com.adfree.music.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.adfree.music.data.Http
import com.adfree.music.data.MusicRepository
import com.adfree.music.data.Settings
import com.adfree.music.data.SkipSegment
import com.adfree.music.data.SponsorBlock
import com.adfree.music.ui.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Background playback. Queue items carry a `ytm://track/<videoId>` placeholder URI;
 * the real ad-free audio URL is resolved lazily, right when ExoPlayer opens the
 * item, by [ResolvingDataSource]. That keeps queues cheap and lets an expired
 * URL be swapped for a fresh one transparently.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var repo: MusicRepository
    private lateinit var settings: Settings
    private var session: MediaSession? = null

    private var segments: List<SkipSegment> = emptyList()
    private var retriedId: String? = null

    override fun onCreate() {
        super.onCreate()
        repo = MusicRepository.get(this)
        settings = Settings(this)

        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.USER_AGENT)
        val resolving = ResolvingDataSource.Factory(http) { spec ->
            if (spec.uri.scheme != SCHEME) return@Factory spec
            val id = spec.uri.lastPathSegment ?: throw IOException("Bad media uri ${spec.uri}")
            val stream = try {
                runBlocking { repo.resolve(id) }
            } catch (t: Throwable) {
                throw IOException(t.message, t)
            }
            spec.withUri(Uri.parse(stream.url))
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(PlayerListener(player))

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(openApp)
            .build()

        handler.post(skipTicker)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(skipTicker)
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Controllers send items without a URI; attach our lazy placeholder. */
    private inner class SessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { item ->
                item.buildUpon().setUri("$SCHEME://track/${item.mediaId}").build()
            }.toMutableList()
        )
    }

    private inner class PlayerListener(private val player: ExoPlayer) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            segments = emptyList()
            val id = mediaItem?.mediaId ?: return
            if (!settings.sponsorBlock) return
            scope.launch {
                val found = SponsorBlock.segments(id)
                if (player.currentMediaItem?.mediaId == id) segments = found
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId ?: return
            val position = player.currentPosition
            repo.invalidate(id)
            val httpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            if (retriedId != id && (httpStatus == 403 || httpStatus == 410)) {
                // Stream URL probably expired: resolve again and carry on.
                retriedId = id
                player.prepare()
                player.seekTo(position)
                player.play()
                return
            }
            PlayerEvents.post("Couldn't play: ${error.cause?.message ?: error.errorCodeName}")
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) retriedId = null
        }
    }

    /** Jumps over SponsorBlock segments (sponsor reads, promos, non-music parts). */
    private val skipTicker = object : Runnable {
        override fun run() {
            val player = session?.player
            if (player != null && player.isPlaying && settings.sponsorBlock) {
                val pos = player.currentPosition
                segments.firstOrNull { pos >= it.startMs && pos < it.endMs - 300 }?.let {
                    player.seekTo(it.endMs)
                    PlayerEvents.post("Skipped ${it.category.replace('_', ' ')}")
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    companion object {
        const val SCHEME = "ytm"
    }
}
