package com.example.furryfeed.data.sources

import com.example.furryfeed.data.ContentMode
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
import com.example.furryfeed.data.parseJson
import com.example.furryfeed.data.requireObject
import com.example.furryfeed.data.str
import com.example.furryfeed.data.urlEncode
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Публичный JSON Reddit. Reddit часто отвечает 403 на запросы без входа,
 * поэтому пробуем обычный и старый адреса с браузерным User-Agent.
 * Если оба закрыты, источник покажет ошибку, а остальные продолжат работать.
 */
class RedditSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "reddit"
    override val label = "Reddit"

    private var after: String? = null
    private var authorAfter: String? = null

    override fun reset() {
        after = null
    }

    override fun resetAuthor() {
        authorAfter = null
    }

    private fun cleanSubs(raw: String): List<String> =
        raw.split(Regex("[\\s,+]+"))
            .map { s -> s.filter { it.isLetterOrDigit() || it == '_' } }
            .filter { it.isNotEmpty() }

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val raw = when (q.mode) {
            ContentMode.LIVE -> q.config.redditSubsLive
            ContentMode.DRAWN -> q.config.redditSubs
            ContentMode.ALL -> q.config.redditSubs + " " + q.config.redditSubsLive
        }
        val subs = cleanSubs(raw).distinct().joinToString("+")
        if (subs.isEmpty()) return@withContext emptyList()

        val afterParam = after?.let { "&after=${urlEncode(it)}" }.orEmpty()
        val path = if (q.search.isBlank()) {
            "/r/$subs/hot.json?limit=50&raw_json=1$afterParam"
        } else {
            "/r/$subs/search.json?q=${urlEncode(q.search)}&restrict_sr=1&sort=new&limit=50&raw_json=1$afterParam"
        }

        val data = fetchData(path) ?: return@withContext emptyList()
        after = data.str("after")
        parse(data, q)
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val afterParam = authorAfter?.let { "&after=${urlEncode(it)}" }.orEmpty()
            val path = "/user/${urlEncode(authorKey)}/submitted.json?limit=50&sort=new&raw_json=1$afterParam"
            val data = fetchData(path) ?: return@withContext emptyList()
            authorAfter = data.str("after")
            parse(data, q)
        }

    private fun fetchData(path: String): JsonObject? {
        var lastCode = 0
        for (host in listOf("www.reddit.com", "old.reddit.com", "api.reddit.com")) {
            try {
                val request = Request.Builder()
                    .url("https://$host$path")
                    .header("User-Agent", if (host == "api.reddit.com") "android:com.furryfeed.app:v4 (by /u/furryfeed_app)" else Net.BROWSER_USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                val body = http.fetchBody(request)
                return parseJson(body).requireObject().obj("data")
            } catch (e: HttpError) {
                lastCode = e.code
            } catch (e: IOException) {
                if (host == "api.reddit.com") throw e
            }
        }
        throw IOException("Reddit не пустил без входа (ошибка $lastCode)")
    }

    private fun parse(data: JsonObject, q: SourceQuery): List<VideoItem> =
        data.arr("children")?.mapNotNull { child ->
            val d = child.asJsonObject.obj("data") ?: return@mapNotNull null
            val over18 = d.bool("over_18")
            if (over18 != q.adultOnly) return@mapNotNull null

            val video = d.obj("secure_media")?.obj("reddit_video")
                ?: d.obj("media")?.obj("reddit_video")
                ?: d.obj("preview")?.obj("reddit_video_preview")
                ?: return@mapNotNull null

            val hls = video.str("hls_url")
            val fallback = video.str("fallback_url")
            // HLS воспроизводится со звуком, прямой mp4 у Reddit идёт без звука, но его можно скачать
            val play = hls ?: fallback ?: return@mapNotNull null

            val subreddit = d.str("subreddit")
            val author = d.str("author")?.takeIf { it != "[deleted]" }
            val thumb = d.obj("preview")?.arr("images")?.firstOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject?.obj("source")?.str("url")
            VideoItem(
                id = "reddit:${d.str("id") ?: return@mapNotNull null}",
                source = id,
                sourceLabel = label,
                playUrl = play,
                downloadUrl = fallback,
                postUrl = d.str("permalink")?.let { "https://www.reddit.com$it" },
                rating = if (over18) "e" else "s",
                tags = listOfNotNull(subreddit?.let { "r_$it" }, d.str("link_flair_text")),
                author = author?.let { "u/$it" },
                authorKey = author,
                caption = d.str("title"),
                score = d.int("ups"),
                thumbUrl = thumb,
            )
        }.orEmpty()
}
