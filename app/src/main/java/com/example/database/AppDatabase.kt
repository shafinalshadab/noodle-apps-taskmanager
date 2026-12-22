package com.example.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [Folder::class, Note::class, Task::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun noteDao(): NoteDao
    abstract fun taskDao(): TaskDao
}
