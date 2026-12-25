package app.puls3.news

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.puls3.news.ui.MainViewModel
import app.puls3.news.ui.screens.FeedScreen
import app.puls3.news.ui.screens.SavedScreen
import app.puls3.news.ui.screens.SearchScreen
import app.puls3.news.ui.screens.SettingsScreen
import app.puls3.news.ui.theme.Puls3Theme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        maybeAskNotificationPermission()
        handleDeepLink(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val feed by viewModel.filteredFeed.collectAsStateWithLifecycle()
            val activeTag by viewModel.activeTag.collectAsStateWithLifecycle()
            val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
            val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
            val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
            val semanticActive by viewModel.semanticActive.collectAsStateWithLifecycle()
            val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
            val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
            val customSources by viewModel.customSources.collectAsStateWithLifecycle()
            val highlightedId by viewModel.highlightedArticleId.collectAsStateWithLifecycle()

            var activeTab by remember { mutableStateOf("feed") }
            var inSettings by remember { mutableStateOf(false) }
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(Unit) {
                viewModel.toastMessage.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }

            BackHandler(enabled = inSettings) {
                inSettings = false
            }

            Puls3Theme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor
            ) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                if (inSettings) {
                                    IconButton(onClick = { inSettings = false }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                                    }
                                }
                            },
                            title = {
                                Column {
                                    if (inSettings) {
                                        Text("Settings", fontWeight = FontWeight.Bold)
                                    } else {
                                        Text(
                                            text = buildAnnotatedString {
                                                append("Puls")
                                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                                                    append("3")
                                                }
                                            },
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = when (activeTab) {
                                                "search" -> if (settings.hasGeminiKey) "Semantic AI vector search" else "Local FTS keyword search"
                                                "saved" -> "Offline bookmarks"
                                                else -> settings.lastSyncLabel
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (!inSettings) {
                                    IconButton(onClick = { viewModel.syncNow() }, enabled = !isSyncing) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Sync now")
                                        }
                                    }
                                    IconButton(onClick = { inSettings = true }) {
                                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!inSettings) {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = activeTab == "feed",
                                    onClick = { activeTab = "feed" },
                                    icon = { Icon(Icons.Rounded.DynamicFeed, contentDescription = "Feed") },
                                    label = { Text("Feed") }
                                )
                                NavigationBarItem(
                                    selected = activeTab == "search",
                                    onClick = { activeTab = "search" },
                                    icon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
                                    label = { Text("Search") }
                                )
                                NavigationBarItem(
                                    selected = activeTab == "saved",
                                    onClick = { activeTab = "saved" },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (bookmarks.isNotEmpty()) {
                                                    Badge { Text("${bookmarks.size}") }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Rounded.Bookmark, contentDescription = "Saved")
                                        }
                                    },
                                    label = { Text("Saved") }
                                )
                            }
                        }
                    }
                ) { padding ->
                    val contentModifier = Modifier.padding(padding)
                    when {
                        inSettings -> SettingsScreen(
                            settings = settings,
                            customSources = customSources,
                            onSaveGeminiKey = viewModel::saveGeminiKey,
                            onSaveFeedUrl = viewModel::saveFeedUrl,
                            onToggleBreaking = viewModel::setBreakingEnabled,
                            onThresholdChange = viewModel::setBreakingThreshold,
                            onSaveQuietHours = viewModel::setQuietHours,
                            onThemeModeChange = viewModel::setThemeMode,
                            onDynamicColorChange = viewModel::setDynamicColor,
                            onAddCustomSource = viewModel::addCustomSource,
                            onRemoveCustomSource = viewModel::removeCustomSource,
                            modifier = contentModifier
                        )
                        activeTab == "search" -> SearchScreen(
                            query = searchQuery,
                            results = searchResults,
                            hasGeminiKey = settings.hasGeminiKey,
                            semanticActive = semanticActive,
                            isSearching = isSearching,
                            breakingThreshold = settings.breakingThreshold,
                            onQueryChange = viewModel::onSearchQueryChange,
                            onToggleBookmark = viewModel::toggleBookmark,
                            modifier = contentModifier
                        )
                        activeTab == "saved" -> SavedScreen(
                            bookmarks = bookmarks,
                            breakingThreshold = settings.breakingThreshold,
                            onToggleBookmark = viewModel::toggleBookmark,
                            modifier = contentModifier
                        )
                        else -> FeedScreen(
                            articles = feed,
                            activeTag = activeTag,
                            breakingThreshold = settings.breakingThreshold,
                            highlightedArticleId = highlightedId,
                            onSelectTag = viewModel::selectTag,
                            onToggleBookmark = viewModel::toggleBookmark,
                            modifier = contentModifier
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "puls3" && data.host == "article") {
            val id = data.lastPathSegment
            if (!id.isNullOrBlank()) {
                viewModel.setHighlightedArticle(id)
            }
        }
    }

    private fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
