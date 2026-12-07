package com.example.furryfeed.data.sources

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Lemmy: открытые сообщества-аналоги Reddit, без входа и ключей. pawb.social это фурри-сайт. */
class LemmySource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "lemmy"
    override val label = "Lemmy"

    private val hosts = listOf("pawb.social", "lemmy.world", "lemmy.dbzer0.com")
    private val pages = HashMap<String, Int>()
    private val words = listOf("furry", "fursuit", "anthro", "yiff")

    override fun reset() = pages.clear()

    private val videoExt = Regex("\\.(mp4|webm|m4v)(\\?.*)?$", RegexOption.IGNORE_CASE)

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<VideoItem>()
        var ok = false
        var failure: IOException? = null
        for (host in hosts) {
            val page = (pages[host] ?: 0) + 1
            try {
                val term = q.search.trim().ifEmpty { if (q.adultOnly) "yiff" else words[page % words.size] }
                val url = "https://$host/api/v3/search?q=${urlEncode(term)}&type_=Posts&sort=New&limit=40&page=$page"
                val root = parseJson(http.fetchBody(Request.Builder().url(url).build())).requireObject()
                ok = true
                pages[host] = page
                root.arr("posts")?.forEach { e ->
                    if (e.isJsonObject) parse(host, e.asJsonObject, q)?.let { out.add(it) }
                }
            } catch (e: IOException) {
                failure = IOException("$host: ${e.message ?: "ошибка"}")
            }
        }
        if (!ok) failure?.let { throw it }
        out
    }

    private fun parse(host: String, pv: com.google.gson.JsonObject, q: SourceQuery): VideoItem? {
        val post = pv.obj("post") ?: return null
        if (post.bool("nsfw") != q.adultOnly) return null
        val url = post.str("url")?.takeIf { videoExt.containsMatchIn(it) } ?: post.str("embed_video_url") ?: return null
        if (q.search.contains("femboy", true) && !looksFurry(listOfNotNull(pv.obj("community")?.str("name")), post.str("name"))) return null
        val creator = pv.obj("creator")
        val name = creator?.str("name")
        val actor = creator?.str("actor_id")?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: host
        val pid = post.str("ap_id") ?: post.str("id") ?: return null
        return VideoItem(
            id = "lemmy:$pid",
            source = id,
            sourceLabel = label,
            playUrl = url,
            downloadUrl = url,
            postUrl = post.str("ap_id"),
            rating = if (q.adultOnly) "e" else "s",
            tags = listOfNotNull(pv.obj("community")?.str("name")),
            author = name?.let { "@$it@$actor" },
            authorKey = null,
            caption = post.str("name"),
            score = pv.obj("counts")?.int("score") ?: 0,
            thumbUrl = post.str("thumbnail_url"),
        )
    }
}
