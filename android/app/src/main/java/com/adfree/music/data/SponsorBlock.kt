package com.adfree.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray

/** A span of a track (in ms) that should be skipped automatically. */
data class SkipSegment(val startMs: Long, val endMs: Long, val category: String)

/**
 * Community-sourced segment database (sponsor.ajay.app). Removes the "ads"
 * that are baked into uploads themselves: sponsor reads, self-promotion,
 * "like & subscribe" reminders and non-music sections of music videos.
 */
object SponsorBlock {
    private val CATEGORIES = listOf("sponsor", "selfpromo", "interaction", "music_offtopic")

    suspend fun segments(videoId: String): List<SkipSegment> = withContext(Dispatchers.IO) {
        val url = "https://sponsor.ajay.app/api/skipSegments".toHttpUrl().newBuilder()
            .addQueryParameter("videoID", videoId)
            .addQueryParameter("categories", JSONArray(CATEGORIES).toString())
            .build()
        val req = Request.Builder().url(url).header("User-Agent", "AdFreeMusic/1.0").build()
        runCatching {
            Http.client.newCall(req).execute().use { resp ->
                // 404 simply means "no segments submitted for this video".
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body!!.string())
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val seg = o.getJSONArray("segment")
                    SkipSegment(
                        startMs = (seg.getDouble(0) * 1000).toLong(),
                        endMs = (seg.getDouble(1) * 1000).toLong(),
                        category = o.optString("category"),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
