package com.loopassistant.app.domain.loop

/**
 * Entry này thuộc về loop nào — phần *quyết định*, tách khỏi phần ghi DB.
 *
 * Tách ra vì nó là một bất biến của framework chứ không phải chi tiết của
 * `ClassifyWorker`: model bịa ra `matchedLoopId` được, và một tham chiếu loop
 * hỏng thì không tự sửa được, cũng không có màn hình nào để sửa. Bake-off đo được
 * 0.6% số lệnh gọi ở run 4 rơi vào đúng ca này.
 *
 * Nằm ở `domain/` còn vì lý do thứ hai: chừng nào quyết định này còn `private`
 * trong một `CoroutineWorker` thì bake-off không gọi tới được, và bảng kết quả chỉ
 * chấm được response thô — tức chấm model nặng tay hơn thực tế, vì nó bỏ qua đúng
 * lớp phòng vệ mà app thật sự chạy.
 */
sealed interface LoopReference {

    /** Id model trả về CÓ trong danh sách vừa gửi đi. Tin được, dùng thẳng. */
    data class Matched(val loop: Loop) : LoopReference

    /**
     * Không có id tin được, nhưng có nhãn — rơi về tra cứu theo nhãn chuẩn hoá.
     *
     * Bao gồm cả ca model bịa id: một loop trùng thì người dùng gộp tay được, còn
     * một tham chiếu tới id không tồn tại thì không.
     */
    data class ByLabel(val label: String) : LoopReference

    /** Không id, không nhãn — entry ở lại không thuộc loop nào. */
    data object None : LoopReference
}

/**
 * [sentLoops] phải đúng là danh sách ĐÃ GỬI cho model, không phải "các loop đang
 * hoạt động lúc này". Kiểm id với một danh sách khác thì một id hợp lệ có thể bị
 * gọi là bịa chỉ vì loop đó vừa bị archive giữa chừng.
 */
fun resolveLoopReference(
    matchedLoopId: String?,
    loopLabel: String,
    sentLoops: List<Loop>,
): LoopReference {
    val matched = matchedLoopId?.let { id -> sentLoops.firstOrNull { it.id == id } }
    if (matched != null) return LoopReference.Matched(matched)

    val label = loopLabel.trim()
    return if (label.isEmpty()) LoopReference.None else LoopReference.ByLabel(label)
}

/**
 * Tra nhãn trong một danh sách cho trước.
 *
 * KHÔNG phải bản sao của `LoopRepository.findOrCreateByLabel`, và đừng để nó
 * thành như vậy: bước tra nhãn ở app quét toàn bộ DB, kể cả loop đã archive, và
 * tạo mới khi không thấy. Hàm này chỉ trả lời "trong đúng danh sách này có loop
 * nào cùng nhãn chuẩn hoá không" — đủ cho bake-off, nơi danh sách của fixture
 * chính là toàn bộ dữ liệu tồn tại.
 */
fun List<Loop>.findByNormalizedLabel(label: String): Loop? {
    val normalized = Loop.normalizeLabel(label)
    return firstOrNull { Loop.normalizeLabel(it.label) == normalized }
}
