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
import com.example.furryfeed.data.requireArray
import com.example.furryfeed.data.requireObject
import com.example.furryfeed.data.str
import com.example.furryfeed.data.stripHtml
import com.example.furryfeed.data.urlEncode
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI

/**
 * Mastodon и совместимые сайты. Публичные ленты по хэштегу открыты без аккаунта и без ключей.
 * Список сайтов задаётся в настройках, по умолчанию один: mastodon.social.
 * Поиск работает по первому слову, которое считается хэштегом.
 */
class MastodonSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "mastodon"
    override val label = "Mastodon"

    private val cursors = HashMap<String, String>()
    private val finished = HashSet<String>()
    private val accountIds = HashMap<String, String>()
    private val adultTags = setOf("nsfw", "yiff", "porn", "lewd", "explicit", "18plus", "adult", "r18")
    private var authorCursor: String? = null
    private var authorFinished = false

    override fun reset() {
        cursors.clear()
        finished.clear()
    }

    override fun resetAuthor() {
        authorCursor = null
        authorFinished = false
    }

    private fun cleanHosts(raw: String): List<String> =
        raw.split(Regex("[\\s,]+"))
            .map { it.removePrefix("https://").removePrefix("http://").substringBefore('/').lowercase() }
            .map { h -> h.filter { it.isLetterOrDigit() || it == '.' || it == '-' } }
            .filter { it.contains('.') }
            .distinct()

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        val hosts = cleanHosts(q.config.mastodonInstances)
        if (hosts.isEmpty()) return@withContext emptyList()

        val femboy = q.search.contains("femboy", true)
        val typedTag = if (femboy) "femboy" else q.search.split(Regex("\\s+"))
            .firstOrNull { it.isNotBlank() }
            ?.removePrefix("#")
            ?.filter { it.isLetterOrDigit() || it == '_' }
            ?.takeIf { it.isNotEmpty() }
        // На вкладке 18+ безопасные хэштеги почти пусты, поэтому берём тот, под которым выкладывают откровенное
        val tag = typedTag ?: if (q.adultOnly) "yiff" else q.mode.hashtag

        val out = ArrayList<VideoItem>()
        var succeeded = false
        var failure: Exception? = null

        for (host in hosts) {
            if (host in finished) {
                succeeded = true
                continue
            }
            try {
                val url = buildString {
                    append("https://$host/api/v1/timelines/tag/${urlEncode(tag)}?only_media=true&limit=40")
                    cursors[host]?.let { append("&max_id=").append(urlEncode(it)) }
                }
                val body = http.fetchBody(Request.Builder().url(url).build())
                val statuses = parseJson(body).requireArray()
                succeeded = true
                if (statuses.size() == 0) {
                    finished.add(host)
                    continue
                }
                statuses.last().asJsonObject.str("id")?.let { cursors[host] = it }
                for (element in statuses) {
                    parseStatus(host, element.asJsonObject, q)?.let { out.add(it) }
                }
            } catch (e: Exception) {
                failure = IOException("$host: ${e.message ?: "ошибка"}")
            }
        }

        if (!succeeded) failure?.let { throw it }
        out
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            if (authorFinished) return@withContext emptyList()
            val host = authorKey.substringBefore('|')
            val user = authorKey.substringAfter('|', "")
            if (host.isEmpty() || user.isEmpty()) return@withContext emptyList()

            val accountId = accountIds.getOrPut(authorKey) {
                val lookup = http.fetchBody(
                    Request.Builder().url("https://$host/api/v1/accounts/lookup?acct=${urlEncode(user)}").build()
                )
                parseJson(lookup).requireObject().str("id") ?: throw IOException("автор не найден")
            }

            val url = buildString {
                append("https://$host/api/v1/accounts/$accountId/statuses?only_media=true&exclude_reblogs=true&limit=40")
                authorCursor?.let { append("&max_id=").append(urlEncode(it)) }
            }
            val body = http.fetchBody(Request.Builder().url(url).build())
            val statuses = parseJson(body).requireArray()
            if (statuses.size() == 0) {
                authorFinished = true
                return@withContext emptyList()
            }
            authorCursor = statuses.last().asJsonObject.str("id")
            statuses.mapNotNull { parseStatus(host, it.asJsonObject, q) }
        }

    private fun parseStatus(fallbackHost: String, s: JsonObject, q: SourceQuery): VideoItem? {
        val media = s.arr("media_attachments")?.map { it.asJsonObject }
            ?.firstOrNull { it.str("type") == "video" || it.str("type") == "gifv" }
            ?: return null
        val url = media.str("url") ?: return null

        val tags = s.arr("tags")?.mapNotNull { it.asJsonObject.str("name") }.orEmpty().take(8)
        // Пост с пометкой «чувствительное» или с откровенным хэштегом считаем 18+
        val adult = s.bool("sensitive") || tags.any { it.lowercase() in adultTags }
        if (adult != q.adultOnly) return null

        val uid = s.str("uri") ?: s.str("id") ?: return null
        val account = s.obj("account")
        val accountUrl = account?.str("url")
        val accountHost = accountUrl?.let { runCatching { URI(it).host }.getOrNull() } ?: fallbackHost
        val accountUser = accountUrl?.substringAfterLast('/')?.removePrefix("@")?.takeIf { it.isNotEmpty() }
            ?: account?.str("acct")?.substringBefore('@')

        val text = stripHtml(s.str("content"))
        // В запросе «фембой» общий хэштег полон нефурри, оставляем только с фурри-признаками
        if (q.search.contains("femboy", true) && !looksFurry(tags, text)) return null

        return VideoItem(
            id = "mastodon:$uid",
            source = id,
            sourceLabel = label,
            playUrl = url,
            downloadUrl = url,
            postUrl = s.str("url"),
            rating = if (adult) "e" else "s",
            tags = tags,
            author = accountUser?.let { "@$it@$accountHost" },
            authorKey = accountUser?.let { "$accountHost|$it" },
            caption = text.ifBlank { null },
            score = s.int("favourites_count"),
            thumbUrl = media.str("preview_url"),
        )
    }
}
