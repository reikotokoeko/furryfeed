package com.example.furryfeed.data

import com.example.furryfeed.data.sources.BlueskySource
import com.example.furryfeed.data.sources.E621Source
import com.example.furryfeed.data.sources.FurbooruSource
import com.example.furryfeed.data.sources.LemmySource
import com.example.furryfeed.data.sources.MastodonSource
import com.example.furryfeed.data.sources.PeerTubeSource
import com.example.furryfeed.data.sources.RedditSource
import com.example.furryfeed.data.sources.TelegramSource
import com.example.furryfeed.data.sources.XSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

data class LoadResult(val items: List<VideoItem>, val errors: List<String>)

/** Ответ одного источника. Приходит сразу, как только этот источник справился. */
data class SourceChunk(val items: List<VideoItem>, val error: String?)

class FeedRepository {

    val sources: List<VideoSource> = listOf(
        E621Source(),
        RedditSource(),
        MastodonSource(),
        PeerTubeSource(),
        FurbooruSource(),
        LemmySource(),
        BlueskySource(),
        TelegramSource(),
        XSource(),
    )

    // Сайты, которые закрыли доступ: до перезапуска не дёргаем и не показываем как ошибку
    private val blocked = HashSet<String>()

    fun reset() = sources.forEach { it.reset() }

    fun resetAuthor() = sources.forEach { it.resetAuthor() }

    private fun allowed(item: VideoItem, blacklist: Set<String>): Boolean =
        !MinorFilter.blocked(item.tags, item.caption) && !MinorFilter.blockedByUser(item, blacklist)

    /**
     * Грузит все включённые источники параллельно и отдаёт результат по мере готовности,
     * поэтому первые видео появляются, не дожидаясь самого медленного сайта.
     * Ошибка одного источника не ломает остальные.
     */
    fun loadStream(
        q: SourceQuery,
        active: Set<String>,
        blacklist: Set<String>,
    ): Flow<SourceChunk> = channelFlow {
        for (source in sources.filter { it.id in active && it.id !in blocked }) {
            launch {
                try {
                    val items = source.load(q).filter { allowed(it, blacklist) }
                    send(SourceChunk(items, null))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (source.id == "reddit" && e.message?.contains("403") == true) {
                        // Reddit не пускает без входа: тихо отключаем до перезапуска
                        blocked.add(source.id)
                        send(SourceChunk(emptyList(), null))
                    } else {
                        send(SourceChunk(emptyList(), "${source.label}: ${friendlyError(e)}"))
                    }
                }
            }
        }
    }

    /** Следующая порция видео одного автора из того источника, откуда он пришёл. */
    suspend fun loadAuthor(
        author: AuthorRef,
        q: SourceQuery,
        blacklist: Set<String>,
    ): LoadResult {
        val source = sources.firstOrNull { it.id == author.source }
            ?: return LoadResult(emptyList(), listOf("${author.sourceLabel}: источник не найден"))
        return try {
            val items = source.loadAuthor(author.key, q).filter { allowed(it, blacklist) }
            LoadResult(items, emptyList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LoadResult(emptyList(), listOf("${source.label}: ${friendlyError(e)}"))
        }
    }
}
