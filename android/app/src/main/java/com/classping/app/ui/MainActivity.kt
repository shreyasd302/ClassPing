package com.classping.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.classping.app.R
import com.classping.app.data.ClassItem
import com.classping.app.data.PreferencesManager
import com.classping.app.data.TimetableRepository
import com.classping.app.data.TimetableUploader
import com.classping.app.notifications.AlarmScheduler
import com.classping.app.notifications.NotificationHelper
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PreferencesManager
    private lateinit var repository: TimetableRepository
    private lateinit var adapter: ClassAdapter

    private lateinit var tvTimetableSource: TextView
    private lateinit var btnServerSettings: TextView
    private lateinit var btnUploadTimetable: Button
    private lateinit var btnResetTimetable: Button
    private lateinit var progressBarUpload: ProgressBar

    private lateinit var spinnerSection: Spinner
    private lateinit var spinnerLeadTime: Spinner
    private lateinit var btnElectives: Button
    private lateinit var switchNotifications: MaterialSwitch
    private lateinit var btnTestNotification: Button
    private lateinit var tvScheduleHeader: TextView
    private lateinit var tvClassCount: TextView
    private lateinit var tvEmptyState: TextView
    private lateinit var rvClasses: RecyclerView

    private val sections = listOf("A", "B", "C", "D")
    private val leadTimes = listOf(15, 30, 45, 60)

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                Toast.makeText(this, "Class reminder notifications enabled!", Toast.LENGTH_SHORT).show()
                AlarmScheduler.rescheduleAll(this)
            } else {
                Toast.makeText(this, "Notification permission is required for classroom alerts", Toast.LENGTH_LONG).show()
            }
        }

    private val filePickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                handlePickedFile(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PreferencesManager(this)
        repository = TimetableRepository(this)

        NotificationHelper.createNotificationChannel(this)
        checkNotificationPermission()

        initViews()
        setupListeners()
        refreshAll()
    }

    private fun initViews() {
        tvTimetableSource = findViewById(R.id.tvTimetableSource)
        btnServerSettings = findViewById(R.id.btnServerSettings)
        btnUploadTimetable = findViewById(R.id.btnUploadTimetable)
        btnResetTimetable = findViewById(R.id.btnResetTimetable)
        progressBarUpload = findViewById(R.id.progressBarUpload)

        spinnerSection = findViewById(R.id.spinnerSection)
        spinnerLeadTime = findViewById(R.id.spinnerLeadTime)
        btnElectives = findViewById(R.id.btnElectives)
        switchNotifications = findViewById(R.id.switchNotifications)
        btnTestNotification = findViewById(R.id.btnTestNotification)
        tvScheduleHeader = findViewById(R.id.tvScheduleHeader)
        tvClassCount = findViewById(R.id.tvClassCount)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        rvClasses = findViewById(R.id.rvClasses)

        // Setup Section Spinner
        val sectionAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            sections.map { "Section $it" }
        )
        spinnerSection.adapter = sectionAdapter
        val currentSectionIndex = sections.indexOf(prefs.section).takeIf { it >= 0 } ?: 0
        spinnerSection.setSelection(currentSectionIndex)

        // Setup Lead Time Spinner
        val leadAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            leadTimes.map { "$it minutes" }
        )
        spinnerLeadTime.adapter = leadAdapter
        val currentLeadIndex = leadTimes.indexOf(prefs.remindMinutes).takeIf { it >= 0 } ?: 1
        spinnerLeadTime.setSelection(currentLeadIndex)

        // Setup Notifications Switch
        switchNotifications.isChecked = prefs.notificationsEnabled

        // Setup RecyclerView
        adapter = ClassAdapter()
        rvClasses.layoutManager = LinearLayoutManager(this)
        rvClasses.adapter = adapter
    }

    private fun setupListeners() {
        btnUploadTimetable.setOnClickListener {
            // Pick PDF, Excel, CSV, or JSON file
            val mimeTypes = arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel",
                "text/csv",
                "text/comma-separated-values",
                "application/json",
                "*/*"
            )
            filePickerLauncher.launch(mimeTypes)
        }

        btnResetTimetable.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear Timetable?")
                .setMessage("This will remove your uploaded timetable and cancel all active class alarms.")
                .setPositiveButton("Clear") { _, _ ->
                    repository.clearTimetable()
                    refreshAll()
                    Toast.makeText(this, "Timetable cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        btnServerSettings.setOnClickListener {
            showServerSettingsDialog()
        }

        spinnerSection.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = sections[position]
                if (prefs.section != selected) {
                    prefs.section = selected
                    loadSchedule()
                    AlarmScheduler.rescheduleAll(this@MainActivity)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spinnerLeadTime.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = leadTimes[position]
                if (prefs.remindMinutes != selected) {
                    prefs.remindMinutes = selected
                    AlarmScheduler.rescheduleAll(this@MainActivity)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        switchNotifications.setOnCheckedChangeListener { _, isChecked ->
            prefs.notificationsEnabled = isChecked
            if (isChecked) {
                AlarmScheduler.rescheduleAll(this)
                Toast.makeText(this, "Reminders active", Toast.LENGTH_SHORT).show()
            } else {
                AlarmScheduler.cancelAll(this)
                Toast.makeText(this, "Reminders paused", Toast.LENGTH_SHORT).show()
            }
        }

        btnElectives.setOnClickListener {
            showElectivesDialog()
        }

        btnTestNotification.setOnClickListener {
            NotificationHelper.sendTestNotification(this, room = "F01", course = "NEGA")
            Toast.makeText(this, "Test notification sent! Check your notification bar.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handlePickedFile(uri: Uri) {
        val fileName = getFileName(uri)
        val lowerName = fileName.lowercase()

        progressBarUpload.visibility = View.VISIBLE
        btnUploadTimetable.isEnabled = false

        Thread {
            try {
                if (lowerName.endsWith(".csv")) {
                    val stream: InputStream = contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("Cannot open CSV file")
                    val items = repository.parseAndSaveCsv(stream)
                    runOnUiThread {
                        onTimetableLoadedSuccess(items, "Imported ${items.size} classes from $fileName (100% Offline)")
                    }
                } else if (lowerName.endsWith(".json")) {
                    val stream = contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("Cannot open JSON file")
                    val jsonText = stream.bufferedReader().use { it.readText() }
                    val items = repository.parseAndSaveJson(jsonText)
                    runOnUiThread {
                        onTimetableLoadedSuccess(items, "Imported ${items.size} classes from $fileName (100% Offline)")
                    }
                } else if (lowerName.endsWith(".xlsx") || lowerName.endsWith(".xlsm")) {
                    // Try parsing Excel completely on-device offline first
                    var offlineItems: List<ClassItem> = emptyList()
                    try {
                        val stream = contentResolver.openInputStream(uri)
                        if (stream != null) {
                            offlineItems = com.classping.app.data.XlsxParser.parse(stream)
                        }
                    } catch (ex: Exception) {
                        offlineItems = emptyList()
                    }

                    if (offlineItems.isNotEmpty()) {
                        repository.saveCustomClasses(offlineItems)
                        runOnUiThread {
                            onTimetableLoadedSuccess(offlineItems, "Parsed & loaded ${offlineItems.size} classes from $fileName directly on device (100% Offline)")
                        }
                    } else {
                        // Fallback to server parser if on-device parser couldn't read layout
                        val items = TimetableUploader.uploadAndParse(
                            context = this,
                            fileUri = uri,
                            fileName = fileName,
                            serverBaseUrl = prefs.serverUrl
                        )
                        repository.saveCustomClasses(items)
                        runOnUiThread {
                            onTimetableLoadedSuccess(items, "Parsed & loaded ${items.size} classes from $fileName via server")
                        }
                    }
                } else {
                    // PDF (.pdf) -> parse via ClassPing server endpoint
                    val items = TimetableUploader.uploadAndParse(
                        context = this,
                        fileUri = uri,
                        fileName = fileName,
                        serverBaseUrl = prefs.serverUrl
                    )
                    repository.saveCustomClasses(items)
                    runOnUiThread {
                        onTimetableLoadedSuccess(items, "Parsed & loaded ${items.size} classes from $fileName")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressBarUpload.visibility = View.GONE
                    btnUploadTimetable.isEnabled = true
                    showUploadErrorDialog(fileName, e.message ?: e.toString())
                }
            }
        }.start()
    }

    private fun onTimetableLoadedSuccess(items: List<ClassItem>, message: String) {
        progressBarUpload.visibility = View.GONE
        btnUploadTimetable.isEnabled = true
        refreshAll()
        AlertDialog.Builder(this)
            .setTitle("Timetable Loaded ✅")
            .setMessage("$message\n\nAlarms have been scheduled with classroom numbers for your section.")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showUploadErrorDialog(fileName: String, error: String) {
        AlertDialog.Builder(this)
            .setTitle("Failed to Import Timetable")
            .setMessage("Could not parse '$fileName'.\n\nDetails: $error\n\nTip: For PDF or Excel files, make sure the ClassPing backend server is running and accessible in Server Settings (current: ${prefs.serverUrl}), or upload a CSV directly.")
            .setPositiveButton("OK", null)
            .setNeutralButton("Server Settings") { _, _ -> showServerSettingsDialog() }
            .show()
    }

    private fun showServerSettingsDialog() {
        val input = EditText(this).apply {
            setText(prefs.serverUrl)
            hint = "http://192.168.1.100:8000"
            setPadding(40, 30, 40, 30)
        }

        AlertDialog.Builder(this)
            .setTitle("Backend Parser URL")
            .setMessage("Enter the URL of the ClassPing backend server for parsing PDF and Excel sheets:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newUrl = input.text.toString().trim()
                if (newUrl.isNotBlank()) {
                    prefs.serverUrl = newUrl
                    Toast.makeText(this, "Saved server URL: $newUrl", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun getFileName(uri: Uri): String {
        var name = "timetable_file"
        val cursor: Cursor? = contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    name = it.getString(index)
                }
            }
        }
        return name
    }

    private fun refreshAll() {
        val hasTimetable = repository.hasTimetable()
        val allClasses = repository.loadAllClasses(forceReload = true)

        if (hasTimetable && allClasses.isNotEmpty()) {
            tvTimetableSource.text = "📅 Timetable Loaded (${allClasses.size} classes)"
            btnResetTimetable.text = "Clear"
            btnResetTimetable.visibility = View.VISIBLE
        } else {
            tvTimetableSource.text = "📅 No timetable loaded yet"
            btnResetTimetable.visibility = View.GONE
        }

        updateElectivesButtonLabel()
        loadSchedule()
        if (hasTimetable && allClasses.isNotEmpty()) {
            AlarmScheduler.rescheduleAll(this)
        } else {
            AlarmScheduler.cancelAll(this)
        }
    }

    private fun updateElectivesButtonLabel() {
        val count = prefs.electiveGroups.size
        btnElectives.text = if (count > 0) "Electives ($count selected)" else "Choose Electives (None)"
    }

    private fun showElectivesDialog() {
        val available = repository.getAvailableElectives()
        if (available.isEmpty()) {
            Toast.makeText(this, "No electives found. Upload a timetable first!", Toast.LENGTH_SHORT).show()
            return
        }

        val checkedItems = BooleanArray(available.size) { index ->
            available[index] in prefs.electiveGroups
        }

        AlertDialog.Builder(this)
            .setTitle("Select Your Electives")
            .setMultiChoiceItems(available.toTypedArray(), checkedItems) { _, which, isChecked ->
                checkedItems[which] = isChecked
            }
            .setPositiveButton("Save") { _, _ ->
                val selected = mutableSetOf<String>()
                for (i in checkedItems.indices) {
                    if (checkedItems[i]) selected.add(available[i])
                }
                prefs.electiveGroups = selected
                updateElectivesButtonLabel()
                loadSchedule()
                AlarmScheduler.rescheduleAll(this)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadSchedule() {
        val allClasses = repository.loadAllClasses()
        if (allClasses.isEmpty()) {
            tvScheduleHeader.text = "Classes Schedule"
            tvClassCount.text = "0 classes"
            tvEmptyState.text = "📂 Welcome to ClassPing!\n\nNo timetable loaded yet.\nTap 'Upload Timetable' above to import your schedule (PDF, Excel, or CSV) and activate automated classroom reminders."
            tvEmptyState.visibility = View.VISIBLE
            rvClasses.visibility = View.GONE
            return
        }

        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }
        val todayStr = dateFormat.format(Date())
        var classes = repository.getTodayClasses(todayStr)

        if (classes.isEmpty()) {
            val enrolled = repository.getEnrolledClasses()
            val nextUpcoming = enrolled
                .filter { it.date >= todayStr }
                .minByOrNull { it.date }

            if (nextUpcoming != null) {
                classes = repository.getTodayClasses(nextUpcoming.date)
                tvScheduleHeader.text = "Upcoming: ${nextUpcoming.date}"
            } else if (enrolled.isNotEmpty()) {
                val firstAvailable = enrolled.first()
                classes = repository.getTodayClasses(firstAvailable.date)
                tvScheduleHeader.text = "Sample Date: ${firstAvailable.date}"
            } else {
                tvScheduleHeader.text = "Today's Schedule"
            }
        } else {
            tvScheduleHeader.text = "Today's Schedule ($todayStr)"
        }

        adapter.updateList(classes)
        tvClassCount.text = "${classes.size} class(es)"

        if (classes.isEmpty()) {
            tvEmptyState.text = "No classes scheduled for today.\nSelect your section above to view your timetable!"
            tvEmptyState.visibility = View.VISIBLE
            rvClasses.visibility = View.GONE
        } else {
            tvEmptyState.visibility = View.GONE
            rvClasses.visibility = View.VISIBLE
        }
    }

            if (nextUpcoming != null) {
                classes = repository.getTodayClasses(nextUpcoming.date)
                tvScheduleHeader.text = "Upcoming: ${nextUpcoming.date}"
            } else if (enrolled.isNotEmpty()) {
                val firstAvailable = enrolled.first()
                classes = repository.getTodayClasses(firstAvailable.date)
                tvScheduleHeader.text = "Sample Date: ${firstAvailable.date}"
            } else {
                tvScheduleHeader.text = "Today's Schedule"
            }
        } else {
            tvScheduleHeader.text = "Today's Schedule ($todayStr)"
        }

        adapter.updateList(classes)
        tvClassCount.text = "${classes.size} class(es)"

        if (classes.isEmpty()) {
            tvEmptyState.visibility = View.VISIBLE
            rvClasses.visibility = View.GONE
        } else {
            tvEmptyState.visibility = View.GONE
            rvClasses.visibility = View.VISIBLE
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
