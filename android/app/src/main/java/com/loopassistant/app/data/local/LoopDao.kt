package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.loopassistant.app.domain.loop.LoopStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface LoopDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: LoopEntity)

    @Query("SELECT * FROM loops WHERE status = :status ORDER BY createdAt DESC")
    fun observeByStatus(status: LoopStatus): Flow<List<LoopEntity>>

    @Query("SELECT * FROM loops WHERE status = :status ORDER BY createdAt DESC")
    suspend fun getByStatus(status: LoopStatus): List<LoopEntity>

    @Query("SELECT * FROM loops WHERE id = :loopId")
    suspend fun getById(loopId: String): LoopEntity?

    @Query("SELECT * FROM loops WHERE id = :loopId")
    fun observeById(loopId: String): Flow<LoopEntity?>

    @Query("SELECT * FROM loops WHERE normalizedLabel = :normalizedLabel")
    suspend fun getByNormalizedLabel(normalizedLabel: String): LoopEntity?

    @Query("UPDATE loops SET label = :label, normalizedLabel = :normalizedLabel WHERE id = :loopId")
    suspend fun updateLabel(loopId: String, label: String, normalizedLabel: String)

    @Query("UPDATE loops SET status = :status WHERE id = :loopId")
    suspend fun updateStatus(loopId: String, status: LoopStatus)
}
