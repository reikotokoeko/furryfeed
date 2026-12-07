package com.example.furryfeed.data.sources

import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource
import com.example.furryfeed.data.arr
import com.example.furryfeed.data.bool
import com.example.furryfeed.data.fetchBody
import com.example.furryfeed.data.int
import com.example.furryfeed.data.looksFurry
import com.example.furryfeed.data.obj
import com.example.furryfeed.data.parseJson
import com.example.furryfeed.data.requireObject
import com.example.furryfeed.data.str
import com.example.furryfeed.data.urlEncode
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Открытые видеосайты на PeerTube (их сотни, без аккаунтов и ключей).
 * Поиск идёт через общий каталог SepiaSearch, потом у каждого сайта берём прямую ссылку на файл.
 */
class PeerTubeSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "peertube"
    override val label = "PeerTube"

    private var start = 0
    private var authorStart = 0
    private var authorFinished = false
    private var searchIndex = 0

    override fun reset() {
        start = Random.nextInt(0, 60)
        searchIndex = 0
    }

    override fun resetAuthor() {
        authorStart = 0
        authorFinished = false
    }

    private object Random {
        fun nextInt(from: Int, until: Int): Int = (from until until).random()
    }

    private fun searchTerm(q: SourceQuery): String {
        if (q.search.isNotBlank()) return q.search.trim()
        val options = when (q.mode) {
            ContentMode.LIVE -> listOf("fursuit", "fursuiter", "furry irl")
            ContentMode.DRAWN -> listOf("furry animation", "furry art", "anthro animation")
            ContentMode.ALL -> listOf("furry", "fursuit", "anthro", "furry animation")
        }
        return options[searchIndex++ % options.size]
    }

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val nsfw = if (q.adultOnly) "true" else "false"
        val url = "https://sepiasearch.org/api/v1/search/videos?search=${urlEncode(searchTerm(q))}" +
            "&start=$start&count=30&sort=-createdAt&nsfw=$nsfw&durationMax=600"
        val root = parseJson(http.fetchBody(Request.Builder().url(url).build())).requireObject()
        val data = root.arr("data") ?: return@withContext emptyList()
        start += 30
        resolveAll(data.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }, q)
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            if (authorFinished) return@withContext emptyList()
            val host = authorKey.substringBefore('|')
            val channel = authorKey.substringAfter('|', "")
            if (host.isEmpty() || channel.isEmpty()) return@withContext emptyList()
            val nsfw = if (q.adultOnly) "true" else "false"
            val url = "https://$host/api/v1/video-channels/${urlEncode(channel)}/videos" +
                "?start=$authorStart&count=20&sort=-publishedAt&nsfw=$nsfw"
            val root = parseJson(http.fetchBody(Request.Builder().url(url).build())).requireObject()
            val data = root.arr("data")
            if (data == null || data.size() == 0) {
                authorFinished = true
                return@withContext emptyList()
            }
            authorStart += 20
            val list = data.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                .onEach { if (it.str("host") == null) it.addProperty("host", host) }
            resolveAll(list, q, fallbackHost = host)
        }

    private suspend fun resolveAll(
        entries: List<JsonObject>,
        q: SourceQuery,
        fallbackHost: String? = null,
    ): List<VideoItem> = coroutineScope {
        entries.take(20).map { entry ->
            async {
                try {
                    resolve(entry, q, fallbackHost)
                } catch (e: IOException) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun resolve(entry: JsonObject, q: SourceQuery, fallbackHost: String?): VideoItem? {
        val uuid = entry.str("uuid") ?: return null
        if (entry.bool("nsfw") != q.adultOnly) return null
        val channel = entry.obj("channel")
        val account = entry.obj("account")
        val host = channel?.str("host") ?: account?.str("host") ?: entry.str("host") ?: fallbackHost ?: return null

        val details = parseJson(
            http.fetchBody(Request.Builder().url("https://$host/api/v1/videos/$uuid").build())
        ).requireObject()

        val files = details.arr("files")?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }.orEmpty()
        // Берём файл не больше 720p: он быстро грузится и не тормозит
        val file = files.filter { it.obj("resolution")?.int("id") ?: 0 in 1..720 }
            .maxByOrNull { it.obj("resolution")?.int("id") ?: 0 }
            ?: files.minByOrNull { it.obj("resolution")?.int("id") ?: Int.MAX_VALUE }
        val fileUrl = file?.str("fileUrl")
        val hls = details.arr("streamingPlaylists")?.firstOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject?.str("playlistUrl")
        val play = fileUrl ?: hls ?: return null

        val tags = details.arr("tags")?.mapNotNull { runCatching { it.asString }.getOrNull() }.orEmpty()
        val title = details.str("name") ?: entry.str("name")
        if (q.search.contains("femboy", true) && !looksFurry(tags, title)) return null
        val thumbPath = details.str("thumbnailPath") ?: entry.str("thumbnailPath")
        val thumb = entry.str("thumbnailUrl")
            ?: thumbPath?.let { if (it.startsWith("http")) it else "https://$host$it" }

        val channelName = channel?.str("name") ?: details.obj("channel")?.str("name")
        val channelDisplay = channel?.str("displayName") ?: details.obj("channel")?.str("displayName")

        return VideoItem(
            id = "peertube:$host:$uuid",
            source = id,
            sourceLabel = label,
            playUrl = play,
            downloadUrl = fileUrl,
            postUrl = "https://$host/w/$uuid",
            rating = if (q.adultOnly) "e" else "s",
            tags = tags.take(8),
            author = channelDisplay ?: channelName,
            authorKey = channelName?.let { "$host|$it" },
            caption = title,
            score = details.int("likes"),
            thumbUrl = thumb,
        )
    }
}
