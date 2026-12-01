package app.solina.refuge.core.notes

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.solina.refuge.MainActivity

/**
 * اعلان یادآوری کارها (فاز ۳).
 *
 * قانون امنیتی غیرقابل مذاکره: وقتی خزانه قفل است، اعلان فقط یک پیام کلی نشان می‌دهد
 * («موعد یک کار رسیده است» / «یک کار عقب‌افتاده داری») — هرگز عنوان یا متن کار.
 * عنوان/متن فقط بعد از بازشدن قفل، داخل برنامه دیده می‌شود. این اعلان هیچ اینترنتی نمی‌خواهد.
 */
object TaskNotifier {
    const val CHANNEL_ID = "refuge-tasks"
    private const val NOTIFICATION_ID = 1002

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "یادآوری کارها",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply { description = "وقتی موعد کاری می‌رسد یا کاری عقب می‌افتد، خبر می‌دهد (بدون نمایش عنوان یا متن کار)." },
                )
            }
        }
    }

    /** پیام کلی یادآوری؛ هیچ‌وقت عنوان یا متن کار/یادداشت به اینجا نمی‌رسد. */
    fun notifyDue(context: Context, dueCount: Int, overdueCount: Int) =
        notifyDue(context, dueCount, overdueCount, dueNotes = 0, overdueNotes = 0)

    /**
     * پیام کلی یادآوری، تفکیک‌شدهٔ کار و یادداشت؛ فقط تعداد و نوع آیتم گفته می‌شود،
     * هرگز عنوان یا متن. ارقام غربی (مطابق قرارداد این بخش).
     */
    fun notifyDue(context: Context, dueTasks: Int, overdueTasks: Int, dueNotes: Int, overdueNotes: Int) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            createChannel(app)
            val parts = ArrayList<String>()
            if (overdueTasks > 0) parts += if (overdueTasks == 1) "یک کار عقب‌افتاده داری" else "$overdueTasks کار عقب‌افتاده داری"
            if (dueTasks > 0) parts += if (dueTasks == 1) "موعد یک کار رسیده است" else "موعد $dueTasks کار رسیده است"
            if (overdueNotes > 0) parts += if (overdueNotes == 1) "یک یادداشت عقب‌افتاده داری" else "$overdueNotes یادداشت عقب‌افتاده داری"
            if (dueNotes > 0) parts += if (dueNotes == 1) "موعد یک یادداشت رسیده است" else "موعد $dueNotes یادداشت رسیده است"
            if (parts.isEmpty()) return@runCatching
            val text = parts.joinToString("؛ ")
            val intent = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_NOTES, true)
            }
            val pending = PendingIntent.getActivity(
                app, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Refuge")
                .setContentText(text)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, notification)
        }
    }
}
