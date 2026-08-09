# Loop Framework

Định nghĩa chi tiết framework phân loại "loop" — implementation ở
`android/app/src/main/java/com/loopassistant/app/domain/loop/`, module Kotlin
thuần, không import `android.*`, test được bằng JUnit thuần không cần
emulator/Robolectric.

## Ba loại loop (`LoopType`)

Phân loại KHÔNG dựa trên nội dung hoạt động (ăn, học, làm việc...) mà dựa
trên cấu trúc phản hồi của vòng lặp đó — cùng một hoạt động (ví dụ "đọc
sách") có thể là GROWTH hoặc DECAY tùy vào việc có feedback loop thật hay
không.

- **MAINTENANCE** — giữ hệ thống sống, không cần tối ưu, chỉ cần không fail.
  Ví dụ: ăn, ngủ, vệ sinh cá nhân.
- **GROWTH** — có input → output → feedback → điều chỉnh input. Loại loop
  đáng đầu tư thời gian và sự chú ý nhất.
- **DECAY** — trông giống growth loop nhưng thiếu feedback thật. Nguy hiểm
  vì cảm giác "bận rộn" đánh lừa người dùng tưởng đang phát triển.

### Điều kiện phân biệt GROWTH và DECAY (`GrowthLoopCriteria`)

Một loop (không phải MAINTENANCE) chỉ là GROWTH khi **cả ba** điều kiện sau
đều đúng — không có trạng thái "nửa growth":

1. **stateRetained** — có gì đó được giữ lại qua mỗi vòng (kiến thức, kỹ
   năng, hệ thống, mối quan hệ).
2. **hasFeedbackSignal** — có tín hiệu phản hồi thật, là bằng chứng chứ
   không phải cảm giác chủ quan.
3. **adjustsBasedOnFeedback** — hành động thực sự được điều chỉnh dựa trên
   phản hồi đó.

Ba giá trị này do LLM (tầng Reasoning) suy ra từ transcript, không phải
người dùng tự đánh giá — vì tự đánh giá dễ thiên vị lạc quan.

`hasFeedbackSignal` là **hai câu hỏi**, phải đúng cả hai:

- **(a) Có thông tin quay về không?** Transcript phải nói tới thứ người dùng
  *nhận được*, không chỉ thứ người dùng *làm*. Đem kiến thức ra dùng là một
  HÀNH ĐỘNG, và hành động một mình thì chẳng gửi gì về: "thử áp dụng vào việc
  hôm sau" là false, "áp dụng và sửa được bug" là true.
- **(b) Thứ quay về có phải bằng chứng không?** "Thấy hiệu quả", "chắc là mình
  đang khá lên" là cảm giác chủ quan, tự nó là false.

**Thông tin quay về KHÔNG bắt buộc phải là kết quả của chính hành động người
dùng.** Lời mẹ kể về sức khoẻ là thông tin đến, dù nó không đo cái gì người
dùng vừa làm — nên `growth-call-mom` là true ở cả hai vế.

Đây là một **quyết định**, không phải một phép đo, và nó đã đi qua hai lần sửa:

1. Bake-off run 5 phát hiện chỗ này chưa được định nghĩa: 12 trong 19 model trả
   lời được đọc ngược với nhãn tay ở fixture `cluster-label-case-variant`. Bất
   đồng đó không phải model kém — câu chữ "bằng chứng chứ không phải cảm giác
   chủ quan" không nói "áp dụng" thuộc bên nào, nên mỗi model tự lấp chỗ trống
   theo một hướng.
2. Bản sửa của run 6 siết quá tay theo hướng ngược lại. Câu "transcript phải
   nói việc đó ra sao" đọc như đòi một **phép đo hiệu quả của chính hành động
   người dùng**, nên `growth-call-mom` tụt từ 3 lên 8 ca sai ở quy mô 0 và 12/21
   ở quy mô 30 — thành fixture khó nhất bảng. Chỗ mờ chưa được xoá mà bị **dời**:
   luật khi ấy không phân biệt *"không có thông tin nào quay về"* với *"có thông
   tin nhưng không phải số đo"*. Tách thành (a) và (b) là để trả lại đúng chỗ mờ
   đó cho hai câu hỏi khác nhau.

Định nghĩa phải nằm ở đây và ở `CLASSIFY_SYSTEM_PROMPT`, giống nhau, nếu không
thì bảng kết quả đang chấm model theo một framework thứ hai không ai viết ra.

Nhưng lưu ý giới hạn: LLM chỉ nhìn thấy **một** transcript, trong khi
`stateRetained` theo định nghĩa là thuộc tính "qua mỗi vòng". Vì vậy phán
quyết per-entry chỉ là **ảnh chụp**; verdict ở cấp vòng lặp phải đến từ
`LoopHealth` (xem dưới).

## Loop và LoopEntry (`Loop` / `LoopEntry`)

Đây là hai khái niệm khác nhau, đừng nhầm:

- **`LoopEntry`** — một lần ghi nhận, sinh ra từ một lần vuốt-gesture + nói.
- **`Loop`** — bản thân vòng lặp lặp đi lặp lại, có danh tính và tên riêng
  (ví dụ "đọc sách kỹ thuật"), tồn tại qua nhiều `LoopEntry`.

`LoopEntry.loopId` nối hai thứ lại. Không có `Loop`, framework chạy mù: không
đo được cái gì "được giữ lại qua mỗi vòng", cũng không biết một loop đã mắc
kẹt ở cấp EXECUTION bao nhiêu lần.

**Cách gom cụm:** danh sách loop đang ACTIVE được gửi kèm trong *user message*
của lệnh gọi classify (không phải system prompt — system prompt phải giữ
nguyên byte-for-byte thì prompt caching mới có tác dụng). LLM trả về
`matchedLoopId` (gom vào loop sẵn có) hoặc `loopLabel` mới. Client **không tin
`matchedLoopId` một cách mù quáng** — id phải nằm trong đúng danh sách vừa gửi
đi, nếu không thì rơi về tra cứu theo nhãn đã chuẩn hoá
(`Loop.normalizeLabel`), vốn có unique index ở DB chống trùng.

Nhưng id **có thật** mà sai loop thì lớp phòng vệ trên không chạm tới được theo
đúng cấu tạo: một id có thật không phân biệt được với một id đúng. Đó cũng là kiểu
hỏng **duy nhất tăng theo độ dài danh sách** (bake-off run 6: 0 → 1 → 5 ở quy mô
0/12/30; run 7: 1 → 2 → 4). Tín hiệu duy nhất tìm được cho nó là *cục bộ và miễn
phí*: prompt bắt khớp vào loop có sẵn thì phải **chép nguyên nhãn của loop đó**,
nên nhãn model tự viết mà lệch nhãn của loop nó vừa chọn là model tự mâu thuẫn —
`LoopReference.MatchedButLabelDiffers`.

Nhãn lệch **không** đồng nghĩa với sai. Chấm lại 1404 lệnh gọi của run 7: 10 ca
nhãn lệch, trong đó **6 ca là khớp nhầm thật** (entry lẽ ra phải tạo loop mới, bị
gắn vào một distractor) và **4 ca là khớp đúng mà nhãn viết rút gọn** ("Học online"
so với "Khoá học online"). Nên đây là một **đánh đổi** — `ConflictingLabelPolicy` —
chứ không phải một bug, và trục quyết định là thứ tự giá trị đã ghi ở
`InventedIdPolicy.NEW_LOOP`: loop trùng thì người dùng gộp tay được, entry gắn nhầm
thì không có màn hình nào bày ra để mà sửa.

`LoopStatus.ARCHIVED` chính là hiện thực của một can thiệp cấp EXISTENCE —
trả lời "không" cho câu hỏi "loop này có nên tồn tại nữa không?". Loop đã lưu
trữ không còn nằm trong danh sách ứng viên khi gom cụm entry mới, nhưng **vẫn
hiện ra ở màn hình chính** trong mục gập lại "Đã lưu trữ": một quyết định dừng
là thứ đáng xem lại, và nếu giấu hẳn thì loop đóng nhầm không còn đường mở lại.

## Sức khỏe vòng lặp (`LoopHealth`)

Tổng hợp cục bộ từ nhiều `LoopEntry` của cùng một `Loop`, **không tốn thêm
lệnh gọi LLM** — đây là cách trả `stateRetained` về đúng bản chất "đo qua
nhiều vòng" mà vẫn giữ chi phí ở mức mục 3.3 architecture.md yêu cầu.

| Thuộc tính | Ý nghĩa |
|---|---|
| `growthRatio` | Tỉ lệ growth, tính trên entry có chiều growth/decay — MAINTENANCE bị loại vì không có chiều đó |
| `consecutiveExecutionCount` | Số entry mới nhất liên tiếp ở cấp EXECUTION |
| `stuckAtExecution` | Cờ cảnh báo trung tâm: loop liên tục cần "cố gắng hơn" mà không tiến triển → tín hiệu đi lên STRUCTURE |
| `dominantInterventionLevel` | Cấp can thiệp hay gặp nhất; khi hòa thì nghiêng về cấp **cao hơn**, vì mắc kẹt ở cấp thấp là thất bại điển hình |
| `trend` | So nửa cũ với nửa mới của chuỗi entry: IMPROVING / STABLE / WORSENING / INSUFFICIENT_DATA |

**Đường đi ra UI:** `ObserveLoopOverview` (domain, Kotlin thuần) ghép danh sách
`Loop` với toàn bộ `LoopEntry` để dựng `LoopSummary` — không tốn thêm lệnh gọi
LLM nào. Màn hình chính liệt kê **loop**, không phải entry, và sắp loop
`needsAttention` (`stuckAtExecution` hoặc `trend == WORSENING`) lên đầu: sắp
thuần theo thời gian sẽ chôn đúng những loop đang có vấn đề, vì mắc kẹt thường
đi kèm bỏ bê. Loop ARCHIVED đi ra `archivedLoops` riêng (sắp theo lần ghi nhận
gần nhất, không theo mức độ cần chú ý — đã dừng thì không còn gì để can thiệp).
Entry chưa thuộc loop nào (`loopId == null`) nằm ở mục "Chưa gom nhóm" — hàng
chờ review thủ công, có lối ra là `ManualVerdict` (xem dưới), không được giấu đi.

## Ba cấp độ can thiệp (`InterventionLevel`)

Áp dụng khi một loop không ổn (GROWTH hoặc DECAY — MAINTENANCE không cần
cấp độ can thiệp nào). Nguyên tắc: không mắc kẹt mãi ở EXECUTION — nếu một
loop liên tục cần "cố gắng hơn" mà không tiến triển, đây là tín hiệu để đi
lên STRUCTURE hoặc EXISTENCE, chứ không phải lặp lại nỗ lực ở cùng một cấp.

- **EXECUTION** — "Tôi có đang làm loop này đủ tốt không?" (kỹ năng, tốc
  độ, kỷ luật)
- **STRUCTURE** — "Bản thân hình dạng của loop này có đúng không?", hay
  đang cố chạy nhanh một thứ sai từ gốc.
- **EXISTENCE** — "Loop này có nên tồn tại nữa không?"

## Nhịp review (`ReviewCadence`)

Biến framework từ lý luận thành thói quen thật:

| Cadence | Câu hỏi | Batch LLM call? |
|---|---|---|
| DAILY | Hôm nay loop nào là growth, loop nào là decay? | Không — real-time từng entry |
| WEEKLY | Pattern nào lặp lại tuần này? Có cần điều chỉnh structure không? | Có |
| QUARTERLY | Có loop nào cần dừng hẳn (existence-level)? | Có |

Cadence càng dài thì càng nên gộp nhiều entry thành 1 lệnh gọi LLM duy nhất
(mục 3.3 "Batch theo thời gian" trong [architecture.md](architecture.md))
thay vì phân tích real-time từng entry — đây là lý do `LoopClassifierRepository`
có riêng `summarize(entries, cadence)` tách khỏi `classify(transcript)`.

`ReviewWorker` hiện thực nhịp này: WorkManager chạy định kỳ đúng những cadence
có `shouldBatchLlmCall`, kết quả lưu thành `LoopReview` (bảng `loop_reviews`,
schema chung ở `shared/schema/loop-review.json`). Ba điểm đáng nhớ:

- **Cửa sổ trượt, không canh mốc lịch.** `ReviewCadence.windowStart(now)` đếm
  lùi từ lúc chạy. Review có thể trễ vài ngày vì máy tắt hoặc mất mạng, mà một
  bản tổng kết bỏ sót ba ngày gần nhất thì vô dụng đúng lúc cần nhất.
- **Cửa sổ rỗng thì không gọi LLM và không lưu gì.** Lần chạy theo lịch kết
  thúc im lặng; riêng khi người dùng bấm "tổng kết ngay", ViewModel kiểm tra
  trước để trả lời ngay thay vì để họ chờ một worker không làm gì.
- **`generatedByModel` đọc từ response**, cùng lý do với
  `classifiedByModel` — cột này phục vụ theo dõi chi phí nên phải trung thực.

## Lọc input trước khi gọi LLM (`InputPreFilter`)

Cost control ở phía client (mục 3.1 architecture.md), chạy hoàn toàn
on-device, không tốn API call. Trước khi gọi `LoopClassifierRepository.classify()`
ở tầng UI/ViewModel, entry bị lọc (rỗng, quá ngắn `< 3` từ, hoặc trùng lặp
gần nhất) sẽ được lưu local với `classification = null` để người dùng
review thủ công sau, thay vì mất hẳn dữ liệu hoặc tốn một lệnh gọi LLM.

## Sửa tay: lối ra của hàng chờ (`ManualVerdict`)

Bộ lọc trên chỉ đúng nếu hàng chờ có lối ra. Không có nó, entry bị lọc — cộng
với entry mà `ClassifyWorker` bỏ cuộc sau một lỗi vĩnh viễn (cấu hình sai, model
từ chối) — nằm lại mãi ở trạng thái chưa phân loại, và
`ClassificationSource.USER` (thứ mà cả worker lẫn migration v1→v2 đều tính đến)
không bao giờ xảy ra thật.

`EntryTriageSheet` mở ra từ **mọi** thẻ ghi nhận, ở cả màn hình chính lẫn chi
tiết loop, và làm bốn việc: gắn phán quyết tay, gom vào loop, gọi lại model, xoá
hẳn. Bốn quyết định thiết kế đáng ghi lại:

- **Người dùng chọn tiêu chí, không chọn nhãn.** Màn hình cho bật/tắt ba điều
  kiện rồi tự suy ra GROWTH/DECAY, đúng luật `parseClassificationResponse` áp cho
  phán quyết của LLM. Cho chọn thẳng "đây là growth" là mở lại đúng cái thiên vị
  lạc quan mà framework muốn chặn.
- **Cờ MAINTENANCE nằm riêng, không suy ra được từ ba tiêu chí.** Duy trì nằm
  *ngoài* chiều growth/decay chứ không phải ở đáy của nó; bật cờ này thì cấp can
  thiệp bị bỏ, cùng luật cứng với đường LLM.
- **Sửa tay xong thì `source = USER` và `classifiedByModel = null`** — kể cả khi
  người dùng không đổi gì so với phán quyết cũ của model. Thẩm quyền đã chuyển,
  và gán tên model cho một phán quyết không tốn token nào là báo cáo sai chi phí.
- **"Phân loại lại bằng model" xoá phán quyết cũ trước khi enqueue.**
  `ClassifyWorker` cố tình bỏ qua entry đã có phán quyết để một worker cũ còn nằm
  chờ không ghi đè người dùng; xoá trước là cách nói "lần này thì được" mà không
  phải nới lỏng lưới an toàn đó. Lệnh này dùng `REPLACE` vì lần thử trước có thể
  đang nằm chờ backoff hàng chục phút.

## Entity trung tâm (`LoopEntry` / `LoopClassification`)

`LoopEntry` là 1 lần ghi nhận — sinh ra từ một lần vuốt-gesture + nói — đã
được (hoặc chưa được) phân loại. `classification` (kiểu `LoopClassification?`)
null nghĩa là chưa phân loại (`isUnclassified`), dù là do bị `InputPreFilter`
lọc hay do lỗi mạng khi gọi LLM. Schema của cặp entity này phải khớp
`shared/schema/loop-entry.json` — đừng sửa field ở đây mà không cập nhật
schema chung.

Hai điểm dễ sai khi đọc `LoopClassification`:

- Cột đánh dấu "đã phân loại hay chưa" là **`source`**, không phải
  `classifiedByModel`. Phán quyết do người dùng tự gắn
  (`ClassificationSource.USER`) để `classifiedByModel = null` nhưng vẫn là một
  phân loại hợp lệ. `classifiedByModel` chỉ phục vụ theo dõi chi phí.
- `summary` **được phép rỗng**. Loại loop, tiêu chí và cấp can thiệp mới là
  giá trị chính của một lần phân loại — không vứt cả kết quả chỉ vì LLM trả
  về mô tả trống.

`LoopClassifierRepository` là interface ở domain — implementation thật (gọi
Anthropic trực tiếp ở Giai đoạn 1, hoặc gọi Cloudflare Worker ở Giai đoạn
2/3) nằm ở `data/repository/`, không đặt trong `domain/loop/`.

## Nguồn gốc khái niệm

Framework này được viết ra từ quan sát cá nhân, không phải từ đọc tài liệu.
Nhưng nó trùng khớp gần như 1-1 với vài dòng nghiên cứu đã có — ghi lại ở
đây để không tự đặt lại tên cho những thứ đã có tên, và để những quyết định
dưới đây không bị đảo ngược vì quên mất lý do.

- **Thang can thiệp EXECUTION / STRUCTURE / EXISTENCE** là một bản nén 3 bậc
  của 12 đòn bẩy trong *Leverage Points: Places to Intervene in a System*
  (Donella Meadows, 1997). Abson và cộng sự (2017) đã nén sẵn thành 4 nhóm
  Parameters / Feedbacks / Design / Intent, ánh xạ khá sạch vào ba cấp ở
  đây. Trùng khớp thứ hai: single / double / triple-loop learning của Argyris
  & Schön.
- **Việc để LLM suy ra ba tiêu chí thay vì cho người dùng tự chấm** không chỉ
  là phòng xa. Argyris đo được khoảng cách giữa *espoused theory* (điều người
  ta tin mình đang làm) và *theory-in-use* (điều thực sự làm) — người ta tin
  chắc mình đang double-loop trong khi hành vi thì không. Đây là bằng chứng
  cho "thiên vị lạc quan" nói ở trên; đừng đổi sang cho người dùng tự chọn
  chỉ vì nó nhanh hơn.
- **Tại sao leo thang lại có tác dụng** thì Perceptual Control Theory
  (William Powers) và Method of Levels (Timothy Carey) giải thích được:
  xung đột ở một cấp chỉ giải được từ một cấp cao hơn. Framework hiện chỉ
  khẳng định nguyên tắc "không mắc kẹt mãi ở EXECUTION" chứ chưa nói vì sao.
- **Khoảng trống đã biết:** framework không có khái niệm *xung đột giữa các
  loop*. Mọi vấn đề đều đang được quy về một loop đơn lẻ chưa đủ tốt. Nhưng
  ca "loop không hỏng, nó chỉ đang thua một loop khác" là có thật và đo được
  — xem [analytics.md](analytics.md) §1(b) và §3.

Xem [analytics.md](analytics.md) để biết những gì có thể phân tích được từ
dữ liệu các loop, và [architecture.md](architecture.md) để biết bối cảnh
kỹ thuật tổng quan.
