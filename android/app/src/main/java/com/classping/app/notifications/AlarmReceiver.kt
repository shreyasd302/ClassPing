package com.classping.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val courseCode = intent.getStringExtra("course_code") ?: "Class"
        val group = intent.getStringExtra("group") ?: ""
        val room = intent.getStringExtra("room") ?: "TBA"
        val startTime = intent.getStringExtra("start_time") ?: ""
        val endTime = intent.getStringExtra("end_time") ?: ""
        val leadMinutes = intent.getIntExtra("lead_minutes", 30)
        val notificationId = intent.getIntExtra("notification_id", (System.currentTimeMillis() % 100000).toInt())

        NotificationHelper.showReminderNotification(
            context = context,
            notificationId = notificationId,
            courseCode = courseCode,
            group = group,
            room = room,
            startTime = startTime,
            endTime = endTime,
            leadMinutes = leadMinutes
        )
    }
}
