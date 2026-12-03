package com.classping.app.data

import android.content.Context
import android.content.SharedPreferences

class PreferencesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("classping_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_SECTION = "selected_section"
        private const val KEY_ELECTIVES = "enrolled_electives"
        private const val KEY_COURSE_CODES = "enrolled_course_codes"
        private const val KEY_REMIND_MINUTES = "remind_lead_minutes"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_SERVER_URL = "server_base_url"
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, "http://10.0.2.2:8000") ?: "http://10.0.2.2:8000"
        set(value) = prefs.edit().putString(KEY_SERVER_URL, value.trim()).apply()

    var section: String
        get() = prefs.getString(KEY_SECTION, "A") ?: "A"
        set(value) = prefs.edit().putString(KEY_SECTION, value.trim().uppercase()).apply()

    var electiveGroups: Set<String>
        get() = prefs.getStringSet(KEY_ELECTIVES, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_ELECTIVES, value).apply()

    var courseCodes: Set<String>
        get() = prefs.getStringSet(KEY_COURSE_CODES, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_COURSE_CODES, value).apply()

    var remindMinutes: Int
        get() = prefs.getInt(KEY_REMIND_MINUTES, 30)
        set(value) = prefs.edit().putInt(KEY_REMIND_MINUTES, value).apply()

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, value).apply()
}
