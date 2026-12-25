package app.puls3.news.ui

import android.app.Application
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.puls3.news.data.local.CustomSourceEntity
import app.puls3.news.data.local.Puls3Settings
import app.puls3.news.data.model.ArticleItem
import app.puls3.news.data.repository.Puls3Repository
import app.puls3.news.notify.BreakingNotifier
import app.puls3.news.widget.Puls3Widget
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = Puls3Repository(application)

    val settings: StateFlow<Puls3Settings> = repo.settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Puls3Settings())

    val customSources: StateFlow<List<CustomSourceEntity>> = repo.observeCustomSources()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeTag = MutableStateFlow("All")
    val activeTag: StateFlow<String> = _activeTag.asStateFlow()

    val allFeedArticles: StateFlow<List<ArticleItem>> = repo.observeFeedArticles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredFeed: StateFlow<List<ArticleItem>> = combine(allFeedArticles, _activeTag) { items, tag ->
        if (tag == "All") items else items.filter { it.tags.contains(tag) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarks: StateFlow<List<ArticleItem>> = repo.observeBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ArticleItem>>(emptyList())
    val searchResults: StateFlow<List<ArticleItem>> = _searchResults.asStateFlow()

    private val _semanticActive = MutableStateFlow(false)
    val semanticActive: StateFlow<Boolean> = _semanticActive.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _highlightedArticleId = MutableStateFlow<String?>(null)
    val highlightedArticleId: StateFlow<String?> = _highlightedArticleId.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage = _toastMessage.asSharedFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            runSearch("")
        }
    }

    fun selectTag(tag: String) {
        _activeTag.value = tag
    }

    fun setHighlightedArticle(id: String?) {
        _highlightedArticleId.value = id
        if (id != null) {
            _activeTag.value = "All"
            viewModelScope.launch {
                delay(2800)
                if (_highlightedArticleId.value == id) _highlightedArticleId.value = null
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(if (query.isBlank()) 0L else 350L)
            runSearch(query)
        }
    }

    private suspend fun runSearch(query: String) {
        _isSearching.value = true
        runCatching {
            val (results, usedSemantic) = repo.searchArticles(query)
            _searchResults.value = results
            _semanticActive.value = usedSemantic
        }
        _isSearching.value = false
    }

    fun syncNow() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val outcome = repo.syncAll()
            val currentSettings = repo.settingsStore.getSettings()
            if (outcome.newBreaking.isNotEmpty() && currentSettings.breakingEnabled &&
                !BreakingNotifier.isInQuietHours(currentSettings.quietStart, currentSettings.quietEnd)
            ) {
                BreakingNotifier.notifyBreaking(getApplication(), outcome.newBreaking)
                repo.markNotified(outcome.newBreaking.map { it.id })
            }
            runCatching { Puls3Widget().updateAll(getApplication()) }
            runSearch(_searchQuery.value)
            _isSyncing.value = false

            val msg = when {
                outcome.errorMessage != null && outcome.syncedCount == 0 && outcome.customSyncedCount == 0 ->
                    outcome.errorMessage
                else -> "Synced ${outcome.syncedCount} cloud · ${outcome.customSyncedCount} custom"
            }
            _toastMessage.tryEmit(msg)
        }
    }

    fun toggleBookmark(article: ArticleItem) {
        viewModelScope.launch {
            repo.toggleBookmark(article)
            runSearch(_searchQuery.value)
            _toastMessage.tryEmit(if (article.isBookmarked) "Removed from Saved" else "Saved offline")
        }
    }

    fun saveGeminiKey(key: String) {
        viewModelScope.launch {
            repo.settingsStore.setGeminiApiKey(key)
            _toastMessage.tryEmit(if (key.isBlank()) "Gemini key cleared (Keyword FTS active)" else "Gemini key saved securely")
            runSearch(_searchQuery.value)
        }
    }

    fun saveFeedUrl(url: String) {
        viewModelScope.launch {
            repo.settingsStore.setFeedUrl(url)
            _toastMessage.tryEmit("Cloud Feed URL updated")
        }
    }

    fun setBreakingEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.settingsStore.setBreakingEnabled(enabled) }
    }

    fun setBreakingThreshold(threshold: Int) {
        viewModelScope.launch { repo.settingsStore.setBreakingThreshold(threshold) }
    }

    fun setQuietHours(start: String, end: String) {
        viewModelScope.launch {
            repo.settingsStore.setQuietHours(start, end)
            _toastMessage.tryEmit("Quiet Hours saved ($start–$end WIB)")
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { repo.settingsStore.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repo.settingsStore.setDynamicColor(enabled) }
    }

    fun addCustomSource(url: String) {
        viewModelScope.launch {
            repo.addCustomSource(url)
            _toastMessage.tryEmit("Custom RSS added — tap Sync to fetch")
        }
    }

    fun removeCustomSource(source: CustomSourceEntity) {
        viewModelScope.launch {
            repo.removeCustomSource(source)
            _toastMessage.tryEmit("Custom RSS removed")
        }
    }
}
