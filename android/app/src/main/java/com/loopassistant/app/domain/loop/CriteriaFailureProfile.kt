package com.loopassistant.app.domain.loop

/**
 * Tiêu chí nào hỏng, tổng hợp qua nhiều entry của cùng một loop.
 *
 * Đây là mục §1 Tầng 3a của `docs/analytics.md`, và lý do nó tồn tại được ghi
 * ngay ở đầu tài liệu đó: ba tiêu chí được lưu riêng lẻ trên từng entry, rồi ở
 * cấp loop bị nén thành một con số [LoopHealth.growthRatio] duy nhất — tức là
 * thông tin **tiêu chí nào hỏng**, thứ quyết định phải can thiệp ở đâu, bị vứt
 * đi ngay tại chỗ. [GrowthLoopCriteria.missingConditions] đã tính đúng thứ này
 * cho *một* entry nhưng không có gì tổng hợp nó.
 *
 * Không tốn thêm một byte dữ liệu nào và không gọi LLM. Điểm sau quan trọng
 * hơn vẻ ngoài của nó: bản review hiện phụ thuộc một lệnh gọi có mạng và thất
 * bại im lặng, còn chẩn đoán ở đây thì không bao giờ rỗng vì mất mạng.
 */
data class CriteriaFailureProfile(
    val stateRetainedMisses: Int,
    val feedbackSignalMisses: Int,
    val adjustsMisses: Int,
    /** Số entry đã phân loại và có chiều growth/decay — MAINTENANCE không có ba tiêu chí này để hỏng */
    val evaluatedCount: Int,
) {
    /**
     * Một tiêu chí bị coi là hỏng kinh niên khi thiếu ở **quá nửa** số entry
     * đánh giá được.
     *
     * Quá nửa chứ không phải "từng thiếu một lần": một lần thiếu là chuyện
     * bình thường của một vòng lặp đang chạy, và nếu lấy ngưỡng đó thì gần như
     * mọi loop đều bị chẩn đoán, tức là chẩn đoán không còn nghĩa gì. Ngưỡng
     * này là một **quyết định**, không phải một phép đo — đổi nó thì đổi cả
     * [CriteriaFailureProfile.diagnosis] mà người dùng đọc.
     */
    private fun Int.isChronic(): Boolean = evaluatedCount > 0 && this * 2 > evaluatedCount

    val chronicallyMissing: Set<GrowthCriterion>
        get() = buildSet {
            if (stateRetainedMisses.isChronic()) add(GrowthCriterion.STATE_RETAINED)
            if (feedbackSignalMisses.isChronic()) add(GrowthCriterion.FEEDBACK_SIGNAL)
            if (adjustsMisses.isChronic()) add(GrowthCriterion.ADJUSTS_ON_FEEDBACK)
        }

    /**
     * Null khi chưa đủ dữ liệu, hoặc khi không tiêu chí nào hỏng kinh niên —
     * "loop này ổn" và "chưa biết" đều không phải một chẩn đoán, và bịa ra một
     * cái để luôn có gì đó hiện lên là cách nhanh nhất làm người dùng thôi tin
     * phần còn lại.
     */
    val diagnosis: LoopDiagnosis?
        get() {
            if (evaluatedCount < MIN_ENTRIES_FOR_DIAGNOSIS) return null
            val missing = chronicallyMissing
            val noState = GrowthCriterion.STATE_RETAINED in missing
            val noFeedback = GrowthCriterion.FEEDBACK_SIGNAL in missing
            val noAdjust = GrowthCriterion.ADJUSTS_ON_FEEDBACK in missing

            // Ba tiêu chí không độc lập, chúng là một chuỗi nhân quả: không giữ
            // lại được gì thì phản hồi chẳng nói lên điều gì; không có phản hồi
            // thì "điều chỉnh" chỉ là đổi hướng ngẫu nhiên. Nên khi nhiều tiêu
            // chí cùng hỏng, cái nằm trước trong chuỗi là cái đáng chẩn đoán —
            // những cái sau chỉ là hệ quả của nó.
            return when {
                noState && noFeedback && noAdjust -> LoopDiagnosis.TOTAL_STAGNATION
                noState && noFeedback -> LoopDiagnosis.CONSUMPTION_LOOP
                noState -> LoopDiagnosis.EFFORT_EVAPORATES
                noFeedback -> LoopDiagnosis.BLIND_ACCUMULATION
                noAdjust -> LoopDiagnosis.FEEDBACK_IGNORED
                else -> null
            }
        }

    companion object {
        /**
         * Dưới ngưỡng này thì một entry lẻ đủ sức quyết định chẩn đoán, mà
         * phán quyết per-entry theo định nghĩa chỉ là ảnh chụp.
         */
        const val MIN_ENTRIES_FOR_DIAGNOSIS = 3

        fun from(classifications: List<LoopClassification>): CriteriaFailureProfile {
            val evaluated = classifications.filter { it.loopType != LoopType.MAINTENANCE }
            return CriteriaFailureProfile(
                stateRetainedMisses = evaluated.count { !it.criteria.stateRetained },
                feedbackSignalMisses = evaluated.count { !it.criteria.hasFeedbackSignal },
                adjustsMisses = evaluated.count { !it.criteria.adjustsBasedOnFeedback },
                evaluatedCount = evaluated.size,
            )
        }
    }
}

enum class GrowthCriterion {
    STATE_RETAINED,
    FEEDBACK_SIGNAL,
    ADJUSTS_ON_FEEDBACK,
}

/**
 * Chẩn đoán ở cấp loop, kèm cấp can thiệp đúng với nó.
 *
 * Bảng này chép từ `docs/analytics.md` §1 Tầng 3a — đổi ở đây thì đổi ở đó,
 * cùng commit. Giá trị của nó là biến [LoopHealth.stuckAtExecution] từ một
 * cảnh báo chung chung ("loop này có vấn đề") thành một chỉ dẫn cụ thể ("loop
 * này không thiếu nỗ lực, nó thiếu một phép đo").
 */
enum class LoopDiagnosis(
    val displayNameVi: String,
    val explanationVi: String,
    val suggestedLevel: InterventionLevel,
) {
    EFFORT_EVAPORATES(
        displayNameVi = "Nỗ lực bốc hơi",
        explanationVi = "Có đo, có sửa, nhưng không có gì tích luỹ lại. " +
            "Thiếu một nơi lưu trữ hoặc một hiện vật để mỗi vòng để lại dấu.",
        suggestedLevel = InterventionLevel.STRUCTURE,
    ),
    BLIND_ACCUMULATION(
        displayNameVi = "Tích luỹ mù",
        explanationVi = "Có tích luỹ nhưng không đo. Loop này không thiếu nỗ lực, " +
            "nó thiếu một phép đo — trước khi có phép đo thì \"điều chỉnh\" chỉ là tự huyễn.",
        suggestedLevel = InterventionLevel.STRUCTURE,
    ),
    FEEDBACK_IGNORED(
        displayNameVi = "Phản hồi bị phớt lờ",
        explanationVi = "Có dữ liệu phản hồi nhưng hành vi không đổi theo. " +
            "Nếu lặp lại nhiều lần nữa thì câu hỏi không còn là làm thế nào, mà là có nên tiếp không.",
        suggestedLevel = InterventionLevel.EXECUTION,
    ),
    CONSUMPTION_LOOP(
        displayNameVi = "Loop tiêu thụ",
        explanationVi = "Không giữ lại gì và cũng không đo được gì — lướt, đọc thụ động. " +
            "Câu hỏi đúng ở đây là loop này có nên tồn tại nữa không.",
        suggestedLevel = InterventionLevel.EXISTENCE,
    ),
    TOTAL_STAGNATION(
        displayNameVi = "Trì trệ thuần",
        explanationVi = "Cả ba điều kiện đều thiếu qua nhiều vòng. " +
            "Sửa cách làm sẽ không cứu được loop này.",
        suggestedLevel = InterventionLevel.EXISTENCE,
    ),
}
