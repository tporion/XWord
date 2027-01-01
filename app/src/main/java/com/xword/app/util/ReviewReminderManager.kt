package com.xword.app.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.xword.app.R
import com.xword.app.data.Prefs
import com.xword.app.data.VocabRepository
import com.xword.app.ui.MainActivity
import java.util.Calendar
import java.util.concurrent.Executors

object ReviewReminderManager {

    const val ACTION_DAILY_REMINDER = "com.xword.app.ACTION_DAILY_REMINDER"
    private const val CHANNEL_ID = "xword_daily_review"
    private const val NOTIFICATION_ID = 202612
    private const val REQUEST_CODE = 9001

    private val bgExecutor = Executors.newSingleThreadExecutor()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "每日复习提醒",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "根据遗忘曲线提醒今日待复习的 X 英语生词"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun syncSchedule(context: Context) {
        val prefs = Prefs(context)
        if (prefs.reminderEnabled) {
            scheduleNext(context, prefs.reminderHour, prefs.reminderMinute)
        } else {
            cancel(context)
        }
    }

    fun scheduleNext(context: Context, hour: Int, minute: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = buildAlarmPendingIntent(context)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 5_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pending)
        } catch (_: Throwable) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pending)
            } catch (_: Throwable) {
            }
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(buildAlarmPendingIntent(context))
    }

    fun postReminderIfDue(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val prefs = Prefs(context)
        val sharedRepo = (context.applicationContext as? com.xword.app.XWordApp)?.vocabRepo
        val localRepo = if (sharedRepo == null) VocabRepository(context.applicationContext) else null
        val repo = sharedRepo ?: localRepo!!
        val (dueCount, reviewedToday) = try {
            repo.getDueCountNow() to repo.getReviewedTodayCount()
        } catch (_: Throwable) {
            0 to 0
        } finally {
            if (localRepo != null) {
                try {
                    localRepo.close()
                } catch (_: Throwable) {
                }
            }
        }
        if (dueCount <= 0) return

        // Respect already-completed daily review goal so users aren't nagged after finishing today's set
        val remainingTarget = if (prefs.dailyReviewLimit > 0) {
            val quotaLeft = (prefs.dailyReviewLimit - reviewedToday).coerceAtLeast(0)
            if (quotaLeft <= 0) return
            minOf(dueCount, quotaLeft)
        } else {
            dueCount
        }

        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("今日还有 $remainingTarget 个 X 生词等待复习")
            .setContentText("趁遗忘曲线黄金期花 2 分钟刷完今日磁卡吧")
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    internal fun runAsync(task: () -> Unit) {
        bgExecutor.execute(task)
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_DAILY_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        ReviewReminderManager.runAsync {
            try {
                when (action) {
                    ReviewReminderManager.ACTION_DAILY_REMINDER -> {
                        ReviewReminderManager.postReminderIfDue(appCtx)
                        ReviewReminderManager.syncSchedule(appCtx)
                    }
                    Intent.ACTION_BOOT_COMPLETED -> {
                        ReviewReminderManager.syncSchedule(appCtx)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
