package com.classping.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object TimetableUploader {

    /**
     * Uploads an Excel (.xlsx) or PDF (.pdf) file to the ClassPing parser server.
     */
    fun uploadAndParse(
        context: Context,
        fileUri: Uri,
        fileName: String,
        serverBaseUrl: String
    ): List<ClassItem> {
        val boundary = "==ClassPingFormBoundary" + UUID.randomUUID().toString().replace("-", "")
        val lineEnd = "\r\n"
        val twoHyphens = "--"

        val endpoint = serverBaseUrl.trimEnd('/') + "/api/upload-timetable"
        val url = URL(endpoint)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.doInput = true
        conn.doOutput = true
        conn.useCaches = false
        conn.requestMethod = "POST"
        conn.setRequestProperty("Connection", "Keep-Alive")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

        val outputStream = DataOutputStream(conn.outputStream)

        // Write file header
        outputStream.writeBytes(twoHyphens + boundary + lineEnd)
        outputStream.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"$lineEnd")
        outputStream.writeBytes("Content-Type: application/octet-stream$lineEnd")
        outputStream.writeBytes(lineEnd)

        // Write file bytes from content resolver
        val inputStream: InputStream = context.contentResolver.openInputStream(fileUri)
            ?: throw IllegalArgumentException("Could not open file $fileName")

        val buffer = ByteArray(4096)
        var bytesRead: Int
        inputStream.use { stream ->
            while (stream.read(buffer).also { bytesRead = it } != -1) {
                outputStream.write(buffer, 0, bytesRead)
            }
        }

        outputStream.writeBytes(lineEnd)
        outputStream.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd)
        outputStream.flush()
        outputStream.close()

        val responseCode = conn.responseCode
        val responseStream = if (responseCode in 200..299) {
            conn.inputStream
        } else {
            conn.errorStream ?: conn.inputStream
        }

        val responseText = BufferedReader(InputStreamReader(responseStream)).use { it.readText() }

        if (responseCode !in 200..299) {
            val errorMsg = try {
                JSONObject(responseText).optString("detail", responseText)
            } catch (e: Exception) {
                responseText
            }
            throw RuntimeException("Server error ($responseCode): $errorMsg")
        }

        val json = JSONObject(responseText)
        val classesArray = json.getJSONArray("classes")
        val items = mutableListOf<ClassItem>()

        for (i in 0 until classesArray.length()) {
            val obj = classesArray.getJSONObject(i)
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

        return items
    }
}
