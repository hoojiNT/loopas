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

    @Query("SELECT MIN(createdAt) FROM loop_entries")
    suspend fun oldestCreatedAtMillis(): Long?

    @Query("DELETE FROM loop_entries")
    suspend fun deleteAll()

    /** Ảnh chụp một lần cho bản xuất dữ liệu — [getAll] là Flow, không dừng lại */
    @Query("SELECT * FROM loop_entries ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<LoopEntryEntity>

    @Query("SELECT * FROM loop_entries WHERE loopId = :loopId ORDER BY createdAt DESC")
    fun observeByLoopId(loopId: String): Flow<List<LoopEntryEntity>>

    /**
     * Tìm trong transcript và trong bản tóm tắt của model.
     *
     * Cố tình dùng `LIKE` chứ không phải FTS: FTS đòi bump version DB, một
     * migration viết tay và cập nhật `MigrationTest` — cái giá đó chỉ đáng khi
     * có người dùng thật chạm trần, mà ở quy mô cá nhân (vài nghìn entry) thì
     * `LIKE` chạy dưới một khung hình. `COLLATE NOCASE` của SQLite chỉ áp cho
     * ASCII nên chữ có dấu vẫn phân biệt hoa/thường; nơi gọi hạ chữ trước khi
     * truyền vào là không đủ, nên đây là giới hạn đã biết chứ không phải lỗi ẩn.
     */
    @Query(
        """
        SELECT * FROM loop_entries
        WHERE rawTranscript LIKE '%' || :query || '%'
           OR summary LIKE '%' || :query || '%'
        ORDER BY createdAt DESC
        """,
    )
    fun search(query: String): Flow<List<LoopEntryEntity>>

    @Query("UPDATE loop_entries SET loopId = :loopId WHERE id = :entryId")
    suspend fun updateLoopId(entryId: String, loopId: String?)

    /** @return số entry đã chuyển, để nơi gọi nói được một câu cụ thể sau khi gộp */
    @Query("UPDATE loop_entries SET loopId = :targetId WHERE loopId = :sourceId")
    suspend fun moveEntries(sourceId: String, targetId: String): Int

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
