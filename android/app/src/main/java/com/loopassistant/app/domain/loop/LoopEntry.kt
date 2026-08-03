package com.loopassistant.app.domain.loop

import java.time.Instant

data class LoopEntry(
    val id: String,
    val timestamp: Instant,
    val rawTranscript: String,
    val loopType: LoopType?,
    val interventionLevel: InterventionLevel?,
    val summary: String?,
    val classificationStatus: ClassificationStatus,
)
