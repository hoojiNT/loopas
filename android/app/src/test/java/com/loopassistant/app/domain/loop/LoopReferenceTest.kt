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
            LoopReference.MatchedButLabelDiffers(sent[0], "Chạy bộ"),
            LoopReference.ByLabel("Chạy bộ"),
            LoopReference.None,
        )
        InventedIdPolicy.entries.forEach { policy ->
            untouched.forEach { reference ->
                assertEquals(reference, reference.underPolicy(policy, sentLoopCount = 30))
            }
        }
    }

    // ---- id có thật, nhãn lệch ----

    @Test
    fun `a real id whose label is not that loop's label is reported separately`() {
        // Ca duy nhất mọi lớp phòng vệ khác đều mù theo cấu tạo: một id có thật
        // không phân biệt được với một id đúng. Run 7 đo được 6 ca khớp nhầm THẬT
        // nằm trong đúng hình dạng này.
        assertEquals(
            LoopReference.MatchedButLabelDiffers(sent[0], "Gọi điện cho mẹ"),
            resolveLoopReference("loop-gym", "Gọi điện cho mẹ", sent),
        )
    }

    @Test
    fun `copying the loop's label back, in any casing, is not a conflict`() {
        // Prompt bắt chép NGUYÊN nhãn, nhưng model hay đổi hoa/thường. Chấm chỗ đó
        // là lệch thì tín hiệu kêu suốt và vô dụng.
        assertEquals(LoopReference.Matched(sent[1]), resolveLoopReference("loop-read", "Đọc Sách Kỹ Thuật", sent))
        assertEquals(LoopReference.Matched(sent[1]), resolveLoopReference("loop-read", "  đọc  sách kỹ thuật ", sent))
    }

    @Test
    fun `a blank label alongside a real id is not a conflict`() {
        // Nhãn rỗng không khẳng định gì để mà mâu thuẫn với id. Đếm nó vào ca lệch
        // là thổi phồng một con số chỉ có 10 quan sát.
        assertEquals(LoopReference.Matched(sent[0]), resolveLoopReference("loop-gym", "   ", sent))
    }

    @Test
    fun `the label policy decides what a conflict costs`() {
        val conflict = resolveLoopReference("loop-gym", "Gọi điện cho mẹ", sent)

        // Hành vi đang ship: tin id, kệ nhãn.
        assertEquals(
            LoopReference.Matched(sent[0]),
            conflict.underLabelPolicy(ConflictingLabelPolicy.TRUST_ID),
        )
        assertEquals(
            LoopReference.ByLabel("Gọi điện cho mẹ"),
            conflict.underLabelPolicy(ConflictingLabelPolicy.TRUST_LABEL),
        )
        assertEquals(
            LoopReference.None,
            conflict.underLabelPolicy(ConflictingLabelPolicy.NEW_LOOP),
        )
    }

    @Test
    fun `the two policies are about disjoint cases and commute`() {
        // Hai trục rời nhau là cả lý do chúng là hai enum. Nếu chúng chồng lên nhau
        // thì thứ tự áp sẽ đổi kết quả, và bake-off đang chấm một app phụ thuộc vào
        // thứ tự hai dòng code.
        val all = listOf(
            resolveLoopReference("loop-gym", "Gọi điện cho mẹ", sent),
            resolveLoopReference("loop-bia", "Tập gym", sent),
            resolveLoopReference(null, "Chạy bộ", sent),
            resolveLoopReference("loop-gym", "Tập gym", sent),
            resolveLoopReference(null, "", sent),
        )
        InventedIdPolicy.entries.forEach { idPolicy ->
            ConflictingLabelPolicy.entries.forEach { labelPolicy ->
                all.forEach { reference ->
                    assertEquals(
                        reference.underPolicy(idPolicy, 30).underLabelPolicy(labelPolicy),
                        reference.underLabelPolicy(labelPolicy).underPolicy(idPolicy, 30),
                    )
                }
            }
        }
    }

    @Test
    fun `no label policy touches the references that are not about a conflicting label`() {
        val untouched = listOf(
            LoopReference.Matched(sent[0]),
            LoopReference.AfterInventedId("Tập gym"),
            LoopReference.ByLabel("Chạy bộ"),
            LoopReference.None,
        )
        ConflictingLabelPolicy.entries.forEach { policy ->
            untouched.forEach { reference ->
                assertEquals(reference, reference.underLabelPolicy(policy))
            }
        }
    }
}
