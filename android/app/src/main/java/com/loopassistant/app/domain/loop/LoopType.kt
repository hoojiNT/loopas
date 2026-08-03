package com.loopassistant.app.domain.loop

/**
 * Ba loại vòng lặp trong framework self-improvement.
 *
 * Phân loại này KHÔNG dựa trên nội dung hoạt động (ăn, học, làm việc...)
 * mà dựa trên cấu trúc phản hồi của vòng lặp đó — cùng một hoạt động
 * (ví dụ "đọc sách") có thể là GROWTH hoặc DECAY tùy vào việc có feedback
 * loop thật hay không.
 */
enum class LoopType {
    /**
     * Giữ hệ thống sống, không cần tối ưu — chỉ cần không fail.
     * Ví dụ: ăn, ngủ, vệ sinh cá nhân.
     */
    MAINTENANCE,

    /**
     * Có input → output → feedback → điều chỉnh input.
     * Đây là loại loop đáng đầu tư thời gian và sự chú ý nhất.
     */
    GROWTH,

    /**
     * Trông giống growth loop nhưng thiếu feedback thật.
     * Nguy hiểm vì cảm giác "bận rộn" đánh lừa người dùng tưởng đang phát triển.
     */
    DECAY;

    val displayNameVi: String
        get() = when (this) {
            MAINTENANCE -> "Duy trì"
            GROWTH -> "Phát triển"
            DECAY -> "Trì trệ"
        }
}
