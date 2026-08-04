package com.loopassistant.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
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

    @Query("SELECT * FROM loop_entries WHERE id = :entryId")
    suspend fun getById(entryId: String): LoopEntryEntity?

    /** Nguồn dữ liệu cho một lần review theo [com.loopassistant.app.domain.loop.ReviewCadence] */
    @Query(
        "SELECT * FROM loop_entries WHERE createdAt >= :fromMillis AND createdAt < :toMillis " +
            "ORDER BY createdAt ASC",
    )
    suspend fun getCreatedBetween(fromMillis: Long, toMillis: Long): List<LoopEntryEntity>

    @Query(
        """
        UPDATE loop_entries SET
            loopId = :loopId,
            loopType = :loopType,
            interventionLevel = :interventionLevel,
            stateRetained = :stateRetained,
            hasFeedbackSignal = :hasFeedbackSignal,
            adjustsBasedOnFeedback = :adjustsBasedOnFeedback,
            summary = :summary,
            classifiedByModel = :classifiedByModel,
            source = :source
        WHERE id = :entryId
        """,
    )
    suspend fun updateClassification(
        entryId: String,
        loopId: String?,
        loopType: LoopType,
        interventionLevel: InterventionLevel?,
        stateRetained: Boolean,
        hasFeedbackSignal: Boolean,
        adjustsBasedOnFeedback: Boolean,
        summary: String,
        classifiedByModel: String?,
        source: ClassificationSource,
    )
}
