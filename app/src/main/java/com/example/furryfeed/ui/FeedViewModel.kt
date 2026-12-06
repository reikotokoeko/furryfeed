package com.example.furryfeed.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.furryfeed.data.AuthorRef
import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.FeedRepository
import com.example.furryfeed.data.SourceConfig
import com.example.furryfeed.data.SourceQuery
import com.example.furryfeed.data.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedState(
    val items: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val errors: List<String> = emptyList(),
    val search: String = "",
    val adultEnabled: Boolean = false,
    val blacklist: Set<String> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val enabledSources: Set<String> = emptySet(),
    /** Выбранный чип источника; null означает «Все». */
    val activeFilter: String? = null,
    val mode: ContentMode = ContentMode.ALL,
    /** Если не null, показываем страницу автора вместо общей ленты. */
    val author: AuthorRef? = null,
    /** Растёт при каждой замене ленты целиком, чтобы плеер перезапускался. */
    val feedVersion: Int = 0,
    /** Страница, к которой нужно вернуться после закрытия страницы автора. */
    val restorePage: Int? = null,
    val config: SourceConfig = SourceConfig(),
)

private class SavedFeed(val items: List<VideoItem>, val page: Int)

class FeedViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("furryfeed", Context.MODE_PRIVATE)
    private val repo = FeedRepository()

    /** Список (id, название) всех доступных источников для настроек. */
    val allSources: List<Pair<String, String>> = repo.sources.map { it.id to it.label }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    private val seen = HashSet<String>()
    private var generation = 0
    private var savedFeed: SavedFeed? = null

    private fun initialState(): FeedState {
        val allIds = repo.sources.map { it.id }.toSet()
        val saved = prefs.getStringSet("sources", null)
        val known = prefs.getStringSet("known_sources", null) ?: emptySet()
        // Новые источники из обновлений включаем сами, выбор пользователя по старым сохраняем
        val enabled = if (saved == null) allIds else saved + (allIds - known)
        prefs.edit().putStringSet("known_sources", allIds).apply()

        val mode = runCatching { ContentMode.valueOf(prefs.getString("mode", "ALL") ?: "ALL") }
            .getOrDefault(ContentMode.ALL)

        return FeedState(
            adultEnabled = prefs.getBoolean("adult", false),
            blacklist = prefs.getStringSet("blacklist", emptySet()) ?: emptySet(),
            favorites = prefs.getStringSet("favorites", emptySet()) ?: emptySet(),
            enabledSources = enabled,
            mode = mode,
            config = SourceConfig(
                redditSubs = prefs.getString("reddit_subs", "furry") ?: "furry",
                redditSubsLive = prefs.getString("reddit_subs_live", "fursuit") ?: "fursuit",
                mastodonInstances = prefs.getString("mastodon", "mastodon.social") ?: "mastodon.social",
                telegramChannels = prefs.getString("telegram", "") ?: "",
                bskyHandle = prefs.getString("bsky_handle", "") ?: "",
                bskyPassword = prefs.getString("bsky_pass", "") ?: "",
                xToken = prefs.getString("x_token", "") ?: "",
            ),
        )
    }

    init {
        refresh()
    }

    fun refresh() {
        generation++
        seen.clear()
        repo.reset()
        _state.update {
            it.copy(items = emptyList(), errors = emptyList(), loading = false, feedVersion = it.feedVersion + 1)
        }
        loadMore()
    }

    fun loadMore() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        val myGeneration = generation
        viewModelScope.launch {
            val s = _state.value
            val query = SourceQuery(s.search, s.adultEnabled, s.mode, s.config)
            val author = s.author
            val result = if (author != null) {
                repo.loadAuthor(author, query, s.blacklist)
            } else {
                val active = s.activeFilter?.let { setOf(it) } ?: s.enabledSources
                repo.load(query, active, s.blacklist)
            }
            // Если за время загрузки лента была сброшена, старый результат выбрасываем
            if (myGeneration != generation) return@launch
            val fresh = result.items.filter { seen.add(it.id) }
            _state.update { it.copy(items = it.items + fresh, errors = result.errors, loading = false) }
        }
    }

    fun setFilter(sourceId: String?) {
        _state.update { it.copy(activeFilter = sourceId) }
        refresh()
    }

    fun setMode(mode: ContentMode) {
        if (mode == _state.value.mode) return
        prefs.edit().putString("mode", mode.name).apply()
        _state.update { it.copy(mode = mode) }
        refresh()
    }

    /** Открывает страницу автора с его видео. [currentPage] нужен, чтобы потом вернуться на то же место. */
    fun openAuthor(item: VideoItem, currentPage: Int) {
        val key = item.authorKey ?: return
        val current = _state.value
        if (current.author != null) return

        savedFeed = SavedFeed(current.items, currentPage)
        generation++
        seen.clear()
        repo.resetAuthor()
        val ref = AuthorRef(
            source = item.source,
            sourceLabel = item.sourceLabel,
            key = key,
            display = item.author ?: key,
        )
        _state.update {
            it.copy(
                author = ref,
                items = emptyList(),
                errors = emptyList(),
                loading = false,
                restorePage = null,
                feedVersion = it.feedVersion + 1,
            )
        }
        loadMore()
    }

    fun closeAuthor() {
        if (_state.value.author == null) return
        val saved = savedFeed
        savedFeed = null
        generation++
        if (saved == null) {
            _state.update { it.copy(author = null) }
            refresh()
            return
        }
        seen.clear()
        seen.addAll(saved.items.map { it.id })
        _state.update {
            it.copy(
                author = null,
                items = saved.items,
                errors = emptyList(),
                loading = false,
                restorePage = saved.page,
                feedVersion = it.feedVersion + 1,
            )
        }
    }

    fun clearRestore() {
        _state.update { it.copy(restorePage = null) }
    }

    /** Применяет все настройки разом и обновляет ленту один раз. */
    fun applySettings(
        search: String,
        blacklistRaw: String,
        config: SourceConfig,
        enabled: Set<String>,
        adult: Boolean,
    ) {
        val blacklist = blacklistRaw.split(" ", ",", "\n")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        prefs.edit()
            .putBoolean("adult", adult)
            .putStringSet("blacklist", blacklist)
            .putStringSet("sources", enabled)
            .putString("reddit_subs", config.redditSubs)
            .putString("reddit_subs_live", config.redditSubsLive)
            .putString("mastodon", config.mastodonInstances)
            .putString("telegram", config.telegramChannels)
            .putString("bsky_handle", config.bskyHandle)
            .putString("bsky_pass", config.bskyPassword)
            .putString("x_token", config.xToken)
            .apply()

        savedFeed = null
        _state.update {
            it.copy(
                search = search.trim(),
                blacklist = blacklist,
                config = config,
                enabledSources = enabled,
                adultEnabled = adult,
                author = null,
                activeFilter = it.activeFilter?.takeIf { f -> f in enabled },
            )
        }
        refresh()
    }

    fun toggleFavorite(id: String) {
        val favs = _state.value.favorites.let { if (id in it) it - id else it + id }
        prefs.edit().putStringSet("favorites", favs).apply()
        _state.update { it.copy(favorites = favs) }
    }
}
