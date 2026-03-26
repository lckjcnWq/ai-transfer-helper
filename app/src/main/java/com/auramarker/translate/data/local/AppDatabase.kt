package com.auramarker.translate.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.auramarker.translate.data.local.entity.ChatMessageEntity

@Database(
    entities = [ChatMessageEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatMessageDao(): ChatMessageDao
}
