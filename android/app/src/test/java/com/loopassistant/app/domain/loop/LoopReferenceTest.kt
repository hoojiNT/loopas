package com.loopassistant.app.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class LoopReferenceTest {

    private fun loop(id: String, label: String) =
        Loop(id = id, label = label, createdAt = Instant.EPOCH, status = LoopStatus.ACTIVE)

    private val sent = listOf(loop("loop-gym", "Tập gym"), loop("loop-read", "đọc sách kỹ thuật"))

    @Test
    fun `an id from the list we sent is trusted`() {
        val reference = resolveLoopReference("loop-gym", "Tập gym", sent)

        assertEquals(LoopReference.Matched(sent[0]), reference)
    }

    @Test
    fun `an invented id falls back to the label instead of dangling`() {
        // Đo được ở bake-off run 4: 0.6% lệnh gọi trả về id không có trong danh
        // sách vừa gửi. Một loop trùng thì gộp tay được, một tham chiếu hỏng thì
        // không — nên rơi về nhãn chứ không giữ id.
        val reference = resolveLoopReference("loop-khong-ton-tai", "Tập gym", sent)

        assertEquals(LoopReference.ByLabel("Tập gym"), reference)
    }

    @Test
    fun `no id and no label leaves the entry outside every loop`() {
        assertEquals(LoopReference.None, resolveLoopReference(null, "   ", sent))
    }

    @Test
    fun `a null id with a label is the ordinary new-loop path`() {
        assertEquals(LoopReference.ByLabel("Chạy bộ"), resolveLoopReference(null, "  Chạy bộ  ", sent))
    }

    @Test
    fun `label lookup ignores case and repeated whitespace`() {
        // Lớp thứ hai sau khi model không khớp được: chính lý do
        // `cluster-label-case-variant` tồn tại trong bộ fixture.
        assertEquals(sent[1], sent.findByNormalizedLabel("Đọc  Sách Kỹ Thuật"))
    }

    @Test
    fun `label lookup finds nothing when no loop matches`() {
        assertNull(sent.findByNormalizedLabel("học vẽ chì"))
    }
}
