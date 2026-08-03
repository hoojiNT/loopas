package com.loopassistant.app.data.repository

import com.loopassistant.app.data.remote.AnthropicApi
import com.loopassistant.app.data.remote.buildClassificationRequest
import com.loopassistant.app.data.remote.parseClassificationResponse
import com.loopassistant.app.domain.loop.ClassificationResult
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import kotlinx.serialization.json.Json
import javax.inject.Inject

class LoopClassifierRepositoryImpl @Inject constructor(
    private val api: AnthropicApi,
    private val json: Json,
) : LoopClassifierRepository {
    override suspend fun classify(transcript: String): Result<ClassificationResult> = runCatching {
        api.createMessage(buildClassificationRequest(transcript))
    }.fold(
        onSuccess = { response -> parseClassificationResponse(json, response) },
        onFailure = { Result.failure(it) },
    )
}
