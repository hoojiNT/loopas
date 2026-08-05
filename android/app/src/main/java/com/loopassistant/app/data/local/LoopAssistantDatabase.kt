package com.loopassistant.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        LoopEntryEntity::class,
        LoopEntity::class,
        LoopReviewEntity::class,
        LlmCallEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class LoopAssistantDatabase : RoomDatabase() {
    abstract fun loopEntryDao(): LoopEntryDao
    abstract fun loopDao(): LoopDao
    abstract fun loopReviewDao(): LoopReviewDao
    abstract fun llmCallDao(): LlmCallDao
}
