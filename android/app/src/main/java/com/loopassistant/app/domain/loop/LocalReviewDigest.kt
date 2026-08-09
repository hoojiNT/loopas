package com.loopassistant.app.domain.loop

/**
 * Phần bản review dựng được **không cần LLM và không cần mạng**.
 *
 * Lý do tồn tại: bản review là móc giữ chân lớn nhất của sản phẩm, nhưng nó
 * đang phụ thuộc hoàn toàn vào một lệnh gọi có mạng và thất bại im lặng như
 * `ClassifyWorker`. Trong khi đó thứ có giá trị nhất trong một bản review —
 * chẩn đoán tiêu chí nào hỏng ([CriteriaFailureProfile]) — tính được cục bộ,
 * tức thời, không tốn tiền và không thể fail. Đang dùng cơ chế đắt và mong manh
 * cho đúng việc mà cơ chế rẻ và chắc chắn làm tốt hơn.
 *
 * Vì vậy `ReviewWorker` dựng phần này trước rồi mới phủ phần LLM lên: mất mạng
 * thì bản review nghèo đi, chứ không biến mất.
 *
 * Thuần Kotlin, không `android.*` — test bằng JUnit không cần thiết bị.
 */
object LocalReviewDigest {

    /**
     * @param windowEntries entry trong cửa sổ của lần review này — quyết định
     *   loop nào được nhắc tới.
     * @param entriesByLoop **toàn bộ** lịch sử theo loop, không giới hạn cửa sổ.
     *   Chẩn đoán là thuộc tính "qua nhiều vòng"; tính nó trên riêng một tuần
     *   thì lại rơi đúng vào cái bẫy mà [LoopHealth] sinh ra để tránh — phán
     *   quyết per-entry chỉ là ảnh chụp.
     */
    fun build(
        cadence: ReviewCadence,
        windowEntries: List<LoopEntry>,
        loopLabels: Map<String, String>,
        entriesByLoop: Map<String, List<LoopEntry>>,
    ): String {
        val touchedLoopIds = windowEntries.mapNotNull { it.loopId }.distinct()
        val unclassified = windowEntries.count { it.isUnclassified }

        val header = buildString {
            append("${cadence.displayNameVi}: ${windowEntries.size} ghi nhận")
            if (touchedLoopIds.isNotEmpty()) append(" trên ${touchedLoopIds.size} vòng lặp")
            append(".")
            // Hàng chờ chưa phân loại là thứ người dùng làm được ngay, nên nó
            // đáng nằm trong bản tổng kết chứ không chỉ trên dashboard.
            if (unclassified > 0) append(" $unclassified ghi nhận chưa phân loại.")
        }

        val findings = touchedLoopIds.mapNotNull { loopId ->
            val label = loopLabels[loopId] ?: return@mapNotNull null
            val health = LoopHealth.from(entriesByLoop[loopId].orEmpty())
            finding(label, health)
        }

        return buildString {
            append(header)
            if (findings.isEmpty()) {
                // Nói ra là "không tìm thấy gì" chứ không im lặng: một bản
                // review trống và một bản review chưa chạy trông giống hệt nhau.
                append("\n\nKhông có vòng lặp nào hỏng kinh niên trong kỳ này.")
            } else {
                findings.forEach { append("\n\n$it") }
            }
        }
    }

    /**
     * Ưu tiên chẩn đoán hơn cờ mắc kẹt khi có cả hai: cờ mắc kẹt nói "loop này
     * có vấn đề", chẩn đoán nói "sửa ở đâu". Lặp lại cả hai chỉ làm loãng.
     */
    private fun finding(label: String, health: LoopHealth): String? {
        health.criteriaFailure.diagnosis?.let { diagnosis ->
            return "• $label — ${diagnosis.displayNameVi}. ${diagnosis.explanationVi} " +
                "(nên can thiệp ở cấp ${diagnosis.suggestedLevel.displayNameVi})"
        }
        if (health.stuckAtExecution) {
            return "• $label — mắc kẹt ở cấp Thực thi ${health.consecutiveExecutionCount} vòng liên tiếp. " +
                "Đã đến lúc xem lại Cấu trúc, không phải cố gắng thêm."
        }
        return null
    }
}
