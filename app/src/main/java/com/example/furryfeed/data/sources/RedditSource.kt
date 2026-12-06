package com.example.furryfeed.data.sources

import com.example.furryfeed.data.HttpError
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource
import com.example.furryfeed.data.arr
import com.example.furryfeed.data.bool
import com.example.furryfeed.data.fetchBody
import com.example.furryfeed.data.int
import com.example.furryfeed.data.obj
import com.example.furryfeed.data.str
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

/**
 * Публичный JSON Reddit. Reddit иногда отвечает 403 на запросы без авторизации,
 * тогда источник покажет ошибку, а остальные продолжат работать.
 */
class RedditSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "reddit"
    override val label = "Reddit"

    private var after: String? = null

    override fun reset() {
        after = null
    }

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val subs = q.config.redditSubs.trim()
            .replace(Regex("[\\s,]+"), "+")
            .filter { it.isLetterOrDigit() || it == '_' || it == '+' }
        if (subs.isEmpty()) return@withContext emptyList()

        val afterParam = after?.let { "&after=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val url = if (q.search.isBlank()) {
            "https://www.reddit.com/r/$subs/hot.json?limit=50&raw_json=1$afterParam"
        } else {
            val text = URLEncoder.encode(q.search, "UTF-8")
            "https://www.reddit.com/r/$subs/search.json?q=$text&restrict_sr=1&sort=new&limit=50&raw_json=1$afterParam"
        }

        val body = try {
            http.fetchBody(Request.Builder().url(url).build())
        } catch (e: HttpError) {
            throw IOException("HTTP ${e.code} (Reddit может требовать авторизацию)")
        }

        val data = JsonParser.parseString(body).asJsonObject.obj("data") ?: return@withContext emptyList()
        after = data.str("after")

        data.arr("children")?.mapNotNull { child ->
            val d = child.asJsonObject.obj("data") ?: return@mapNotNull null
            val over18 = d.bool("over_18")
            if (over18 && !q.adultEnabled) return@mapNotNull null

            val video = d.obj("secure_media")?.obj("reddit_video")
                ?: d.obj("media")?.obj("reddit_video")
                ?: d.obj("preview")?.obj("reddit_video_preview")
                ?: return@mapNotNull null

            val hls = video.str("hls_url")
            val fallback = video.str("fallback_url")
            // HLS воспроизводится со звуком, прямой mp4 у Reddit идёт без звука, но его можно скачать
            val play = hls ?: fallback ?: return@mapNotNull null

            val subreddit = d.str("subreddit")
            val title = d.str("title")
            VideoItem(
                id = "reddit:${d.str("id") ?: return@mapNotNull null}",
                source = id,
                sourceLabel = label,
                playUrl = play,
                downloadUrl = fallback,
                postUrl = d.str("permalink")?.let { "https://www.reddit.com$it" },
                rating = if (over18) "e" else "s",
                tags = listOfNotNull(subreddit?.let { "r_$it" }, d.str("link_flair_text")),
                author = d.str("author")?.let { "u/$it" },
                caption = title,
                score = d.int("ups"),
            )
        }.orEmpty()
    }
}
