package app.puls3.news.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.puls3.news.data.model.ArticleItem
import app.puls3.news.data.model.PULS3_TAGS
import app.puls3.news.ui.components.ArticleCard

@Composable
fun FeedScreen(
    articles: List<ArticleItem>,
    activeTag: String,
    breakingThreshold: Int,
    highlightedArticleId: String?,
    onSelectTag: (String) -> Unit,
    onToggleBookmark: (ArticleItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    LaunchedEffect(highlightedArticleId, articles) {
        if (highlightedArticleId != null) {
            val idx = articles.indexOfFirst { it.id == highlightedArticleId }
            if (idx >= 0) {
                listState.animateScrollToItem(idx)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(PULS3_TAGS) { tag ->
                FilterChip(
                    selected = activeTag == tag,
                    onClick = { onSelectTag(tag) },
                    label = { Text(tag, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        if (articles.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Text(
                    text = if (activeTag == "All") {
                        "No articles yet. Set your GitHub Pages feed URL in Settings and tap Sync."
                    } else {
                        "No stories tagged \"$activeTag\" right now."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(articles, key = { it.id }) { article ->
                    ArticleCard(
                        article = article,
                        breakingThreshold = breakingThreshold,
                        highlighted = article.id == highlightedArticleId,
                        onToggleBookmark = onToggleBookmark
                    )
                }
            }
        }
    }
}
