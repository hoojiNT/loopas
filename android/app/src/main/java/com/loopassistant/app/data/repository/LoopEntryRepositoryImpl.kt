package com.loopassistant.app.data.repository

import android.util.Log
import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.InputPreFilter
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

class LoopEntryRepositoryImpl @Inject constructor(
    private val dao: LoopEntryDao,
    private val classifier: LoopClassifierRepository,
    private val loopRepository: LoopRepository,
) : LoopEntryRepository {

    private val inputPreFilter = InputPreFilter()

    override fun observeRecentEntries(limit: Int): Flow<List<LoopEntry>> =
        dao.getRecent(limit).map { entities -> entities.map { it.toDomain() } }

    override fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>> =
        dao.observeByLoopId(loopId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getEntriesForLoop(loopId: String): List<LoopEntry> =
        dao.getByLoopId(loopId).map { it.toDomain() }

    override suspend fun submitTranscript(transcript: String): Result<LoopEntry> {
        val trimmed = transcript.trim()
        val mostRecent = dao.getMostRecent()

        val skipReason = inputPreFilter.shouldSkipClassification(trimmed, mostRecent?.rawTranscript)
        if (skipReason != null) {
            return Result.success(persist(trimmed, loopId = null, classification = null))
        }

        val activeLoops = loopRepository.getActiveLoops()

        return classifier.classify(trimmed, activeLoops).fold(
            onSuccess = { outcome ->
                val loop = resolveLoop(outcome, activeLoops)
                Result.success(persist(trimmed, loop?.id, outcome.classification))
            },
            onFailure = { error ->
                Log.w(TAG, "Classification failed, saving entry as unclassified", error)
                Result.success(persist(trimmed, loopId = null, classification = null))
            },
        )
    }

    /**
     * Chỉ tin [ClassificationOutcome.matchedLoopId] khi id đó thật sự nằm trong
     * danh sách đã gửi đi — model có thể bịa ra id không tồn tại, và một
     * foreign key hỏng còn tệ hơn một loop trùng.
     *
     * Không khớp được thì rơi về tra-cứu-theo-nhãn, vốn tự chống trùng qua
     * unique index trên `normalizedLabel`.
     */
    private suspend fun resolveLoop(
        outcome: ClassificationOutcome,
        activeLoops: List<Loop>,
    ): Loop? {
        val matched = outcome.matchedLoopId?.let { id -> activeLoops.firstOrNull { it.id == id } }
        if (matched != null) return matched

        return outcome.loopLabel
            .takeIf { it.isNotBlank() }
            ?.let { loopRepository.findOrCreateByLabel(it) }
    }

    private suspend fun persist(
        transcript: String,
        loopId: String?,
        classification: LoopClassification?,
    ): LoopEntry {
        val entry = LoopEntry(
            id = UUID.randomUUID().toString(),
            createdAt = Instant.now(),
            rawTranscript = transcript,
            loopId = loopId,
            classification = classification,
        )
        dao.insert(entry.toEntity())
        return entry
    }

    private companion object {
        const val TAG = "LoopEntryRepository"
    }
}
