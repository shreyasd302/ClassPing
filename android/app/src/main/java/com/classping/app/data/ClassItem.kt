package com.classping.app.data

data class ClassItem(
    val date: String,             // e.g. "2026-11-23"
    val start: String,            // e.g. "08:00"
    val end: String,              // e.g. "11:00"
    val courseCode: String,       // e.g. "NEGA"
    val group: String = "",       // e.g. "A" or "X"
    val room: String = "",        // e.g. "F01"
    val block: String = "",       // e.g. "Block 10 Week 1"
    val reviewRequired: String = "NO"
) {
    val isCoreSection: Boolean
        get() = group in listOf("A", "B", "C", "D")

    val displayName: String
        get() = if (group.isNotBlank()) "$courseCode ($group)" else courseCode

    val electiveKey: String
        get() = if (group.isNotBlank()) "$courseCode:$group" else courseCode
}
