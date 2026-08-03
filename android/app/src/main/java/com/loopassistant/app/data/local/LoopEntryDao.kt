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

    @Query("SELECT * FROM loop_entries ORDER BY createdAt DESC LIMIT :limit")
    fun getRecent(limit: Int): Flow<List<LoopEntryEntity>>

    @Query("SELECT * FROM loop_entries ORDER BY createdAt DESC")
    fun getAll(): Flow<List<LoopEntryEntity>>

    @Query("SELECT * FROM loop_entries ORDER BY createdAt DESC LIMIT 1")
    suspend fun getMostRecent(): LoopEntryEntity?

    @Query("SELECT * FROM loop_entries WHERE loopId = :loopId ORDER BY createdAt DESC")
    fun observeByLoopId(loopId: String): Flow<List<LoopEntryEntity>>

    /** Nguồn dữ liệu cho [com.loopassistant.app.domain.loop.LoopHealth] của một loop */
    @Query("SELECT * FROM loop_entries WHERE loopId = :loopId ORDER BY createdAt DESC")
    suspend fun getByLoopId(loopId: String): List<LoopEntryEntity>

    @Query("UPDATE loop_entries SET loopId = :loopId WHERE id = :entryId")
    suspend fun updateLoopId(entryId: String, loopId: String?)
}
