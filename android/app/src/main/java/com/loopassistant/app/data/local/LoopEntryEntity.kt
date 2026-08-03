package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopType
import java.time.Instant

@Entity(tableName = "loop_entries")
data class LoopEntryEntity(
    @PrimaryKey val id: String,
    val createdAt: Instant,
    val rawTranscript: String,
    val loopType: LoopType?,
    val interventionLevel: InterventionLevel?,
    val stateRetained: Boolean?,
    val hasFeedbackSignal: Boolean?,
    val adjustsBasedOnFeedback: Boolean?,
    val summary: String?,
    val classifiedByModel: String?,
)

fun LoopEntryEntity.toDomain(): LoopEntry = LoopEntry(
    id = id,
    createdAt = createdAt,
    rawTranscript = rawTranscript,
    classification = if (loopType != null && summary != null && classifiedByModel != null &&
        stateRetained != null && hasFeedbackSignal != null && adjustsBasedOnFeedback != null
    ) {
        LoopClassification(
            loopType = loopType,
            interventionLevel = interventionLevel,
            criteria = GrowthLoopCriteria(
                stateRetained = stateRetained,
                hasFeedbackSignal = hasFeedbackSignal,
                adjustsBasedOnFeedback = adjustsBasedOnFeedback,
            ),
            summary = summary,
            classifiedByModel = classifiedByModel,
        )
    } else {
        null
    },
)

fun LoopEntry.toEntity(): LoopEntryEntity = LoopEntryEntity(
    id = id,
    createdAt = createdAt,
    rawTranscript = rawTranscript,
    loopType = classification?.loopType,
    interventionLevel = classification?.interventionLevel,
    stateRetained = classification?.criteria?.stateRetained,
    hasFeedbackSignal = classification?.criteria?.hasFeedbackSignal,
    adjustsBasedOnFeedback = classification?.criteria?.adjustsBasedOnFeedback,
    summary = classification?.summary,
    classifiedByModel = classification?.classifiedByModel,
)
