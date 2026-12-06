package com.example.furryfeed.data

import com.example.furryfeed.data.sources.BlueskySource
import com.example.furryfeed.data.sources.E621Source
import com.example.furryfeed.data.sources.MastodonSource
import com.example.furryfeed.data.sources.RedditSource
import com.example.furryfeed.data.sources.TelegramSource
import com.example.furryfeed.data.sources.XSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class LoadResult(val items: List<VideoItem>, val errors: List<String>)

class FeedRepository {

    val sources: List<VideoSource> = listOf(
        E621Source(),
        RedditSource(),
        MastodonSource(),
        BlueskySource(),
        TelegramSource(),
        XSource(),
    )

    fun reset() = sources.forEach { it.reset() }

    fun resetAuthor() = sources.forEach { it.resetAuthor() }

    private fun allowed(item: VideoItem, blacklist: Set<String>): Boolean =
        !MinorFilter.blocked(item.tags, item.caption) && !MinorFilter.blockedByUser(item, blacklist)

    /**
     * Грузит все включённые источники параллельно. Ошибка одного источника не ломает остальные:
     * она возвращается в [LoadResult.errors], а лента собирается из того, что получилось.
     */
    suspend fun load(
        q: SourceQuery,
        active: Set<String>,
        blacklist: Set<String>,
    ): LoadResult = coroutineScope {
        val jobs = sources.filter { it.id in active }.map { source ->
            source to async {
                try {
                    Result.success(source.load(q))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

        val lists = mutableListOf<List<VideoItem>>()
        val errors = mutableListOf<String>()
        for ((source, job) in jobs) {
            job.await().fold(
                onSuccess = { items -> lists += items.filter { allowed(it, blacklist) } },
                onFailure = { errors += "${source.label}: ${it.message ?: "ошибка"}" },
            )
        }
        LoadResult(interleave(lists), errors)
    }

    /** Следующая порция видео одного автора из того источника, откуда он пришёл. */
    suspend fun loadAuthor(
        author: AuthorRef,
        q: SourceQuery,
        blacklist: Set<String>,
    ): LoadResult {
        val source = sources.firstOrNull { it.id == author.source }
            ?: return LoadResult(emptyList(), listOf("Источник ${author.sourceLabel} не найден"))
        return try {
            val items = source.loadAuthor(author.key, q).filter { allowed(it, blacklist) }
            LoadResult(items, emptyList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult(emptyList(), listOf("${source.label}: ${e.message ?: "ошибка"}"))
        }
    }

    /** Чередует видео из разных источников, чтобы лента была смешанной. */
    private fun interleave(lists: List<List<VideoItem>>): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (list in lists) list.getOrNull(i)?.let { out += it }
        }
        return out
    }
}
