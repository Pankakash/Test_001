package com.adfree.music.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.adfree.music.data.MusicRepository
import com.adfree.music.data.Settings
import com.adfree.music.data.SourceMode
import com.adfree.music.data.Track
import com.adfree.music.data.extractVideoId
import com.adfree.music.player.PlaybackService
import com.adfree.music.player.PlayerEvents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

data class NowPlaying(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
)

data class UiState(
    val query: String = "",
    val results: List<Track> = emptyList(),
    val searching: Boolean = false,
    val nowPlaying: NowPlaying? = null,
    val sourceMode: SourceMode = SourceMode.AUTO,
    val sponsorBlock: Boolean = true,
)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = MusicRepository.get(app)
    private val settings = Settings(app)

    private val _state = MutableStateFlow(
        UiState(sourceMode = settings.sourceMode, sponsorBlock = settings.sponsorBlock)
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** One-off messages (errors, "skipped sponsor", ...). */
    val messages = PlayerEvents.messages

    private var controller: MediaController? = null
    private val connected = CompletableDeferred<MediaController>()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val c = MediaController.Builder(app, token).buildAsync().await()
            controller = c
            connected.complete(c)
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
            })
            refresh()
            // Progress bar ticker.
            while (true) {
                delay(500)
                if (c.isPlaying) refresh()
            }
        }
    }

    fun onQueryChange(q: String) = _state.update { it.copy(query = q) }

    fun search() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) return
        // A pasted link plays straight away instead of searching.
        extractVideoId(q)?.let { playById(it); return }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            try {
                val results = repo.search(q)
                _state.update { it.copy(results = results) }
                if (results.isEmpty()) PlayerEvents.post("No results")
            } catch (t: Throwable) {
                PlayerEvents.post("Search failed: ${t.message}")
            } finally {
                _state.update { it.copy(searching = false) }
            }
        }
    }

    /** Plays [track] and queues the rest of the current results after it. */
    fun play(track: Track) {
        val c = controller ?: return
        val list = _state.value.results
        val index = list.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
        val items = if (list.isEmpty()) listOf(track.toMediaItem()) else list.map { it.toMediaItem() }
        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    fun enqueue(track: Track) {
        val c = controller ?: return
        c.addMediaItem(track.toMediaItem())
        if (c.mediaItemCount == 1) {
            c.prepare()
            c.play()
        }
        PlayerEvents.post("Added to queue: ${track.title}")
    }

    /** For shared / pasted links: look up metadata, then play. */
    fun playById(videoId: String) {
        viewModelScope.launch {
            try {
                val stream = repo.resolve(videoId)
                val c = connected.await()
                c.setMediaItem(stream.track.toMediaItem())
                c.prepare()
                c.play()
            } catch (t: Throwable) {
                PlayerEvents.post("Couldn't open link: ${t.message}")
            }
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) = controller?.seekTo(ms)

    fun setSourceMode(mode: SourceMode) {
        settings.sourceMode = mode
        _state.update { it.copy(sourceMode = mode) }
    }

    fun setSponsorBlock(enabled: Boolean) {
        settings.sponsorBlock = enabled
        _state.update { it.copy(sponsorBlock = enabled) }
    }

    private fun refresh() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val np = item?.let {
            val md = it.mediaMetadata
            NowPlaying(
                title = md.title?.toString().orEmpty(),
                artist = md.artist?.toString().orEmpty(),
                artworkUrl = md.artworkUri?.toString(),
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition.coerceAtLeast(0),
                durationMs = c.duration.takeIf { d -> d > 0 } ?: 0L,
                hasNext = c.hasNextMediaItem(),
                hasPrevious = c.hasPreviousMediaItem() || c.currentPosition > 3000,
            )
        }
        _state.update { it.copy(nowPlaying = np) }
    }

    override fun onCleared() {
        controller?.release()
        super.onCleared()
    }
}

private fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(videoId)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(thumbnailUrl?.let(Uri::parse))
            .build()
    )
    .build()
