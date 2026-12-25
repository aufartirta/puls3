package app.puls3.news.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.puls3.news.data.local.CustomSourceEntity
import app.puls3.news.data.local.Puls3Settings

@Composable
fun SettingsScreen(
    settings: Puls3Settings,
    customSources: List<CustomSourceEntity>,
    onSaveGeminiKey: (String) -> Unit,
    onSaveFeedUrl: (String) -> Unit,
    onToggleBreaking: (Boolean) -> Unit,
    onThresholdChange: (Int) -> Unit,
    onSaveQuietHours: (String, String) -> Unit,
    onThemeModeChange: (String) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAddCustomSource: (String) -> Unit,
    onRemoveCustomSource: (CustomSourceEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var geminiDraft by remember { mutableStateOf("") }
    var feedUrlDraft by remember(settings.feedUrl) { mutableStateOf(settings.feedUrl) }
    var rssDraft by remember { mutableStateOf("") }
    var quietStartDraft by remember(settings.quietStart) { mutableStateOf(settings.quietStart) }
    var quietEndDraft by remember(settings.quietEnd) { mutableStateOf(settings.quietEnd) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cloud Feed URL
        item {
            SettingsCard(title = "Cloud Feed URL", subtitle = "Public GitHub Pages URL (no GitHub token needed)") {
                OutlinedTextField(
                    value = feedUrlDraft,
                    onValueChange = { feedUrlDraft = it },
                    singleLine = true,
                    placeholder = { Text("https://user.github.io/puls3/feed.json") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onSaveFeedUrl(feedUrlDraft) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save Feed URL")
                }
            }
        }

        // Optional Gemini API Key
        item {
            SettingsCard(
                title = "Gemini API Key (Optional)",
                subtitle = if (settings.hasGeminiKey) "Stored encrypted in Android Keystore · Semantic AI active"
                else "Not set · Keyword FTS fallback active"
            ) {
                OutlinedTextField(
                    value = geminiDraft,
                    onValueChange = { geminiDraft = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text("Paste Google AI Studio key...") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (geminiDraft.isNotBlank()) {
                                onSaveGeminiKey(geminiDraft)
                                geminiDraft = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Save Key")
                    }
                    if (settings.hasGeminiKey) {
                        OutlinedButton(
                            onClick = { onSaveGeminiKey("") },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Clear Key")
                        }
                    }
                }
            }
        }

        // Hybrid Custom RSS
        item {
            SettingsCard(
                title = "Custom RSS (Hybrid On-Device)",
                subtitle = "Fetched & summarized directly on your phone"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = rssDraft,
                        onValueChange = { rssDraft = it },
                        singleLine = true,
                        placeholder = { Text("https://example.com/rss.xml") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (rssDraft.isNotBlank()) {
                                onAddCustomSource(rssDraft)
                                rssDraft = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Add")
                    }
                }
                customSources.forEach { src ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(src.name, style = MaterialTheme.typography.labelLarge)
                            Text(
                                src.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        TextButton(onClick = { onRemoveCustomSource(src) }) {
                            Text("Remove", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        // Breaking News & Quiet Hours
        item {
            SettingsCard(
                title = "Breaking News & Quiet Hours",
                subtitle = "Notify only when score > ${settings.breakingThreshold} (default 9–10)"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Breaking News Alerts", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.breakingEnabled,
                        onCheckedChange = onToggleBreaking
                    )
                }

                Column {
                    Text(
                        "Threshold: > ${settings.breakingThreshold} (scores ${settings.breakingThreshold + 1}–10)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = settings.breakingThreshold.toFloat(),
                        onValueChange = { onThresholdChange(it.toInt()) },
                        valueRange = 7f..9f,
                        steps = 1
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = quietStartDraft,
                        onValueChange = { quietStartDraft = it },
                        label = { Text("Start (WIB)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = quietEndDraft,
                        onValueChange = { quietEndDraft = it },
                        label = { Text("End (WIB)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    onClick = { onSaveQuietHours(quietStartDraft, quietEndDraft) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save Quiet Hours")
                }
            }
        }

        // Appearance
        item {
            SettingsCard(title = "Appearance", subtitle = "Material You & Dark Mode") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "System", "dark" to "Dark", "light" to "Light").forEach { (key, label) ->
                        FilterChip(
                            selected = settings.themeMode == key,
                            onClick = { onThemeModeChange(key) },
                            label = { Text(label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Dynamic Color (One UI)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.dynamicColor,
                        onCheckedChange = onDynamicColorChange
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}
