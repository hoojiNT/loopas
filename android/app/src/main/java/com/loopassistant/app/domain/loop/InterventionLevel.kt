package com.loopassistant.app.domain.loop

/**
 * Ba cấp độ can thiệp khi một vòng lặp không ổn.
 *
 * Nguyên tắc: không mắc kẹt mãi ở EXECUTION. Nếu một loop liên tục cần
 * "cố gắng hơn" mà không tiến triển, đây là tín hiệu để đi lên STRUCTURE
 * hoặc EXISTENCE — chứ không phải lặp lại nỗ lực ở cùng một cấp.
 */
enum class InterventionLevel {
    /** Loop này có đang được làm đủ tốt không? (kỹ năng, tốc độ, kỷ luật) */
    EXECUTION,

    /** Hình dạng của loop này có đúng không, hay đang cố chạy nhanh một thứ sai từ gốc? */
    STRUCTURE,

    /** Loop này có nên tồn tại nữa không? */
    EXISTENCE;

    val displayNameVi: String
        get() = when (this) {
            EXECUTION -> "Thực thi"
            STRUCTURE -> "Cấu trúc"
            EXISTENCE -> "Tồn tại"
        }

    val guidingQuestionVi: String
        get() = when (this) {
            EXECUTION -> "Tôi có đang làm loop này đủ tốt không?"
            STRUCTURE -> "Bản thân hình dạng của loop này có đúng không?"
            EXISTENCE -> "Loop này có nên tồn tại nữa không?"
        }
}
