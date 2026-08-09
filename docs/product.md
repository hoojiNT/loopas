# Sổ theo dõi vấn đề sản phẩm

Tài liệu này liệt kê những chỗ sản phẩm **chưa dùng được**, không phải những
chỗ code chưa đẹp. Tiêu chí để một mục có mặt ở đây: nó chặn người dùng nhận
được giá trị, hoặc làm mất giá trị đã tích luỹ được.

Khác với [analytics.md](analytics.md) (định hướng phân tích) và
[architecture.md](architecture.md) (bối cảnh kỹ thuật), đây là danh sách có
trạng thái. Mỗi mục có ID cố định để nhắc tới trong commit và trong các bản
review sau; **đừng đánh số lại** khi một mục đóng — đóng thì đổi trạng thái,
giữ nguyên ID và giữ nguyên phần ghi *tại sao*.

Trạng thái: `MỞ` · `ĐANG LÀM` · `XONG` · `CHỜ QUYẾT ĐỊNH` (không phải việc kỹ
thuật, cần chủ sản phẩm chọn hướng trước khi có gì để làm).

---

## Thứ tự ưu tiên và lý do của thứ tự đó

Xếp theo nguyên tắc phân tầng giống `analytics.md` §1: **tầng dưới hỏng thì
mọi tầng trên nó vô nghĩa**.

1. **Không phát hành được** — không ai dùng thì mọi thứ khác không tồn tại.
2. **Mất dữ liệu** — dữ liệu là thứ duy nhất người dùng bỏ vào; mất nó là mất
   luôn người dùng, vĩnh viễn.
3. **Mất giá trị tích luỹ** — dữ liệu còn nhưng không đọc ra được, hoặc bị
   phân mảnh đến mức `LoopHealth` sai.
4. **Mở rộng** — thị trường, đo lường, lưới an toàn kỹ thuật.

Đảo thứ tự này là cách quen thuộc để làm ra một app đầy tính năng mà không ai
cài được.

---

## Tầng 1 — Không phát hành được

### P1 · Accessibility service không làm gì nhưng vẫn bị khai báo — `XONG`

`LoopAccessibilityService.onAccessibilityEvent` là no-op. Toàn bộ lý do service
tồn tại là để dựng `OverlayBubbleController` trong `onServiceConnected`, mà
bong bóng chỉ cần `SYSTEM_ALERT_WINDOW`.

Hai hậu quả, và cái thứ nhất là loại chặn cứng:

- **Vi phạm chính sách Google Play.** Dùng Accessibility API cho mục đích không
  phải trợ năng là lý do bị từ chối hoặc gỡ khỏi store.
- **Bước cài đặt đắt nhất Android để đổi lấy không gì cả.** Người dùng phải tự
  vào Cài đặt → Trợ năng bật tay.

Đây là loại lỗi hiếm: sửa nó vừa gỡ blocker phát hành, vừa **giảm** một quyền,
vừa rút ngắn onboarding. Không có đánh đổi nào để cân nhắc.

**Đã làm:** thay bằng `BubbleService` — foreground service kiểu `specialUse`,
chỉ cần `SYSTEM_ALERT_WINDOW`. Trạng thái bật/tắt lưu ở DataStore và bật lại
trong `LoopAssistantApp.onCreate`, cố tình **không** dùng `RECEIVE_BOOT_COMPLETED`:
đổi một quyền lấy một quyền thì không giải quyết gì, và bong bóng sống lại ở
lần mở app kế tiếp là đủ tốt cho một app ghi chú cá nhân.

### P2 · Chuỗi quyền dài hơn chuỗi giá trị — `CHỜ QUYẾT ĐỊNH`

Trước khi ghi được entry đầu tiên, người dùng phải qua: `RECORD_AUDIO`,
`POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, và **nhập API key trong Cài đặt**.
Không có màn hình onboarding nào — `ui/` chỉ có dashboard/entry/loop/review/settings.

P1 đã bỏ được một cửa (Trợ năng). Cửa còn lại đáng kể nhất là API key, và nó
không phải việc kỹ thuật mà là một lựa chọn thị trường — xem
[Quyết định đang chờ](#quyết-định-đang-chờ) mục Đ1. Thiết kế onboarding phụ
thuộc hoàn toàn vào lựa chọn đó, nên làm onboarding trước khi chốt là làm hai lần.

### P3 · Nhận dạng giọng nói không khoá ngôn ngữ — `XONG`

`SpeechRecognitionManager` không set `EXTRA_LANGUAGE`, nên dùng locale của máy.
Một app tiếng Việt trên máy đặt tiếng Anh cho ra transcript rác — và transcript
rác thì `InputPreFilter` **không** lọc được (nó vẫn đủ 3 từ), nên app tiêu tiền
LLM để phân loại một câu vô nghĩa. Đây là chỗ hiếm hoi mà một lỗi cấu hình
client chuyển thẳng thành chi phí biến đổi.

Kèm theo: không có partial results (người dùng nói mà màn hình đứng im, không
biết máy có nghe không), và lỗi hiện cho người dùng cuối là một con số —
`"Lỗi nhận dạng giọng nói (mã 7)"`.

**Đã làm:** khoá `vi-VN`, bật partial results để `QuickCaptureActivity` hiện
chữ đang nghe được, và ánh xạ từng mã lỗi `SpeechRecognizer` sang một câu nói
được người dùng phải làm gì tiếp.

---

## Tầng 2 — Mất dữ liệu

### P4 · Không có export, không có backup thật — `XONG`

> **Đ2 đã chốt (09/08/2026): import là thay thế toàn bộ.**

Tìm cả repo không có một dòng export nào. `allowBackup="true"` trong manifest là
Android auto-backup: không do app kiểm soát, chỉ chạy khi người dùng đã bật
Google backup, và **không phải là cách người dùng lấy dữ liệu của mình ra**.

Với một sản phẩm mà giá trị tích luỹ theo thời gian — `LoopHealth` cần khoảng
5–10 entry mỗi loop mới có nghĩa — mất dữ liệu không chỉ là mất dữ liệu, nó là
mất luôn lý do quay lại.

Giá để sửa gần bằng không vì `shared/schema/*.json` **đã là** định nghĩa duy
nhất của `LoopEntry` / `Loop` / `LoopReview` / `LlmCall`. Export theo đúng
schema đó vừa là backup, vừa là đường di trú sang Giai đoạn 2 khi Worker/D1 có
thật — nên nó phải bám schema, không phải một định dạng tiện tay.

**Đã làm:** `LoopDataExporter` sinh một tài liệu JSON duy nhất, ghi qua SAF từ
Cài đặt. `LoopDataImporter` nạp lại theo ngữ nghĩa **thay thế toàn bộ**, cả xoá
lẫn nạp trong một transaction — hỏng giữa chừng thì người dùng còn nguyên dữ
liệu cũ, thay vì mất sạch và chưa có gì thay thế, đúng cái mà tính năng này sinh
ra để chống. Hộp xác nhận nói ra hậu quả bằng lời, vì người mở màn hình này
thường đang khôi phục sau khi mất máy, tức là đang lo — lúc dễ bấm bừa nhất.

`normalizedLabel` được **tính lại** khi nạp chứ không tin vào file: cột đó có
unique index và là lưới chống trùng loop; một file sửa tay có `normalizedLabel`
lệch với `label` sẽ phá đúng cái lưới đó theo cách không nhìn thấy được.

Nhập chồng (gộp hai máy) vẫn chưa làm và nếu cần thì phải là một hàm riêng, không
phải một cờ ở đây — hai đường đi có tập lỗi hoàn toàn khác nhau.

---

## Tầng 3 — Mất giá trị tích luỹ

### P5 · Không có lịch sử, không có tìm kiếm — `XONG`

`LoopEntryDao` không có query tìm kiếm nào; dashboard chỉ hiện `loops`,
`archivedLoops`, `ungroupedEntries`. Ghi 200 entry rồi muốn tìm lại "hôm đó
mình nói gì về việc đọc sách" thì không có đường nào.

Nói thẳng ra: ở trạng thái đó, app **không vượt qua chính bài kiểm tra của nó**.
Có input, có phân loại, nhưng state đã giữ lại không ai truy cập được và người
dùng không có tín hiệu phản hồi nào để điều chỉnh. Theo `GrowthLoopCriteria`
thì đấy là DECAY.

**Đã làm:** màn hình lịch sử với tìm kiếm `LIKE` trên `rawTranscript`. Cố tình
**không** dùng FTS: FTS đòi bump version DB + migration viết tay + cập nhật
`MigrationTest`, trong khi ở quy mô cá nhân (vài nghìn entry) `LIKE` là đủ.
Đổi sang FTS khi có người dùng thật chạm trần, không phải trước đó.

### P6 · Không gộp được loop — `XONG`

`LoopRepository` chỉ có `findOrCreateByLabel`, `rename`, `setStatus`. Không xoá,
không gộp, không di chuyển hàng loạt entry.

Đặt cạnh hai quyết định đã ghi trong `CLAUDE.md` thì đây là mâu thuẫn nội tại,
không phải tính năng thiếu:

- `resolveLoopReference` **cố ý** chọn tạo loop trùng còn hơn tham chiếu treo;
- bake-off đo được model chọn id **có thật nhưng sai** tăng theo độ dài danh
  sách loop 0 → 12 → 30: run 6 ra 0 → 1 → 5, run 7 ra 1 → 2 → 4 trên cùng ba quy
  mô. `README.md` gọi đường cong tăng này là "kết luận vững nhất của cả hai run",
  và lưới phòng vệ hiện tại về mặt cấu trúc không chặn được ca đó — một id có
  thật thì không phân biệt được với id đúng.

Hai run độc lập cùng kết luận là lý do mục này không thể coi là nhiễu của một
lượt đo. Đáng chú ý thêm: cả hai run đều thấy **bịa id không** đi theo quy mô
(4 → 8 → 4 và 0 → 8 → 2), tức là thứ đang lớn dần đúng là thứ mà `merge` sinh ra
để dọn, không phải thứ mà `resolveLoopReference` đã chặn được.

Tức là hệ thống được thiết kế để tích luỹ loop trùng và entry gán nhầm, còn UI
chỉ cho archive hoặc đổi tên. Entry nằm sai chỗ thì `LoopHealth` của **cả hai**
loop đều sai — mà `LoopHealth` chính là sản phẩm. Sửa tay từng entry qua
`EntryTriageSheet` là có, nhưng ở quy mô 30 loop đó là hình phạt, không phải
lối thoát.

Điều đáng lo nhất: lỗi này ăn mòn đúng vào người dùng **lâu năm nhất** — nhóm
mà toàn bộ retention phụ thuộc vào.

**Đã làm:** `LoopRepository.merge(sourceId, targetId)` chuyển toàn bộ entry rồi
xoá loop nguồn, gọi từ màn hình chi tiết loop. Xoá chứ không archive: một loop
đã rỗng entry mà còn nằm trong danh sách chỉ làm dài thêm đúng cái danh sách mà
run 6 và run 7 đều đo được là nguồn gây gán sai.

### P7 · Review tuần/quý xây trên nền yếu nhất — `XONG`

> **Đ4 đã chốt (09/08/2026): bỏ periodic QUARTERLY, tính khi mở app.**

Bản review là móc giữ chân lớn nhất của sản phẩm, nhưng đang được xây ngược:

- `ReviewWorker` cho WEEKLY/QUARTERLY chạy bằng một **lệnh gọi LLM có mạng**,
  và thất bại im lặng đúng như `ClassifyWorker`.
- QUARTERLY là `PeriodicWorkRequestBuilder(90 ngày)`. Trên máy thật — Doze, app
  bị kill, đổi máy — một periodic work 90 ngày gần như không bao giờ chạy.
- Trong khi đó `analytics.md` §1 Tầng 3a chỉ ra thứ giá trị nhất là **hồ sơ
  tiêu chí hỏng** ("loop này không thiếu nỗ lực, nó thiếu một phép đo"), và nói
  rõ nó tính được cục bộ, không cần thêm một byte dữ liệu nào.

Đang dùng cơ chế đắt và mong manh cho đúng việc mà cơ chế rẻ và chắc chắn làm
tốt hơn. Hướng: tính chẩn đoán cục bộ trước, LLM chỉ là lớp phủ thêm khi gọi
được — review không bao giờ được rỗng chỉ vì mất mạng.

**Đã làm — nửa đầu:** `CriteriaFailureProfile` tổng hợp tiêu chí nào hỏng qua
nhiều entry, đọc ra ở `LoopHealth.criteriaFailure` và hiện trên màn hình chi
tiết loop dưới dạng một chẩn đoán kèm cấp can thiệp nên dùng. Thuần
`domain/loop/`, không gọi LLM, có test JUnit. Hai quyết định đi kèm (ngưỡng
"hỏng kinh niên" và cách gộp các tổ hợp còn lại theo chuỗi nhân quả) ghi ở
`analytics.md` §1 Tầng 3a.

**Đã làm — nửa sau:** `LocalReviewDigest` (thuần domain) dựng phần chẩn đoán
trước, `ReviewWorker` phủ phần LLM lên nếu gọi được. Ba điểm đáng ghi lại:

- **Chẩn đoán tính trên toàn bộ lịch sử loop, không chỉ trong cửa sổ review.**
  Nó là thuộc tính "qua nhiều vòng"; tính riêng trong một tuần thì lại rơi đúng
  vào cái bẫy mà `LoopHealth` sinh ra để tránh.
- **Thất bại LLM vẫn trả `Result.success()`.** Bản review cho cửa sổ đó đã tồn
  tại, và một lần retry thành công sau đó sẽ tạo bản thứ hai cho cùng khoảng
  thời gian. Đổi lại là mất phần tường thuật của model trong lần đó — chấp nhận
  được, vì phần chẩn đoán mới là phần nói cho người dùng biết phải làm gì.
- **Ràng buộc mạng vẫn giữ.** Nghe như mâu thuẫn, nhưng nó làm WorkManager
  *hoãn* chứ không *hỏng*: chờ vài giờ để có cả phần tường thuật tốt hơn là tiêu
  mất bản review của tuần đó cho một bản chỉ có chẩn đoán. Phần cục bộ là lưới
  cho những thất bại mà chờ không cứu được — chưa cấu hình API key, nhà cung cấp
  trả lỗi, hết credit.

QUARTERLY chuyển sang `ReviewCatchUp` chạy lúc mở app. Chi tiết dễ sai đã có
test: **chưa từng review lần nào thì mốc là entry cũ nhất**, không phải "chưa
tới hạn" — nếu không, một cadence không có lịch định kỳ sẽ chờ chính cái nó phải
tạo ra và không bao giờ chạy lần đầu.

Đánh đổi đã biết: người dùng không còn được *nhắc* đúng ngày với review quý. Nếu
sau này thấy thiếu, chỗ bù là một thẻ "tới hạn tổng kết quý" trên dashboard, chứ
không phải quay lại periodic work.

---

## Tầng 4 — Mở rộng

### P8 · Test không phủ chỗ quyết định trải nghiệm — `MỞ`

14 test class, toàn bộ ở `domain/loop` và `data/llm` — framework, parsing, error
mapping. **Không có test nào cho ViewModel, repository, DAO, hay worker.**
Những thứ quyết định người dùng thấy gì (worker retry đúng không, notification
có bắn không, triage ghi đúng không) hoàn toàn không có lưới.

`MigrationTest` cần thiết bị nên thực tế hiếm khi chạy — trong khi migration
hỏng là mất dữ liệu người dùng, tức là hạng nặng nhất trong tài liệu này.

### P9 · Chuỗi tiếng Việt hardcode trong Kotlin — `CHỜ QUYẾT ĐỊNH`

`strings.xml` có đúng 3 dòng; mọi text còn lại nằm thẳng trong Compose. Không
phải vấn đề hôm nay — quy ước "chuỗi hướng người dùng là tiếng Việt" là cố ý và
đúng cho thị trường đầu tiên. Nhưng cần biết cái giá: **không i18n được nếu
không sửa toàn bộ UI layer**, trong khi open-source lan chủ yếu ở thị trường
tiếng Anh. Xem Đ3.

### P10 · Không có gì để đo — `CHỜ QUYẾT ĐỊNH`

Local-first nghĩa là không có funnel, không có retention curve, không biết
người dùng rụng ở cửa nào. `llm_calls` là sổ chi phí cục bộ, không phải
analytics sản phẩm. Xem Đ5.

---

## Quyết định đang chờ

Những mục này **không có việc kỹ thuật để bắt đầu** cho tới khi có lựa chọn.
Làm trước là làm hai lần.

### Đ1 · BYOK hay Worker proxy? — **đã chốt (09/08/2026): cả hai**

**Quyết định: Worker proxy là mặc định, BYOK là lựa chọn.** Người mới không thấy
màn hình cấu hình nào; ai quan tâm riêng tư hoặc muốn chạy model local vẫn cắm
key riêng được. Đắt nhất về công, nhưng không phải chọn giữa hai nhóm người dùng.

**Chưa triển khai** — đây là mốc lớn nhất còn lại và nó vượt ra ngoài `android/`:

1. ~~**`worker/` (Cloudflare, TypeScript) chưa tồn tại.**~~ **Đã có** —
   `POST /v1/classify`, `POST /v1/summarize`, key nhà cung cấp giữ ở server bằng
   `wrangler secret`, hạn mức theo thiết bị và trần chi tiêu ngày trong KV, nhận
   diện thiết bị bằng `X-Device-Id` không cần tài khoản. 31 test, chưa deploy.
   Xem [`worker/README.md`](../worker/README.md).
2. **Client cần một `LlmProvider` mới** cho proxy. Cùng lý do `OPENROUTER` tách
   khỏi `OPENAI_COMPAT`: nó khác về *policy* (không có key người dùng, có hạn
   mức), không chỉ khác URL.
3. **Onboarding (P2)** mới làm được sau khi có (1) và (2), vì bước "bạn muốn
   dùng mặc định hay tự cắm key?" chỉ tồn tại khi cả hai đường đều chạy.

Ghi lại lý do phải theo thứ tự này: làm onboarding trước khi proxy chạy là làm
hai lần, và đó chính là lý do P2 bị chặn chứ không phải vì thiếu thiết kế.

<details>
<summary>Bối cảnh lúc quyết định</summary>

### Đ1 (gốc) · BYOK hay Worker proxy? (chặn P2)

- **Giữ BYOK** — người dùng tự nhập key. Thị trường là dev / power user / cộng
  đồng local-LLM. Nhỏ, nhưng đúng với vị thế open-source, không tốn tiền và
  không chạm vào transcript của ai.
- **Dựng Worker proxy (Giai đoạn 2)** — onboarding zero-config, mở ra người dùng
  thường. Chi phí đã đo: $0.00011/lần phân loại, tức ~$0.011/người/tháng ở 100
  entry. Tiền không phải rào cản ở quy mô cá nhân; rào cản là nhận trách nhiệm
  về key, abuse, và về việc transcript đi qua máy chủ của mình.

Chốt cái này rồi mới thiết kế được onboarding, và onboarding là thứ quyết định
tỉ lệ kích hoạt.

</details>

### Đ2 · Ngữ nghĩa import — **đã chốt (09/08/2026): thay thế toàn bộ**

Đã triển khai, xem P4. Nhập chồng để lại cho lúc thật sự cần dùng nhiều máy.

### Đ4 · Bỏ periodic QUARTERLY? — **đã chốt (09/08/2026): bỏ, tính khi mở app**

Đã triển khai, xem P7.

### Đ3 · i18n bây giờ hay để sau? (chặn P9)

Tách chuỗi ra `strings.xml` là việc cơ học nhưng chạm mọi file UI. Rẻ hơn nhiều
nếu làm trước khi thêm màn hình mới, đắt dần theo mỗi màn hình thêm vào.

### Đ5 · Có telemetry opt-in không? (chặn P10)

Đo được funnel, hay giữ đúng lời hứa local-first tuyệt đối và chấp nhận đo bằng
phỏng vấn định tính. Nếu có: tối thiểu (kích hoạt, số entry, tỉ lệ retry), và
**không bao giờ** là transcript.

---

## Ghi chú cho lần cập nhật sau

Khi một mục chuyển sang `XONG`, giữ nguyên phần mô tả *tại sao* và chỉ thêm một
đoạn "Đã làm". Phần "tại sao" là thứ đắt nhất trong tài liệu này — nó là cái
ngăn một người (hoặc một model) sau này khôi phục lại đúng vấn đề vừa sửa vì
tưởng nó là thiếu sót.
