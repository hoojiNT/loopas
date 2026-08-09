package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Một bản tổng kết theo [ReviewCadence] — kết quả của việc gộp nhiều
 * [LoopEntry] vào **một** lệnh gọi LLM duy nhất.
 *
 * Lý do lưu lại thay vì hiển thị rồi bỏ: mỗi bản là một lệnh gọi model mạnh
 * (mục 3.3 architecture.md, model tiering), sinh lại tốn tiền thật. Và bản
 * thân chuỗi review theo thời gian mới cho thấy pattern ở cấp quý.
 */
data class LoopReview(
    val id: String,
    val cadence: ReviewCadence,
    val periodStart: Instant,
    val periodEnd: Instant,
    val createdAt: Instant,
    /** Số entry đã đưa vào lệnh gọi — để biết bản tổng kết dựa trên bao nhiêu dữ liệu */
    val entryCount: Int,
    val summary: String,
    /** Model thật sự đã trả lời, phục vụ theo dõi chi phí — xem [LoopClassification.classifiedByModel] */
    val generatedByModel: String?,
)

/** Kết quả thô một lần gọi SUMMARIZE, trước khi tầng data gắn thành [LoopReview] */
data class ReviewOutcome(
    val summary: String,
    val modelId: String,
)

interface LoopReviewRepository {
    fun observeReviews(): Flow<List<LoopReview>>

    suspend fun save(review: LoopReview)

    /** Lần chạy gần nhất của một cadence, null nếu chưa từng chạy */
    suspend fun latest(cadence: ReviewCadence): LoopReview?
}
