package com.adfree.music.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Tries every available source in order until one works, so playback keeps
 * going when YouTube changes something that breaks one of them.
 *
 * Shared by the UI and the playback service (same process), so a stream
 * resolved once is reused until its URL is close to expiring.
 */
class MusicRepository private constructor(context: Context) {
    private val settings = Settings(context)
    private val direct = NewPipeSource()
    private val piped = PipedSource()
    private val cache = ConcurrentHashMap<String, Pair<Long, ResolvedStream>>()

    private fun sources(): List<MusicSource> = when (settings.sourceMode) {
        SourceMode.AUTO -> listOf(direct, piped)
        SourceMode.DIRECT_ONLY -> listOf(direct)
        SourceMode.PIPED_ONLY -> listOf(piped)
    }

    suspend fun search(query: String): List<Track> = firstSuccess { it.search(query) }

    suspend fun resolve(videoId: String): ResolvedStream {
        cache[videoId]?.let { (at, stream) ->
            if (SystemClock.elapsedRealtime() - at < CACHE_TTL_MS) return stream
        }
        return firstSuccess { it.resolve(videoId) }.also {
            cache[videoId] = SystemClock.elapsedRealtime() to it
        }
    }

    /** Forget a cached URL, e.g. after the CDN rejected it as expired. */
    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }

    private suspend fun <T> firstSuccess(block: suspend (MusicSource) -> T): T {
        val errors = mutableListOf<String>()
        for (source in sources()) {
            try {
                return block(source)
            } catch (t: Throwable) {
                Log.w(TAG, "${source.name} failed", t)
                errors += "${source.name}: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        throw IllegalStateException("All sources failed\n" + errors.joinToString("\n"))
    }

    companion object {
        private const val TAG = "MusicRepository"
        // Stream URLs from YouTube are valid for ~6h; refresh well before that.
        private const val CACHE_TTL_MS = 60 * 60 * 1000L

        @Volatile private var instance: MusicRepository? = null

        fun get(context: Context): MusicRepository =
            instance ?: synchronized(this) {
                instance ?: MusicRepository(context.applicationContext).also { instance = it }
            }
    }
}
