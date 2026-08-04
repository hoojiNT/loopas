package com.loopassistant.app.domain.loop

/**
 * Phán quyết người dùng tự gắn cho một [LoopEntry], thay cho tầng Reasoning.
 *
 * Lý do tồn tại: không phải entry nào cũng đi qua LLM. [InputPreFilter] cố tình
 * chặn những entry quá ngắn/trùng lặp, và một lỗi vĩnh viễn (cấu hình sai, model
 * từ chối) khiến `ClassifyWorker` bỏ cuộc. Nếu không có đường sửa tay, những
 * entry đó nằm lại mãi ở trạng thái chưa phân loại — hàng chờ review thủ công
 * mà [LoopOverview.ungroupedEntries] hứa hẹn sẽ không bao giờ vơi đi.
 *
 * Đặt ở domain (Kotlin thuần) vì hai luật dưới đây là nghiệp vụ của framework,
 * không phải chuyện của màn hình: chúng phải giống hệt luật mà
 * `parseClassificationResponse` áp cho phán quyết của LLM.
 */
data class ManualVerdict(
    /**
     * Người dùng tự khai đây là loop duy trì. Không suy ra được từ ba tiêu chí:
     * MAINTENANCE nằm ngoài chiều growth/decay chứ không phải nằm dưới đáy của nó.
     */
    val isMaintenance: Boolean,
    val criteria: GrowthLoopCriteria,
    val interventionLevel: InterventionLevel?,
    val summary: String = "",
) {
    /**
     * Suy từ tiêu chí chứ không cho người dùng chọn thẳng GROWTH/DECAY — cùng lý
     * do với việc không tin trường `loopType` do model trả về: "nửa growth" là
     * thứ framework không có, và tự chấm điểm thì thiên vị lạc quan.
     */
    val loopType: LoopType
        get() = if (isMaintenance) LoopType.MAINTENANCE else criteria.resolveLoopType()

    fun toClassification(): LoopClassification = LoopClassification(
        loopType = loopType,
        // Luật cứng của framework: MAINTENANCE không có cấp can thiệp nào.
        interventionLevel = interventionLevel.takeIf { loopType != LoopType.MAINTENANCE },
        criteria = criteria,
        summary = summary.trim(),
        // Không qua model nào cả — cột này chỉ phục vụ theo dõi chi phí nên để
        // null mới trung thực. `source` mới là thứ đánh dấu entry đã phân loại.
        classifiedByModel = null,
        source = ClassificationSource.USER,
    )

    companion object {
        /**
         * Điểm khởi đầu khi mở màn hình sửa tay cho một entry chưa phân loại:
         * chưa khẳng định điều gì, để người dùng tự bật từng tiêu chí.
         */
        val EMPTY = ManualVerdict(
            isMaintenance = false,
            criteria = GrowthLoopCriteria(
                stateRetained = false,
                hasFeedbackSignal = false,
                adjustsBasedOnFeedback = false,
            ),
            interventionLevel = null,
        )

        /**
         * Mở lại một phán quyết đã có để sửa. Giữ nguyên tiêu chí kể cả với
         * MAINTENANCE (phán quyết của LLM cũng giữ), để người dùng bỏ cờ duy trì
         * là thấy lại đúng thứ model đã suy ra thay vì một bảng trắng.
         */
        fun from(classification: LoopClassification) = ManualVerdict(
            isMaintenance = classification.loopType == LoopType.MAINTENANCE,
            criteria = classification.criteria,
            interventionLevel = classification.interventionLevel,
            summary = classification.summary,
        )
    }
}
