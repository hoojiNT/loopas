package com.loopassistant.app.data.repository

import com.loopassistant.app.data.remote.AnthropicApi
import com.loopassistant.app.data.remote.buildClassificationRequest
import com.loopassistant.app.data.remote.buildSummarizeRequest
import com.loopassistant.app.data.remote.parseClassificationResponse
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntry
import com.loopassistant.app.domain.loop.ReviewCadence
import kotlinx.serialization.json.Json
import javax.inject.Inject

class LoopClassifierRepositoryImpl @Inject constructor(
    private val api: AnthropicApi,
    private val json: Json,
) : LoopClassifierRepository {
    override suspend fun classify(
        transcript: String,
        activeLoops: List<Loop>,
    ): Result<ClassificationOutcome> = runCatching {
        api.createMessage(buildClassificationRequest(transcript, activeLoops))
    }.fold(
        onSuccess = { response -> parseClassificationResponse(json, response) },
        onFailure = { Result.failure(it) },
    )

    override suspend fun summarize(entries: List<LoopEntry>, cadence: ReviewCadence): Result<String> = runCatching {
        api.createMessage(buildSummarizeRequest(entries, cadence))
    }.mapCatching { response ->
        response.content.firstOrNull { it.type == "text" }?.text
            ?: throw IllegalStateException("No text content block in Anthropic response.")
    }
}
