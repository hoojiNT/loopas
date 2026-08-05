package com.loopassistant.app.data.llm

/**
 * Nhà cung cấp được chọn lúc chạy, không phải lúc biên dịch — người dùng đổi
 * được trong Settings mà không cần build lại (mục "mỗi người tự nhập key riêng",
 * Giai đoạn 2 architecture.md).
 */
enum class LlmProvider(
    /**
     * Server chạy local không đòi xác thực; nhà cung cấp trên mạng thì có. Đặt ở
     * đây thay vì viết `if` trong [LlmConfig.isConfigured] để mỗi lần thêm
     * provider là phải trả lời câu hỏi này ngay tại chỗ khai báo.
     */
    val requiresApiKey: Boolean,
) {
    /** api.anthropic.com — `POST /v1/messages` */
    ANTHROPIC(requiresApiKey = true),

    /**
     * Bất cứ endpoint nào nói giao thức `POST /v1/chat/completions` của OpenAI:
     * LM Studio, Ollama, vLLM, và Cloudflare Workers AI. Cùng một client, chỉ
     * khác base URL / token / model id.
     */
    OPENAI_COMPAT(requiresApiKey = false),

    /**
     * openrouter.ai — cũng nói `chat/completions` nên dùng chung client với
     * [OPENAI_COMPAT], nhưng KHÔNG gộp làm một vì khác nhau ở *chính sách* chứ
     * không phải giao thức: bắt buộc có key, cần header attribution, và phải gửi
     * `provider.require_parameters` (xem [com.loopassistant.app.data.llm.dto.ProviderPreferences]).
     */
    OPENROUTER(requiresApiKey = true),
}

data class LlmConfig(
    val provider: LlmProvider,
    /** Kết thúc bằng `/` — đường dẫn endpoint sẽ được nối vào sau */
    val baseUrl: String,
    val apiKey: String,
    val classifyModel: String,
    val summarizeModel: String,
    val classifyMaxTokens: Int,
    val summarizeMaxTokens: Int,
) {
    fun modelFor(task: LlmTask): String = when (task) {
        LlmTask.CLASSIFY -> classifyModel
        LlmTask.SUMMARIZE -> summarizeModel
    }

    fun maxTokensFor(task: LlmTask): Int = when (task) {
        LlmTask.CLASSIFY -> classifyMaxTokens
        LlmTask.SUMMARIZE -> summarizeMaxTokens
    }

    /** Nối endpoint vào base URL, chịu được cả trường hợp thiếu/thừa dấu `/` */
    fun endpoint(path: String): String = baseUrl.trimEnd('/') + "/" + path.trimStart('/')

    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() &&
            classifyModel.isNotBlank() &&
            (apiKey.isNotBlank() || !provider.requiresApiKey)

    companion object {
        /**
         * Trần token cho bất kỳ đích nào có thể là model reasoning — hiện là
         * preset local và preset OpenRouter. Model reasoning tiêu phần lớn ngân
         * sách cho chain-of-thought trước khi viết chữ đầu tiên của câu trả lời.
         * Đo thực tế trên bonsai-27b: 1869/1976 token là suy luận — đặt 512 thì
         * `content` trả về rỗng.
         */
        const val LOCAL_DEFAULT_MAX_TOKENS = 4096

        fun anthropic(apiKey: String = "") = LlmConfig(
            provider = LlmProvider.ANTHROPIC,
            baseUrl = "https://api.anthropic.com/",
            apiKey = apiKey,
            // Model tiering theo mục 3.3 architecture.md: phân loại là tác vụ
            // đơn giản nên dùng model rẻ; chỉ tổng hợp pattern mới cần model mạnh.
            classifyModel = "claude-haiku-4-5",
            summarizeModel = "claude-sonnet-4-5",
            classifyMaxTokens = 1024,
            summarizeMaxTokens = 2048,
        )

        /**
         * LM Studio mặc định. `10.0.2.2` là alias tới loopback của máy host khi
         * chạy trên emulator Android, nên server bind `127.0.0.1` vẫn tới được —
         * không cần bật "Serve on Local Network".
         *
         * Cảnh báo đã gặp thật: NAT user-mode của emulator ngắt kết nối khi
         * server im lặng quá lâu (đo được: đứt sau 32 giây trong lúc model đang
         * suy luận). Với model chậm, dựng tunnel bỏ qua NAT rồi trỏ vào loopback
         * của chính thiết bị:
         *
         *     adb reverse tcp:1234 tcp:1234
         *     baseUrl = "http://127.0.0.1:1234/v1/"
         */
        fun lmStudio(
            baseUrl: String = "http://10.0.2.2:1234/v1/",
            classifyModel: String = "",
            summarizeModel: String = classifyModel,
        ) = LlmConfig(
            provider = LlmProvider.OPENAI_COMPAT,
            baseUrl = baseUrl,
            apiKey = "",
            classifyModel = classifyModel,
            summarizeModel = summarizeModel,
            classifyMaxTokens = LOCAL_DEFAULT_MAX_TOKENS,
            summarizeMaxTokens = LOCAL_DEFAULT_MAX_TOKENS,
        )

        /**
         * OpenRouter — một key vào được vài trăm model, nên đây là chỗ rẻ nhất để
         * so sánh model mà không phải mở tài khoản ở từng nhà.
         *
         * Tiering theo mục 3.3 architecture.md, giá đo tháng 8/2026 (USD/1M token):
         * classify $0.10 in / $0.40 out, summarize $0.25 in / $0.95 out. Một lần
         * phân loại ≈ 700 token vào + 200 token ra ≈ $0.00018 — tức $10 credit đủ
         * cho khoảng 55.000 entry. Chi phí không phải ràng buộc ở quy mô cá nhân.
         */
        fun openRouter(apiKey: String = "") = LlmConfig(
            provider = LlmProvider.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1/",
            apiKey = apiKey,
            classifyModel = "google/gemini-2.5-flash-lite",
            summarizeModel = "deepseek/deepseek-chat-v3.1",
            // Rộng như preset local, và vì đúng lý do đó: OpenRouter route sang
            // model reasoning được, mà chúng tiêu gần hết ngân sách token cho
            // chain-of-thought trước khi viết chữ đầu tiên. Bake-off run 1 và
            // run 2 đo được gpt-oss-20b và deepseek-v4-flash bị cắt ở đúng
            // 1024/1025 token — giới hạn cấu hình, không phải giới hạn model.
            // Đây là trần, không phải mức tiêu: model không reasoning vẫn dừng
            // ở ~200 token nên chi phí thực tế không đổi.
            classifyMaxTokens = LOCAL_DEFAULT_MAX_TOKENS,
            summarizeMaxTokens = 2048,
        )

        /**
         * Cloudflare Workers AI phơi ra endpoint OpenAI-compatible, nên dùng
         * chung client với LM Studio — chỉ khác base URL, Bearer token và id model.
         */
        fun workersAi(
            accountId: String,
            apiToken: String = "",
            classifyModel: String = "@cf/meta/llama-3.1-8b-instruct",
            summarizeModel: String = "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
        ) = LlmConfig(
            provider = LlmProvider.OPENAI_COMPAT,
            baseUrl = "https://api.cloudflare.com/client/v4/accounts/$accountId/ai/v1/",
            apiKey = apiToken,
            classifyModel = classifyModel,
            summarizeModel = summarizeModel,
            classifyMaxTokens = 1024,
            summarizeMaxTokens = 2048,
        )
    }
}
