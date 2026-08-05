package com.loopassistant.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.loopassistant.app.BuildConfig
import com.loopassistant.app.data.llm.LlmConfig
import com.loopassistant.app.data.llm.LlmProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.llmDataStore: DataStore<Preferences> by preferencesDataStore(name = "llm_settings")

/**
 * Cấu hình nhà cung cấp LLM, lưu bằng DataStore để đổi được lúc chạy.
 *
 * Ghi chú bảo mật: API key nằm trong file riêng của app (sandbox Android bảo vệ
 * khỏi app khác), KHÔNG được mã hoá tại chỗ. Vẫn tốt hơn hẳn cách cũ — trước đây
 * key được nhúng vào `BuildConfig`, tức nằm thẳng trong APK và ai giải nén cũng
 * đọc được. Nếu sau này cần chống cả trường hợp thiết bị bị root, hãy bọc thêm
 * một lớp mã hoá ở đây; interface không phải đổi.
 */
@Singleton
class LlmSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val config: Flow<LlmConfig> = context.llmDataStore.data.map { it.toConfig() }

    suspend fun current(): LlmConfig = config.first()

    suspend fun update(config: LlmConfig) {
        context.llmDataStore.edit { prefs ->
            prefs[Keys.PROVIDER] = config.provider.name
            prefs[Keys.BASE_URL] = config.baseUrl
            prefs[Keys.API_KEY] = config.apiKey
            prefs[Keys.CLASSIFY_MODEL] = config.classifyModel
            prefs[Keys.SUMMARIZE_MODEL] = config.summarizeModel
            prefs[Keys.CLASSIFY_MAX_TOKENS] = config.classifyMaxTokens
            prefs[Keys.SUMMARIZE_MAX_TOKENS] = config.summarizeMaxTokens
        }
    }

    private fun Preferences.toConfig(): LlmConfig {
        val stored = this[Keys.PROVIDER]?.let { name ->
            LlmProvider.entries.firstOrNull { it.name == name }
        } ?: return defaultConfig()

        val fallback = when (stored) {
            LlmProvider.ANTHROPIC -> LlmConfig.anthropic()
            LlmProvider.OPENAI_COMPAT -> LlmConfig.lmStudio()
            LlmProvider.OPENROUTER -> LlmConfig.openRouter()
        }
        return LlmConfig(
            provider = stored,
            baseUrl = this[Keys.BASE_URL] ?: fallback.baseUrl,
            apiKey = this[Keys.API_KEY] ?: "",
            classifyModel = this[Keys.CLASSIFY_MODEL] ?: fallback.classifyModel,
            summarizeModel = this[Keys.SUMMARIZE_MODEL] ?: fallback.summarizeModel,
            classifyMaxTokens = this[Keys.CLASSIFY_MAX_TOKENS] ?: fallback.classifyMaxTokens,
            summarizeMaxTokens = this[Keys.SUMMARIZE_MAX_TOKENS] ?: fallback.summarizeMaxTokens,
        )
    }

    private object Keys {
        val PROVIDER = stringPreferencesKey("provider")
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val CLASSIFY_MODEL = stringPreferencesKey("classify_model")
        val SUMMARIZE_MODEL = stringPreferencesKey("summarize_model")
        val CLASSIFY_MAX_TOKENS = intPreferencesKey("classify_max_tokens")
        val SUMMARIZE_MAX_TOKENS = intPreferencesKey("summarize_max_tokens")
    }

    companion object {
        /**
         * Debug trỏ vào LM Studio để dev không đốt credit; release trỏ vào
         * Anthropic. Cả hai đều đổi được trong Settings — đây chỉ là điểm khởi đầu.
         */
        fun defaultConfig(): LlmConfig =
            if (BuildConfig.DEBUG) LlmConfig.lmStudio() else LlmConfig.anthropic()
    }
}
