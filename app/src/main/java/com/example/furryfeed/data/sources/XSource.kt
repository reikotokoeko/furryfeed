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
import com.example.furryfeed.data.str
import com.example.furryfeed.data.urlEncode
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * X (Twitter) через официальный API v2. Нужен Bearer-токен твоего приложения
 * с доступом к поиску постов (на момент написания это платный тариф X API).
 * Без токена источник просто пропускается.
 */
class XSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "x"
    override val label = "X"

    private var next: String? = null
    private var authorNext: String? = null
    private val hashtag = Regex("#[\\p{L}\\p{N}_]+")

    override fun reset() {
        next = null
    }

    override fun resetAuthor() {
        authorNext = null
    }

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val token = q.config.xToken.trim()
        if (token.isEmpty()) return@withContext emptyList()

        val tags = when (q.mode) {
            ContentMode.ALL -> "(#furry OR #furryart OR #furryfandom)"
            ContentMode.LIVE -> "(#fursuit OR #fursuitfriday)"
            ContentMode.DRAWN -> "(#furryart OR #furryartist)"
        }
        val (items, nextToken) = search(token, "$tags has:videos -is:retweet ${q.search}".trim(), q, next)
        next = nextToken
        items
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val token = q.config.xToken.trim()
            if (token.isEmpty()) return@withContext emptyList()
            val (items, nextToken) = search(token, "from:$authorKey has:videos -is:retweet", q, authorNext)
            authorNext = nextToken
            items
        }

    private fun search(
        token: String,
        query: String,
        q: SourceQuery,
        nextToken: String?,
    ): Pair<List<VideoItem>, String?> {
        val url = buildString {
            append("https://api.twitter.com/2/tweets/search/recent?max_results=50")
            append("&query=").append(urlEncode(query))
            append("&expansions=attachments.media_keys,author_id")
            append("&media.fields=type,variants,preview_image_url")
            append("&tweet.fields=possibly_sensitive,public_metrics,text")
            append("&user.fields=username")
            nextToken?.let { append("&next_token=").append(urlEncode(it)) }
        }

        val body = try {
            http.fetchBody(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        } catch (e: HttpError) {
            throw IOException("HTTP ${e.code}. Проверь токен и тариф X API")
        }

        val root = JsonParser.parseString(body).asJsonObject
        val newNext = root.obj("meta")?.str("next_token")

        val includes = root.obj("includes")
        val media = includes?.arr("media")?.map { it.asJsonObject }?.associateBy { it.str("media_key") }.orEmpty()
        val users = includes?.arr("users")?.map { it.asJsonObject }?.associateBy { it.str("id") }.orEmpty()

        val items = root.arr("data")?.mapNotNull { element ->
            val tweet = element.asJsonObject
            val sensitive = tweet.bool("possibly_sensitive")
            if (sensitive != q.adultOnly) return@mapNotNull null

            val keys = tweet.obj("attachments")?.arr("media_keys")?.map { it.asString }.orEmpty()
            val video = keys.mapNotNull { media[it] }
                .firstOrNull { it.str("type") == "video" || it.str("type") == "animated_gif" }
                ?: return@mapNotNull null
            val variant = video.arr("variants")?.map { it.asJsonObject }
                ?.filter { it.str("content_type") == "video/mp4" }
                ?.maxByOrNull { it.int("bit_rate") }
                ?: return@mapNotNull null
            val mp4 = variant.str("url") ?: return@mapNotNull null

            val tweetId = tweet.str("id") ?: return@mapNotNull null
            val username = users[tweet.str("author_id")]?.str("username")
            val text = tweet.str("text").orEmpty()

            VideoItem(
                id = "x:$tweetId",
                source = id,
                sourceLabel = label,
                playUrl = mp4,
                downloadUrl = mp4,
                postUrl = username?.let { "https://x.com/$it/status/$tweetId" },
                rating = if (sensitive) "e" else "s",
                tags = hashtag.findAll(text).map { it.value.drop(1) }.take(8).toList(),
                author = username?.let { "@$it" },
                authorKey = username,
                caption = text.ifBlank { null },
                score = tweet.obj("public_metrics")?.int("like_count") ?: 0,
                thumbUrl = video.str("preview_image_url"),
            )
        }.orEmpty()

        return items to newNext
    }
}
