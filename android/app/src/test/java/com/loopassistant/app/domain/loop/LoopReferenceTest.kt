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
    fun `an invented id is reported as such, not silently merged into the new-loop path`() {
        // Hai ca này từng ra cùng một kết quả `ByLabel`, và chính chỗ gộp đó giấu
        // mất phát hiện của run 5b: nhãn đi kèm một id bịa thì đáng ngờ, còn nhãn
        // đi kèm id null thì không.
        assertEquals(
            LoopReference.AfterInventedId("Tập gym"),
            resolveLoopReference("loop-khong-ton-tai", "Tập gym", sent),
        )
        assertEquals(
            LoopReference.ByLabel("Tập gym"),
            resolveLoopReference(null, "Tập gym", sent),
        )
    }

    @Test
    fun `no id and no label leaves the entry outside every loop`() {
        assertEquals(LoopReference.None, resolveLoopReference(null, "   ", sent))
    }

    @Test
    fun `an invented id with no label has nothing left to fall back to`() {
        assertEquals(LoopReference.None, resolveLoopReference("loop-khong-ton-tai", "  ", sent))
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

    // ---- chính sách cho ca bịa id ----

    private val invented = LoopReference.AfterInventedId("Tập gym")

    @Test
    fun `TRUST_LABEL reproduces the behaviour that shipped before run 6`() {
        // Chốt kiểm quan trọng nhất của cả thay đổi này: chừng nào mặc định chưa
        // đổi thì app phải hành xử y hệt cũ, ở MỌI quy mô danh sách. Nếu test này
        // hỏng thì run 6 đang đo một app khác với app đã sinh ra run 5.
        assertEquals(
            LoopReference.ByLabel("Tập gym"),
            invented.underPolicy(InventedIdPolicy.TRUST_LABEL, sentLoopCount = 2),
        )
        assertEquals(
            LoopReference.ByLabel("Tập gym"),
            invented.underPolicy(InventedIdPolicy.TRUST_LABEL, sentLoopCount = 30),
        )
    }

    @Test
    fun `NEW_LOOP throws the suspect label away at every scale`() {
        assertEquals(
            LoopReference.None,
            invented.underPolicy(InventedIdPolicy.NEW_LOOP, sentLoopCount = 2),
        )
        assertEquals(
            LoopReference.None,
            invented.underPolicy(InventedIdPolicy.NEW_LOOP, sentLoopCount = 30),
        )
    }

    @Test
    fun `TRUST_LABEL_WHEN_SHORT switches sides at the threshold`() {
        val policy = InventedIdPolicy.TRUST_LABEL_WHEN_SHORT
        val max = InventedIdPolicy.SHORT_LIST_MAX

        assertEquals(LoopReference.ByLabel("Tập gym"), invented.underPolicy(policy, max))
        assertEquals(LoopReference.None, invented.underPolicy(policy, max + 1))
    }

    @Test
    fun `no policy touches the three references that are not about invented ids`() {
        // Chính sách này chỉ nói về ca bịa id. Nếu nó chạm vào `ByLabel` thì nó
        // đang chặn luôn cả đường dedup thông thường — thứ mà việc gom cụm sống
        // nhờ vào.
        val untouched = listOf(
            LoopReference.Matched(sent[0]),
            LoopReference.ByLabel("Chạy bộ"),
            LoopReference.None,
        )
        InventedIdPolicy.entries.forEach { policy ->
            untouched.forEach { reference ->
                assertEquals(reference, reference.underPolicy(policy, sentLoopCount = 30))
            }
        }
    }
}
