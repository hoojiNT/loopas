package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.loopassistant.app.domain.loop.LoopReview
import com.loopassistant.app.domain.loop.ReviewCadence
import java.time.Instant

@Entity(
    tableName = "loop_reviews",
    indices = [Index(value = ["createdAt"])],
)
data class LoopReviewEntity(
    @PrimaryKey val id: String,
    val cadence: ReviewCadence,
    val periodStart: Instant,
    val periodEnd: Instant,
    val createdAt: Instant,
    val entryCount: Int,
    val summary: String,
    val generatedByModel: String?,
)

fun LoopReviewEntity.toDomain(): LoopReview = LoopReview(
    id = id,
    cadence = cadence,
    periodStart = periodStart,
    periodEnd = periodEnd,
    createdAt = createdAt,
    entryCount = entryCount,
    summary = summary,
    generatedByModel = generatedByModel,
)

fun LoopReview.toEntity(): LoopReviewEntity = LoopReviewEntity(
    id = id,
    cadence = cadence,
    periodStart = periodStart,
    periodEnd = periodEnd,
    createdAt = createdAt,
    entryCount = entryCount,
    summary = summary,
    generatedByModel = generatedByModel,
)
