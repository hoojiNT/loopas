package com.loopassistant.app.data.repository

import com.loopassistant.app.data.llm.LlmClient
import com.loopassistant.app.data.llm.parseClassificationResponse
import com.loopassistant.app.data.llm.prompt.buildClassifyRequest
import com.loopassistant.app.data.llm.prompt.buildSummarizeRequest
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.ReviewCadence
import com.loopassistant.app.domain.loop.ReviewOutcome
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * Chỉ biết [LlmClient] — không biết phía sau là Anthropic, LM Studio hay
 * Cloudflare Workers AI. Đúng mục "Khuyến nghị cụ thể" trong architecture.md:
 * đổi giai đoạn triển khai chỉ cần đổi implementation ở tầng data.
 */
class LoopClassifierRepositoryImpl @Inject constructor(
    private val llm: LlmClient,
    private val json: Json,
) : LoopClassifierRepository {

    override suspend fun classify(
        transcript: String,
        activeLoops: List<Loop>,
    ): Result<ClassificationOutcome> =
        llm.complete(buildClassifyRequest(transcript, activeLoops))
            .mapCatching { response -> parseClassificationResponse(json, response).getOrThrow() }

    override suspend fun summarize(
        entries: List<LoopEntry>,
        cadence: ReviewCadence,
    ): Result<ReviewOutcome> =
        llm.complete(buildSummarizeRequest(entries, cadence))
            .map { response -> ReviewOutcome(summary = response.text, modelId = response.modelId) }
}
