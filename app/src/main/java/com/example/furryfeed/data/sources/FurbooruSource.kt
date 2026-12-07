package com.example.furryfeed.data.sources

import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource
import com.example.furryfeed.data.arr
import com.example.furryfeed.data.fetchBody
import com.example.furryfeed.data.int
import com.example.furryfeed.data.obj
import com.example.furryfeed.data.parseJson
import com.example.furryfeed.data.requireObject
import com.example.furryfeed.data.str
import com.example.furryfeed.data.tagSearch
import com.example.furryfeed.data.urlEncode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Furbooru: большая фурри-галерея на движке Philomena, открытый API без ключей. */
class FurbooruSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "furbooru"
    override val label = "Furbooru"

    private var authorPage = 1

    override fun reset() = Unit

    override fun resetAuthor() {
        authorPage = 1
    }

    override suspend fun load(q: SourceQuery): List<VideoItem> {
        val mode = when (q.mode) {
            ContentMode.LIVE -> "fursuit"
            ContentMode.DRAWN -> "-fursuit"
            ContentMode.ALL -> ""
        }
        val page = (1..40).random()
        return fetch(listOf("webm", rating(q), mode, q.tagSearch()), q, page, random = true)
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> {
        val page = authorPage
        val items = fetch(listOf("webm", rating(q), "artist:$authorKey"), q, page, random = false)
        authorPage = page + 1
        return items
    }

    private fun rating(q: SourceQuery) = if (q.adultOnly) "explicit" else "safe"

    private suspend fun fetch(parts: List<String>, q: SourceQuery, page: Int, random: Boolean): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val query = parts.filter { it.isNotBlank() }.joinToString(",") + ",-cub,-young"
            val base = "https://furbooru.org/api/v1/json/search/images?q=${urlEncode(query)}&per_page=40&page=$page" +
                if (random) "&sf=random" else ""
            // Откровенное скрыто фильтром по умолчанию, поэтому для 18+ сначала пробуем «показать всё»
            val urls = if (q.adultOnly) listOf("$base&filter_id=2", base) else listOf(base)
            var failure: IOException? = null
            var body: String? = null
            for (u in urls) {
                try {
                    body = http.fetchBody(Request.Builder().url(u).build())
                    break
                } catch (e: IOException) {
                    failure = e
                }
            }
            if (body == null) throw failure ?: IOException("нет ответа")
            val images = parseJson(body).requireObject().arr("images") ?: return@withContext emptyList()
            images.mapNotNull { e -> if (e.isJsonObject) parse(e.asJsonObject, q) else null }
        }

    private fun parse(img: com.google.gson.JsonObject, q: SourceQuery): VideoItem? {
        val mime = img.str("mime_type") ?: ""
        if (!mime.startsWith("video")) return null
        val rep = img.obj("representations") ?: return null
        val full = rep.str("full") ?: return null
        val tags = img.arr("tags")?.mapNotNull { runCatching { it.asString }.getOrNull() }.orEmpty()
        val isExplicit = "explicit" in tags
        val isSafe = "safe" in tags
        if (q.adultOnly && !(isExplicit || (!isSafe))) return null
        if (!q.adultOnly && !isSafe) return null
        val artist = tags.firstOrNull { it.startsWith("artist:") }?.removePrefix("artist:")
        val pid = img.str("id") ?: return null
        return VideoItem(
            id = "furbooru:$pid",
            source = id,
            sourceLabel = label,
            playUrl = full,
            downloadUrl = full,
            postUrl = "https://furbooru.org/images/$pid",
            rating = if (q.adultOnly) "e" else "s",
            tags = tags.filter { !it.contains(':') && it !in setOf("safe", "explicit", "questionable", "webm") }.take(8),
            author = artist,
            authorKey = artist,
            score = img.int("score"),
            thumbUrl = rep.str("thumb") ?: rep.str("small"),
        )
    }
}
