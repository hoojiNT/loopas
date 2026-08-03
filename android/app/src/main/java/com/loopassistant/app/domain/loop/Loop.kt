package com.loopassistant.app.domain.loop

import java.time.Instant

/**
 * Một vòng lặp có danh tính, tồn tại qua nhiều lần ghi nhận.
 *
 * Đây là thứ framework thực sự nói tới: `stateRetained` ("có gì được giữ lại
 * qua mỗi vòng") chỉ đo được khi biết đâu là "mỗi vòng" — tức khi các
 * [LoopEntry] rời rạc được gom về cùng một [Loop]. Nhãn do LLM đặt ở bước
 * phân loại, người dùng sửa lại được.
 */
data class Loop(
    val id: String,
    val label: String,
    val createdAt: Instant,
    val status: LoopStatus,
) {
    val isActive: Boolean get() = status == LoopStatus.ACTIVE

    companion object {
        /**
         * Dạng chuẩn hoá của nhãn, dùng làm khoá chống trùng. Cần thiết vì LLM
         * hay đặt lại đúng một vòng lặp bằng chữ hoa/thường hoặc khoảng trắng
         * khác nhau ("Đọc sách" / "đọc  sách") mà không nhận ra nó đã tồn tại.
         */
        fun normalizeLabel(label: String): String =
            label.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}

enum class LoopStatus {
    /** Đang chạy — được đưa vào danh sách ứng viên khi gom cụm entry mới */
    ACTIVE,

    /**
     * Đã dừng hẳn. Đây là kết quả của một can thiệp cấp
     * [InterventionLevel.EXISTENCE] — trả lời "không" cho câu hỏi
     * "loop này có nên tồn tại nữa không?".
     */
    ARCHIVED,
}
