package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LoopEntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LoopEntryEntity)

    @Query("SELECT * FROM loop_entries ORDER BY timestamp DESC LIMIT :limit")
    fun getRecent(limit: Int): Flow<List<LoopEntryEntity>>

    @Query("SELECT * FROM loop_entries ORDER BY timestamp DESC")
    fun getAll(): Flow<List<LoopEntryEntity>>

    @Query("SELECT * FROM loop_entries ORDER BY timestamp DESC LIMIT 1")
    suspend fun getMostRecent(): LoopEntryEntity?
}
