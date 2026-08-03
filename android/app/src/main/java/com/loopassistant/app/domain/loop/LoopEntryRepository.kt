package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow

interface LoopEntryRepository {
    fun observeRecentEntries(limit: Int = 50): Flow<List<LoopEntry>>

    fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>>

    /** Nguồn dữ liệu để dựng [LoopHealth] của một loop */
    suspend fun getEntriesForLoop(loopId: String): List<LoopEntry>

    suspend fun getEntry(entryId: String): LoopEntry?

    /**
     * Lưu entry ngay lập tức với `classification = null` và trả về liền —
     * việc phân loại đi tiếp ở nền. Ghi nhận không bao giờ được chờ LLM: nhà
     * cung cấp có thể mất vài phút, hoặc không có mạng.
     */
    suspend fun submitTranscript(transcript: String): Result<LoopEntry>

    /** Ghi kết quả phân loại vào một entry đã lưu (worker nền gọi) */
    suspend fun applyClassification(
        entryId: String,
        loopId: String?,
        classification: LoopClassification,
    )
}
