package com.classping.app.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

object XlsxParser {

    private val TIME_PATTERN = Pattern.compile("(\\d{1,2}[:.]\\d{2})\\s*[-–]\\s*(\\d{1,2}[:.]\\d{2})")
    private val COURSE_PATTERN = Pattern.compile("^([A-Z]{3,5})(?:_([A-Z]))?$")
    private val DATE_PATTERN = Pattern.compile("^(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday),?\\s+([A-Za-z]{3})\\s+(\\d{1,2})$", Pattern.CASE_INSENSITIVE)

    fun parse(inputStream: InputStream): List<ClassItem> {
        val sharedStrings = mutableListOf<String>()
        val sheetRows = mutableListOf<List<String>>()

        // Step 1: Read sharedStrings.xml and sheet1.xml from ZIP
        val zip = ZipInputStream(inputStream)
        var entry: ZipEntry? = zip.nextEntry
        val sheetXmlBytes = mutableMapOf<String, ByteArray>()

        while (entry != null) {
            val name = entry.name
            if (name == "xl/sharedStrings.xml") {
                sharedStrings.addAll(parseSharedStrings(zip))
            } else if (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
                sheetXmlBytes[name] = zip.readBytes()
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }

        // Process sheets
        val allItems = mutableListOf<ClassItem>()
        for ((_, bytes) in sheetXmlBytes) {
            val rows = parseSheetRows(bytes.inputStream(), sharedStrings)
            if (rows.isNotEmpty()) {
                allItems.addAll(extractClassesFromRows(rows))
            }
        }

        return allItems
    }

    private fun parseSharedStrings(stream: InputStream): List<String> {
        val strings = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")

        var eventType = parser.eventType
        val currentText = StringBuilder()
        var insideT = false

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "t") {
                        insideT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideT) {
                        currentText.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "t") {
                        insideT = false
                    } else if (parser.name == "si") {
                        strings.add(currentText.toString().trim())
                        currentText.setLength(0)
                    }
                }
            }
            eventType = parser.next()
        }
        return strings
    }

    private fun parseSheetRows(stream: InputStream, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")

        var eventType = parser.eventType
        var currentRow = mutableMapOf<Int, String>()
        var currentCellRef = ""
        var currentCellType = ""
        var currentValue = StringBuilder()
        var insideV = false
        var insideT = false

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> currentRow = mutableMapOf()
                        "c" -> {
                            currentCellRef = parser.getAttributeValue(null, "r") ?: ""
                            currentCellType = parser.getAttributeValue(null, "t") ?: ""
                            currentValue.setLength(0)
                        }
                        "v" -> insideV = true
                        "t" -> insideT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideV || insideT) {
                        currentValue.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v" -> insideV = false
                        "t" -> insideT = false
                        "c" -> {
                            val colIdx = colRefToIndex(currentCellRef)
                            val raw = currentValue.toString().trim()
                            val text = if (currentCellType == "s") {
                                val idx = raw.toIntOrNull()
                                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else raw
                            } else {
                                raw
                            }
                            if (colIdx >= 0) {
                                currentRow[colIdx] = text
                            }
                        }
                        "row" -> {
                            if (currentRow.isNotEmpty()) {
                                val maxCol = (currentRow.keys.maxOrNull() ?: 0)
                                val rowList = ArrayList<String>(maxCol + 1)
                                for (c in 0..maxCol) {
                                    rowList.add(currentRow[c] ?: "")
                                }
                                rows.add(rowList)
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return rows
    }

    private fun colRefToIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else {
                break
            }
        }
        return col - 1
    }

    private fun extractClassesFromRows(rows: List<List<String>>): List<ClassItem> {
        // First check: Is it a standard tabular format (header row with Date, Start, Course, Room)?
        val tabularItems = tryExtractTabular(rows)
        if (tabularItems.isNotEmpty()) {
            return tabularItems
        }

        // Second: College matrix/grid format (similar to parser.py)
        return tryExtractGrid(rows)
    }

    private fun tryExtractTabular(rows: List<List<String>>): List<ClassItem> {
        val result = mutableListOf<ClassItem>()
        if (rows.isEmpty()) return result

        // Find header row
        var headerRowIdx = -1
        var dateIdx = -1
        var startIdx = -1
        var endIdx = -1
        var courseIdx = -1
        var groupIdx = -1
        var roomIdx = -1
        var blockIdx = -1

        for (i in 0 until minOf(rows.size, 10)) {
            val row = rows[i].map { it.lowercase().trim() }
            val d = row.indexOfFirst { it.contains("date") }
            val s = row.indexOfFirst { it.contains("start") || it.contains("time") }
            val c = row.indexOfFirst { it.contains("course") || it.contains("subject") || it.contains("code") }
            val r = row.indexOfFirst { it.contains("room") || it.contains("venue") || it.contains("hall") || it.contains("class") }

            if (d != -1 && (s != -1 || c != -1)) {
                headerRowIdx = i
                dateIdx = d
                startIdx = s
                endIdx = row.indexOfFirst { it.contains("end") }
                courseIdx = c
                groupIdx = row.indexOfFirst { it == "group" || it == "section" || it.contains("group") }
                roomIdx = r
                blockIdx = row.indexOfFirst { it.contains("block") }
                break
            }
        }

        if (headerRowIdx != -1 && dateIdx != -1 && courseIdx != -1) {
            for (i in (headerRowIdx + 1) until rows.size) {
                val row = rows[i]
                if (row.size <= maxOf(dateIdx, courseIdx)) continue
                val date = row.getOrNull(dateIdx)?.trim() ?: ""
                val course = row.getOrNull(courseIdx)?.trim()?.uppercase() ?: ""
                val start = if (startIdx != -1) row.getOrNull(startIdx)?.trim() ?: "" else ""
                val end = if (endIdx != -1) row.getOrNull(endIdx)?.trim() ?: "" else ""
                val group = if (groupIdx != -1) row.getOrNull(groupIdx)?.trim()?.uppercase() ?: "" else ""
                val room = if (roomIdx != -1) row.getOrNull(roomIdx)?.trim() ?: "" else ""
                val block = if (blockIdx != -1) row.getOrNull(blockIdx)?.trim() ?: "" else ""

                if (date.isNotBlank() && course.isNotBlank()) {
                    result.add(
                        ClassItem(
                            date = date,
                            start = start,
                            end = end,
                            courseCode = course,
                            group = group,
                            room = room,
                            block = block,
                            reviewRequired = "NO"
                        )
                    )
                }
            }
        }
        return result
    }

    private fun tryExtractGrid(rows: List<List<String>>): List<ClassItem> {
        val result = mutableListOf<ClassItem>()
        var block = ""
        var rooms = mutableMapOf<Int, String>()
        var dayRanges = mutableListOf<Triple<Int, Int, String>>() // (startCol, endCol, dateStr)

        for (row in rows) {
            if (row.isEmpty()) continue
            val c0 = row.getOrNull(0)?.trim() ?: ""

            // Look for date headers in this row
            val datesInRow = mutableListOf<Pair<Int, String>>()
            for (j in row.indices) {
                val cell = row[j].trim()
                val m = DATE_PATTERN.matcher(cell)
                if (m.find()) {
                    datesInRow.add(Pair(j, cell))
                }
            }

            if (datesInRow.isNotEmpty()) {
                if (c0.contains("Block") || c0.contains("Exam")) block = c0
                dayRanges = mutableListOf()
                rooms = mutableMapOf()

                for (k in datesInRow.indices) {
                    val col = datesInRow[k].first
                    val rawDate = datesInRow[k].second
                    val nextCol = if (k + 1 < datesInRow.size) datesInRow[k + 1].first else row.size
                    val isoDate = convertToIsoDate(rawDate)
                    dayRanges.add(Triple(col, nextCol, isoDate))
                }
                continue
            }

            if (c0.startsWith("Block") && dayRanges.isEmpty()) {
                block = c0
            }

            // Room row (F01, F02, S01, etc.)
            if (c0.isBlank() && dayRanges.isNotEmpty()) {
                for (j in row.indices) {
                    val v = row[j].trim().uppercase()
                    if (v.matches(Regex("[FSO]0\\d"))) {
                        rooms[j] = v
                    }
                }
                continue
            }

            // Time row (08:00 - 11:00)
            val tm = TIME_PATTERN.matcher(c0)
            if (!tm.find()) continue
            val start = tm.group(1)?.replace('.', ':') ?: ""
            val end = tm.group(2)?.replace('.', ':') ?: ""

            for ((startCol, endCol, day) in dayRanges) {
                if (day.isBlank()) continue
                for (j in maxOf(startCol, 1) until minOf(endCol, row.size)) {
                    val cellVal = row[j].trim()
                    val cm = COURSE_PATTERN.matcher(cellVal)
                    if (cm.matches()) {
                        val course = cm.group(1) ?: continue
                        if (course in listOf("EXAM", "HOLI", "F01", "F02", "S01", "S02", "S03", "S04")) continue
                        val group = cm.group(2) ?: ""
                        val room = rooms[j] ?: ""

                        result.add(
                            ClassItem(
                                date = day,
                                start = start.padStart(5, '0'),
                                end = end.padStart(5, '0'),
                                courseCode = course,
                                group = group,
                                room = room,
                                block = block,
                                reviewRequired = if (room.isBlank()) "YES" else "NO"
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    private fun convertToIsoDate(raw: String): String {
        return try {
            val parts = raw.replace(",", "").split(" ").filter { it.isNotBlank() }
            if (parts.size >= 3) {
                val monStr = parts[1]
                val dayStr = parts[2].padStart(2, '0')
                val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
                val monIdx = months.indexOf(monStr.lowercase().take(3)) + 1
                val monFormatted = monIdx.toString().padStart(2, '0')
                "2026-$monFormatted-$dayStr"
            } else {
                raw
            }
        } catch (e: Exception) {
            raw
        }
    }
}
