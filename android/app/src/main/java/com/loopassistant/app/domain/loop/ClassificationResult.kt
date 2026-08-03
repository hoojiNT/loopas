package com.loopassistant.app.domain.loop

data class ClassificationResult(
    val loopType: LoopType,
    val interventionLevel: InterventionLevel,
    val summary: String,
)
