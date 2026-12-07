package com.example.furryfeed.data.sources

import com.example.furryfeed.data.HttpError
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource
import com.example.furryfeed.data.arr
import com.example.furryfeed.data.fetchBody
import com.example.furryfeed.data.int
import com.example.furryfeed.data.obj
import com.example.furryfeed.data.str
import com.example.furryfeed.data.urlEncode
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Bluesky: поиск постов с видео по хэштегу. Для поиска нужен аккаунт и пароль приложения
 * (Настройки Bluesky → Пароли приложений), основной пароль вводить не нужно.
 * Страница автора работает без входа. Видео отдаются потоком HLS, поэтому скачать их нельзя.
 */
class BlueskySource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "bluesky"
    override val label = "Bluesky"

    private val host = "https://bsky.social/xrpc"
    private val publicHost = "https://public.api.bsky.app/xrpc"
    private val adultLabels = setOf("porn", "sexual", "nudity", "graphic-media")
    private val hashtag = Regex("#[\\p{L}\\p{N}_]+")

    private var cursor: String? = null
    private var authorCursor: String? = null
    private var jwt: String? = null
    private var jwtKey: String? = null

    override fun reset() {
        cursor = null
    }

    override fun resetAuthor() {
        authorCursor = null
    }

    private fun login(handle: String, password: String): String {
        val key = "$handle|$password"
        jwt?.let { if (jwtKey == key) return it }

        val payload = JsonObject().apply {
            addProperty("identifier", handle)
            addProperty("password", password)
        }.toString()
        val request = Request.Builder()
            .url("$host/com.atproto.server.createSession")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val token = try {
            JsonParser.parseString(http.fetchBody(request)).asJsonObject.str("accessJwt")
        } catch (e: HttpError) {
            throw IOException("не удалось войти, HTTP ${e.code}. Проверь логин и пароль приложения")
        } ?: throw IOException("не удалось войти")

        jwt = token
        jwtKey = key
        return token
    }

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val handle = q.config.bskyHandle.trim()
        val password = q.config.bskyPassword.trim()
        if (handle.isEmpty() || password.isEmpty()) return@withContext emptyList()

        val token = login(handle, password)
        val query = "#${q.mode.hashtag} ${q.search}".trim()
        val url = buildString {
            append("$host/app.bsky.feed.searchPosts?limit=50&sort=latest&q=")
            append(urlEncode(query))
            cursor?.let { append("&cursor=").append(urlEncode(it)) }
        }

        val body = try {
            http.fetchBody(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        } catch (e: HttpError) {
            // Токен мог истечь, при следующей загрузке войдём заново
            if (e.code == 400 || e.code == 401) jwt = null
            throw e
        }

        val root = JsonParser.parseString(body).asJsonObject
        cursor = root.str("cursor")

        root.arr("posts")?.mapNotNull { parsePost(it.asJsonObject, q) }.orEmpty()
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val url = buildString {
                append("$publicHost/app.bsky.feed.getAuthorFeed?limit=50&filter=posts_with_video&actor=")
                append(urlEncode(authorKey))
                authorCursor?.let { append("&cursor=").append(urlEncode(it)) }
            }
            val body = http.fetchBody(Request.Builder().url(url).build())
            val root = JsonParser.parseString(body).asJsonObject
            authorCursor = root.str("cursor")

            root.arr("feed")?.mapNotNull { entry ->
                val item = entry.asJsonObject
                // Репосты чужих видео пропускаем, нужны только посты самого автора
                if (item.obj("reason") != null) return@mapNotNull null
                item.obj("post")?.let { parsePost(it, q) }
            }.orEmpty()
        }

    private fun parsePost(post: JsonObject, q: SourceQuery): VideoItem? {
        val embed = post.obj("embed") ?: return null
        if (embed.str("\$type") != "app.bsky.embed.video#view") return null
        val playlist = embed.str("playlist") ?: return null
        val uri = post.str("uri") ?: return null

        val record = post.obj("record")
        val text = record?.str("text").orEmpty()

        val labels = buildList {
            post.arr("labels")?.forEach { add(it.asJsonObject.str("val")) }
            record?.obj("labels")?.arr("values")?.forEach { add(it.asJsonObject.str("val")) }
        }.filterNotNull()
        val adult = labels.any { it in adultLabels }
        if (adult != q.adultOnly) return null

        val authorHandle = post.obj("author")?.str("handle")
        val rkey = uri.substringAfterLast('/')

        return VideoItem(
            id = "bluesky:$uri",
            source = id,
            sourceLabel = label,
            playUrl = playlist,
            downloadUrl = null,
            postUrl = authorHandle?.let { "https://bsky.app/profile/$it/post/$rkey" },
            rating = if (adult) "e" else "s",
            tags = hashtag.findAll(text).map { it.value.drop(1) }.take(8).toList(),
            author = authorHandle?.let { "@$it" },
            authorKey = authorHandle,
            caption = text.ifBlank { null },
            score = post.int("likeCount"),
            thumbUrl = embed.str("thumbnail"),
        )
    }
}
