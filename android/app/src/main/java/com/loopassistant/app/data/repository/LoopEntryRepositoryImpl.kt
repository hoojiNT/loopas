package com.loopassistant.app.data.repository

import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.ClassificationStatus
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

private const val MIN_WORD_COUNT = 3

class LoopEntryRepositoryImpl @Inject constructor(
    private val dao: LoopEntryDao,
    private val classifier: LoopClassifierRepository,
) : LoopEntryRepository {

    override fun observeRecentEntries(limit: Int): Flow<List<LoopEntry>> =
        dao.getRecent(limit).map { entities -> entities.map { it.toDomain() } }

    override suspend fun submitTranscript(transcript: String): Result<LoopEntry> {
        val trimmed = transcript.trim()
        val mostRecent = dao.getMostRecent()

        if (shouldSkipClassification(trimmed, mostRecent?.rawTranscript)) {
            val entry = LoopEntry(
                id = UUID.randomUUID().toString(),
                timestamp = Instant.now(),
                rawTranscript = trimmed,
                loopType = null,
                interventionLevel = null,
                summary = null,
                classificationStatus = ClassificationStatus.UNCLASSIFIED,
            )
            dao.insert(entry.toEntity())
            return Result.success(entry)
        }

        val classification = classifier.classify(trimmed)
        val entry = classification.fold(
            onSuccess = { result ->
                LoopEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = Instant.now(),
                    rawTranscript = trimmed,
                    loopType = result.loopType,
                    interventionLevel = result.interventionLevel,
                    summary = result.summary,
                    classificationStatus = ClassificationStatus.CLASSIFIED,
                )
            },
            onFailure = {
                LoopEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = Instant.now(),
                    rawTranscript = trimmed,
                    loopType = null,
                    interventionLevel = null,
                    summary = null,
                    classificationStatus = ClassificationStatus.FAILED,
                )
            },
        )
        dao.insert(entry.toEntity())
        return Result.success(entry)
    }

    private fun shouldSkipClassification(transcript: String, mostRecentTranscript: String?): Boolean {
        if (transcript.isBlank()) return true
        if (transcript.split(Regex("\\s+")).size < MIN_WORD_COUNT) return true
        if (transcript == mostRecentTranscript) return true
        return false
    }
}
