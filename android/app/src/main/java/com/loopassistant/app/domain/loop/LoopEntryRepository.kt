package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow
import java.time.Instant

interface LoopEntryRepository {
    /**
     * Toàn bộ entry, không giới hạn — nguồn để [ObserveLoopOverview] dựng
     * [LoopHealth] cho mọi loop trong một lần đọc thay vì truy vấn lặp theo loop.
     */
    fun observeAllEntries(): Flow<List<LoopEntry>>

    fun observeEntriesForLoop(loopId: String): Flow<List<LoopEntry>>

    /**
     * Tìm trong transcript và bản tóm tắt. Chuỗi rỗng trả về toàn bộ, nên màn
     * hình lịch sử chỉ cần một nguồn dữ liệu cho cả hai chế độ (duyệt và tìm).
     */
    fun searchEntries(query: String): Flow<List<LoopEntry>>

    suspend fun getEntry(entryId: String): LoopEntry?

    /**
     * Thời điểm ghi nhận cũ nhất, null khi chưa có gì. Mốc để biết một cadence
     * chưa từng review lần nào đã tới hạn chạy lần đầu chưa —
     * [ReviewCadence.isCatchUpDue].
     */
    suspend fun oldestEntryAt(): Instant?

    /**
     * Entry trong một khoảng thời gian — nguồn dữ liệu cho một lần review theo
     * [ReviewCadence]. Đọc một lần rồi gộp thành 1 lệnh gọi LLM duy nhất,
     * đúng mục "Batch theo thời gian" (3.3 architecture.md).
     */
    suspend fun getEntriesBetween(from: Instant, to: Instant): List<LoopEntry>

    /**
     * Lưu entry ngay lập tức với `classification = null` và trả về liền —
     * việc phân loại đi tiếp ở nền. Ghi nhận không bao giờ được chờ LLM: nhà
     * cung cấp có thể mất vài phút, hoặc không có mạng.
     */
    suspend fun submitTranscript(transcript: String): Result<LoopEntry>

    /** Ghi kết quả phân loại vào một entry đã lưu (worker nền gọi) */
    suspend fun applyClassification(
        entryId: String,
        loopId: String?,
        classification: LoopClassification,
    )

    /**
     * Ghi một phán quyết sửa tay ([ManualVerdict]) và giữ nguyên `loopId` hiện
     * tại — gom cụm là một quyết định riêng ([assignToLoop]), không phải hệ quả
     * của việc gắn nhãn. Đọc lại loopId trong repository thay vì nhận từ UI để
     * một màn hình mở lâu không ghi đè bằng dữ liệu đã cũ.
     */
    suspend fun applyManualVerdict(entryId: String, verdict: ManualVerdict)

    /** Gắn entry vào một loop, hoặc trả về hàng chờ chưa gom nhóm khi `loopId = null` */
    suspend fun assignToLoop(entryId: String, loopId: String?)

    /**
     * Xoá phán quyết cũ rồi xếp lại hàng chờ phân loại.
     *
     * Cần xoá trước vì `ClassifyWorker` cố tình bỏ qua entry đã có phán quyết
     * (để một worker cũ còn nằm chờ không ghi đè phán quyết người dùng). Ở đây
     * chính người dùng yêu cầu chạy lại, nên xoá là cách nói "lần này thì được"
     * mà không phải nới lỏng lưới an toàn kia.
     */
    suspend fun requestReclassification(entryId: String)

    /**
     * Xếp lại hàng chờ cho **mọi** entry chưa phân loại, trả về số entry đã xếp.
     *
     * Đây là đường thoát khi nguyên nhân là chung chứ không phải riêng từng
     * entry — điển hình là chưa cấu hình nhà cung cấp lúc chạy lần đầu: mọi ghi
     * nhận từ trước đó đều nằm lại, và bắt người dùng chạm từng cái là hình phạt
     * cho một lỗi cấu hình mà họ vừa sửa xong.
     */
    suspend fun retryAllUnclassified(): Int

    /** Xoá hẳn một ghi nhận — lối thoát cho transcript rác do nhận nhầm giọng nói */
    suspend fun delete(entryId: String)
}
