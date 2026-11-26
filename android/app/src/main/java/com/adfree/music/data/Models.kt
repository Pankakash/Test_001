package com.adfree.music.data

data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
)

data class ResolvedStream(
    val url: String,
    val mimeType: String?,
    val bitrate: Int,
    val source: String,
    /** Metadata of the track, as reported by the source that resolved it. */
    val track: Track,
)

/** A place we can search for music and get a direct (ad-free) audio stream from. */
interface MusicSource {
    val name: String
    suspend fun search(query: String): List<Track>
    suspend fun resolve(videoId: String): ResolvedStream
}

/** Pulls an 11-char YouTube video id out of any youtube / music.youtube / youtu.be link. */
fun extractVideoId(text: String): String? {
    val patterns = listOf(
        Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
        Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
        Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})"""),
    )
    return patterns.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
}
