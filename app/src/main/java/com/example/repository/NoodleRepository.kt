package com.example.repository

import com.example.database.*
import kotlinx.coroutines.flow.Flow

class NoodleRepository(
    private val folderDao: FolderDao,
    private val noteDao: NoteDao,
    private val taskDao: TaskDao
) {
    val folders: Flow<List<Folder>> = folderDao.getAllFolders()
    val activeNotes: Flow<List<Note>> = noteDao.getAllActiveNotes()
    val allNotes: Flow<List<Note>> = noteDao.getAllNotes()
    val tasks: Flow<List<Task>> = taskDao.getAllTasks()

    suspend fun getFolderById(id: Int): Folder? = folderDao.getFolderById(id)
    suspend fun insertFolder(folder: Folder): Long = folderDao.insertFolder(folder)
    suspend fun updateFolder(folder: Folder) = folderDao.updateFolder(folder)
    suspend fun deleteFolder(folder: Folder) = folderDao.deleteFolder(folder)

    fun getNotesInFolder(folderId: Int): Flow<List<Note>> = noteDao.getNotesInFolder(folderId)
    fun getNoteById(id: Int): Flow<Note?> = noteDao.getNoteById(id)
    suspend fun getNoteByIdSync(id: Int): Note? = noteDao.getNoteByIdSync(id)
    suspend fun insertNote(note: Note): Long = noteDao.insertNote(note)
    suspend fun updateNote(note: Note) = noteDao.updateNote(note)
    suspend fun deleteNote(note: Note) = noteDao.deleteNote(note)

    suspend fun getTaskById(id: Int): Task? = taskDao.getTaskById(id)
    suspend fun insertTask(task: Task): Long = taskDao.insertTask(task)
    suspend fun updateTask(task: Task) = taskDao.updateTask(task)
    suspend fun deleteTask(task: Task) = taskDao.deleteTask(task)
}
