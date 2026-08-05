package com.loopassistant.app.data.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmConfigTest {

    @Test
    fun `anthropic preset tiers models by task`() {
        val config = LlmConfig.anthropic(apiKey = "sk-test")

        // Mục 3.3 architecture.md: phân loại là tác vụ đơn giản → model rẻ;
        // chỉ phát hiện pattern qua nhiều entry mới cần model mạnh.
        assertEquals("claude-haiku-4-5", config.modelFor(LlmTask.CLASSIFY))
        assertEquals("claude-sonnet-4-5", config.modelFor(LlmTask.SUMMARIZE))
    }

    @Test
    fun `local preset budgets far more tokens than the cloud preset`() {
        val local = LlmConfig.lmStudio(classifyModel = "some-model")
        val cloud = LlmConfig.anthropic(apiKey = "sk-test")

        // Reasoning model chạy local tiêu phần lớn ngân sách cho chain-of-thought
        // trước khi viết chữ đầu tiên của câu trả lời — đo được 1869/1976 token.
        assertTrue(
            "Trần token local (${local.maxTokensFor(LlmTask.CLASSIFY)}) phải lớn hơn cloud",
            local.maxTokensFor(LlmTask.CLASSIFY) > cloud.maxTokensFor(LlmTask.CLASSIFY),
        )
        assertTrue(local.maxTokensFor(LlmTask.CLASSIFY) >= 1976)
    }

    @Test
    fun `lm studio preset points at the host loopback address seen from the emulator`() {
        // Emulator KHÔNG thấy 127.0.0.1 của host — 10.0.2.2 mới là địa chỉ đúng.
        assertTrue(LlmConfig.lmStudio().baseUrl.contains("10.0.2.2"))
    }

    @Test
    fun `workers ai reuses the openai-compatible client`() {
        val config = LlmConfig.workersAi(accountId = "acc123", apiToken = "cf-token")

        assertEquals(LlmProvider.OPENAI_COMPAT, config.provider)
        assertEquals(
            "https://api.cloudflare.com/client/v4/accounts/acc123/ai/v1/",
            config.baseUrl,
        )
    }

    @Test
    fun `endpoint joins base url regardless of slashes`() {
        val withSlash = LlmConfig.lmStudio(baseUrl = "http://10.0.2.2:1234/v1/")
        val withoutSlash = LlmConfig.lmStudio(baseUrl = "http://10.0.2.2:1234/v1")

        assertEquals("http://10.0.2.2:1234/v1/chat/completions", withSlash.endpoint("chat/completions"))
        assertEquals("http://10.0.2.2:1234/v1/chat/completions", withoutSlash.endpoint("chat/completions"))
        assertEquals("http://10.0.2.2:1234/v1/chat/completions", withSlash.endpoint("/chat/completions"))
    }

    @Test
    fun `anthropic without a key is not configured`() {
        assertFalse(LlmConfig.anthropic(apiKey = "").isConfigured)
        assertTrue(LlmConfig.anthropic(apiKey = "sk-test").isConfigured)
    }

    @Test
    fun `local server needs no key but does need a model`() {
        // Server chạy local thường không xác thực — đừng bắt nhập key giả.
        assertTrue(LlmConfig.lmStudio(classifyModel = "some-model").isConfigured)
        assertFalse(LlmConfig.lmStudio(classifyModel = "").isConfigured)
    }

    @Test
    fun `openrouter tiers models by task`() {
        val config = LlmConfig.openRouter(apiKey = "sk-or-test")

        assertEquals("google/gemini-2.5-flash-lite", config.modelFor(LlmTask.CLASSIFY))
        assertEquals("deepseek/deepseek-chat-v3.1", config.modelFor(LlmTask.SUMMARIZE))
        assertEquals("https://openrouter.ai/api/v1/chat/completions", config.endpoint("chat/completions"))
    }

    @Test
    fun `openrouter without a key is not configured`() {
        // Đây là điểm khác biệt so với LM Studio, và là lý do OPENROUTER phải là
        // một provider riêng chứ không gộp vào OPENAI_COMPAT: nếu gộp, config
        // thiếu key vẫn được coi là hợp lệ và mọi lần ghi nhận đều ăn 401.
        assertFalse(LlmConfig.openRouter(apiKey = "").isConfigured)
        assertTrue(LlmConfig.openRouter(apiKey = "sk-or-test").isConfigured)
    }
}
