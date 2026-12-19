package com.example.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.MainActivity
import com.example.R
import com.example.data.NoteEntity
import java.util.Calendar
import java.util.Locale

object NoteReminderScheduler {
    const val CHANNEL_ID = "note_reminders"
    const val EXTRA_NOTE_ID = "extra_note_id"
    const val EXTRA_PROJECT_ID = "extra_project_id"
    const val ACTION_SHOW_REMINDER = "fr.galaxie.idee.ACTION_SHOW_REMINDER"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun computeNextOccurrence(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis + 60_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun computeTomorrowOccurrence(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.FRANCE, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun schedule(
        context: Context,
        noteId: Long,
        projectId: Long,
        triggerAtMillis: Long,
    ) {
        val appContext = context.applicationContext
        if (triggerAtMillis <= System.currentTimeMillis()) {
            cancel(appContext, noteId)
            return
        }
        ensureChannel(appContext)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildReceiverPendingIntent(appContext, noteId, projectId)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent,
        )
    }

    fun cancel(context: Context, noteId: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, NoteReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            noteId.toRequestCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun syncAll(context: Context, notes: List<NoteEntity>) {
        val now = System.currentTimeMillis()
        for (note in notes) {
            val target = note.reminderAt
            if (target != null && target > now) {
                schedule(context, note.id, note.projectId, target)
            } else if (target != null) {
                cancel(context, note.id)
            }
        }
    }

    fun buildOpenNotePendingIntent(context: Context, noteId: Long, projectId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NOTE_ID, noteId)
            putExtra(EXTRA_PROJECT_ID, projectId)
        }
        return PendingIntent.getActivity(
            context,
            noteId.toRequestCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildReceiverPendingIntent(context: Context, noteId: Long, projectId: Long): PendingIntent {
        val intent = Intent(context, NoteReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
            putExtra(EXTRA_NOTE_ID, noteId)
            putExtra(EXTRA_PROJECT_ID, projectId)
        }
        return PendingIntent.getBroadcast(
            context,
            noteId.toRequestCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun Long.toRequestCode(): Int = (this and 0x7FFFFFFFL).toInt()
}
