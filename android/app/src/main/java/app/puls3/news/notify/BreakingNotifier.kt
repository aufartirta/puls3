package app.puls3.news.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.puls3.news.MainActivity
import app.puls3.news.R
import app.puls3.news.data.model.ArticleItem
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object BreakingNotifier {
    const val CHANNEL_ID = "puls3_breaking"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Breaking AI & Tech News",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts only for high-impact stories (score > 8)."
        }
        nm.createNotificationChannel(channel)
    }

    fun isInQuietHours(startStr: String, endStr: String, now: LocalTime = ZonedDateTime.now(ZoneId.of("Asia/Jakarta")).toLocalTime()): Boolean {
        val start = runCatching { LocalTime.parse(startStr) }.getOrNull() ?: return false
        val end = runCatching { LocalTime.parse(endStr) }.getOrNull() ?: return false
        return if (start <= end) {
            !now.isBefore(start) && now.isBefore(end)
        } else {
            // Midnight wraparound (e.g., 22:00 - 06:30)
            !now.isBefore(start) || now.isBefore(end)
        }
    }

    fun notifyBreaking(context: Context, articles: List<ArticleItem>) {
        if (articles.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)

        articles.take(2).forEach { article ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("puls3://article/${article.id}"), context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                article.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val preview = article.summaryBullets.firstOrNull().orEmpty()
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_puls3)
                .setContentTitle("Breaking (${article.importanceScore}/10) · ${article.sourceName}")
                .setContentText(article.title)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${article.title}\n• $preview"))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()

            manager.notify(article.id.hashCode(), notif)
        }
    }
}
