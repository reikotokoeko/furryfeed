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
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab { FEED, LIKED, FEMBOY }

data class FeedState(
    val items: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    val errors: List<String> = emptyList(),
    val search: String = "",
    /** Пользователь подтвердил возраст, вкладка 18+ доступна. */
    val adultUnlocked: Boolean = false,
    /** Выбрана вкладка 18+: показываем только откровенное и ничего безопасного. */
    val adultView: Boolean = false,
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
    val tab: Tab = Tab.FEED,
    /** Лайкнутые видео целиком, чтобы их можно было смотреть без интернета-поиска. */
    val liked: List<VideoItem> = emptyList(),
) {
    val adultOnly: Boolean get() = adultUnlocked && (adultView || tab == Tab.FEMBOY)
}

private class SavedFeed(val items: List<VideoItem>, val page: Int)

class FeedViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("furryfeed", Context.MODE_PRIVATE)
    private val repo = FeedRepository()

    /** Список (id, название) всех доступных источников для настроек. */
    val allSources: List<Pair<String, String>> = repo.sources.map { it.id to it.label }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    private val seen = HashSet<String>()
    private val historyFile = File(app.filesDir, "watched.txt")
    // Уже просмотренные видео: при новом запуске показываем только свежие
    private val watched = LinkedHashSet<String>().apply {
        runCatching { if (historyFile.exists()) addAll(historyFile.readLines().filter { it.isNotBlank() }) }
    }
    private var generation = 0
    private var loadJob: Job? = null
    private var savedFeed: SavedFeed? = null
    private var stashedFeed: SavedFeed? = null
    private var viewedPage = 0

    private fun initialState(): FeedState {
        val allIds = repo.sources.map { it.id }.toSet()
        val saved = prefs.getStringSet("sources", null)
        val known = prefs.getStringSet("known_sources", null) ?: emptySet()
        // Новые источники из обновлений включаем сами, выбор пользователя по старым сохраняем
        val enabled = if (saved == null) allIds else saved + (allIds - known)
        prefs.edit().putStringSet("known_sources", allIds).apply()

        val mode = runCatching { ContentMode.valueOf(prefs.getString("mode", "ALL") ?: "ALL") }
            .getOrDefault(ContentMode.ALL)
        val unlocked = prefs.getBoolean("adult", false)

        return FeedState(
            adultUnlocked = unlocked,
            adultView = unlocked && prefs.getBoolean("adult_view", false),
            blacklist = prefs.getStringSet("blacklist", emptySet()) ?: emptySet(),
            favorites = prefs.getStringSet("favorites", emptySet()) ?: emptySet(),
            liked = runCatching {
                prefs.getString("liked_json", null)?.let { Gson().fromJson(it, Array<VideoItem>::class.java).toList() }
            }.getOrNull().orEmpty(),
            enabledSources = enabled,
            mode = mode,
            config = SourceConfig(
                redditSubs = prefs.getString("reddit_subs", "furry") ?: "furry",
                redditSubsLive = prefs.getString("reddit_subs_live", "fursuit") ?: "fursuit",
                mastodonInstances = prefs.getString("mastodon", null)?.takeIf { it != "mastodon.social" } ?: SourceConfig().mastodonInstances,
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

    fun onPageSettled(page: Int) {
        viewedPage = page
        val item = _state.value.items.getOrNull(page) ?: return
        if (watched.add(item.id)) {
            if (watched.size > 4000) {
                val keep = watched.toList().takeLast(3000)
                watched.clear()
                watched.addAll(keep)
                saveHistory(rewrite = true)
            } else {
                saveHistory(rewrite = false, last = item.id)
            }
        }
    }

    private fun saveHistory(rewrite: Boolean, last: String? = null) {
        val snapshot = if (rewrite) watched.joinToString("\n", postfix = "\n") else null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (snapshot != null) historyFile.writeText(snapshot) else historyFile.appendText(last + "\n")
            }
        }
    }

    /** Забывает просмотренное, чтобы старые видео могли появиться снова. */
    fun clearHistory() {
        watched.clear()
        runCatching { historyFile.delete() }
        refresh()
    }

    fun refresh() {
        loadJob?.cancel()
        if (_state.value.tab == Tab.LIKED && _state.value.author == null) {
            generation++
            _state.update { it.copy(items = it.liked, errors = emptyList(), loading = false, feedVersion = it.feedVersion + 1, restorePage = null) }
            return
        }
        stashedFeed = null
        generation++
        seen.clear()
        repo.reset()
        viewedPage = 0
        _state.update {
            it.copy(items = emptyList(), errors = emptyList(), loading = false, feedVersion = it.feedVersion + 1)
        }
        loadMore()
    }

    /** Чередует две очереди, чтобы видео из разных источников шли вперемешку. */
    private fun interleave(a: List<VideoItem>, b: List<VideoItem>): List<VideoItem> {
        val out = ArrayList<VideoItem>(a.size + b.size)
        val longest = maxOf(a.size, b.size)
        for (i in 0 until longest) {
            a.getOrNull(i)?.let { out.add(it) }
            b.getOrNull(i)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Добавляет новые видео в хвост ленты. Всё, что уже на экране или совсем рядом,
     * остаётся на месте, поэтому текущее видео не дёргается.
     */
    private fun mergeIntoTail(existing: List<VideoItem>, fresh: List<VideoItem>): List<VideoItem> {
        val cut = minOf(existing.size, viewedPage + 3)
        return existing.subList(0, cut) + interleave(existing.subList(cut, existing.size), fresh)
    }

    fun loadMore() {
        if (_state.value.loading) return
        if (_state.value.tab == Tab.LIKED && _state.value.author == null) return
        _state.update { it.copy(loading = true) }
        val myGeneration = generation
        loadJob = viewModelScope.launch {
            val s = _state.value
            val search = if (s.tab == Tab.FEMBOY) "femboy furry ${s.search}".trim() else s.search
            val query = SourceQuery(search, s.adultOnly, s.mode, s.config)
            val errors = ArrayList<String>()

            var added = 0
            fun accept(items: List<VideoItem>) {
                if (myGeneration != generation) return
                val inAuthor = s.author != null
                val fresh = items.filter { (inAuthor || it.id !in watched) && seen.add(it.id) }.shuffled()
                if (fresh.isNotEmpty()) {
                    added += fresh.size
                    _state.update { it.copy(items = mergeIntoTail(it.items, fresh)) }
                }
            }

            val author = s.author
            if (author != null) {
                val result = repo.loadAuthor(author, query, s.blacklist)
                errors.addAll(result.errors)
                accept(result.items)
            } else {
                val active = s.activeFilter?.let { setOf(it) } ?: s.enabledSources
                var round = 0
                // Если всё пришедшее уже смотрели, берём следующую порцию сами
                do {
                    round++
                    errors.clear()
                    repo.loadStream(query, active, s.blacklist).collect { chunk ->
                        chunk.error?.let { errors.add(it) }
                        accept(chunk.items)
                    }
                } while (added == 0 && errors.isEmpty() && round < 4 && myGeneration == generation)
            }
            if (myGeneration == generation) {
                _state.update { it.copy(errors = errors, loading = false) }
            }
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

    /** Подтверждение возраста: открывает вкладку 18+ и сразу переключает на неё. */
    fun unlockAdult() {
        prefs.edit().putBoolean("adult", true).putBoolean("adult_view", true).apply()
        savedFeed = null
        _state.update { it.copy(adultUnlocked = true, adultView = true, author = null, tab = Tab.FEED) }
        refresh()
    }

    /** Переключает между обычной лентой и лентой 18+. Они никогда не смешиваются. */
    fun toggleAdultView() {
        val current = _state.value
        if (!current.adultUnlocked) return
        // На вкладке «Фембой» нажатие на 18+ просто возвращает в общую ленту 18+
        val next = if (current.tab == Tab.FEMBOY) current.adultView else !current.adultView
        prefs.edit().putBoolean("adult_view", next).apply()
        savedFeed = null
        _state.update { it.copy(adultView = next, author = null, tab = Tab.FEED) }
        refresh()
    }

    /** Открывает страницу автора с его видео. [currentPage] нужен, чтобы потом вернуться на то же место. */
    fun openAuthor(item: VideoItem, currentPage: Int) {
        val key = item.authorKey ?: return
        val current = _state.value
        if (current.author != null) return

        loadJob?.cancel()
        savedFeed = SavedFeed(current.items, currentPage)
        generation++
        seen.clear()
        repo.resetAuthor()
        viewedPage = 0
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
        loadJob?.cancel()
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
        viewedPage = saved.page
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

    /** Нижние вкладки: лента, лайкнутые, фембой 18+. */
    fun setTab(target: Tab) {
        val current = _state.value
        if (target == current.tab && current.author == null) return
        if (target == Tab.FEMBOY && !current.adultUnlocked) return
        loadJob?.cancel()
        generation++
        savedFeed = null
        if (target == Tab.LIKED) {
            if (current.tab != Tab.LIKED && current.author == null) stashedFeed = SavedFeed(current.items, viewedPage)
            seen.clear()
            viewedPage = 0
            _state.update {
                it.copy(tab = target, author = null, items = it.liked, errors = emptyList(),
                    loading = false, restorePage = null, feedVersion = it.feedVersion + 1)
            }
            return
        }
        val stash = stashedFeed
        if (current.tab == Tab.LIKED && target == Tab.FEED && stash != null && current.author == null) {
            stashedFeed = null
            seen.clear()
            seen.addAll(stash.items.map { it.id })
            viewedPage = stash.page
            _state.update {
                it.copy(tab = target, items = stash.items, errors = emptyList(), loading = false,
                    restorePage = stash.page, feedVersion = it.feedVersion + 1)
            }
            return
        }
        _state.update { it.copy(tab = target, author = null) }
        refresh()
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
    ) {
        val blacklist = blacklistRaw.split(" ", ",", "\n")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        prefs.edit()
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
                author = null,
                tab = if (it.tab == Tab.LIKED) Tab.FEED else it.tab,
                activeFilter = it.activeFilter?.takeIf { f -> f in enabled },
            )
        }
        refresh()
    }

    fun toggleFavorite(item: VideoItem) {
        val s = _state.value
        val liking = item.id !in s.favorites
        val favs = if (liking) s.favorites + item.id else s.favorites - item.id
        val liked = if (liking) listOf(item) + s.liked.filter { it.id != item.id } else s.liked.filter { it.id != item.id }
        prefs.edit().putStringSet("favorites", favs).putString("liked_json", Gson().toJson(liked)).apply()
        _state.update { it.copy(favorites = favs, liked = liked) }
    }
}
