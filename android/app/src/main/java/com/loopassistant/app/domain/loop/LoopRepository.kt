package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow

interface LoopRepository {
    fun observeLoops(status: LoopStatus = LoopStatus.ACTIVE): Flow<List<Loop>>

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

    suspend fun setStatus(loopId: String, status: LoopStatus)
}
