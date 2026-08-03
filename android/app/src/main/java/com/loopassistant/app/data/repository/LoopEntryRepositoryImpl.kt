package com.loopassistant.app.data.repository

import android.util.Log
import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.InputPreFilter
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

class LoopEntryRepositoryImpl @Inject constructor(
    private val dao: LoopEntryDao,
    private val classifier: LoopClassifierRepository,
) : LoopEntryRepository {

    private val inputPreFilter = InputPreFilter()

    override fun observeRecentEntries(limit: Int): Flow<List<LoopEntry>> =
        dao.getRecent(limit).map { entities -> entities.map { it.toDomain() } }

    override suspend fun submitTranscript(transcript: String): Result<LoopEntry> {
        val trimmed = transcript.trim()
        val mostRecent = dao.getMostRecent()

        val skipReason = inputPreFilter.shouldSkipClassification(trimmed, mostRecent?.rawTranscript)
        if (skipReason != null) {
            val entry = LoopEntry(
                id = UUID.randomUUID().toString(),
                createdAt = Instant.now(),
                rawTranscript = trimmed,
                classification = null,
            )
            dao.insert(entry.toEntity())
            return Result.success(entry)
        }

        val entry = classifier.classify(trimmed).fold(
            onSuccess = { classification ->
                LoopEntry(
                    id = UUID.randomUUID().toString(),
                    createdAt = Instant.now(),
                    rawTranscript = trimmed,
                    classification = classification,
                )
            },
            onFailure = { error ->
                Log.w(TAG, "Classification failed, saving entry as unclassified", error)
                LoopEntry(
                    id = UUID.randomUUID().toString(),
                    createdAt = Instant.now(),
                    rawTranscript = trimmed,
                    classification = null,
                )
            },
        )
        dao.insert(entry.toEntity())
        return Result.success(entry)
    }

    private companion object {
        const val TAG = "LoopEntryRepository"
    }
}
