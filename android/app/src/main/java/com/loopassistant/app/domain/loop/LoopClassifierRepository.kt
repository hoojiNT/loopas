package com.loopassistant.app.domain.loop

/**
 * Seam for Phase 2: swap the impl from "call Anthropic directly" to "call our
 * Cloudflare Worker" without touching any UI or ViewModel code.
 */
interface LoopClassifierRepository {
    suspend fun classify(transcript: String): Result<ClassificationResult>
}
