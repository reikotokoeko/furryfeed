package com.example.furryfeed.data.sources

import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource
import com.example.furryfeed.data.fetchBody
import com.example.furryfeed.data.stripHtml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Публичные Telegram-каналы без API и без аккаунта: читается обычная веб-страница t.me/s/<канал>.
 * Так же работает Telegram-часть snscrape. Список каналов задаётся в настройках.
 *
 * Telegram не отмечает 18+, поэтому источник включается только в режиме 18+:
 * в обычном режиме нельзя гарантировать, что в канале нет откровенного контента.
 * Видео в веб-версии отдаются только небольшие, большие файлы там не показываются.
 */
class TelegramSource(private val http: OkHttpClient = Net.client) : VideoSource {
    override val id = "telegram"
    override val label = "Telegram"

    private val oldest = HashMap<String, Long>()
    private val finished = HashSet<String>()
    private var authorOldest: Long? = null
    private var authorFinished = false

    private val postRe = Regex("data-post=\"([^\"]+)\"")
    private val videoRe = Regex("<video[^>]*?src=\"([^\"]+)\"")
    private val textRe = Regex("tgme_widget_message_text[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val hashtag = Regex("#[\\p{L}\\p{N}_]+")
    private val thumbRe = Regex("background-image:url\\('([^']+)'\\)")

    override fun reset() {
        oldest.clear()
        finished.clear()
    }

    override fun resetAuthor() {
        authorOldest = null
        authorFinished = false
    }

    private fun cleanChannels(raw: String): List<String> =
        raw.split(Regex("[\\s,]+"))
            .map { it.removePrefix("https://").removePrefix("http://").removePrefix("t.me/").removePrefix("s/") }
            .map { it.removePrefix("@").substringBefore('/').substringBefore('?') }
            .map { c -> c.filter { it.isLetterOrDigit() || it == '_' } }
            .filter { it.length >= 3 }
            .distinct()

    override suspend fun load(q: SourceQuery): List<VideoItem> = withContext(Dispatchers.IO) {
        if (!q.adultOnly) return@withContext emptyList()
        val channels = cleanChannels(q.config.telegramChannels)
        if (channels.isEmpty()) return@withContext emptyList()

        val out = ArrayList<VideoItem>()
        var succeeded = false
        var failure: Exception? = null

        for (channel in channels) {
            if (channel in finished) {
                succeeded = true
                continue
            }
            try {
                // Страница содержит около 20 постов, видео среди них может быть мало, поэтому берём до 3 страниц
                var pages = 0
                var found = 0
                while (pages < 3 && found < 5 && channel !in finished) {
                    val page = fetchPage(channel, oldest[channel])
                    succeeded = true
                    pages++
                    if (page.oldestId == null) {
                        finished.add(channel)
                    } else {
                        oldest[channel] = page.oldestId
                    }
                    found += page.items.size
                    out.addAll(page.items)
                }
            } catch (e: Exception) {
                failure = IOException("$channel: ${e.message ?: "ошибка"}")
            }
        }

        if (!succeeded) failure?.let { throw it }
        out
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> =
        withContext(Dispatchers.IO) {
            if (!q.adultOnly || authorFinished) return@withContext emptyList()
            val out = ArrayList<VideoItem>()
            var pages = 0
            while (pages < 3 && out.size < 5 && !authorFinished) {
                val page = fetchPage(authorKey, authorOldest)
                pages++
                if (page.oldestId == null) authorFinished = true else authorOldest = page.oldestId
                out.addAll(page.items)
            }
            out
        }

    private class Page(val items: List<VideoItem>, val oldestId: Long?)

    private fun fetchPage(channel: String, before: Long?): Page {
        val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
        val html = http.fetchBody(Request.Builder().url(url).build())

        val blocks = html.split("<div class=\"tgme_widget_message_wrap").drop(1)
        var oldestId: Long? = null
        val items = ArrayList<VideoItem>()

        // Посты на странице идут от старых к новым, показываем от новых к старым
        for (block in blocks.reversed()) {
            val post = postRe.find(block)?.groupValues?.get(1) ?: continue
            val msgId = post.substringAfterLast('/').toLongOrNull() ?: continue
            if (oldestId == null || msgId < oldestId) oldestId = msgId

            val video = videoRe.find(block)?.groupValues?.get(1)?.replace("&amp;", "&") ?: continue
            val text = stripHtml(textRe.find(block)?.groupValues?.get(1))

            items.add(
                VideoItem(
                    id = "telegram:$post",
                    source = id,
                    sourceLabel = label,
                    playUrl = video,
                    downloadUrl = video,
                    postUrl = "https://t.me/$post",
                    rating = null,
                    tags = hashtag.findAll(text).map { it.value.drop(1) }.take(8).toList(),
                    author = "@$channel",
                    authorKey = channel,
                    caption = text.ifBlank { null },
                    thumbUrl = thumbRe.find(block)?.groupValues?.get(1)?.replace("&amp;", "&"),
                )
            )
        }
        return Page(items, oldestId)
    }
}
