package com.loopassistant.app.data.repository

import androidx.room.withTransaction
import com.loopassistant.app.data.local.LoopAssistantDatabase
import com.loopassistant.app.data.local.LoopDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.LoopStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

class LoopRepositoryImpl @Inject constructor(
    private val database: LoopAssistantDatabase,
    private val dao: LoopDao,
) : LoopRepository {

    override fun observeLoops(status: LoopStatus): Flow<List<Loop>> =
        dao.observeByStatus(status).map { entities -> entities.map { it.toDomain() } }

    override fun observeById(loopId: String): Flow<Loop?> =
        dao.observeById(loopId).map { it?.toDomain() }

    override suspend fun getActiveLoops(): List<Loop> =
        dao.getByStatus(LoopStatus.ACTIVE).map { it.toDomain() }

    override suspend fun getById(loopId: String): Loop? = dao.getById(loopId)?.toDomain()

    /**
     * Tra cứu và tạo mới nằm trong cùng một transaction để hai lần ghi nhận
     * gần như đồng thời không tạo ra hai loop trùng nhãn.
     */
    override suspend fun findOrCreateByLabel(label: String): Loop = database.withTransaction {
        val normalized = Loop.normalizeLabel(label)
        dao.getByNormalizedLabel(normalized)?.toDomain() ?: Loop(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            createdAt = Instant.now(),
            status = LoopStatus.ACTIVE,
        ).also { dao.insert(it.toEntity()) }
    }

    override suspend fun rename(loopId: String, label: String) =
        dao.updateLabel(loopId, label.trim(), Loop.normalizeLabel(label))

    override suspend fun setStatus(loopId: String, status: LoopStatus) =
        dao.updateStatus(loopId, status)
}
