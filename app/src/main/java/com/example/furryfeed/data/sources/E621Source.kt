package com.example.furryfeed.data.sources

import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.E621Api
import com.example.furryfeed.data.MinorFilter
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource

class E621Source(private val api: E621Api = Net.e621Api()) : VideoSource {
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
        val rating = if (q.adultEnabled) "" else "rating:s"
        // На e621 в основном рисунки и 3D. Живые фурри там это фурсьют-фото, их ищем по тегу
        val modeTags = when (q.mode) {
            ContentMode.LIVE -> "fursuit"
            ContentMode.DRAWN -> "-fursuit -photography_(artwork)"
            ContentMode.ALL -> ""
        }
        return fetch("order:random animated $rating $modeTags ${q.search}", q, null)
    }

    override suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> {
        val rating = if (q.adultEnabled) "" else "rating:s"
        val page = authorPage
        val items = fetch("$authorKey animated $rating", q, page)
        authorPage = page + 1
        return items
    }

    private suspend fun fetch(base: String, q: SourceQuery, page: Int?): List<VideoItem> {
        val query = "$base -young -cub -loli -shota"
            .replace(Regex("\\s+"), " ")
            .trim()

        return api.posts(tags = query, page = page).posts.mapNotNull { post ->
            val ext = post.file.ext?.lowercase()
            val url = post.file.url
            if (url == null || (ext != "webm" && ext != "mp4")) return@mapNotNull null
            if (!q.adultEnabled && post.rating != "s") return@mapNotNull null
            if (MinorFilter.blocked(post.tags.all(), null)) return@mapNotNull null
            val artist = post.tags.artist.firstOrNull { it !in ignoredArtists }
            VideoItem(
                id = "e621:${post.id}",
                source = id,
                sourceLabel = label,
                playUrl = url,
                downloadUrl = url,
                postUrl = "https://e621.net/posts/${post.id}",
                rating = post.rating,
                tags = post.tags.species + post.tags.character + post.tags.general.take(8),
                author = artist,
                authorKey = artist,
                score = post.score?.total ?: 0,
            )
        }
    }
}
