package com.classping.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.AlarmManagerCompat
import com.classping.app.data.ClassItem
import com.classping.app.data.PreferencesManager
import com.classping.app.data.TimetableRepository

object AlarmScheduler {

    fun rescheduleAll(context: Context): Int {
        val prefs = PreferencesManager(context)
        if (!prefs.notificationsEnabled) {
            cancelAll(context)
            return 0
        }

        val repository = TimetableRepository(context)
        val enrolledClasses = repository.getEnrolledClasses()
        val leadMinutes = prefs.remindMinutes
        val now = System.currentTimeMillis()

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        var scheduledCount = 0

        for (item in enrolledClasses) {
            val startMillis = repository.getClassStartEpochMillis(item) ?: continue
            val triggerMillis = startMillis - (leadMinutes * 60 * 1000L)

            if (triggerMillis > now) {
                scheduleSingleAlarm(context, alarmManager, item, triggerMillis, leadMinutes)
                scheduledCount++
            }
        }
        return scheduledCount
    }

    private fun scheduleSingleAlarm(
        context: Context,
        alarmManager: AlarmManager,
        item: ClassItem,
        triggerMillis: Long,
        leadMinutes: Int
    ) {
        val requestCode = generateRequestCode(item)

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("course_code", item.courseCode)
            putExtra("group", item.group)
            putExtra("room", item.room)
            putExtra("start_time", item.start)
            putExtra("end_time", item.end)
            putExtra("lead_minutes", leadMinutes)
            putExtra("notification_id", requestCode)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = Intent(context, com.classping.app.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Using setAlarmClock gives the highest reliability in Android OS.
        // It bypasses Doze mode, ignores battery throttling, and wakes the CPU at the exact minute.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerMillis, showPendingIntent)
            alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
        } else {
            AlarmManagerCompat.setExactAndAllowWhileIdle(
                alarmManager,
                AlarmManager.RTC_WAKEUP,
                triggerMillis,
                pendingIntent
            )
        }
    }

    fun cancelAll(context: Context) {
        val repository = TimetableRepository(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        for (item in repository.loadAllClasses()) {
            val requestCode = generateRequestCode(item)
            val intent = Intent(context, AlarmReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }

    private fun generateRequestCode(item: ClassItem): Int {
        val key = "${item.date}_${item.start}_${item.courseCode}_${item.group}"
        return key.hashCode() and 0x7FFFFFFF
    }
}
