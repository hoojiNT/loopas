package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow

interface LoopEntryRepository {
    fun observeRecentEntries(limit: Int = 50): Flow<List<LoopEntry>>

    suspend fun submitTranscript(transcript: String): Result<LoopEntry>
}
