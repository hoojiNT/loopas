package com.loopassistant.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.LoopType
import java.time.Instant

@Entity(
    tableName = "loop_entries",
    indices = [Index(value = ["loopId"])],
)
data class LoopEntryEntity(
    @PrimaryKey val id: String,
    val createdAt: Instant,
    val rawTranscript: String,
    val loopId: String?,
    val loopType: LoopType?,
    val interventionLevel: InterventionLevel?,
    val stateRetained: Boolean?,
    val hasFeedbackSignal: Boolean?,
    val adjustsBasedOnFeedback: Boolean?,
    val summary: String?,
    val classifiedByModel: String?,
    val source: ClassificationSource?,
)

fun LoopEntryEntity.toDomain(): LoopEntry = LoopEntry(
    id = id,
    createdAt = createdAt,
    rawTranscript = rawTranscript,
    loopId = loopId,
    // `source` là dấu hiệu duy nhất cho biết entry đã được phân loại hay chưa.
    // Không dùng `classifiedByModel` vì phán quyết do người dùng tự gắn để cột
    // đó null, mà vẫn là một phân loại hợp lệ.
    classification = if (source != null && loopType != null &&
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
            summary = summary.orEmpty(),
            classifiedByModel = classifiedByModel,
            source = source,
        )
    } else {
        null
    },
)

fun LoopEntry.toEntity(): LoopEntryEntity = LoopEntryEntity(
    id = id,
    createdAt = createdAt,
    rawTranscript = rawTranscript,
    loopId = loopId,
    loopType = classification?.loopType,
    interventionLevel = classification?.interventionLevel,
    stateRetained = classification?.criteria?.stateRetained,
    hasFeedbackSignal = classification?.criteria?.hasFeedbackSignal,
    adjustsBasedOnFeedback = classification?.criteria?.adjustsBasedOnFeedback,
    summary = classification?.summary,
    classifiedByModel = classification?.classifiedByModel,
    source = classification?.source,
)
