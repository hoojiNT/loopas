package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LoopReviewDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LoopReviewEntity)

    @Query("SELECT * FROM loop_reviews ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<LoopReviewEntity>>
}
