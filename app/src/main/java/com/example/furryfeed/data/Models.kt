package com.example.furryfeed.data

/** Какой контент показывать: живые (фурсьюты, фото), нарисованные или всё вместе. */
enum class ContentMode(val label: String) {
    ALL("Всё вместе"),
    LIVE("Живые"),
    DRAWN("Нарисованные");

    /** Хэштег для соцсетей. */
    val hashtag: String
        get() = when (this) {
            ALL -> "furry"
            LIVE -> "fursuit"
            DRAWN -> "furryart"
        }
}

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
    /** Что нужно источнику, чтобы загрузить все видео автора; null, если автора открыть нельзя. */
    val authorKey: String? = null,
    val caption: String? = null,
    val score: Int = 0,
    /** Картинка-превью: показывается мгновенно, пока видео ещё грузится. */
    val thumbUrl: String? = null,
)

/** Автор, чью страницу открыл пользователь. */
data class AuthorRef(
    val source: String,
    val sourceLabel: String,
    val key: String,
    val display: String,
)

/** Настройки, которые нужны источникам (аккаунты, токены, сабреддиты, каналы). */
data class SourceConfig(
    val redditSubs: String = "furry",
    val redditSubsLive: String = "fursuit",
    val mastodonInstances: String = "mastodon.social pawb.fun meow.social",
    val telegramChannels: String = "",
    val bskyHandle: String = "",
    val bskyPassword: String = "",
    val xToken: String = "",
)

data class SourceQuery(
    val search: String,
    /** true: показываем только 18+, false: только безопасное. Смеси нет. */
    val adultOnly: Boolean,
    val mode: ContentMode,
    val config: SourceConfig,
)

/** Поиск для сайтов, где и так одни фурри: слово «furry» там лишнее и сужает выдачу. */
fun SourceQuery.tagSearch(): String =
    search.split(Regex("\\s+")).filter { it.isNotBlank() && !it.equals("furry", true) }.joinToString(" ")

private val furryWords = listOf("furry", "fursuit", "anthro", "yiff", "fur", "kemono", "protogen", "wolf", "fox", "cat", "dragon")

/** Для общих сайтов: относится ли пост к фурри (по тегам и подписи). */
fun looksFurry(tags: List<String>, text: String?): Boolean {
    val hay = (tags.joinToString(" ") + " " + (text ?: "")).lowercase()
    return furryWords.any { hay.contains(it) }
}

interface VideoSource {
    val id: String
    val label: String

    /** Сбрасывает курсор постраничной загрузки общей ленты. */
    fun reset()

    suspend fun load(q: SourceQuery): List<VideoItem>

    /** Сбрасывает курсор страницы автора. */
    fun resetAuthor() {}

    /** Следующая порция видео одного автора. [authorKey] берётся из [VideoItem.authorKey]. */
    suspend fun loadAuthor(authorKey: String, q: SourceQuery): List<VideoItem> = emptyList()
}
