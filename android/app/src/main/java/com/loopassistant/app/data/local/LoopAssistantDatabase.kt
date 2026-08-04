package com.loopassistant.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [LoopEntryEntity::class, LoopEntity::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class LoopAssistantDatabase : RoomDatabase() {
    abstract fun loopEntryDao(): LoopEntryDao
    abstract fun loopDao(): LoopDao
}
