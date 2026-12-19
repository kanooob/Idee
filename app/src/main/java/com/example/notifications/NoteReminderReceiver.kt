package com.example.notifications

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AppDatabase
import com.example.data.NotesRepository
import com.example.ui.markdown.markdownExcerpt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NoteReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getLongExtra(NoteReminderScheduler.EXTRA_NOTE_ID, -1L)
        if (noteId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = NotesRepository(AppDatabase.getInstance(context).notesDao())
                val note = repo.getNoteById(noteId) ?: return@launch
                val project = repo.getProjectById(note.projectId)
                val projectTitle = project?.name?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.app_name)
                val bodyText = if (note.title.isNotBlank()) {
                    note.title.trim()
                } else {
                    markdownExcerpt(note.content, maxLines = 2).trim().take(120)
                        .ifBlank { context.getString(R.string.editor_untitled_note) }
                }

                repo.updateNoteReminder(noteId, null)

                val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED

                if (!canPost) return@launch
                if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return@launch

                NoteReminderScheduler.ensureChannel(context)
                val tapIntent = NoteReminderScheduler.buildOpenNotePendingIntent(
                    context = context,
                    noteId = note.id,
                    projectId = note.projectId,
                )
                val notification = NotificationCompat.Builder(context, NoteReminderScheduler.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_lightbulb)
                    .setColor(ContextCompat.getColor(context, R.color.olive_primary))
                    .setContentTitle(projectTitle)
                    .setContentText(bodyText)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(tapIntent)
                    .build()

                try {
                    NotificationManagerCompat.from(context).notify(
                        (note.id and 0x7FFFFFFFL).toInt(),
                        notification,
                    )
                } catch (_: SecurityException) {
                    // Permission revoked just before posting.
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> Unit
            else -> return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = NotesRepository(AppDatabase.getInstance(context).notesDao())
                val notes = repo.getNotesWithReminder()
                NoteReminderScheduler.syncAll(context, notes)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
