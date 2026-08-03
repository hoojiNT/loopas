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

## Lọc input trước khi gọi LLM (`InputPreFilter`)

Cost control ở phía client (mục 3.1 architecture.md), chạy hoàn toàn
on-device, không tốn API call. Trước khi gọi `LoopClassifierRepository.classify()`
ở tầng UI/ViewModel, entry bị lọc (rỗng, quá ngắn `< 3` từ, hoặc trùng lặp
gần nhất) sẽ được lưu local với `classification = null` để người dùng
review thủ công sau, thay vì mất hẳn dữ liệu hoặc tốn một lệnh gọi LLM.

## Entity trung tâm (`LoopEntry` / `LoopClassification`)

`LoopEntry` là 1 lần ghi nhận — sinh ra từ một lần vuốt-gesture + nói — đã
được (hoặc chưa được) phân loại. `classification` (kiểu `LoopClassification?`)
null nghĩa là chưa phân loại (`isUnclassified`), dù là do bị `InputPreFilter`
lọc hay do lỗi mạng khi gọi LLM. Schema của cặp entity này phải khớp
`shared/schema/loop-entry.json` — đừng sửa field ở đây mà không cập nhật
schema chung.

`LoopClassifierRepository` là interface ở domain — implementation thật (gọi
Anthropic trực tiếp ở Giai đoạn 1, hoặc gọi Cloudflare Worker ở Giai đoạn
2/3) nằm ở `data/repository/`, không đặt trong `domain/loop/`.

Xem [architecture.md](architecture.md) để biết bối cảnh kỹ thuật tổng quan.
