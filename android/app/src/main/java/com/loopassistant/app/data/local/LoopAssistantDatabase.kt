package com.loopassistant.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(entities = [LoopEntryEntity::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class LoopAssistantDatabase : RoomDatabase() {
    abstract fun loopEntryDao(): LoopEntryDao
}
