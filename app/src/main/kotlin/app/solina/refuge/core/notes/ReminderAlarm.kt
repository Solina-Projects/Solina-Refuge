package app.solina.refuge.core.notes

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.solina.refuge.DiagLog
import app.solina.refuge.RefugeApplication
import app.solina.refuge.core.storage.TaskDueMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * آلارم دقیق («آلارم») برای یادآوری کار و یادداشت (بدون اینترنت).
 *
 * - اگر دستگاه اجازهٔ آلارم دقیق بدهد (SCHEDULE_EXACT_ALARM)، موعد با
 *   [AlarmManager.setExactAndAllowWhileIdle] دقیق زنگ می‌خورد؛ وگرنه همان مسیر
 *   قدیمیِ WorkManager یک‌باره جایگزین می‌شود.
 * - جاروی ۱۵ دقیقه‌ای WorkManager همچنان تور امنیتی است.
 * - گیرندهٔ آلارم فقط شناسه را می‌گیرد و کارگر را بیدار می‌کند؛ کارگر هم فقط
 *   جدول متن‌باز task_due (شناسه + زمان + نوع) را می‌خواند و پیام کلی می‌فرستد.
 *   هیچ عنوان یا متنی نه در آلارم هست، نه در لاگ، نه در اعلان.
 * - پس از ریبوت، آلارم‌های دقیقِ آینده از نو زمان‌بندی می‌شوند (فقط زمان‌ها).
 */
object AlarmScheduler {
    const val ACTION_REMINDER_ALARM = "app.solina.refuge.ACTION_REMINDER_ALARM"
    const val EXTRA_ITEM_ID = "itemId"

    /** آیا آلارم دقیق در این دستگاه مجاز است؟ (پیش از اندروید ۱۲ نیازی به مجوز نیست.) */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
    }

    private fun alarmPendingIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            putExtra(EXTRA_ITEM_ID, id)
        }
        return PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** زمان‌بندی یک آلارم دقیق برای یک موعد آینده؛ false یعنی مجاز/ممکن نیست. */
    fun scheduleExact(context: Context, id: String, dueAt: Long): Boolean {
        if (dueAt <= System.currentTimeMillis()) return false
        if (!canScheduleExact(context)) return false
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, dueAt, alarmPendingIntent(context, id),
                )
            } else {
                @Suppress("DEPRECATION")
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, dueAt, alarmPendingIntent(context, id))
            }
            true
        }.getOrDefault(false)
    }

    fun cancelExact(context: Context, id: String) {
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                ?: return@runCatching
            alarmManager.cancel(alarmPendingIntent(context, id))
        }
    }

    /**
     * مسیر یکپارچهٔ زمان‌بندی یادآوری: اول آلارم دقیق، اگر نشد WorkManager یک‌باره.
     * در همهٔ مسیرهای ذخیرهٔ کار/یادداشت به‌جای صدای مستقیم WorkManager همین صدا زده می‌شود.
     */
    fun schedule(context: Context, id: String, dueAt: Long) {
        if (scheduleExact(context, id, dueAt)) return
        TaskReminderScheduler.scheduleOneTime(context, id, dueAt)
        if (!canScheduleExact(context)) {
            DiagLog.log("ALARM", "exact alarm unavailable; WorkManager fallback")
        }
    }

    /** لغو هر دو مسیر (آلارم دقیق + WorkManager)؛ هنگام انجام/حذف/برداشتن موعد. */
    fun cancel(context: Context, id: String) {
        cancelExact(context, id)
        TaskReminderScheduler.cancel(context, id)
    }

    /**
     * باززمان‌بندی آلارم‌های دقیقِ آینده پس از ریبوت؛ فقط ردیف‌های task_due خوانده
     * می‌شوند (شناسه + زمان + نوع) و فقط آلارم‌های آینده ساخته می‌شوند.
     */
    fun rescheduleFutureExactAlarms(context: Context, dues: List<TaskDueMeta>) {
        if (!canScheduleExact(context)) return
        val now = System.currentTimeMillis()
        var count = 0
        for (meta in dues) {
            if (meta.dueAt > now && scheduleExact(context, meta.id, meta.dueAt)) count++
        }
        DiagLog.log("ALARM", "rescheduled $count exact alarms after boot")
    }
}

/** گیرندهٔ آلارم دقیق: فقط کارگر یادآوری را بیدار می‌کند؛ هیچ محتوایی لمس نمی‌شود. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmScheduler.ACTION_REMINDER_ALARM) return
        runCatching {
            val request = OneTimeWorkRequestBuilder<TaskReminderWorker>()
                .addTag("task-reminder")
                .build()
            WorkManager.getInstance(context.applicationContext).enqueue(request)
        }
        DiagLog.log("ALARM", "exact alarm fired")
    }
}

/** پس از ریبوت، آلارم‌های دقیقِ آینده را از نو می‌سازد (فقط زمان‌ها، بدون محتوا). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as RefugeApplication
                val dues = app.container.repository.taskDues()
                AlarmScheduler.rescheduleFutureExactAlarms(context.applicationContext, dues)
            } catch (e: Exception) {
                DiagLog.logError("ALARM", e, "boot reschedule")
            } finally {
                pending.finish()
            }
        }
    }
}
