package com.loopassistant.app.data.llm

import kotlinx.serialization.json.JsonObject

/**
 * Hợp đồng trung lập với nhà cung cấp LLM. Nằm DƯỚI
 * [com.loopassistant.app.domain.loop.LoopClassifierRepository] — repository lo
 * nghiệp vụ (prompt gì, parse ra sao), client này chỉ lo vận chuyển.
 *
 * Nhờ vậy đổi Anthropic ↔ LM Studio ↔ Cloudflare Workers AI không đụng tới
 * domain lẫn UI.
 */
interface LlmClient {
    suspend fun complete(request: LlmRequest): Result<LlmResponse>
}

/**
 * Loại tác vụ, KHÔNG phải tên model.
 *
 * Model tiering là chuyện riêng của từng nhà cung cấp: Anthropic map
 * CLASSIFY→Haiku / SUMMARIZE→Sonnet (mục 3.3 architecture.md), LM Studio có thể
 * chỉ nạp một model cho cả hai, Workers AI lại có id riêng. Caller nói mình cần
 * *việc gì*, client tự chọn model.
 */
enum class LlmTask {
    /** Phân loại một entry — tác vụ đơn giản, ưu tiên model rẻ và nhanh */
    CLASSIFY,

    /** Tổng hợp pattern qua nhiều entry — cần model mạnh hơn, chịu được chậm */
    SUMMARIZE,
}

data class LlmRequest(
    val task: LlmTask,
    /**
     * Phần tĩnh, phải giống nhau byte-for-byte giữa các lần gọi thì prompt
     * caching mới có tác dụng. Mọi thứ thay đổi phải nằm ở [userMessage].
     */
    val systemPrompt: String,
    val userMessage: String,
    /** null nghĩa là trả text tự do, không ràng buộc schema */
    val jsonSchema: JsonObject? = null,
    /** OpenAI-compatible bắt buộc đặt tên cho schema; Anthropic bỏ qua trường này */
    val schemaName: String = "response",
)

data class LlmResponse(
    val text: String,
    /**
     * Model THẬT SỰ đã trả lời, đọc từ response chứ không phải hằng số biên dịch.
     * Đây là giá trị đi vào `LoopClassification.classifiedByModel`, vốn tồn tại
     * để theo dõi chi phí — nên nó phải trung thực.
     */
    val modelId: String,
    val finishReason: FinishReason,
    val usage: TokenUsage? = null,
)

enum class FinishReason {
    STOP,
    /** Chạm trần token trước khi nói xong */
    LENGTH,
    /** Bị bộ lọc an toàn từ chối */
    REFUSAL,
    OTHER,
}

data class TokenUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /**
     * Token dùng cho chain-of-thought, nếu nhà cung cấp có báo. Reasoning model
     * chạy local có thể tiêu 95% ngân sách token ở đây trước khi viết ra một chữ
     * nào của câu trả lời — biết con số này mới chỉnh được trần token cho đúng.
     */
    val reasoningTokens: Int? = null,
    /**
     * Token đọc lại từ cache của nhà cung cấp. Đây là thứ *chứng minh* kỷ luật
     * prompt caching ở [com.loopassistant.app.data.llm.prompt] có tác dụng thật:
     * system prompt giữ nguyên byte-for-byte thì con số này phải lớn dần lên. Từ
     * trước tới giờ nguyên tắc đó chỉ được tuân theo bằng niềm tin, không đo được.
     */
    val cachedInputTokens: Int? = null,
    /**
     * Số tiền THẬT nhà cung cấp đã trừ, USD — không phải ước lượng từ bảng giá.
     * Chỉ OpenRouter báo trường này; Anthropic và server local để null.
     */
    val costUsd: Double? = null,
)

sealed class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /**
     * Response bị cắt giữa chừng. Với structured output thì điều này luôn đồng
     * nghĩa JSON hỏng, nên chặn ngay ở đây thay vì để parser ném ra lỗi
     * "Unexpected EOF" chẳng nói lên điều gì.
     */
    class Truncated(val modelId: String, val outputTokens: Int?) : LlmException(
        "Model $modelId bị cắt ở giới hạn token" +
            (outputTokens?.let { " (đã sinh $it token)" } ?: "") +
            " — tăng trần token cho tác vụ này.",
    )

    class Refused(val modelId: String) : LlmException("Model $modelId từ chối yêu cầu này.")

    /**
     * Không có nội dung nào để đọc. Hay gặp với reasoning model: toàn bộ ngân
     * sách token rơi vào chain-of-thought, `content` trả về rỗng.
     */
    class EmptyContent(val modelId: String) : LlmException(
        "Model $modelId không trả về nội dung nào.",
    )

    /**
     * Chưa có nhà cung cấp nào để gọi. Tách khỏi [Transport] vì đây là lỗi vĩnh
     * viễn cho tới khi người dùng vào Cài đặt — worker thử lại bao nhiêu lần
     * cũng vậy, chỉ tốn pin và đẩy nguyên nhân thật ra xa.
     */
    class NotConfigured : LlmException(
        "Chưa cấu hình nhà cung cấp LLM — mở Cài đặt để thiết lập.",
    )

    /** HTTP 401/403 — key sai, hết hạn, hoặc không có quyền với model đang chọn. */
    class Unauthorized(val status: Int) : LlmException(
        "Nhà cung cấp từ chối API key (HTTP $status) — kiểm tra lại key trong Cài đặt.",
    )

    /**
     * HTTP 402 — hết credit. Phải là lỗi vĩnh viễn: tài khoản không tự có tiền
     * trở lại, nên retry chỉ tạo ra một vòng lặp im lặng đốt pin cho tới khi
     * người dùng nạp thêm.
     */
    class OutOfCredit : LlmException(
        "Tài khoản nhà cung cấp đã hết credit — nạp thêm rồi phân loại lại.",
    )

    /**
     * [status] là mã HTTP khi lỗi đến từ một response, null khi lỗi ở tầng dưới
     * (mạng đứt, timeout, không phân giải được tên miền).
     *
     * Nó tách ra thành field vì message là một câu tiếng Việt gửi thẳng lên UI:
     * ai cần biết 429 khác 400 chỗ nào — bake-off phân loại "lỗi của ta" với
     * "nhà cung cấp bận" — mà không có field này thì buộc phải regex câu tiếng
     * Việt đó, và câu chữ UI sẽ trở thành API mà không ai biết.
     */
    class Transport(
        message: String,
        cause: Throwable? = null,
        val status: Int? = null,
    ) : LlmException(message, cause)
}

/**
 * Thử lại cũng ra đúng kết quả đó cho tới khi người dùng làm gì đó (sửa Cài đặt,
 * nạp credit, sửa tay entry) — worker phải `failure()` chứ không `retry()`.
 *
 * Nằm ở một chỗ duy nhất là có chủ đích: trước đây ClassifyWorker và ReviewWorker
 * mỗi bên tự liệt kê danh sách này, nên thêm một lớp lỗi vĩnh viễn mà quên sửa cả
 * hai chỗ sẽ tạo ra vòng retry vô hạn người dùng không thấy. `when` không có
 * `else` khiến trình biên dịch bắt lỗi đó thay cho ta.
 */
val LlmException.isTerminal: Boolean
    get() = when (this) {
        is LlmException.Refused,
        is LlmException.Truncated,
        is LlmException.NotConfigured,
        is LlmException.Unauthorized,
        is LlmException.OutOfCredit,
        -> true
        // Model reasoning có thể tiêu hết ngân sách token vào chain-of-thought lần
        // này nhưng không phải lần sau; mạng và server bận thì đương nhiên tạm thời.
        is LlmException.EmptyContent,
        is LlmException.Transport,
        -> false
    }
