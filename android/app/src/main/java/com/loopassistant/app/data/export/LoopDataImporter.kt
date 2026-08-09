package com.loopassistant.app.data.export

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.loopassistant.app.data.local.LlmCallDao
import com.loopassistant.app.data.local.LlmCallEntity
import com.loopassistant.app.data.local.LoopAssistantDatabase
import com.loopassistant.app.data.local.LoopDao
import com.loopassistant.app.data.local.LoopEntity
import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.LoopEntryEntity
import com.loopassistant.app.data.local.LoopReviewDao
import com.loopassistant.app.data.local.LoopReviewEntity
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopStatus
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.domain.loop.ReviewCadence
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Số bản ghi đã nạp, để màn hình nói được một câu cụ thể thay vì "xong" */
data class ImportSummary(val loops: Int, val entries: Int, val reviews: Int, val llmCalls: Int)

/**
 * Nạp lại dữ liệu từ một file [LoopDataExporter] đã xuất.
 *
 * **Ngữ nghĩa là thay thế toàn bộ**, không phải nhập chồng. Đây là một quyết
 * định sản phẩm, không phải một giới hạn kỹ thuật: mục tiêu của nó là khôi phục
 * sau khi mất máy, và "thay thế" không có ca xung đột nào để xử lý sai. Nhập
 * chồng (gộp hai máy) kéo theo trùng id, trùng nhãn loop và xung đột giữa phán
 * quyết tay với phán quyết model — tức là một cơ chế merge, không phải một nút
 * bấm. Nếu sau này cần, nó phải là một hàm riêng chứ không phải một cờ ở đây,
 * vì hai đường đi có tập lỗi hoàn toàn khác nhau.
 */
@Singleton
class LoopDataImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LoopAssistantDatabase,
    private val loopDao: LoopDao,
    private val entryDao: LoopEntryDao,
    private val reviewDao: LoopReviewDao,
    private val llmCallDao: LlmCallDao,
) {
    // ignoreUnknownKeys: một file xuất từ bản app mới hơn vẫn nạp được phần nó
    // hiểu, thay vì hỏng hoàn toàn vì một field lạ. formatVersion mới là chốt
    // chặn cho những thay đổi thật sự phá vỡ tương thích.
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun readFrom(uri: Uri): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)
                ?.use { it.readBytes().decodeToString() }
                ?: error("Không mở được file để đọc.")

            val document = runCatching { json.decodeFromString<LoopDataExport>(text) }
                .getOrElse { error("File không đúng định dạng bản xuất của Loop Assistant.") }

            if (document.formatVersion > LoopDataExport.FORMAT_VERSION) {
                error(
                    "File được tạo bởi bản app mới hơn (định dạng " +
                        "${document.formatVersion}). Cập nhật app rồi thử lại.",
                )
            }

            // Một transaction cho cả xoá lẫn nạp: nếu hỏng giữa chừng thì người
            // dùng còn nguyên dữ liệu cũ, thay vì mất sạch và chưa có gì thay thế
            // — đúng cái mà tính năng này sinh ra để chống.
            database.withTransaction {
                llmCallDao.deleteAll()
                reviewDao.deleteAll()
                entryDao.deleteAll()
                loopDao.deleteAll()

                document.loops.forEach { loopDao.insert(it.toEntity()) }
                document.entries.forEach { entryDao.insert(it.toEntity()) }
                document.reviews.forEach { reviewDao.insert(it.toEntity()) }
                document.llmCalls.forEach { llmCallDao.insert(it.toEntity()) }
            }

            ImportSummary(
                loops = document.loops.size,
                entries = document.entries.size,
                reviews = document.reviews.size,
                llmCalls = document.llmCalls.size,
            )
        }
    }
}

private fun LoopExport.toEntity() = LoopEntity(
    id = id,
    label = label,
    // Tính lại thay vì tin vào file: cột này có unique index và là lưới chống
    // trùng loop. Một file sửa tay có normalizedLabel lệch với label sẽ phá
    // đúng cái lưới đó theo cách không nhìn thấy được.
    normalizedLabel = Loop.normalizeLabel(label),
    createdAt = Instant.parse(createdAt),
    status = enumValueOf<LoopStatus>(status),
)

private fun LoopEntryExport.toEntity() = LoopEntryEntity(
    id = id,
    createdAt = Instant.parse(createdAt),
    rawTranscript = rawTranscript,
    loopId = loopId,
    loopType = loopType?.let { enumValueOf<LoopType>(it) },
    interventionLevel = interventionLevel?.let { enumValueOf<InterventionLevel>(it) },
    stateRetained = stateRetained,
    hasFeedbackSignal = hasFeedbackSignal,
    adjustsBasedOnFeedback = adjustsBasedOnFeedback,
    summary = summary,
    classifiedByModel = classifiedByModel,
    source = source?.let { enumValueOf<ClassificationSource>(it) },
)

private fun LoopReviewExport.toEntity() = LoopReviewEntity(
    id = id,
    cadence = enumValueOf<ReviewCadence>(cadence),
    periodStart = Instant.parse(periodStart),
    periodEnd = Instant.parse(periodEnd),
    createdAt = Instant.parse(createdAt),
    entryCount = entryCount,
    summary = summary,
    generatedByModel = generatedByModel,
)

private fun LlmCallExport.toEntity() = LlmCallEntity(
    id = id,
    createdAt = Instant.parse(createdAt),
    task = task,
    provider = provider,
    modelId = modelId,
    inputTokens = inputTokens,
    outputTokens = outputTokens,
    reasoningTokens = reasoningTokens,
    cachedInputTokens = cachedInputTokens,
    costUsd = costUsd,
    latencyMs = latencyMs,
)
