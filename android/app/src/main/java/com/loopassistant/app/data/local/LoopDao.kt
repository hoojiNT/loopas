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

    /** Mọi trạng thái — bản xuất dữ liệu phải giữ cả loop đã lưu trữ */
    @Query("SELECT * FROM loops ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<LoopEntity>

    @Query("SELECT * FROM loops ORDER BY label ASC")
    fun observeAll(): Flow<List<LoopEntity>>

    /**
     * Xoá hẳn, chỉ dùng khi gộp loop. Lưu trữ (`ARCHIVED`) là can thiệp cấp
     * EXISTENCE và phải giữ lịch sử; gộp thì khác — loop nguồn không còn entry
     * nào, và để nó nằm lại chỉ làm dài thêm đúng cái danh sách mà bake-off run
     * 6 và run 7 đều đo được là nguồn gây gán sai id.
     */
    @Query("DELETE FROM loops WHERE id = :loopId")
    suspend fun deleteById(loopId: String)

    @Query("DELETE FROM loops")
    suspend fun deleteAll()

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
