package com.loopassistant.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loopassistant.app.data.export.ImportSummary
import com.loopassistant.app.data.export.LoopDataExporter
import com.loopassistant.app.data.export.LoopDataImporter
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
import com.loopassistant.app.data.settings.CapturePreferences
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

sealed interface ExportState {
    data object Idle : ExportState
    data object Running : ExportState
    data class Done(val entryCount: Int) : ExportState
    data class Failure(val message: String) : ExportState
}

sealed interface ImportState {
    data object Idle : ImportState
    data object Running : ImportState
    data class Done(val summary: ImportSummary) : ImportState
    data class Failure(val message: String) : ImportState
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
    val bubbleEnabled: Boolean = false,
    val export: ExportState = ExportState.Idle,
    val import: ImportState = ImportState.Idle,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: LlmSettingsRepository,
    private val router: LlmClientRouter,
    private val ledger: LlmCallLedger,
    private val openRouterApi: OpenRouterHttpApi,
    private val capturePreferences: CapturePreferences,
    private val exporter: LoopDataExporter,
    private val importer: LoopDataImporter,
) : ViewModel() {

    /**
     * Thay thế toàn bộ dữ liệu hiện có. Màn hình phải xác nhận trước khi gọi —
     * ViewModel không phải chỗ chặn thao tác phá huỷ, nhưng nó là chỗ duy nhất
     * biết thao tác đã xong hay chưa.
     */
    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(import = ImportState.Running)
            val result = importer.readFrom(uri)
            _uiState.value = _uiState.value.copy(
                import = result.fold(
                    onSuccess = { ImportState.Done(it) },
                    onFailure = { ImportState.Failure(it.message ?: "Không đọc được file.") },
                ),
            )
        }
    }

    fun suggestedExportFileName(): String = exporter.suggestedFileName()

    /**
     * Uri do trình chọn file của hệ thống trả về — app không tự chọn chỗ lưu,
     * nên không cần quyền ghi bộ nhớ ngoài nào.
     */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(export = ExportState.Running)
            val result = exporter.writeTo(uri)
            _uiState.value = _uiState.value.copy(
                export = result.fold(
                    onSuccess = { ExportState.Done(it) },
                    onFailure = { ExportState.Failure(it.message ?: "Không ghi được file.") },
                ),
            )
        }
    }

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
        viewModelScope.launch {
            capturePreferences.bubbleEnabled.collect { enabled ->
                _uiState.value = _uiState.value.copy(bubbleEnabled = enabled)
            }
        }
    }

    /**
     * Chỉ ghi lựa chọn; việc bật/tắt service do màn hình làm vì nó cần Context
     * và phải chạy khi app còn ở tiền cảnh. Ghi ở đây để lựa chọn sống sót qua
     * lần khởi động sau — quyền vẽ đè có thể bị thu hồi, nhưng ý định của người
     * dùng thì không nên bị quên theo.
     */
    fun setBubbleEnabled(enabled: Boolean) {
        viewModelScope.launch { capturePreferences.setBubbleEnabled(enabled) }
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
