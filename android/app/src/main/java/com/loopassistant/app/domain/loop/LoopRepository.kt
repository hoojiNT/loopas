package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow

interface LoopRepository {
    fun observeLoops(status: LoopStatus = LoopStatus.ACTIVE): Flow<List<Loop>>

    /** Mọi trạng thái, xếp theo nhãn — danh sách để chọn khi gộp loop */
    fun observeAllLoops(): Flow<List<Loop>>

    /** Null sau khi loop bị xoá — màn hình chi tiết dựa vào đó để thoát ra */
    fun observeById(loopId: String): Flow<Loop?>

    suspend fun getActiveLoops(): List<Loop>

    suspend fun getById(loopId: String): Loop?

    /**
     * Tìm loop sẵn có theo nhãn đã chuẩn hoá, hoặc tạo mới nếu chưa có.
     * Đây là lưới an toàn chống loop trùng khi LLM đặt lại đúng một nhãn cũ
     * nhưng không nhận ra nó đã tồn tại.
     */
    suspend fun findOrCreateByLabel(label: String): Loop

    suspend fun rename(loopId: String, label: String)

    /**
     * Chuyển mọi entry của [sourceId] sang [targetId] rồi xoá loop nguồn.
     *
     * Đây là lối thoát cho một trạng thái mà hệ thống **cố ý** tự tạo ra:
     * `resolveLoopReference` chọn tạo loop trùng còn hơn để lại tham chiếu treo,
     * và bake-off đo được model chọn id có thật nhưng sai tăng theo độ dài danh
     * sách loop 0 → 12 → 30 — run 6 ra 0 → 1 → 5, run 7 ra 1 → 2 → 4, hai lượt
     * độc lập cùng một kết luận. Không có gộp thì entry nằm sai chỗ làm
     * [LoopHealth] của **cả hai** loop cùng sai — mà `LoopHealth` mới là thứ
     * người dùng thực sự đọc, phán quyết per-entry chỉ là ảnh chụp.
     *
     * @return số entry đã chuyển.
     */
    suspend fun merge(sourceId: String, targetId: String): Int

    suspend fun setStatus(loopId: String, status: LoopStatus)
}
