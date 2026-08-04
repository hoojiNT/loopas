package com.loopassistant.app.data.repository

import com.loopassistant.app.data.local.LoopReviewDao
import com.loopassistant.app.data.local.toDomain
import com.loopassistant.app.data.local.toEntity
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.domain.loop.LoopReviewRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class LoopReviewRepositoryImpl @Inject constructor(
    private val dao: LoopReviewDao,
) : LoopReviewRepository {

    override fun observeReviews(): Flow<List<LoopReview>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun save(review: LoopReview) = dao.insert(review.toEntity())
}
