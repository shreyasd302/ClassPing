package com.classping.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import com.classping.app.R
import com.classping.app.ui.MainActivity

object NotificationHelper {

    const val CHANNEL_ID = "classping_room_reminders"
    private const val CHANNEL_NAME = "Classroom Reminders"
    private const val CHANNEL_DESC = "Notifications reminding you of upcoming classes and classroom numbers"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, importance).apply {
                description = CHANNEL_DESC
                enableLights(true)
                lightColor = Color.BLUE
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun showReminderNotification(
        context: Context,
        notificationId: Int,
        courseCode: String,
        group: String,
        room: String,
        startTime: String,
        endTime: String,
        leadMinutes: Int
    ) {
        createNotificationChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (leadMinutes > 0) {
            "📚 $courseCode starts in $leadMinutes mins!"
        } else {
            "📚 $courseCode is starting now!"
        }

        val shortBody = "📍 Room: $room | 🕒 $startTime - $endTime"

        val bigText = StringBuilder().apply {
            append("📍 CLASSROOM: ").append(room).append("\n")
            append("🕒 Time: ").append(startTime).append(" – ").append(endTime).append(" IST\n")
            if (group.isNotBlank()) {
                append("👥 Section / Group: ").append(group).append("\n")
            }
            append("⏰ Starts in ").append(leadMinutes).append(" minutes")
        }.toString()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(shortBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, builder.build())
    }

    fun sendTestNotification(context: Context, room: String = "F01", course: String = "NEGA") {
        showReminderNotification(
            context = context,
            notificationId = 9999,
            courseCode = course,
            group = "A",
            room = room,
            startTime = "08:00",
            endTime = "11:00",
            leadMinutes = 30
        )
    }
}
