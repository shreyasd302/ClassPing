package com.classping.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class TimetableRepository(private val context: Context) {

    private val prefs = PreferencesManager(context)
    private var cachedClasses: List<ClassItem>? = null
    private val customFile = File(context.filesDir, "custom_classes.json")

    fun hasCustomTimetable(): Boolean = customFile.exists()
    fun hasTimetable(): Boolean = customFile.exists()

    fun resetToDefault(): Boolean = clearTimetable()

    fun clearTimetable(): Boolean {
        cachedClasses = emptyList()
        return if (customFile.exists()) customFile.delete() else true
    }

    fun loadAllClasses(forceReload: Boolean = false): List<ClassItem> {
        if (!forceReload && cachedClasses != null) {
            return cachedClasses!!
        }

        if (!customFile.exists()) {
            cachedClasses = emptyList()
            return emptyList()
        }

        val items = mutableListOf<ClassItem>()
        try {
            val jsonString = customFile.readText()
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                items.add(
                    ClassItem(
                        date = obj.optString("date", "").trim(),
                        start = obj.optString("start", "").trim(),
                        end = obj.optString("end", "").trim(),
                        courseCode = obj.optString("course_code", "").trim().uppercase(),
                        group = obj.optString("group", "").trim().uppercase(),
                        room = obj.optString("room", "").trim(),
                        block = obj.optString("block", "").trim(),
                        reviewRequired = obj.optString("review_required", "NO").trim().uppercase()
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        cachedClasses = items
        return items
    }

    fun saveCustomClasses(items: List<ClassItem>) {
        val jsonArray = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("date", item.date)
                put("start", item.start)
                put("end", item.end)
                put("course_code", item.courseCode)
                put("group", item.group)
                put("room", item.room)
                put("block", item.block)
                put("review_required", item.reviewRequired)
            }
            jsonArray.put(obj)
        }
        customFile.writeText(jsonArray.toString(2))
        cachedClasses = items
    }

    /**
     * Parses standard CSV (date, start, end, course_code, group, room, block, review_required).
     */
    fun parseAndSaveCsv(inputStream: InputStream): List<ClassItem> {
        val reader = BufferedReader(InputStreamReader(inputStream))
        val headerLine = reader.readLine() ?: throw IllegalArgumentException("CSV file is empty")
        val headers = headerLine.split(",").map { it.trim().lowercase().replace("\"", "") }

        val dateIdx = headers.indexOfFirst { it.contains("date") }
        val startIdx = headers.indexOfFirst { it.contains("start") }
        val endIdx = headers.indexOfFirst { it.contains("end") }
        val courseIdx = headers.indexOfFirst { it.contains("course") || it.contains("subject") || it.contains("code") }
        val groupIdx = headers.indexOfFirst { it == "group" || it == "section" || it.contains("group") }
        val roomIdx = headers.indexOfFirst { it.contains("room") || it.contains("venue") || it.contains("hall") || it.contains("class") }
        val blockIdx = headers.indexOfFirst { it.contains("block") }
        val reviewIdx = headers.indexOfFirst { it.contains("review") }

        if (dateIdx == -1 || startIdx == -1 || courseIdx == -1) {
            throw IllegalArgumentException("CSV must have date, start time, and course columns")
        }

        val parsed = mutableListOf<ClassItem>()
        var line: String?
        while (reader.readLine().also { line = it } != null) {
            val row = parseCsvLine(line!!)
            if (row.size <= maxOf(dateIdx, startIdx, courseIdx)) continue

            val date = row.getOrNull(dateIdx)?.trim() ?: ""
            val start = row.getOrNull(startIdx)?.trim() ?: ""
            val end = if (endIdx != -1) row.getOrNull(endIdx)?.trim() ?: "" else ""
            val course = row.getOrNull(courseIdx)?.trim()?.uppercase() ?: ""
            val group = if (groupIdx != -1) row.getOrNull(groupIdx)?.trim()?.uppercase() ?: "" else ""
            val room = if (roomIdx != -1) row.getOrNull(roomIdx)?.trim() ?: "" else ""
            val block = if (blockIdx != -1) row.getOrNull(blockIdx)?.trim() ?: "" else ""
            val review = if (reviewIdx != -1) row.getOrNull(reviewIdx)?.trim()?.uppercase() ?: "NO" else "NO"

            if (date.isNotBlank() && course.isNotBlank()) {
                parsed.add(
                    ClassItem(
                        date = date,
                        start = start,
                        end = end,
                        courseCode = course,
                        group = group,
                        room = room,
                        block = block,
                        reviewRequired = review
                    )
                )
            }
        }

        if (parsed.isEmpty()) {
            throw IllegalArgumentException("No valid class entries found in CSV")
        }

        saveCustomClasses(parsed)
        return parsed
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = java.lang.StringBuilder()
        var inQuotes = false
        for (c in line) {
            if (c == '\"') {
                inQuotes = !inQuotes
            } else if (c == ',' && !inQuotes) {
                result.add(sb.toString().trim())
                sb.setLength(0)
            } else {
                sb.append(c)
            }
        }
        result.add(sb.toString().trim())
        return result
    }

    fun parseAndSaveJson(jsonString: String): List<ClassItem> {
        val jsonArray = JSONArray(jsonString)
        val items = mutableListOf<ClassItem>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            items.add(
                ClassItem(
                    date = obj.optString("date", "").trim(),
                    start = obj.optString("start", "").trim(),
                    end = obj.optString("end", "").trim(),
                    courseCode = obj.optString("course_code", "").trim().uppercase(),
                    group = obj.optString("group", "").trim().uppercase(),
                    room = obj.optString("room", "").trim(),
                    block = obj.optString("block", "").trim(),
                    reviewRequired = obj.optString("review_required", "NO").trim().uppercase()
                )
            )
        }
        if (items.isEmpty()) throw IllegalArgumentException("JSON contains no class items")
        saveCustomClasses(items)
        return items
    }

    fun getAvailableElectives(): List<String> {
        val all = loadAllClasses()
        val electives = mutableSetOf<String>()
        val coreSections = setOf("A", "B", "C", "D")
        for (item in all) {
            if (item.group.isNotBlank() && item.group !in coreSections) {
                electives.add("${item.courseCode}:${item.group}")
            } else if (item.group.isBlank() && item.courseCode.isNotBlank()) {
                electives.add(item.courseCode)
            }
        }
        return electives.sorted()
    }

    fun isUserEnrolled(item: ClassItem): Boolean {
        if (item.reviewRequired == "YES") return false
        if (item.room.isBlank()) return false

        val studentSection = prefs.section.uppercase()
        val enrolledElectives = prefs.electiveGroups
        val enrolledCourses = prefs.courseCodes

        val coreSections = setOf("A", "B", "C", "D")
        return when {
            item.group in coreSections -> item.group == studentSection
            item.group.isNotBlank() -> "${item.courseCode}:${item.group}" in enrolledElectives
            else -> item.courseCode in enrolledCourses
        }
    }

    fun getEnrolledClasses(): List<ClassItem> {
        return loadAllClasses().filter { isUserEnrolled(it) }
    }

    fun getTodayClasses(targetDateIso: String? = null): List<ClassItem> {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        val date = targetDateIso ?: dateFormat.format(Date())
        return getEnrolledClasses()
            .filter { it.date == date }
            .sortedWith(compareBy({ it.start }, { it.courseCode }))
    }

    fun getClassStartEpochMillis(item: ClassItem): Long? {
        return try {
            val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            dateTimeFormat.parse("${item.date} ${item.start}")?.time
        } catch (e: Exception) {
            null
        }
    }
}
