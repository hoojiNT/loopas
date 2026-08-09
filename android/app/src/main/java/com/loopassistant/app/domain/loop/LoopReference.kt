package com.loopassistant.app.domain.loop

/**
 * Entry này thuộc về loop nào — phần *quyết định*, tách khỏi phần ghi DB.
 *
 * Tách ra vì nó là một bất biến của framework chứ không phải chi tiết của
 * `ClassifyWorker`: model bịa ra `matchedLoopId` được, và một tham chiếu loop
 * hỏng thì không tự sửa được, cũng không có màn hình nào để sửa. Bake-off đo được
 * 0.4% số lệnh gọi ở quy mô 2 loop và 2.1% ở quy mô 30 rơi vào đúng ca này.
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
     * Id có thật, **nhưng nhãn model tự viết ra không phải nhãn của loop đó**.
     *
     * Prompt bắt khớp vào loop có sẵn thì phải chép nguyên nhãn của loop đó, nên
     * lệch nhau là model tự mâu thuẫn — một tín hiệu cục bộ, không tốn thêm lệnh
     * gọi và không cần biết đáp án. Nó đáng có variant riêng vì đây là **ca duy
     * nhất mọi lớp phòng vệ khác đều mù theo cấu tạo**: một id có thật không phân
     * biệt được với một id đúng, và đó cũng là kiểu hỏng duy nhất tăng theo độ dài
     * danh sách (run 6: 0 → 1 → 5; run 7: 1 → 2 → 4).
     *
     * Run 7 đo trên 1404 lệnh gọi: 10 ca nhãn lệch, trong đó **6 ca là khớp nhầm
     * thật** (model gắn entry vào một distractor) và 4 ca là **khớp đúng mà nhãn
     * viết rút gọn** ("Học online" so với "Khoá học online"). Nên đây là một đánh
     * đổi, không phải một bug — việc phải làm với nó là [ConflictingLabelPolicy].
     */
    data class MatchedButLabelDiffers(val loop: Loop, val label: String) : LoopReference

    /**
     * Model KHÔNG đưa id — nó nói "đây là loop mới".
     *
     * Tra nhãn ở ca này là **dedup**, và là đường sống của việc gom cụm: một loop
     * cũ quay lại sau nhiều tháng chỉ tìm thấy được qua nhãn.
     */
    data class ByLabel(val label: String) : LoopReference

    /**
     * Model ĐƯA id, nhưng id đó không có trong danh sách vừa gửi.
     *
     * Tách khỏi [ByLabel] vì đây là một tình huống nhận thức khác hẳn: model đã
     * *cố khớp* và trả ra rác, nên nhãn nó kèm theo cũng đáng ngờ chứ không còn là
     * một cái tên vô tư nữa. Run 5b đo được ở quy mô 30 loop: 10 ca bịa id, tra
     * nhãn cứu được 8 nhưng biến 2 ca thành khớp *sai* — tức tổng khớp nhầm sau
     * khi app xử lý còn CAO HƠN trước khi xử lý.
     *
     * Cái phải làm với ca này là [InventedIdPolicy], không phải một mặc định ngầm.
     */
    data class AfterInventedId(val label: String) : LoopReference

    /** Không id, không nhãn — entry ở lại không thuộc loop nào. */
    data object None : LoopReference
}

/**
 * [sentLoops] phải đúng là danh sách ĐÃ GỬI cho model, không phải "các loop đang
 * hoạt động lúc này". Kiểm id với một danh sách khác thì một id hợp lệ có thể bị
 * gọi là bịa chỉ vì loop đó vừa bị archive giữa chừng.
 *
 * Hàm này chỉ **phân loại chuyện đã xảy ra**; nó không chọn cách xử lý ca bịa id.
 * Tách vậy để bake-off chạy lại cùng một response qua nhiều [InventedIdPolicy] mà
 * không tốn thêm lệnh gọi nào — phép so sánh giữa các chính sách nhờ đó nằm gọn
 * trong một lượt chạy, nên không bị `promptHash`/`fixturesHash` đổi làm mất hiệu lực.
 */
fun resolveLoopReference(
    matchedLoopId: String?,
    loopLabel: String,
    sentLoops: List<Loop>,
): LoopReference {
    val matched = matchedLoopId?.let { id -> sentLoops.firstOrNull { it.id == id } }
    val label = loopLabel.trim()
    if (matched != null) {
        // Nhãn rỗng KHÔNG tính là lệch: nó không khẳng định điều gì để mà mâu
        // thuẫn với id. Gộp nó vào ca lệch là thổi phồng đúng con số đang cần đọc
        // chính xác — và ca lệch chỉ có 10 quan sát, nên thổi phồng ở đây rẻ tiền
        // mà hậu quả thì nằm thẳng trong quyết định có ship hay không.
        val agrees = label.isEmpty() || Loop.normalizeLabel(label) == Loop.normalizeLabel(matched.label)
        return if (agrees) {
            LoopReference.Matched(matched)
        } else {
            LoopReference.MatchedButLabelDiffers(matched, label)
        }
    }

    if (label.isEmpty()) return LoopReference.None

    return if (matchedLoopId == null) {
        LoopReference.ByLabel(label)
    } else {
        LoopReference.AfterInventedId(label)
    }
}

/**
 * Làm gì khi model bịa id.
 *
 * Không có cách nào phân biệt ca cứu với ca phá tại chỗ: ở run 5b cả 8 ca
 * `bịa → khớp đúng` lẫn 2 ca `bịa → khớp sai` đều cùng một hình dạng, id rác kèm
 * một nhãn trùng khít một loop có thật. Nên đây là một **lựa chọn đánh đổi**, chưa
 * phải một bug để sửa, và nó phải hiện ra thành tên gọi để bake-off chấm được cả
 * ba rồi mới chọn.
 */
enum class InventedIdPolicy {
    /**
     * Tra nhãn như thể model không đưa id gì. Đây là hành vi từ trước tới nay.
     *
     * Được: cứu được ca model chọn nhầm id nhưng gọi đúng tên loop. Mất: nhãn sai
     * thì entry chui vào một loop có thật nhưng không liên quan, và không ai phát
     * hiện ra.
     */
    TRUST_LABEL,

    /**
     * Bỏ hẳn bước tra nhãn, để app tạo loop mới.
     *
     * Lập luận: loop trùng thì người dùng gộp tay được, còn entry gắn nhầm thì
     * không có màn hình nào bày ra để mà sửa. Giá phải trả đo được ở run 5b là 8
     * ca đúng đổi lấy 2 ca sai tránh được.
     */
    NEW_LOOP,

    /**
     * Tra nhãn chỉ khi danh sách gửi đi ngắn hơn [SHORT_LIST_MAX].
     *
     * Xuất phát từ chỗ `TRUST_LABEL` đúng ở quy mô 2 và hỏng ở quy mô 30: bước tra
     * nhãn **tự nó cũng là một cơ chế khớp**, nên nó thừa hưởng đúng cái lỗi nó
     * sinh ra để chặn, và rủi ro đó lớn dần theo độ dài danh sách.
     *
     * Ngưỡng dưới đây là số đặt tay giữa hai điểm đo, không phải số đo được — run 6
     * thêm mốc 12 chính là để biết nó nên nằm ở đâu.
     */
    TRUST_LABEL_WHEN_SHORT,
    ;

    companion object {
        const val SHORT_LIST_MAX = 8

        /**
         * Chính sách app đang chạy thật. Một định nghĩa duy nhất, vì bake-off phải
         * chấm được **đúng** thứ đang ship — hai hằng số song song thì lệch nhau
         * một lần là cả một lượt chạy đo nhầm một app không tồn tại.
         *
         * Chưa đổi khỏi [TRUST_LABEL], và đó là một quyết định chứ không phải quán
         * tính: run 5b mới cho 10 quan sát về ca bịa id (cứu 8, phá 2), quá mỏng để
         * lật một hành vi đang chạy. Run 6 chấm cả ba chính sách trên cùng bộ
         * response rồi mới chọn.
         */
        val SHIPPED = TRUST_LABEL
    }
}

/**
 * Làm gì khi id có thật nhưng nhãn model viết ra không khớp nhãn của loop đó.
 *
 * Trục này TÁCH khỏi [InventedIdPolicy] vì hai chính sách nói về hai ca rời nhau:
 * id bịa và id có thật. Gộp làm một enum sẽ đẻ ra những tổ hợp vô nghĩa, và tệ hơn
 * là làm mất khả năng đổi một trục mà giữ nguyên trục kia.
 */
enum class ConflictingLabelPolicy {
    /**
     * Tin id, kệ nhãn. Đây là hành vi từ trước tới nay — và trước run 7 thì đây
     * không phải một lựa chọn, chỉ là chỗ chưa ai nhìn tới.
     */
    TRUST_ID,

    /**
     * Bỏ id, tra nhãn model viết ra — coi như model không đưa id.
     *
     * Cẩn thận: bước tra nhãn **tự nó cũng là một cơ chế khớp**, nên nó thừa hưởng
     * đúng lỗi nó sinh ra để chặn (run 5b). Ở đây nó khác [NEW_LOOP] chỉ khi nhãn
     * model viết trùng một loop có thật nào đó.
     */
    TRUST_LABEL,

    /**
     * Bỏ cả id lẫn bước tra nhãn, để app tạo loop mới.
     *
     * Lập luận là thứ tự giá trị đã ghi ở [InventedIdPolicy.NEW_LOOP]: loop trùng
     * thì người dùng gộp tay được, entry gắn nhầm thì không có màn hình nào bày ra
     * để mà sửa. Chấm lại trên 1404 lệnh gọi của run 7 thì chính sách này đổi **6
     * ca khớp nhầm thành khớp đúng** — cả 6 đều là entry lẽ ra phải tạo loop mới,
     * bị gắn vào một distractor — và trả giá bằng **4 ca khớp đúng thành loop
     * trùng**, cả 4 đều do model viết nhãn rút gọn của loop nó vừa khớp đúng.
     */
    NEW_LOOP,
    ;

    companion object {
        /**
         * Chưa đổi khỏi [TRUST_ID], và đó là một quyết định chứ không phải quán
         * tính: 10 quan sát của run 7 là dữ liệu *chấm lại*, không phải dữ liệu của
         * một lượt chạy dựng riêng để hỏi câu này. Run 8 chấm cả ba trên cùng bộ
         * response rồi mới đổi.
         */
        val SHIPPED = TRUST_ID
    }
}

/**
 * Áp [policy] vào ca bịa id. Các variant còn lại đi thẳng qua — chính sách này chỉ
 * nói về [LoopReference.AfterInventedId], không đụng tới đường tạo loop mới thông
 * thường.
 */
fun LoopReference.underPolicy(policy: InventedIdPolicy, sentLoopCount: Int): LoopReference =
    when (this) {
        is LoopReference.AfterInventedId -> when (policy) {
            InventedIdPolicy.TRUST_LABEL -> LoopReference.ByLabel(label)
            InventedIdPolicy.NEW_LOOP -> LoopReference.None
            InventedIdPolicy.TRUST_LABEL_WHEN_SHORT ->
                if (sentLoopCount <= InventedIdPolicy.SHORT_LIST_MAX) {
                    LoopReference.ByLabel(label)
                } else {
                    LoopReference.None
                }
        }
        is LoopReference.Matched,
        is LoopReference.MatchedButLabelDiffers,
        is LoopReference.ByLabel,
        LoopReference.None,
        -> this
    }

/**
 * Áp [policy] vào ca id thật mà nhãn lệch. Hai hàm `under*` cố tình rời nhau và
 * giao hoán được: mỗi hàm chỉ giải quyết variant của mình rồi trả về một
 * [LoopReference] mà hàm kia coi là đi thẳng qua.
 */
fun LoopReference.underLabelPolicy(policy: ConflictingLabelPolicy): LoopReference =
    when (this) {
        is LoopReference.MatchedButLabelDiffers -> when (policy) {
            ConflictingLabelPolicy.TRUST_ID -> LoopReference.Matched(loop)
            ConflictingLabelPolicy.TRUST_LABEL -> LoopReference.ByLabel(label)
            ConflictingLabelPolicy.NEW_LOOP -> LoopReference.None
        }
        is LoopReference.Matched,
        is LoopReference.AfterInventedId,
        is LoopReference.ByLabel,
        LoopReference.None,
        -> this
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
