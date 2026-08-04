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

    @Query("SELECT * FROM loop_entries ORDER BY createdAt DESC")
    fun getAll(): Flow<List<LoopEntryEntity>>

    @Query("SELECT * FROM loop_entries ORDER BY createdAt DESC LIMIT 1")
    suspend fun getMostRecent(): LoopEntryEntity?

    @Query("SELECT * FROM loop_entries WHERE loopId = :loopId ORDER BY createdAt DESC")
    fun observeByLoopId(loopId: String): Flow<List<LoopEntryEntity>>

    @Query("UPDATE loop_entries SET loopId = :loopId WHERE id = :entryId")
    suspend fun updateLoopId(entryId: String, loopId: String?)

    /**
     * Trả entry về trạng thái chưa phân loại. `source = NULL` là thứ quyết định
     * (xem [LoopEntryEntity.toDomain]); các cột còn lại xoá theo cho sạch, tránh
     * để lại phán quyết nửa vời nếu sau này có ai đọc thẳng từ DB.
     */
    @Query(
        """
        UPDATE loop_entries SET
            loopType = NULL,
            interventionLevel = NULL,
            stateRetained = NULL,
            hasFeedbackSignal = NULL,
            adjustsBasedOnFeedback = NULL,
            summary = NULL,
            classifiedByModel = NULL,
            source = NULL
        WHERE id = :entryId
        """,
    )
    suspend fun clearClassification(entryId: String)

    @Query("DELETE FROM loop_entries WHERE id = :entryId")
    suspend fun deleteById(entryId: String)

    /**
     * Chỉ lấy id: dùng để xếp lại hàng chờ phân loại hàng loạt, không cần nạp
     * cả transcript của mọi entry vào bộ nhớ. `source IS NULL` là định nghĩa
     * "chưa phân loại" — xem [LoopEntryEntity.toDomain].
     */
    @Query("SELECT id FROM loop_entries WHERE source IS NULL ORDER BY createdAt ASC")
    suspend fun getUnclassifiedIds(): List<String>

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
