package ir.ahmadi.nazrnameh

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.time.ZoneId
import java.time.ZonedDateTime

private const val channelId = "nazr"
private val tehran: ZoneId = ZoneId.of("Asia/Tehran")

fun nazrInstant(nazr: Nazr): ZonedDateTime? = runCatching {
    val g = Jalali.toGregorian(nazr.year, nazr.month, nazr.day)
    ZonedDateTime.of(g.year, g.month, g.day, nazr.hour, nazr.minute, 0, 0, tehran)
}.getOrNull()

fun rescheduleAll(context: Context) {
    val book = NazrStore.load(context)
    book.items.forEach { scheduleOne(context, it) }
}

fun scheduleOne(context: Context, nazr: Nazr) {
    val am = context.getSystemService(AlarmManager::class.java)
    val pi = pending(context, nazr)
    am.cancel(pi)
    if (!nazr.remind || nazr.done) return
    val whenMs = nazrInstant(nazr)?.toInstant()?.toEpochMilli() ?: return
    if (whenMs <= System.currentTimeMillis()) return
    val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    if (canExact) {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
    } else {
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
    }
}

fun cancelOne(context: Context, nazr: Nazr) {
    context.getSystemService(AlarmManager::class.java).cancel(pending(context, nazr))
}

private fun pending(context: Context, nazr: Nazr): PendingIntent {
    val intent = Intent(context, ReminderReceiver::class.java).apply {
        putExtra("id", nazr.id)
        putExtra("title", nazr.title)
        putExtra("note", nazr.note)
    }
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(context, nazr.id.hashCode(), intent, flags)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title")?.ifBlank { null } ?: "نذر"
        val note = intent.getStringExtra("note").orEmpty()
        val id = intent.getStringExtra("id") ?: title
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channelId) == null) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "یادآوری نذر", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "یادآوری نذرهای ثبت‌شده روی همین گوشی"
                },
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(note.ifBlank { "وقت این نذر رسیده است." })
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(id.hashCode(), notification)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) rescheduleAll(context)
    }
}
