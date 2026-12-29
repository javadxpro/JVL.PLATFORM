package ir.javadxpro.volexturn.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ir.javadxpro.volexturn.MainActivity
import ir.javadxpro.volexturn.R
import java.util.concurrent.TimeUnit

/** کانال اعلان پیام‌های تازه. ساختش بی‌خطر و idempotent است. */
object NotifyChannels {
    const val ID = "messages"

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                ID,
                "پیام‌های جدید",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "پیام تازه در گفتگوها" }
            manager.createNotificationChannel(channel)
        }
    }
}

/**
 * بررسی دوره‌ایِ خوانده‌نشده‌ها در پس‌زمینه.
 *
 * چرا WorkManager و نه FCM: سرور ما FCM اختصاصی ندارد و اپ برای ۶ نفر است؛
 * پولینگ دوره‌ایِ خودِ برنامه (حداقل هر ۱۵ دقیقه طبق سقف اندروید) اعلان
 * واقعی می‌دهد بدون سرور پوش جدا. اگر برنامه جلوی چشم باشد اعلان نمی‌دهد
 * (پرچم foreground در SessionStore) تا تکراری نشود.
 */
object UnreadPolling {
    private const val WORK_NAME = "unread-check"

    fun start(context: Context) {
        val request = PeriodicWorkRequestBuilder<UnreadCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun stop(context: Context) {
        try {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        } catch (e: Exception) { /* ignore */ }
    }
}

class UnreadCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val store = SessionStore(applicationContext)
            val baseUrl = store.serverUrl ?: return Result.success()
            val token = store.token ?: return Result.success()
            if (store.foreground) return Result.success()
            val meId = store.currentUserJson()?.optInt("id")?.takeIf { it != 0 }
                ?: return Result.success()

            val api = ApiClient(baseUrl, token)
            val counts = api.getObject("/unread_counts/$meId")
            val senderKeys = mutableListOf<String>()
            val keyIter = counts.keys()
            while (keyIter.hasNext()) senderKeys.add(keyIter.next().toString())
            val entries = senderKeys
                .mapNotNull { key: String -> key.toIntOrNull()?.let { id -> id to counts.optInt(key, 0) } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(3)
            if (entries.isEmpty()) return Result.success()

            val users = api.getArray("/users")
            val names = mutableMapOf<Int, String>()
            for (i in 0 until users.length()) {
                val u = users.getJSONObject(i)
                names[u.optInt("id")] = u.optString("full_name").ifEmpty { u.optString("username") }
            }

            NotifyChannels.ensure(applicationContext)
            for ((senderId, count) in entries) {
                val text = latestText(api, meId, senderId, count)
                notifySender(senderId, names[senderId] ?: "کاربر $senderId", text)
            }
            Result.success()
        } catch (e: Exception) {
            // شبکه نبود یا سرور خواب بود؛ دورهٔ بعد دوباره تلاش می‌شود.
            Result.retry()
        }
    }

    private suspend fun latestText(api: ApiClient, meId: Int, senderId: Int, count: Int): String {
        val fallback = if (count > 1) "پیام تازه ($count)" else "پیام تازه"
        return try {
            val msgs = api.getArray("/messages/$meId/$senderId")
            if (msgs.length() == 0) {
                fallback
            } else {
                val last = msgs.getJSONObject(msgs.length() - 1)
                val content = last.optString("content")
                if (content.isNotBlank()) content
                else when (last.optString("file_type")) {
                    "image" -> "🖼 عکس فرستاد"
                    "video" -> "🎬 ویدیو فرستاد"
                    "audio" -> "🎵 پیام صوتی فرستاد"
                    "poll" -> "📊 یک نظرسنجی ساخت"
                    else -> "📄 فایل فرستاد"
                }
            }
        } catch (e: Exception) {
            fallback
        }
    }

    private fun notifySender(senderId: Int, title: String, text: String) {
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(
            applicationContext,
            senderId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, NotifyChannels.ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(senderId, notification)
        } catch (e: SecurityException) {
            // مجوز اعلان داده نشده (اندروید ۱۳+)؛ بی‌صدا رد شو.
        }
    }
}
