package com.example.furryfeed.data.sources

import com.example.furryfeed.data.E621Api
import com.example.furryfeed.data.MinorFilter
import com.example.furryfeed.data.Net
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import com.example.furryfeed.data.VideoSource

class E621Source(private val api: E621Api = Net.e621Api()) : VideoSource {
    override val id = "e621"
    override val label = "e621"

    // Выдача случайная, поэтому курсор не нужен
    override fun reset() = Unit

    override suspend fun load(q: SourceQuery): List<VideoItem> {
        val rating = if (q.adultEnabled) "" else "rating:s"
        val query = "order:random animated $rating -young -cub -loli -shota ${q.search}"
            .replace(Regex("\\s+"), " ")
            .trim()

        return api.posts(tags = query).posts.mapNotNull { post ->
            val ext = post.file.ext?.lowercase()
            val url = post.file.url
            if (url == null || (ext != "webm" && ext != "mp4")) return@mapNotNull null
            if (!q.adultEnabled && post.rating != "s") return@mapNotNull null
            if (MinorFilter.blocked(post.tags.all(), null)) return@mapNotNull null
            VideoItem(
                id = "e621:${post.id}",
                source = id,
                sourceLabel = label,
                playUrl = url,
                downloadUrl = url,
                postUrl = "https://e621.net/posts/${post.id}",
                rating = post.rating,
                tags = post.tags.species + post.tags.character + post.tags.general.take(8),
                author = post.tags.artist.firstOrNull(),
                score = post.score?.total ?: 0,
            )
        }
    }
}
