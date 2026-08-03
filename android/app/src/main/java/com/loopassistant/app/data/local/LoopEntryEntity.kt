package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.loopassistant.app.domain.loop.ClassificationStatus
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopType
import java.time.Instant

@Entity(tableName = "loop_entries")
data class LoopEntryEntity(
    @PrimaryKey val id: String,
    val timestamp: Instant,
    val rawTranscript: String,
    val loopType: LoopType?,
    val interventionLevel: InterventionLevel?,
    val summary: String?,
    val classificationStatus: ClassificationStatus,
)

fun LoopEntryEntity.toDomain(): LoopEntry = LoopEntry(
    id = id,
    timestamp = timestamp,
    rawTranscript = rawTranscript,
    loopType = loopType,
    interventionLevel = interventionLevel,
    summary = summary,
    classificationStatus = classificationStatus,
)

fun LoopEntry.toEntity(): LoopEntryEntity = LoopEntryEntity(
    id = id,
    timestamp = timestamp,
    rawTranscript = rawTranscript,
    loopType = loopType,
    interventionLevel = interventionLevel,
    summary = summary,
    classificationStatus = classificationStatus,
)
