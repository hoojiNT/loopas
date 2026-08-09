package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.loopassistant.app.domain.loop.ReviewCadence
import kotlinx.coroutines.flow.Flow

@Dao
interface LoopReviewDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LoopReviewEntity)

    @Query("SELECT * FROM loop_reviews ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<LoopReviewEntity>>

    @Query("SELECT * FROM loop_reviews ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<LoopReviewEntity>

    /** Lần chạy gần nhất của một cadence — cơ sở để biết đã tới hạn chạy lại chưa */
    @Query("SELECT * FROM loop_reviews WHERE cadence = :cadence ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestByCadence(cadence: ReviewCadence): LoopReviewEntity?

    @Query("DELETE FROM loop_reviews")
    suspend fun deleteAll()
}
