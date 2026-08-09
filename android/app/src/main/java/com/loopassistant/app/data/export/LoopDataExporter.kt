package com.loopassistant.app.data.export

import android.content.Context
import android.net.Uri
import com.loopassistant.app.BuildConfig
import com.loopassistant.app.data.local.LlmCallDao
import com.loopassistant.app.data.local.LoopDao
import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.LoopReviewDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Xuất toàn bộ dữ liệu cục bộ ra một file JSON do người dùng chọn chỗ lưu.
 *
 * Vì sao đây không phải tính năng phụ: app là local-first, không sync, và
 * `allowBackup="true"` trong manifest chỉ là auto-backup của Android — nó không
 * do app kiểm soát, chỉ chạy nếu người dùng đã bật Google backup, và không phải
 * một đường để người dùng **lấy dữ liệu của mình ra**. Không có hàm này thì đổi
 * máy là mất sạch, mà giá trị của sản phẩm lại tích luỹ theo thời gian
 * (`LoopHealth` cần nhiều entry trên cùng một loop mới có nghĩa). Mất dữ liệu ở
 * đây không chỉ là mất dữ liệu, nó là mất lý do quay lại.
 */
@Singleton
class LoopDataExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val loopDao: LoopDao,
    private val entryDao: LoopEntryDao,
    private val reviewDao: LoopReviewDao,
    private val llmCallDao: LlmCallDao,
) {
    // prettyPrint vì file này người dùng phải mở ra đọc được — đó là nửa còn lại
    // của việc "dữ liệu là của bạn", và nó cũng là thứ giúp báo lỗi khi import
    // sai sau này.
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    /** Tên gợi ý cho trình chọn file. Có ngày để nhiều bản backup không đè nhau. */
    fun suggestedFileName(now: Instant = Instant.now()): String =
        "loop-assistant-${now.toString().substringBefore('T')}.json"

    /**
     * @return số entry đã ghi, để màn hình nói được một câu cụ thể thay vì "xong".
     *   Một bản backup rỗng và một bản backup hỏng trông giống hệt nhau nếu chỉ
     *   báo thành công.
     */
    suspend fun writeTo(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val document = build()
            context.contentResolver.openOutputStream(uri, "wt")
                ?.use { it.write(json.encodeToString(document).toByteArray()) }
                ?: error("Không mở được file để ghi.")
            document.entries.size
        }
    }

    private suspend fun build(): LoopDataExport = LoopDataExport(
        exportedAt = Instant.now().toString(),
        appVersion = BuildConfig.VERSION_NAME,
        loops = loopDao.getAllOnce().map {
            LoopExport(
                id = it.id,
                label = it.label,
                normalizedLabel = it.normalizedLabel,
                createdAt = it.createdAt.toString(),
                status = it.status.name,
            )
        },
        entries = entryDao.getAllOnce().map {
            LoopEntryExport(
                id = it.id,
                createdAt = it.createdAt.toString(),
                rawTranscript = it.rawTranscript,
                loopId = it.loopId,
                loopType = it.loopType?.name,
                interventionLevel = it.interventionLevel?.name,
                stateRetained = it.stateRetained,
                hasFeedbackSignal = it.hasFeedbackSignal,
                adjustsBasedOnFeedback = it.adjustsBasedOnFeedback,
                summary = it.summary,
                classifiedByModel = it.classifiedByModel,
                source = it.source?.name,
            )
        },
        reviews = reviewDao.getAllOnce().map {
            LoopReviewExport(
                id = it.id,
                cadence = it.cadence.name,
                periodStart = it.periodStart.toString(),
                periodEnd = it.periodEnd.toString(),
                createdAt = it.createdAt.toString(),
                entryCount = it.entryCount,
                summary = it.summary,
                generatedByModel = it.generatedByModel,
            )
        },
        llmCalls = llmCallDao.getAllOnce().map {
            LlmCallExport(
                id = it.id,
                createdAt = it.createdAt.toString(),
                task = it.task,
                provider = it.provider,
                modelId = it.modelId,
                inputTokens = it.inputTokens,
                outputTokens = it.outputTokens,
                reasoningTokens = it.reasoningTokens,
                cachedInputTokens = it.cachedInputTokens,
                costUsd = it.costUsd,
                latencyMs = it.latencyMs,
            )
        },
    )
}
