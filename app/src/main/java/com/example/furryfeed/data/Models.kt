package com.example.furryfeed.data

/** Одно видео в ленте, уже приведённое к общему виду для любого источника. */
data class VideoItem(
    /** Уникальный id вида "e621:123", чтобы не пересекаться между источниками. */
    val id: String,
    val source: String,
    val sourceLabel: String,
    /** Ссылка для проигрывания (mp4, webm или HLS .m3u8). */
    val playUrl: String,
    /** Прямая ссылка на файл для скачивания; null, если скачать нельзя (например, HLS). */
    val downloadUrl: String?,
    val postUrl: String?,
    /** s / q / e для e621; для остальных "s" или "e" по флагу NSFW. */
    val rating: String?,
    val tags: List<String>,
    val author: String?,
    val caption: String? = null,
    val score: Int = 0,
)

/** Настройки, которые нужны источникам (аккаунты, токены, сабреддиты). */
data class SourceConfig(
    val redditSubs: String = "furry",
    val bskyHandle: String = "",
    val bskyPassword: String = "",
    val xToken: String = "",
)

data class SourceQuery(
    val search: String,
    val adultEnabled: Boolean,
    val config: SourceConfig,
)

interface VideoSource {
    val id: String
    val label: String

    /** Сбрасывает курсор постраничной загрузки. */
    fun reset()

    suspend fun load(q: SourceQuery): List<VideoItem>
}
