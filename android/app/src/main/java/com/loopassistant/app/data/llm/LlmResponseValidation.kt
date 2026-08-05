package com.loopassistant.app.data.llm

import retrofit2.HttpException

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

/**
 * Phân loại lỗi mạng thành "thử lại được" và "thử lại vô ích", dùng chung cho mọi
 * nhà cung cấp.
 *
 * Trước đây mọi thứ đều thành [LlmException.Transport], tức là **retry được** —
 * nên một API key sai hoặc một tài khoản hết tiền sẽ khiến worker thử lại mãi mãi
 * mà người dùng không hề thấy: entry vẫn nằm im ở hàng chờ, không có thông báo,
 * chỉ có pin hao dần.
 */
internal fun Throwable.toLlmException(): LlmException = when {
    this is LlmException -> this

    this is HttpException -> when (code()) {
        401, 403 -> LlmException.Unauthorized(code())
        402 -> LlmException.OutOfCredit()
        // 400 hay là schema bị nhà cung cấp từ chối. Giữ nguyên body vì đó là chỗ
        // duy nhất nói *field nào* sai — message của Retrofit chỉ có "Bad Request".
        400 -> LlmException.Transport("Yêu cầu không hợp lệ: ${errorBodySnippet()}", this, code())
        // 429 (rate limit) và 5xx (model sập, không provider nào nhận) đều là tạm
        // thời — đúng chỗ backoff của WorkManager phát huy tác dụng.
        else -> LlmException.Transport("HTTP ${code()}: ${errorBodySnippet()}", this, code())
    }

    else -> LlmException.Transport(message ?: "Gọi LLM thất bại", this)
}

/** Body lỗi chỉ đọc được một lần và có thể rất dài; cắt cho vừa một dòng log. */
private fun HttpException.errorBodySnippet(): String =
    runCatching { response()?.errorBody()?.string() }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?.take(300)
        ?: message()
