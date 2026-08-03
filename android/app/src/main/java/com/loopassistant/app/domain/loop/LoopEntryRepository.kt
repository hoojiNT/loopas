package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow

interface LoopEntryRepository {
    fun observeRecentEntries(limit: Int = 50): Flow<List<LoopEntry>>

    fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>>

    /** Nguồn dữ liệu để dựng [LoopHealth] của một loop */
    suspend fun getEntriesForLoop(loopId: String): List<LoopEntry>

    suspend fun submitTranscript(transcript: String): Result<LoopEntry>
}
