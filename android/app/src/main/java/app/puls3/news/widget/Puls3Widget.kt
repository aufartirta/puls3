package app.puls3.news.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.puls3.news.MainActivity
import app.puls3.news.data.repository.Puls3Repository
import app.puls3.news.sync.SyncWorker

class Puls3Widget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = Puls3Repository(context)
        val headlines = repo.getTopHeadlines(5)
        val settings = repo.settingsStore.getSettings()

        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(GlanceTheme.colors.surface)
                        .cornerRadius(20.dp)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Puls3",
                            style = TextStyle(
                                color = GlanceTheme.colors.primary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Text(
                            text = settings.lastSyncLabel.removePrefix("Updated "),
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 12.sp
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        Text(
                            text = "Sync",
                            modifier = GlanceModifier
                                .background(GlanceTheme.colors.secondaryContainer)
                                .cornerRadius(10.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .clickable(actionRunCallback<RefreshWidgetAction>()),
                            style = TextStyle(
                                color = GlanceTheme.colors.onSecondaryContainer,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }

                    Spacer(modifier = GlanceModifier.height(8.dp))

                    if (headlines.isEmpty()) {
                        Text(
                            text = "Open Puls3 to sync your first AI & Tech digest.",
                            style = TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 12.sp
                            ),
                            modifier = GlanceModifier.clickable(
                                actionStartActivity(Intent(context, MainActivity::class.java))
                            )
                        )
                    } else {
                        headlines.forEachIndexed { idx, item ->
                            val openIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("puls3://article/${item.id}"),
                                context,
                                MainActivity::class.java
                            )
                            Column(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable(actionStartActivity(openIntent))
                            ) {
                                Text(
                                    text = item.title,
                                    maxLines = 2,
                                    style = TextStyle(
                                        color = GlanceTheme.colors.onSurface,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                )
                                Text(
                                    text = if (item.importanceScore > settings.breakingThreshold) {
                                        "${item.sourceName} · Breaking"
                                    } else {
                                        item.sourceName
                                    },
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = if (item.importanceScore > settings.breakingThreshold) {
                                            GlanceTheme.colors.error
                                        } else {
                                            GlanceTheme.colors.onSurfaceVariant
                                        },
                                        fontSize = 11.sp
                                    )
                                )
                            }
                            if (idx < headlines.lastIndex) {
                                Spacer(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(GlanceTheme.colors.surfaceVariant)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        SyncWorker.enqueueNow(context)
    }
}

class Puls3WidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = Puls3Widget()
}
