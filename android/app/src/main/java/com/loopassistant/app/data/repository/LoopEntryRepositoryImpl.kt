package com.loopassistant.app.data.repository

import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.InputPreFilter
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.work.ClassifyScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

class LoopEntryRepositoryImpl @Inject constructor(
    private val dao: LoopEntryDao,
    private val classifyScheduler: ClassifyScheduler,
) : LoopEntryRepository {

    private val inputPreFilter = InputPreFilter()

    override fun observeRecentEntries(limit: Int): Flow<List<LoopEntry>> =
        dao.getRecent(limit).map { entities -> entities.map { it.toDomain() } }

    override fun observeAllEntries(): Flow<List<LoopEntry>> =
        dao.getAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>> =
        dao.observeByLoopId(loopId).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getEntriesForLoop(loopId: String): List<LoopEntry> =
        dao.getByLoopId(loopId).map { it.toDomain() }

    override suspend fun getEntry(entryId: String): LoopEntry? = dao.getById(entryId)?.toDomain()

    override suspend fun getEntriesBetween(from: Instant, to: Instant): List<LoopEntry> =
        dao.getCreatedBetween(from.toEpochMilli(), to.toEpochMilli()).map { it.toDomain() }

    /**
     * Lưu trước, phân loại sau. Ghi nhận là thao tác local-first: nó phải thành
     * công kể cả khi mất mạng, khi model chưa nạp, hay khi nhà cung cấp mất vài
     * phút mới trả lời.
     */
    override suspend fun submitTranscript(transcript: String): Result<LoopEntry> {
        val trimmed = transcript.trim()
        val mostRecent = dao.getMostRecent()

        val entry = LoopEntry(
            id = UUID.randomUUID().toString(),
            createdAt = Instant.now(),
            rawTranscript = trimmed,
            loopId = null,
            classification = null,
        )
        dao.insert(entry.toEntity())

        // Entry bị lọc vẫn được lưu để review thủ công, nhưng không tốn một lệnh
        // gọi LLM — đúng mục cost control ở phía client (3.1 architecture.md).
        val skipReason = inputPreFilter.shouldSkipClassification(trimmed, mostRecent?.rawTranscript)
        if (skipReason == null) {
            classifyScheduler.schedule(entry.id)
        }

        return Result.success(entry)
    }

    override suspend fun applyClassification(
        entryId: String,
        loopId: String?,
        classification: LoopClassification,
    ) {
        dao.updateClassification(
            entryId = entryId,
            loopId = loopId,
            loopType = classification.loopType,
            interventionLevel = classification.interventionLevel,
            stateRetained = classification.criteria.stateRetained,
            hasFeedbackSignal = classification.criteria.hasFeedbackSignal,
            adjustsBasedOnFeedback = classification.criteria.adjustsBasedOnFeedback,
            summary = classification.summary,
            classifiedByModel = classification.classifiedByModel,
            source = classification.source,
        )
    }
}
