package com.example.furryfeed.data.sources

import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.MinorFilter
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
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class E621Source(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "e621"
    override val label = "e621"

    private var authorPage = 1

    // Выдача случайная, поэтому курсор не нужен
    override fun reset() = Unit

    override fun resetAuthor() {
        authorPage = 1
    }

    // Служебные теги художников, по которым нет смысла открывать страницу автора
    private val ignoredArtists = setOf(
        "unknown_artist", "anonymous_artist", "conditional_dnp", "avoid_posting", "sound_warning",
    )

    override suspend fun load(q: SourceQuery): List<VideoItem> {
        val rating = if (q.adultOnly) "-rating:s" else "rating:s"
        // На e621 в основном рисунки и 3D. Живые фурри там это фурсьют-фото, их ищем по тегу
        val modeTags = when (q.mode) {
            ContentMode.LIVE -> "fursuit"
            ContentMode.DRAWN -> "-fursuit"
            ContentMode.ALL -> ""
        }
        return fetch("order:random animated $rating $modeTags ${q.search}", q, null)
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> {
        val rating = if (q.adultOnly) "-rating:s" else "rating:s"
        val page = authorPage
        val items = fetch("$authorKey animated $rating", q, page)
        authorPage = page + 1
        return items
    }

    private suspend fun fetch(base: String, q: SourceQuery, page: Int?): List<VideoItem> =
        withContext(Dispatchers.IO) {
            // Тегов в запросе мало специально: у e621 есть лимит на поиск без аккаунта.
            // Остальное отсеивает локальный фильтр.
            val query = "$base -young -cub".replace(Regex("\\s+"), " ").trim()
            val url = buildString {
                append("https://e621.net/posts.json?limit=40&tags=").append(urlEncode(query))
                if (page != null) append("&page=").append(page)
            }
            val root = JsonParser.parseString(http.fetchBody(Request.Builder().url(url).build()))

            // Ответ бывает объектом {"posts": [...]}, пустым массивом или объектом с ошибкой
            val posts: JsonArray = when {
                root.isJsonObject -> {
                    val obj = root.asJsonObject
                    obj.arr("posts") ?: run {
                        val reason = obj.str("reason") ?: obj.str("message")
                        if (reason != null) throw IOException(reason)
                        JsonArray()
                    }
                }
                root.isJsonArray -> root.asJsonArray
                else -> JsonArray()
            }
            posts.mapNotNull { element -> if (element.isJsonObject) parse(element.asJsonObject, q) else null }
        }

    private fun JsonObject?.names(key: String): List<String> =
        this?.arr(key)?.mapNotNull { runCatching { it.asString }.getOrNull() }.orEmpty()

    /** Лёгкая версия видео (480p или 720p) грузится и декодируется намного быстрее оригинала. */
    private fun lightUrl(alternates: JsonObject?): String? {
        if (alternates == null) return null
        for (key in listOf("480p", "720p")) {
            val urls = alternates.obj(key).names("urls")
            val pick = urls.firstOrNull { it.endsWith(".mp4") } ?: urls.firstOrNull()
            if (pick != null) return pick
        }
        return null
    }

    private fun parse(post: JsonObject, q: SourceQuery): VideoItem? {
        val file = post.obj("file") ?: return null
        val ext = file.str("ext")?.lowercase()
        val original = file.str("url") ?: return null
        if (ext != "webm" && ext != "mp4") return null

        val rating = post.str("rating") ?: return null
        if (q.adultOnly == (rating == "s")) return null

        val tags = post.obj("tags")
        val general = tags.names("general")
        val species = tags.names("species")
        val character = tags.names("character")
        val meta = tags.names("meta")
        val artists = tags.names("artist")
        if (MinorFilter.blocked(general + species + character + meta, null)) return null

        val postId = post.str("id") ?: return null
        val artist = artists.firstOrNull { it !in ignoredArtists }
        val light = lightUrl(post.obj("sample")?.obj("alternates"))

        return VideoItem(
            id = "e621:$postId",
            source = id,
            sourceLabel = label,
            playUrl = light ?: original,
            downloadUrl = original,
            postUrl = "https://e621.net/posts/$postId",
            rating = rating,
            tags = species + character + general.take(8),
            author = artist,
            authorKey = artist,
            score = post.obj("score")?.int("total") ?: 0,
            thumbUrl = post.obj("preview")?.str("url"),
        )
    }
}
