package com.adfree.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Talks to YouTube Music directly (on-device) via NewPipeExtractor.
 * Audio is fetched as a raw stream, so the ad breaks the official player
 * would inject never get requested.
 */
class NewPipeSource : MusicSource {
    override val name = "YouTube Music (direct)"
    private val service = ServiceList.YouTube

    override suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        val handler = service.searchQHFactory.fromQuery(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            "",
        )
        SearchInfo.getInfo(service, handler).relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val id = runCatching { service.streamLHFactory.getId(item.url) }.getOrNull()
                    ?: return@mapNotNull null
                Track(
                    videoId = id,
                    title = item.name,
                    artist = item.uploaderName.orEmpty(),
                    durationSec = item.duration,
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.height }?.url,
                )
            }
    }

    override suspend fun resolve(videoId: String): ResolvedStream = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        val best = info.audioStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
            .maxByOrNull { it.averageBitrate }
            ?: error("No progressive audio stream for $videoId")
        ResolvedStream(
            url = best.content,
            mimeType = best.format?.mimeType,
            bitrate = best.averageBitrate,
            source = name,
            track = Track(
                videoId = videoId,
                title = info.name,
                artist = info.uploaderName.orEmpty(),
                durationSec = info.duration,
                thumbnailUrl = info.thumbnails.maxByOrNull { it.height }?.url,
            ),
        )
    }
}
