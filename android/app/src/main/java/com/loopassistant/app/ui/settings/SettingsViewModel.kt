package com.loopassistant.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.data.llm.LlmClientRouter
import com.loopassistant.app.data.llm.LlmConfig
import com.loopassistant.app.data.llm.LlmProvider
import com.loopassistant.app.data.llm.LlmRequest
import com.loopassistant.app.data.llm.LlmTask
import com.loopassistant.app.data.llm.OpenRouterHttpApi
import com.loopassistant.app.data.llm.toLlmException
import com.loopassistant.app.data.local.LlmSpendByModel
import com.loopassistant.app.data.local.LlmSpendTotal
import com.loopassistant.app.data.repository.LlmCallLedger
import com.loopassistant.app.data.settings.LlmSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.system.measureTimeMillis

enum class LlmPreset(val labelVi: String) {
    ANTHROPIC("Anthropic"),
    OPEN_ROUTER("OpenRouter"),
    LM_STUDIO("LM Studio (máy local)"),
    WORKERS_AI("Cloudflare Workers AI"),
    CUSTOM("Tuỳ chỉnh"),
}

sealed interface ConnectionTest {
    data object Idle : ConnectionTest
    data object Running : ConnectionTest
    data class Success(val modelId: String, val elapsedMs: Long) : ConnectionTest
    data class Failure(val message: String) : ConnectionTest
}

/** Số dư nhà cung cấp công nhận, đối chiếu với sổ `llm_calls` vốn chỉ là cận dưới */
sealed interface CreditBalance {
    data object Idle : CreditBalance
    data object Running : CreditBalance
    data class Known(val usedUsd: Double?, val remainingUsd: Double?) : CreditBalance
    data class Failure(val message: String) : CreditBalance
}

data class SettingsUiState(
    val config: LlmConfig = LlmSettingsRepository.defaultConfig(),
    val preset: LlmPreset = LlmPreset.CUSTOM,
    val connectionTest: ConnectionTest = ConnectionTest.Idle,
    val saved: Boolean = false,
    val spend: LlmSpendTotal = LlmSpendTotal(0, null, 0, 0, 0),
    val spendByModel: List<LlmSpendByModel> = emptyList(),
    val creditBalance: CreditBalance = CreditBalance.Idle,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: LlmSettingsRepository,
    private val router: LlmClientRouter,
    private val ledger: LlmCallLedger,
    private val openRouterApi: OpenRouterHttpApi,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState

    init {
        viewModelScope.launch {
            val stored = settings.current()
            _uiState.value = _uiState.value.copy(config = stored, preset = stored.detectPreset())
        }
        viewModelScope.launch {
            ledger.total.collect { total -> _uiState.value = _uiState.value.copy(spend = total) }
        }
        viewModelScope.launch {
            ledger.byModel.collect { rows -> _uiState.value = _uiState.value.copy(spendByModel = rows) }
        }
    }

    /**
     * Sổ `llm_calls` chỉ đếm những lượt gọi app này thực hiện và thành công, nên
     * nó luôn thấp hơn thực tế. Nút này hỏi thẳng OpenRouter còn bao nhiêu.
     */
    fun refreshCreditBalance() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(creditBalance = CreditBalance.Running)
            val config = _uiState.value.config
            val result = runCatching {
                openRouterApi.key(
                    url = config.endpoint("key"),
                    headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
                )
            }
            _uiState.value = _uiState.value.copy(
                creditBalance = result.fold(
                    onSuccess = {
                        CreditBalance.Known(
                            usedUsd = it.data?.usage,
                            remainingUsd = it.data?.limit_remaining,
                        )
                    },
                    onFailure = { CreditBalance.Failure(it.toLlmException().message ?: "Không rõ lỗi") },
                ),
            )
        }
    }

    fun applyPreset(preset: LlmPreset) {
        val current = _uiState.value.config
        val config = when (preset) {
            LlmPreset.ANTHROPIC -> LlmConfig.anthropic(apiKey = current.apiKey)
            LlmPreset.OPEN_ROUTER -> LlmConfig.openRouter(apiKey = current.apiKey)
            LlmPreset.LM_STUDIO -> LlmConfig.lmStudio(classifyModel = current.classifyModel)
            LlmPreset.WORKERS_AI -> LlmConfig.workersAi(accountId = "", apiToken = current.apiKey)
            LlmPreset.CUSTOM -> current
        }
        _uiState.value = _uiState.value.copy(
            config = config,
            preset = preset,
            connectionTest = ConnectionTest.Idle,
            saved = false,
        )
    }

    fun edit(transform: (LlmConfig) -> LlmConfig) {
        _uiState.value = _uiState.value.copy(
            config = transform(_uiState.value.config),
            connectionTest = ConnectionTest.Idle,
            saved = false,
        )
    }

    fun save() {
        viewModelScope.launch {
            settings.update(_uiState.value.config)
            _uiState.value = _uiState.value.copy(saved = true)
        }
    }

    /**
     * Gọi thật một lượt với cấu hình đang hiển thị (kể cả khi chưa lưu).
     *
     * Đây là thứ duy nhất phân biệt "sai cấu hình" với "model đang nghĩ": một
     * reasoning model chạy local có thể im lặng vài phút, không có nút này thì
     * không cách nào biết nó đang chạy hay đã hỏng.
     */
    fun testConnection() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(connectionTest = ConnectionTest.Running)
            val config = _uiState.value.config
            var result: Result<String>
            val elapsed = measureTimeMillis {
                result = router.complete(
                    LlmRequest(
                        task = LlmTask.CLASSIFY,
                        systemPrompt = "Reply with the single word OK.",
                        userMessage = "ping",
                    ),
                    config,
                ).map { it.modelId }
            }
            _uiState.value = _uiState.value.copy(
                connectionTest = result.fold(
                    onSuccess = { ConnectionTest.Success(it, elapsed) },
                    onFailure = { ConnectionTest.Failure(it.message ?: "Không rõ lỗi") },
                ),
            )
        }
    }

    private fun LlmConfig.detectPreset(): LlmPreset = when {
        provider == LlmProvider.ANTHROPIC -> LlmPreset.ANTHROPIC
        provider == LlmProvider.OPENROUTER -> LlmPreset.OPEN_ROUTER
        baseUrl.contains("cloudflare.com") -> LlmPreset.WORKERS_AI
        baseUrl.contains("10.0.2.2") || baseUrl.contains("localhost") -> LlmPreset.LM_STUDIO
        else -> LlmPreset.CUSTOM
    }
}
