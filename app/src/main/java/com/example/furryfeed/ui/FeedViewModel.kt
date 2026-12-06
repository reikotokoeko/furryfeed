package com.example.furryfeed.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    val config: SourceConfig = SourceConfig(),
)

class FeedViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("furryfeed", Context.MODE_PRIVATE)
    private val repo = FeedRepository()

    /** Список (id, название) всех доступных источников для настроек. */
    val allSources: List<Pair<String, String>> = repo.sources.map { it.id to it.label }

    private val _state = MutableStateFlow(
        FeedState(
            adultEnabled = prefs.getBoolean("adult", false),
            blacklist = prefs.getStringSet("blacklist", emptySet()) ?: emptySet(),
            favorites = prefs.getStringSet("favorites", emptySet()) ?: emptySet(),
            enabledSources = prefs.getStringSet("sources", null) ?: repo.sources.map { it.id }.toSet(),
            config = SourceConfig(
                redditSubs = prefs.getString("reddit_subs", "furry") ?: "furry",
                bskyHandle = prefs.getString("bsky_handle", "") ?: "",
                bskyPassword = prefs.getString("bsky_pass", "") ?: "",
                xToken = prefs.getString("x_token", "") ?: "",
            ),
        )
    )
    val state: StateFlow<FeedState> = _state.asStateFlow()

    private val seen = HashSet<String>()
    private var generation = 0

    init {
        refresh()
    }

    fun refresh() {
        generation++
        seen.clear()
        repo.reset()
        _state.update { it.copy(items = emptyList(), errors = emptyList(), loading = false) }
        loadMore()
    }

    fun loadMore() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        val myGeneration = generation
        viewModelScope.launch {
            val s = _state.value
            val active = s.activeFilter?.let { setOf(it) } ?: s.enabledSources
            val query = SourceQuery(s.search, s.adultEnabled, s.config)
            val result = repo.load(query, active, s.blacklist)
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
            .putString("bsky_handle", config.bskyHandle)
            .putString("bsky_pass", config.bskyPassword)
            .putString("x_token", config.xToken)
            .apply()

        _state.update {
            it.copy(
                search = search.trim(),
                blacklist = blacklist,
                config = config,
                enabledSources = enabled,
                adultEnabled = adult,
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
