package com.loopassistant.app.domain.loop

import java.time.Instant

/**
 * Một [Loop] kèm sức khỏe đã tổng hợp — thứ màn hình chính thực sự cần hiển thị.
 *
 * Danh sách entry phẳng không trả lời được câu hỏi của framework ("loop nào
 * đang mắc kẹt?"), vì phán quyết per-entry chỉ là ảnh chụp. Ghép [Loop] với
 * [LoopHealth] mới đưa được cảnh báo cấp vòng lặp ra trước mắt người dùng.
 */
data class LoopSummary(
    val loop: Loop,
    val health: LoopHealth,
    /** Null khi loop chưa có entry nào — chỉ xảy ra với loop tạo tay */
    val lastEntryAt: Instant?,
) {
    /**
     * Loop đáng được nhìn tới trước. Hai tín hiệu này chính là thứ framework
     * muốn chặn: cố gắng lặp đi lặp lại ở cấp EXECUTION, hoặc trượt dần từ
     * growth sang decay.
     */
    val needsAttention: Boolean
        get() = health.stuckAtExecution || health.trend == LoopTrend.WORSENING
}

/**
 * Toàn cảnh màn hình chính: các loop đang chạy, và những entry chưa thuộc về
 * loop nào.
 */
data class LoopOverview(
    val loops: List<LoopSummary>,
    /**
     * Loop đã dừng hẳn. Vẫn phải hiện ra được: lưu trữ là một can thiệp cấp
     * [InterventionLevel.EXISTENCE], tức một quyết định — giấu nó đi thì người
     * dùng không xem lại được mình đã quyết dừng những gì, và cũng không còn
     * đường nào mở lại một loop đóng nhầm.
     */
    val archivedLoops: List<LoopSummary>,
    /**
     * Entry có `loopId == null` — hoặc chưa phân loại (bị [InputPreFilter] lọc,
     * lỗi mạng), hoặc sinh ra trước khi khái niệm [Loop] tồn tại. Không được
     * giấu đi: đây đúng là hàng chờ review thủ công.
     */
    val ungroupedEntries: List<LoopEntry>,
)
