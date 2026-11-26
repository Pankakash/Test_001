package com.adfree.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

/**
 * Fallback source: public Piped API instances. Piped is an open-source,
 * ad-free YouTube front-end; its API returns plain audio stream URLs.
 * Several instances are tried in order because public ones come and go.
 */
class PipedSource(
    private val instances: List<String> = DEFAULT_INSTANCES,
) : MusicSource {
    override val name = "Piped"

    override suspend fun search(query: String): List<Track> = firstWorking { base ->
        val url = "$base/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("filter", "music_songs")
            .build().toString()
        val items = getJson(url).getJSONArray("items")
        (0 until items.length()).mapNotNull { i ->
            val o = items.getJSONObject(i)
            if (o.optString("type") != "stream") return@mapNotNull null
            val id = extractVideoId(o.optString("url")) ?: return@mapNotNull null
            Track(
                videoId = id,
                title = o.optString("title"),
                artist = o.optString("uploaderName"),
                durationSec = o.optLong("duration", -1),
                thumbnailUrl = o.optString("thumbnail").ifEmpty { null },
            )
        }
    }

    override suspend fun resolve(videoId: String): ResolvedStream = firstWorking { base ->
        val json = getJson("$base/streams/$videoId")
        val streams = json.getJSONArray("audioStreams")
        val best = (0 until streams.length())
            .map { streams.getJSONObject(it) }
            .filter { it.optString("url").isNotEmpty() }
            .maxByOrNull { it.optInt("bitrate") }
            ?: error("No audio streams for $videoId")
        ResolvedStream(
            url = best.getString("url"),
            mimeType = best.optString("mimeType").ifEmpty { null },
            bitrate = best.optInt("bitrate"),
            source = "$name (${base.toHttpUrl().host})",
            track = Track(
                videoId = videoId,
                title = json.optString("title"),
                artist = json.optString("uploader"),
                durationSec = json.optLong("duration", -1),
                thumbnailUrl = json.optString("thumbnailUrl").ifEmpty { null },
            ),
        )
    }

    private suspend fun <T> firstWorking(block: (String) -> T): T = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        for (base in instances) {
            try {
                return@withContext block(base)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IllegalStateException("No Piped instances configured")
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()
        Http.client.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "HTTP ${resp.code} from $url" }
            return JSONObject(resp.body!!.string())
        }
    }

    companion object {
        val DEFAULT_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.r4fo.com",
        )
    }
}
