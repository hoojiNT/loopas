package com.loopassistant.app.domain.loop

/**
 * Sức khỏe của một [Loop], tổng hợp cục bộ từ nhiều [LoopEntry] — KHÔNG tốn
 * thêm lệnh gọi LLM.
 *
 * Lý do tồn tại: phán đoán của LLM trên một transcript đơn lẻ chỉ là ảnh chụp
 * tại một thời điểm. Bản thân [GrowthLoopCriteria.stateRetained] theo định
 * nghĩa là thuộc tính "qua mỗi vòng", nên verdict ở cấp loop phải nổi lên từ
 * việc tổng hợp nhiều vòng, chứ không phải từ một lần đoán.
 */
data class LoopHealth(
    val growthCount: Int,
    val decayCount: Int,
    val maintenanceCount: Int,
    val unclassifiedCount: Int,
    val dominantInterventionLevel: InterventionLevel?,
    /** Số entry gần nhất liên tiếp bị xếp ở [InterventionLevel.EXECUTION] */
    val consecutiveExecutionCount: Int,
    val trend: LoopTrend,
    /** Tiêu chí nào hỏng kinh niên — thứ biến "loop này có vấn đề" thành "sửa ở đâu" */
    val criteriaFailure: CriteriaFailureProfile,
) {
    val classifiedCount: Int get() = growthCount + decayCount + maintenanceCount

    val totalCount: Int get() = classifiedCount + unclassifiedCount

    /**
     * Tỉ lệ vòng lặp thực sự phát triển, tính trên các entry có chiều
     * growth/decay — MAINTENANCE bị loại vì không có chiều đó để đánh giá.
     */
    val growthRatio: Float
        get() {
            val evaluated = growthCount + decayCount
            return if (evaluated == 0) 0f else growthCount.toFloat() / evaluated
        }

    /**
     * Cờ cảnh báo trung tâm của framework: loop liên tục cần "cố gắng hơn" ở
     * cùng một cấp mà không tiến triển. Đây là tín hiệu để đi lên
     * [InterventionLevel.STRUCTURE], không phải để lặp lại nỗ lực.
     */
    val stuckAtExecution: Boolean
        get() = consecutiveExecutionCount >= STUCK_AT_EXECUTION_THRESHOLD

    companion object {
        const val STUCK_AT_EXECUTION_THRESHOLD = 3

        /** Dưới ngưỡng này thì chưa đủ dữ liệu để nói về xu hướng */
        const val MIN_ENTRIES_FOR_TREND = 4

        /** Chênh lệch growthRatio giữa nửa cũ và nửa mới đủ lớn để gọi là một xu hướng */
        private const val TREND_DELTA_THRESHOLD = 0.15f

        fun from(entries: List<LoopEntry>): LoopHealth {
            val chronological = entries.sortedBy { it.createdAt }
            val classifications = chronological.mapNotNull { it.classification }

            return LoopHealth(
                growthCount = classifications.count { it.loopType == LoopType.GROWTH },
                decayCount = classifications.count { it.loopType == LoopType.DECAY },
                maintenanceCount = classifications.count { it.loopType == LoopType.MAINTENANCE },
                unclassifiedCount = chronological.count { it.isUnclassified },
                dominantInterventionLevel = dominantInterventionLevel(classifications),
                consecutiveExecutionCount = consecutiveExecutionCount(chronological),
                trend = trend(classifications),
                criteriaFailure = CriteriaFailureProfile.from(classifications),
            )
        }

        /**
         * Cấp can thiệp xuất hiện nhiều nhất. Khi hòa, chọn cấp cao hơn —
         * mắc kẹt ở cấp thấp là thất bại điển hình mà framework muốn chặn.
         */
        private fun dominantInterventionLevel(
            classifications: List<LoopClassification>,
        ): InterventionLevel? = classifications
            .mapNotNull { it.interventionLevel }
            .groupingBy { it }
            .eachCount()
            .entries
            .maxWithOrNull(compareBy({ it.value }, { it.key.ordinal }))
            ?.key

        /**
         * Đếm ngược từ entry mới nhất, dừng ngay khi gặp một entry không ở
         * cấp EXECUTION — kể cả entry chưa phân loại, vì chuỗi bị đứt thì
         * không còn là "liên tiếp".
         */
        private fun consecutiveExecutionCount(chronological: List<LoopEntry>): Int =
            chronological
                .asReversed()
                .takeWhile { it.classification?.interventionLevel == InterventionLevel.EXECUTION }
                .count()

        /**
         * So sánh nửa cũ với nửa mới của chuỗi entry có chiều growth/decay.
         * Số lẻ thì nửa mới nhận phần dư — ưu tiên phản ánh hiện tại.
         */
        private fun trend(classifications: List<LoopClassification>): LoopTrend {
            val evaluated = classifications.filter { it.loopType != LoopType.MAINTENANCE }
            if (evaluated.size < MIN_ENTRIES_FOR_TREND) return LoopTrend.INSUFFICIENT_DATA

            val splitIndex = evaluated.size / 2
            val olderRatio = evaluated.subList(0, splitIndex).growthRatio()
            val newerRatio = evaluated.subList(splitIndex, evaluated.size).growthRatio()

            return when {
                newerRatio - olderRatio > TREND_DELTA_THRESHOLD -> LoopTrend.IMPROVING
                olderRatio - newerRatio > TREND_DELTA_THRESHOLD -> LoopTrend.WORSENING
                else -> LoopTrend.STABLE
            }
        }

        private fun List<LoopClassification>.growthRatio(): Float =
            if (isEmpty()) 0f else count { it.loopType == LoopType.GROWTH }.toFloat() / size
    }
}

enum class LoopTrend {
    IMPROVING,
    STABLE,
    WORSENING,
    INSUFFICIENT_DATA;

    val displayNameVi: String
        get() = when (this) {
            IMPROVING -> "Đang tốt lên"
            STABLE -> "Đi ngang"
            WORSENING -> "Đang xấu đi"
            INSUFFICIENT_DATA -> "Chưa đủ dữ liệu"
        }
}
