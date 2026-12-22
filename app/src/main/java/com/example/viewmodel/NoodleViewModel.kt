package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.database.*
import com.example.repository.NoodleRepository
import com.example.utils.NotificationHelper
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class ThemeMode {
    LIGHT, DARK, SYSTEM
}

data class NoodleTask(
    val id: String, // "standalone_${task.id}" or "embedded_${note.id}_${lineIndex}"
    val title: String,
    val isCompleted: Boolean,
    val priority: String, // "low", "medium", "high"
    val dueDate: String?,
    val recurrence: String, // "none", "daily", "weekly", "monthly"
    val noteId: Int? = null,
    val noteTitle: String? = null,
    val embeddedLineIndex: Int = -1,
    val isEmbedded: Boolean = false
)

class NoodleViewModel(
    application: Application,
    private val repository: NoodleRepository
) : AndroidViewModel(application) {

    private val sharedPrefs = application.getSharedPreferences("noodle_settings", Context.MODE_PRIVATE)

    // Theme Management
    private val _themeMode = MutableStateFlow(
        ThemeMode.valueOf(sharedPrefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        sharedPrefs.edit().putString("theme_mode", mode.name).apply()
    }

    // Active Database Streams
    val folders: StateFlow<List<Folder>> = repository.folders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeNotes: StateFlow<List<Note>> = repository.activeNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val standaloneTasks: StateFlow<List<Task>> = repository.tasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Selected folder filter for Notes screen (null means All)
    private val _selectedFolderId = MutableStateFlow<Int?>(null)
    val selectedFolderId = _selectedFolderId.asStateFlow()

    fun selectFolder(folderId: Int?) {
        _selectedFolderId.value = folderId
    }

    // Combined/Aggregated Tasks (Standalone + Embedded)
    val aggregatedTasks: StateFlow<List<NoodleTask>> = combine(
        standaloneTasks,
        activeNotes
    ) { tasksList, notesList ->
        val list = mutableListOf<NoodleTask>()
        
        // 1. Add standalone tasks
        tasksList.forEach { task ->
            list.add(
                NoodleTask(
                    id = "standalone_${task.id}",
                    title = task.title,
                    isCompleted = task.isCompleted,
                    priority = task.priority,
                    dueDate = task.dueDate,
                    recurrence = task.recurrence,
                    noteId = task.noteId,
                    isEmbedded = false
                )
            )
        }

        // 2. Add embedded checklist tasks parsed from notes content
        notesList.forEach { note ->
            val lines = note.content.split("\n")
            lines.forEachIndexed { index, line ->
                val trimmed = line.trim()
                val isChecklist = trimmed.startsWith("- [ ]") || trimmed.startsWith("- [x]") ||
                        trimmed.startsWith("* [ ]") || trimmed.startsWith("* [x]") ||
                        trimmed.startsWith("[ ]") || trimmed.startsWith("[x]")
                
                if (isChecklist) {
                    val isCompleted = trimmed.contains("[x]")
                    // Clean the visual checklist marker to get the raw task title
                    var taskTitle = trimmed
                        .replace("- [ ]", "")
                        .replace("- [x]", "")
                        .replace("* [ ]", "")
                        .replace("* [x]", "")
                        .replace("[ ]", "")
                        .replace("[x]", "")
                        .trim()

                    // Extract embedded tags if present
                    var priority = "medium"
                    if (taskTitle.contains("@high", ignoreCase = true)) {
                        priority = "high"
                        taskTitle = taskTitle.replace("@high", "", ignoreCase = true).trim()
                    } else if (taskTitle.contains("@low", ignoreCase = true)) {
                        priority = "low"
                        taskTitle = taskTitle.replace("@low", "", ignoreCase = true).trim()
                    }

                    var dueDate: String? = null
                    val dueRegex = "@due\\(([^)]+)\\)".toRegex()
                    val matchResult = dueRegex.find(taskTitle)
                    if (matchResult != null) {
                        dueDate = matchResult.groupValues[1]
                        taskTitle = taskTitle.replace(matchResult.value, "").trim()
                    }

                    list.add(
                        NoodleTask(
                            id = "embedded_${note.id}_$index",
                            title = taskTitle,
                            isCompleted = isCompleted,
                            priority = priority,
                            dueDate = dueDate,
                            recurrence = "none",
                            noteId = note.id,
                            noteTitle = note.title,
                            embeddedLineIndex = index,
                            isEmbedded = true
                        )
                    )
                }
            }
        }
        list
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Search query for general filtering
    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    // Filtered Notes and Tasks based on Search Query
    val filteredNotes: StateFlow<List<Note>> = combine(
        activeNotes,
        _searchQuery,
        _selectedFolderId
    ) { notes, query, folderId ->
        notes.filter { note ->
            val matchesFolder = folderId == null || note.folderId == folderId
            val matchesQuery = query.isEmpty() ||
                    note.title.contains(query, ignoreCase = true) ||
                    note.content.contains(query, ignoreCase = true)
            matchesFolder && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTasks: StateFlow<List<NoodleTask>> = combine(
        aggregatedTasks,
        _searchQuery
    ) { tasks, query ->
        tasks.filter { task ->
            query.isEmpty() || task.title.contains(query, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Debounced Fluid Editor Auto-Save
    private val _editingNoteId = MutableStateFlow<Int?>(null)
    val editingNoteId = _editingNoteId.asStateFlow()

    private val _editingTitle = MutableStateFlow("")
    val editingTitle = _editingTitle.asStateFlow()

    private val _editingContent = MutableStateFlow("")
    val editingContent = _editingContent.asStateFlow()

    private val _editingFolderId = MutableStateFlow<Int?>(null)
    val editingFolderId = _editingFolderId.asStateFlow()

    fun startEditingNote(noteId: Int?, initialFolderId: Int? = null) {
        viewModelScope.launch {
            if (noteId != null) {
                val note = repository.getNoteByIdSync(noteId)
                if (note != null) {
                    _editingNoteId.value = note.id
                    _editingTitle.value = note.title
                    _editingContent.value = note.content
                    _editingFolderId.value = note.folderId
                }
            } else {
                // Create a placeholder note in database immediately, then edit it!
                // This ensures we always auto-save to a real ID.
                val newNoteId = repository.insertNote(
                    Note(
                        title = "",
                        content = "",
                        folderId = initialFolderId ?: _selectedFolderId.value
                    )
                ).toInt()
                _editingNoteId.value = newNoteId
                _editingTitle.value = ""
                _editingContent.value = ""
                _editingFolderId.value = initialFolderId ?: _selectedFolderId.value
            }
        }
    }

    fun updateEditingTitle(title: String) {
        _editingTitle.value = title
    }

    fun updateEditingContent(content: String) {
        _editingContent.value = content
    }

    fun updateEditingFolder(folderId: Int?) {
        _editingFolderId.value = folderId
        val id = _editingNoteId.value
        if (id != null) {
            viewModelScope.launch {
                val current = repository.getNoteByIdSync(id)
                if (current != null) {
                    repository.updateNote(current.copy(folderId = folderId, updatedAt = System.currentTimeMillis()))
                }
            }
        }
    }

    fun stopEditingNote() {
        // Clear editor states
        _editingNoteId.value = null
        _editingTitle.value = ""
        _editingContent.value = ""
        _editingFolderId.value = null
    }

    @OptIn(FlowPreview::class)
    val autoSaveInitializer = launchAutoSave()

    private fun launchAutoSave() {
        viewModelScope.launch {
            combine(_editingNoteId, _editingTitle, _editingContent, _editingFolderId) { id, title, content, folderId ->
                if (id != null) {
                    Quad(id, title, content, folderId)
                } else null
            }
            .filterNotNull()
            .debounce(500)
            .collect { quad ->
                val (id, title, content, folderId) = quad
                val currentNote = repository.getNoteByIdSync(id)
                if (currentNote != null && (currentNote.title != title || currentNote.content != content || currentNote.folderId != folderId)) {
                    val updatedNote = currentNote.copy(
                        title = title,
                        content = content,
                        folderId = folderId,
                        updatedAt = System.currentTimeMillis()
                    )
                    repository.updateNote(updatedNote)
                    Log.d("NoodleViewModel", "Debounced Auto-Save executed for note $id")
                }
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    // Notes Actions
    fun togglePinNote(note: Note) {
        viewModelScope.launch {
            repository.updateNote(note.copy(isPinned = !note.isPinned, updatedAt = System.currentTimeMillis()))
        }
    }

    fun archiveNote(note: Note) {
        viewModelScope.launch {
            repository.updateNote(note.copy(isArchived = true, updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteNotePermanently(note: Note) {
        viewModelScope.launch {
            repository.deleteNote(note)
        }
    }

    // Tasks Actions (Standalone + Embedded)
    fun createTask(title: String, priority: String, dueDate: String?, recurrence: String, noteId: Int? = null) {
        viewModelScope.launch {
            val task = Task(
                title = title,
                priority = priority,
                dueDate = dueDate,
                recurrence = recurrence,
                noteId = noteId
            )
            val insertedId = repository.insertTask(task).toInt()
            
            // Schedule notification if due date is specified
            if (!dueDate.isNullOrEmpty()) {
                val timeMs = parseDateStringToMillis(dueDate)
                if (timeMs != null && timeMs > System.currentTimeMillis()) {
                    NotificationHelper.scheduleNotification(
                        getApplication(),
                        insertedId,
                        title,
                        timeMs
                    )
                }
            }
        }
    }

    fun toggleTaskCompletion(task: NoodleTask) {
        viewModelScope.launch {
            if (task.isEmbedded) {
                // Embedded Checklist Item: Toggle the line inside the parent note
                val noteId = task.noteId ?: return@launch
                val note = repository.getNoteByIdSync(noteId) ?: return@launch
                val lines = note.content.split("\n").toMutableList()
                if (task.embeddedLineIndex in lines.indices) {
                    val oldLine = lines[task.embeddedLineIndex]
                    val newLine = if (task.isCompleted) {
                        // Mark as uncompleted
                        oldLine.replace("[x]", "[ ]")
                    } else {
                        // Mark as completed
                        oldLine.replace("[ ]", "[x]")
                    }
                    lines[task.embeddedLineIndex] = newLine
                    val updatedNote = note.copy(
                        content = lines.joinToString("\n"),
                        updatedAt = System.currentTimeMillis()
                    )
                    repository.updateNote(updatedNote)
                }
            } else {
                // Standalone Task: Toggle state in DB
                val dbId = task.id.replace("standalone_", "").toIntOrNull() ?: return@launch
                val dbTask = repository.getTaskById(dbId) ?: return@launch

                if (!task.isCompleted && dbTask.recurrence != "none" && dbTask.dueDate != null) {
                    // Recurring task: Reschedule to next occurrence
                    val nextDueDate = calculateNextRecurrence(dbTask.dueDate, dbTask.recurrence)
                    if (nextDueDate != null) {
                        val updatedTask = dbTask.copy(
                            dueDate = nextDueDate,
                            isCompleted = false // Reset completed to false
                        )
                        repository.updateTask(updatedTask)

                        // Cancel old and schedule new notification
                        NotificationHelper.cancelNotification(getApplication(), dbTask.id)
                        val nextTimeMs = parseDateStringToMillis(nextDueDate)
                        if (nextTimeMs != null) {
                            NotificationHelper.scheduleNotification(
                                getApplication(),
                                dbTask.id,
                                dbTask.title,
                                nextTimeMs
                            )
                        }
                    } else {
                        val updatedTask = dbTask.copy(isCompleted = true)
                        repository.updateTask(updatedTask)
                        NotificationHelper.cancelNotification(getApplication(), dbTask.id)
                    }
                } else {
                    // Standard complete toggle
                    val updatedTask = dbTask.copy(isCompleted = !dbTask.isCompleted)
                    repository.updateTask(updatedTask)
                    
                    if (updatedTask.isCompleted) {
                        NotificationHelper.cancelNotification(getApplication(), dbTask.id)
                    } else if (updatedTask.dueDate != null) {
                        val timeMs = parseDateStringToMillis(updatedTask.dueDate)
                        if (timeMs != null && timeMs > System.currentTimeMillis()) {
                            NotificationHelper.scheduleNotification(
                                getApplication(),
                                updatedTask.id,
                                updatedTask.title,
                                timeMs
                            )
                        }
                    }
                }
            }
        }
    }

    fun deleteStandaloneTask(task: NoodleTask) {
        if (task.isEmbedded) return
        viewModelScope.launch {
            val dbId = task.id.replace("standalone_", "").toIntOrNull() ?: return@launch
            val dbTask = repository.getTaskById(dbId) ?: return@launch
            repository.deleteTask(dbTask)
            NotificationHelper.cancelNotification(getApplication(), dbTask.id)
        }
    }

    // Folder Actions
    fun createFolder(name: String, colorCode: String) {
        viewModelScope.launch {
            repository.insertFolder(Folder(name = name, colorCode = colorCode))
        }
    }

    fun deleteFolder(folder: Folder) {
        viewModelScope.launch {
            repository.deleteFolder(folder)
        }
    }

    // Backup & Export (JSON formatted string)
    fun exportDataAsJson(context: Context): String {
        val notesList = activeNotes.value
        val tasksList = standaloneTasks.value
        val foldersList = folders.value

        val json = StringBuilder()
        json.append("{\n")
        
        // 1. Export folders
        json.append("  \"folders\": [\n")
        foldersList.forEachIndexed { i, f ->
            json.append("    {\"id\": ${f.id}, \"name\": \"${escapeJson(f.name)}\", \"colorCode\": \"${f.colorCode}\"}")
            if (i < foldersList.lastIndex) json.append(",")
            json.append("\n")
        }
        json.append("  ],\n")

        // 2. Export notes
        json.append("  \"notes\": [\n")
        notesList.forEachIndexed { i, n ->
            json.append("    {\n")
            json.append("      \"id\": ${n.id},\n")
            json.append("      \"title\": \"${escapeJson(n.title)}\",\n")
            json.append("      \"content\": \"${escapeJson(n.content)}\",\n")
            json.append("      \"createdAt\": ${n.createdAt},\n")
            json.append("      \"updatedAt\": ${n.updatedAt},\n")
            json.append("      \"isPinned\": ${n.isPinned},\n")
            json.append("      \"folderId\": ${n.folderId ?: "null"}\n")
            json.append("    }")
            if (i < notesList.lastIndex) json.append(",")
            json.append("\n")
        }
        json.append("  ],\n")

        // 3. Export tasks
        json.append("  \"tasks\": [\n")
        tasksList.forEachIndexed { i, t ->
            json.append("    {\n")
            json.append("      \"id\": ${t.id},\n")
            json.append("      \"title\": \"${escapeJson(t.title)}\",\n")
            json.append("      \"isCompleted\": ${t.isCompleted},\n")
            json.append("      \"priority\": \"${t.priority}\",\n")
            json.append("      \"dueDate\": ${if (t.dueDate != null) "\"${t.dueDate}\"" else "null"},\n")
            json.append("      \"recurrence\": \"${t.recurrence}\",\n")
            json.append("      \"noteId\": ${t.noteId ?: "null"}\n")
            json.append("    }")
            if (i < tasksList.lastIndex) json.append(",")
            json.append("\n")
        }
        json.append("  ]\n")

        json.append("}")
        return json.toString()
    }

    private fun escapeJson(str: String): String {
        return str.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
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
