package com.example.receiver

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.database.DatabaseProvider
import com.example.database.Task
import com.example.utils.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SHOW_NOTIFICATION = "com.example.noodle.ACTION_SHOW_NOTIFICATION"
        const val ACTION_COMPLETE_TASK = "com.example.noodle.ACTION_COMPLETE_TASK"
        const val ACTION_SNOOZE_TASK = "com.example.noodle.ACTION_SNOOZE_TASK"

        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_TITLE = "extra_task_title"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val taskId = intent.getIntExtra(EXTRA_TASK_ID, -1)
        val taskTitle = intent.getStringExtra(EXTRA_TASK_TITLE) ?: "Task Reminder"

        Log.d("NotificationActionReceiver", "Received broadcast: $action for task $taskId")

        when (action) {
            ACTION_SHOW_NOTIFICATION -> {
                showNotification(context, taskId, taskTitle)
            }
            ACTION_COMPLETE_TASK -> {
                completeTask(context, taskId)
            }
            ACTION_SNOOZE_TASK -> {
                snoozeTask(context, taskId, taskTitle)
            }
        }
    }

    private fun showNotification(context: Context, taskId: Int, title: String) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Create main intent to open app when clicked
        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            taskId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        // Complete action button
        val completeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = ACTION_COMPLETE_TASK
            putExtra(EXTRA_TASK_ID, taskId)
        }
        val completePendingIntent = PendingIntent.getBroadcast(
            context,
            taskId + 100000,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        // Snooze action button
        val snoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = ACTION_SNOOZE_TASK
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_TASK_TITLE, title)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            taskId + 200000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        val notificationBuilder = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm) // Safe fallback icon
            .setContentTitle("Noodle Task")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_menu_add, "Complete", completePendingIntent)
            .addAction(android.R.drawable.ic_menu_recent_history, "Snooze (15m)", snoozePendingIntent)

        notificationManager.notify(taskId, notificationBuilder.build())
    }

    private fun completeTask(context: Context, taskId: Int) {
        if (taskId == -1) return

        // Cancel current notification immediately
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(taskId)

        CoroutineScope(Dispatchers.IO).launch {
            val db = DatabaseProvider.getDatabase(context)
            val taskDao = db.taskDao()
            val task = taskDao.getTaskById(taskId) ?: return@launch

            if (task.recurrence != "none" && task.dueDate != null) {
                // Task is recurring! Reschedule next instance
                val nextDueDate = calculateNextRecurrence(task.dueDate, task.recurrence)
                if (nextDueDate != null) {
                    val updatedTask = task.copy(
                        dueDate = nextDueDate,
                        isCompleted = false // Keep active for next occurrence
                    )
                    taskDao.updateTask(updatedTask)

                    // Parse new time and schedule
                    val nextTimeMs = parseDateStringToMillis(nextDueDate)
                    if (nextTimeMs != null) {
                        NotificationHelper.scheduleNotification(
                            context,
                            task.id,
                            task.title,
                            nextTimeMs
                        )
                    }
                    Log.d("NotificationActionReceiver", "Recurring task completed and rescheduled to $nextDueDate")
                } else {
                    // Fallback to normal complete if calculation fails
                    val updatedTask = task.copy(isCompleted = true)
                    taskDao.updateTask(updatedTask)
                }
            } else {
                // Standalone non-recurring task, mark as completed
                val updatedTask = task.copy(isCompleted = true)
                taskDao.updateTask(updatedTask)
                Log.d("NotificationActionReceiver", "Task $taskId marked as completed in DB")
            }
        }
    }

    private fun snoozeTask(context: Context, taskId: Int, title: String) {
        if (taskId == -1) return

        // Cancel current notification
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(taskId)

        // Reschedule for 15 minutes in the future
        val snoozeTimeMs = System.currentTimeMillis() + (15 * 60 * 1000)
        NotificationHelper.scheduleNotification(context, taskId, title, snoozeTimeMs)
        Log.d("NotificationActionReceiver", "Task $taskId snoozed for 15 minutes")
    }

    private fun calculateNextRecurrence(currentDueDateStr: String, recurrence: String): String? {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return try {
            val date = sdf.parse(currentDueDateStr) ?: return null
            val cal = Calendar.getInstance().apply { time = date }

            when (recurrence.lowercase()) {
                "daily" -> cal.add(Calendar.DAY_OF_YEAR, 1)
                "weekly" -> cal.add(Calendar.WEEK_OF_YEAR, 1)
                "monthly" -> cal.add(Calendar.MONTH, 1)
                else -> return null
            }
            sdf.format(cal.time)
        } catch (e: Exception) {
            Log.e("NotificationActionReceiver", "Error calculating recurrence for $currentDueDateStr", e)
            null
        }
    }

    private fun parseDateStringToMillis(dateStr: String): Long? {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return try {
            val date = sdf.parse(dateStr)
            date?.time
        } catch (e: Exception) {
            null
        }
    }
}
