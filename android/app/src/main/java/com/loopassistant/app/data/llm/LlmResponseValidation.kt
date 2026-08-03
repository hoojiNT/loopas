package com.loopassistant.app.data.llm

/**
 * Chốt chặn chung cho mọi nhà cung cấp, đặt trước khi kết quả tới tay parser.
 *
 * @param structured true khi request có ràng buộc JSON schema. Phân biệt này
 *   quan trọng: một câu tóm tắt bị cắt vẫn đọc được, còn một JSON bị cắt thì
 *   luôn hỏng — nếu để nó đi tiếp, lỗi mà người đọc log nhận được sẽ là
 *   "Unexpected EOF" thay vì "response bị cắt, tăng trần token".
 */
internal fun LlmResponse.validated(structured: Boolean): Result<LlmResponse> = when {
    finishReason == FinishReason.REFUSAL ->
        Result.failure(LlmException.Refused(modelId))

    finishReason == FinishReason.LENGTH && structured ->
        Result.failure(LlmException.Truncated(modelId, usage?.outputTokens))

    // Reasoning model tiêu hết ngân sách token cho chain-of-thought rồi trả về
    // content rỗng — trông như thành công nhưng không có gì để đọc.
    text.isBlank() ->
        Result.failure(LlmException.EmptyContent(modelId))

    else -> Result.success(this)
}
