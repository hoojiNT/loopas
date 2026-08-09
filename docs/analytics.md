# Phân tích dữ liệu loop

Tài liệu này trả lời ba câu hỏi: từ dữ liệu đang ghi nhận thì **phân tích
được gì**, các **metric liên hệ với nhau ra sao**, và **nghiên cứu nào đã
có** để không phải tự bịa lại từ đầu.

Đây là tài liệu định hướng, không phải đặc tả. Nó tồn tại vì một quan sát
cụ thể: app đang ghi dữ liệu đều đặn nhưng tiêu thụ được rất ít. Ba tiêu chí
`stateRetained` / `hasFeedbackSignal` / `adjustsBasedOnFeedback` được lưu
riêng lẻ trên từng entry, rồi ở cấp loop bị nén thành một con số
`growthRatio` duy nhất — tức là thông tin **tiêu chí nào hỏng**, thứ quyết
định phải can thiệp ở đâu, bị vứt đi ngay tại chỗ.

Xem [loop-framework.md](loop-framework.md) cho định nghĩa khái niệm và
[architecture.md](architecture.md) cho bối cảnh kỹ thuật.

---

## 1. Phân tích được gì

Chia theo tầng. Mỗi tầng chỉ dùng dữ liệu của tầng dưới, nên tầng nào hỏng
thì mọi tầng trên nó vô nghĩa — điểm này quan trọng, mục 2 sẽ quay lại.

**Tầng 0 — dữ liệu thô.** `createdAt`, `rawTranscript`, `loopId`, ba tiêu
chí, `interventionLevel`, `source`, `classifiedByModel`. Đó là tất cả những
gì có. Không có thời lượng, không có vị trí, không có mức năng lượng, không
có gì khác.

**Tầng 1 — per-entry, đã có.** `loopType` suy ra từ AND ba tiêu chí;
`GrowthLoopCriteria.missingConditions()`.

**Tầng 2 — per-loop, đã có.** `growthRatio`, `consecutiveExecutionCount`,
`stuckAtExecution`, `dominantInterventionLevel`, `trend` — toàn bộ ở
`domain/loop/LoopHealth.kt`.

### Tầng 3 — per-loop, chưa có nhưng tính được ngay

#### a) Hồ sơ tiêu chí hỏng

Đây là phần giá trị nhất đang bị bỏ phí, và nó không cần thêm một byte dữ
liệu nào.

Ba boolean không độc lập với nhau — chúng là một chuỗi nhân quả. Không giữ
lại được gì thì phản hồi chẳng nói lên điều gì; không có phản hồi thì
"điều chỉnh" chỉ là đổi hướng ngẫu nhiên. Vì vậy trong tám tổ hợp có thể,
những tổ hợp thực sự hay gặp rất ít, và **tiêu chí nào hỏng là một chẩn
đoán, không phải một lỗi**:

| Thiếu | Chẩn đoán | Cấp can thiệp đúng |
|---|---|---|
| chỉ `stateRetained` | Nỗ lực bốc hơi — có đo, có sửa, nhưng không tích luỹ | STRUCTURE: thêm nơi lưu trữ, một hiện vật |
| chỉ `hasFeedbackSignal` | Tích luỹ mù — xây mà không đo; "điều chỉnh" ở đây là tự huyễn | STRUCTURE: lắp một phép đo |
| chỉ `adjustsBasedOnFeedback` | Phản hồi bị phớt lờ — có dữ liệu, hành vi không đổi | EXECUTION; lặp lại thì lên EXISTENCE |
| `stateRetained` + `hasFeedbackSignal` | Loop tiêu thụ — lướt, đọc thụ động | EXISTENCE |
| cả ba | Trì trệ thuần | EXISTENCE |

`missingConditions()` đã tính đúng thứ này cho **một** entry, nhưng không có
gì tổng hợp nó qua nhiều entry. Tổng hợp lại sẽ biến `stuckAtExecution` từ
một cảnh báo chung chung ("loop này có vấn đề") thành một chỉ dẫn cụ thể
("loop này không thiếu nỗ lực, nó thiếu một phép đo").

**Đã làm** — `domain/loop/CriteriaFailureProfile.kt`, đọc ra ở
`LoopHealth.criteriaFailure` và hiện trên màn hình chi tiết loop. Hai quyết
định phải ghi lại vì bảng trên không nói:

- **Ngưỡng "hỏng kinh niên" là quá nửa số entry đánh giá được**, không phải
  "từng thiếu một lần". Một lần thiếu là chuyện bình thường của một vòng lặp
  đang chạy; lấy ngưỡng đó thì gần như mọi loop đều bị chẩn đoán, và một chẩn
  đoán luôn đúng thì không có thông tin. Kèm sàn 3 entry: phán quyết per-entry
  chỉ là ảnh chụp, hai ảnh chụp chưa phải một thuộc tính "qua mỗi vòng".
- **Ba tổ hợp còn lại trong tám tổ hợp được gộp theo chuỗi nhân quả**, không
  bị bỏ trống. Thiếu `hasFeedbackSignal` *và* `adjustsBasedOnFeedback` đọc là
  "tích luỹ mù", vì không có phản hồi thì việc không điều chỉnh là **hệ quả**
  chứ không phải một vấn đề thứ hai — chẩn đoán phải trỏ vào cái nằm trước
  trong chuỗi, nếu không người dùng đi sửa phần ngọn. Cùng lý do, thiếu
  `stateRetained` + `adjustsBasedOnFeedback` đọc là "nỗ lực bốc hơi".

#### b) Ma trận chuyển trạng thái cấp can thiệp

Framework khẳng định "không mắc kẹt mãi ở EXECUTION". Khẳng định đó ngụ ý
một chuỗi Markov bậc 1 trên ba trạng thái — và ba hình dạng khác nhau về
bản chất:

- **Leo thang**: EXECUTION → STRUCTURE → (ổn định hoặc ARCHIVED). Framework
  đang chạy đúng như thiết kế.
- **Mắc kẹt**: EXECUTION → EXECUTION → … `stuckAtExecution` đã bắt được ca
  này.
- **Dao động**: EXECUTION ↔ STRUCTURE lặp đi lặp lại không bao giờ kết
  thúc. **Ca này hiện hoàn toàn vô hình**, và nó nguy hiểm vì bị đọc nhầm.
  Người dùng đang thực sự leo thang — mỗi lần lên STRUCTURE là một lần làm
  đúng — nhưng rồi rơi xuống lại. Đó không phải vấn đề thực thi và cũng
  không phải vấn đề cấu trúc. Đó là dấu hiệu **xung đột mục tiêu**: loop
  này cạnh tranh nguồn lực với một loop khác, và mâu thuẫn đó không giải
  được ở cấp của chính nó (xem §3, Emmons và PCT).

Ma trận 3×3 đếm số lần chuyển giữa các cấp là đủ để phân biệt ba hình dạng,
và nó tính được từ đúng dữ liệu đang có.

#### c) Nhịp ghi nhận

Khoảng cách trung vị giữa hai entry liên tiếp của cùng một loop, số ngày kể
từ entry gần nhất, và một cờ "im lặng" tính **tương đối với baseline của
chính loop đó**. Một loop vốn tuần một lần mà im 10 ngày là bình thường;
một loop vốn ngày một lần mà im 10 ngày là một sự kiện.

Hiện `LoopSummary.lastEntryAt` chỉ dùng để sắp xếp, chưa được đọc như một
tín hiệu.

#### d) Mật độ từ nhân quả và từ thấu hiểu

Tỉ lệ các từ như "vì", "bởi vì", "nên", "do đó", "hoá ra", "nhận ra",
"hiểu ra", "thật ra" trên tổng số từ của `rawTranscript`, theo thời gian.

Đây là tín hiệu **độc lập với LLM** về việc phản tư có đang sâu lên hay
không, chạy được hoàn toàn on-device, không tốn một lệnh gọi nào. Nó cũng
là phép kiểm tra chéo cho phán quyết `adjustsBasedOnFeedback`: nếu model
liên tục chấm "có điều chỉnh" trong khi ngôn ngữ của người dùng không hề có
cấu trúc nhân quả, thì một trong hai đang sai. Cơ sở thực nghiệm ở §3
(Pennebaker).

### Tầng 4 — liên loop, chưa có

Phân bổ chú ý giữa các loop; tương quan trễ giữa các loop (loop nào trì trệ
kéo theo loop nào); và danh mục loop — bao nhiêu GROWTH đang chạy song song
so với số giờ thật sự có trong tuần. Tầng này cần mật độ dữ liệu cao hơn,
xem §4 giai đoạn C.

---

## 2. Các metric liên hệ với nhau như thế nào

Phần này chủ yếu là cảnh báo. Các metric hiện tại **không** độc lập với
nhau như giao diện đang ngầm gợi ý, và vài liên hệ trong số đó đủ mạnh để
làm hỏng kết luận.

**1. `growthRatio` và `stuckAtExecution` không độc lập.** Một loop mắc kẹt ở
EXECUTION gần như luôn là loop DECAY — đó gần như là định nghĩa. Nên
`needsAttention = stuckAtExecution || trend == WORSENING` trong `LoopSummary`
đang đếm hai lần cùng một hiện tượng, chứ không phải gộp hai bằng chứng độc
lập. Không phải bug: hai điều kiện OR nhau thì trùng lặp chỉ làm cờ nhạy
hơn. Nhưng khi nào bắt đầu **báo cáo** cho người dùng theo kiểu "hai tín
hiệu cùng chỉ về loop này" thì đó là nói quá, và cần đo tương quan thật
trên dữ liệu thật trước.

**2. `trend` chưa có trục thời gian.** `LoopHealth.trend` chia đôi chuỗi
entry theo **số lượng**, không theo thời gian (`LoopHealth.kt:97-110`). Hệ
quả: hai loop có `trend` giống hệt nhau có thể là 20 entry trong 3 ngày và
20 entry trong 8 tháng. Mọi so sánh giữa các loop có tần suất khác nhau đều
không có nghĩa, và mọi phát biểu kiểu "tháng này tôi tốt lên" đều chưa có
cơ sở.

Đây là điều kiện tiên quyết cho tất cả những gì ở §3: **không sửa cái này
thì mọi phân tích chuỗi thời gian phía sau đều xây trên cát.**

**3. Tần suất ghi nhận là biến gây nhiễu lớn nhất của toàn hệ thống.** Ta
chỉ có dữ liệu về loop mà ta *nói tới*. Một loop im lặng có thể là:

- (a) đã chết,
- (b) đã tự động hoá tới mức không còn đáng nhắc — tức là **thành công**,
- (c) đang bị né tránh vì khó chịu.

Ba nghĩa ngược nhau hoàn toàn, và dữ liệu hiện tại không phân biệt được cái
nào. Tệ hơn: chính quá trình lấy mẫu bị nhiễu bởi đúng thứ ta muốn đo — khi
một loop xấu đi thì người ta ghi về nó ít đi, nên dữ liệu tự động thiên vị
về phía lạc quan. Đây là lỗ hổng nghiêm trọng nhất trong toàn bộ tài liệu
này, và cũng là thứ rẻ nhất để vá (§4 giai đoạn B).

**4. `unclassifiedCount` đo hệ thống, không đo loop.** Nó dâng lên khi LLM
lỗi hoặc khi người dùng không triage — không liên quan gì tới sức khoẻ vòng
lặp. Phải loại nó khỏi mọi metric nội dung.

Có một tương tác cần biết: `consecutiveExecutionCount` cố ý để entry chưa
phân loại làm đứt chuỗi, với lý do đã ghi rõ trong code — "chuỗi bị đứt thì
không còn là *liên tiếp*" (`LoopHealth.kt:82-86`). Lý do đó đúng theo nghĩa
đen của từ. Nhưng nó khiến một đợt lỗi LLM có thể che mất đúng loop đang
mắc kẹt, tức là một sự cố hạ tầng lặng lẽ làm tắt một cảnh báo nội dung.
Chưa cần đổi hành vi; cần biết rằng nó tồn tại và kiểm tra khi bắt đầu tin
vào con số này.

Cùng nhóm: `growthRatio` trả `0f` khi chưa có entry nào có chiều growth/decay
(`LoopHealth.kt:30-34`). "Chưa đo được" và "0% phát triển" đang bị gộp làm
một — cùng đúng cái lỗi mà `LlmCall.costUsd` đã cẩn thận tránh bằng cách để
`null`. Ở UI hiện tại vô hại vì `healthHeadline` xử lý riêng ca rỗng, nhưng
bất kỳ phép tổng hợp nào đọc thẳng `growthRatio` sẽ kéo trung bình xuống.

**5. `classifiedByModel` là biến kiểm soát bắt buộc cho mọi phân tích dọc.**
Đổi model có thể làm `growthRatio` nhảy bậc và trông y hệt như tiến bộ thật.
Điểm may mắn: vì cột này được ghi trung thực theo response chứ không phải
hằng số biên dịch, ta **kiểm tra được** — cắt chuỗi theo mốc đổi model rồi
so sánh hai phía. Không làm bước này thì mọi kết luận "tôi đang tốt lên"
đều đáng ngờ ngang nhau.

**6. `llm_calls` trực giao với self-insight**, nhưng là mẫu số hữu ích: chi
phí trên mỗi insight được xác nhận. Lưu ý sẵn có trong code: `medianLatencyMs`
thực chất là `AVG` — SQLite không có hàm median (`LlmCallDao.kt:48`). Tên cột
giữ nguyên ý nghĩa "độ trễ tiêu biểu", nhưng đừng báo cáo nó như median.

**7. Goodhart.** Ngay khi `growthRatio` hiện lên màn hình, người dùng bắt
đầu kể chuyện theo hướng nâng nó lên. Đây là lý do phải giữ tập nhãn tay làm
mỏ neo, và là lý do §3 ưu tiên những tín hiệu người dùng không điều khiển
trực tiếp được: nhịp ghi nhận, mật độ từ nhân quả.

---

## 3. Nghiên cứu tham khảo được

Framework trong `loop-framework.md` hiện không có trích dẫn nào. Nó trùng
khớp gần như 1-1 với vài dòng nghiên cứu đã tồn tại — không tận dụng thì
vừa bỏ đi phần đã được kiểm chứng, vừa tự đặt lại tên cho những khái niệm
đã có tên.

Chia ba nhóm theo mức độ dùng được ngay.

### Nhóm 1 — cho framework một phả hệ

Dùng được ngay, chỉ tốn công viết.

**Donella Meadows — *Leverage Points: Places to Intervene in a System*
(1997/1999).** Thang EXECUTION / STRUCTURE / EXISTENCE là một bản nén 3 bậc
của 12 đòn bẩy của Meadows. Abson và cộng sự (2017) đã nén sẵn thành 4 nhóm:
Parameters, Feedbacks, Design, Intent. Ánh xạ khá sạch — EXECUTION ≈
Parameters, STRUCTURE ≈ Feedbacks + Design, EXISTENCE ≈ Intent.

*Gợi ý cụ thể:* Meadows tách riêng **độ trễ phản hồi** (#9) và **luồng thông
tin** (#10). App hiện không có từ vựng nào cho ca "phản hồi có tồn tại nhưng
đến quá muộn, hoặc đo sai thứ" — trong khi đó gần như chắc chắn là kiểu hỏng
phổ biến nhất của `hasFeedbackSignal` ở người trưởng thành đi làm. Hiện nó
bị gộp chung vào "không có phản hồi", mất hẳn phân biệt.

**Chris Argyris & Donald Schön — single / double / triple-loop learning.**
Trùng khớp trực tiếp với thang can thiệp: single-loop là sửa hành động
(EXECUTION), double-loop là xét lại biến chi phối (STRUCTURE), triple-loop
là xét lại chính cách ta chọn cái gì đáng xét lại (EXISTENCE).

Đóng góp quan trọng nhất cho app không phải là cái thang đó, mà là phát hiện
thực nghiệm của Argyris về khoảng cách giữa *espoused theory* và
*theory-in-use*: người ta tin chắc mình đang double-loop trong khi hành vi
thực tế thì không. Đây chính là "thiên vị lạc quan" mà framework đã chủ động
chặn bằng cách để LLM suy ra ba tiêu chí thay vì cho người dùng tự chấm.
**Nghiên cứu này biện minh cho một quyết định đã có** — và đáng ghi lại
chính vì thế, để nó không bị ai đó (kể cả tác giả, sau sáu tháng) đảo ngược
với lý do "cho người dùng tự chọn thì nhanh hơn".

**Perceptual Control Theory / Method of Levels (William Powers; Timothy
Carey).** Ba trụ: control, conflict, reorganization. Luận điểm cốt lõi —
*xung đột ở một cấp chỉ giải được từ một cấp cao hơn* — chính là **cơ chế**
giải thích tại sao leo thang EXECUTION → STRUCTURE → EXISTENCE lại có tác
dụng. `loop-framework.md` hiện chỉ khẳng định nguyên tắc này chứ không giải
thích nó.

*Gợi ý cụ thể:* prompt review WEEKLY hiện hỏi "pattern nào lặp lại tuần
này?". Câu đó mời gọi một bản tóm tắt. "Đi lên một cấp" mời gọi một hành
động. Đáng thử đổi.

**Robert Emmons & Laura King (1988); Gray, Ozer & Rosenthal (2017,
meta-analysis) — goal conflict.** Xung đột mục tiêu, dù do tranh giành nguồn
lực hay do mâu thuẫn bản chất, làm giảm well-being một cách nhất quán qua
nhiều nghiên cứu.

*Áp dụng:* mẫu **dao động** ở §1(b), và hai loop có nhịp ghi nhận phản tương
quan, đều là bằng chứng xung đột đo được từ dữ liệu hiện có. Framework hiện
**không có khái niệm xung đột nào cả** — mọi vấn đề đều được quy về một loop
đơn lẻ chưa đủ tốt. Đây là khoảng trống lớn nhất về mặt lý thuyết, và nó
giải thích một ca thất bại mà thang can thiệp hiện tại không xử lý được:
loop không hỏng, nó chỉ đang thua một loop khác.

### Nhóm 2 — phương pháp đo cụ thể, chi phí vừa phải

**James Pennebaker — expressive writing, LIWC.** Phát hiện then chốt: thứ dự
đoán cải thiện **không phải** lượng cảm xúc bộc lộ, mà là **tăng dần các từ
nhân quả và từ thấu hiểu** ("vì", "nhận ra", "hiểu ra") cùng sự chuyển dịch
từ kể lể rời rạc sang tường thuật có cấu trúc.

App đã lưu sẵn `rawTranscript`, nên tín hiệu này miễn phí, chạy on-device,
không cần LLM. LIWC bản tiếng Việt không miễn phí, nhưng một danh sách tự
dựng khoảng 60 từ lấy được phần lớn giá trị. **Đây là món hời rõ nhất trong
toàn bộ tài liệu này.**

**Ian Li, Anind Dey & Jodi Forlizzi (CHI 2010) — stage-based model of
personal informatics.** Năm giai đoạn preparation → collection → integration
→ reflection → action, và tính chất quan trọng nhất: **rào cản lan truyền
xuống các giai đoạn sau**. `unclassifiedCount` chính là một rào cản ở giai
đoạn integration, và nếu không xử lý nó sẽ âm thầm đầu độc mọi metric phía
dưới. Củng cố §2 mục 4.

**Daniel Epstein và cộng sự (UbiComp 2015) — lived informatics.** Nghiên cứu
thực nghiệm về **lapsing**: người ta bỏ theo dõi theo bốn kiểu khác nhau —
quên, không kham nổi việc duy trì, cố ý bỏ qua, và tạm dừng có chủ đích. Bốn
kiểu này cần bốn phản ứng khác nhau, và thiết kế phải nhắm vào việc *quay
lại* chứ không phải việc ngăn bỏ.

Đây là lời giải trực tiếp cho vấn đề "loop im lặng" ở §2 mục 3: **đừng đoán,
hãy hỏi** — và hỏi đúng bốn lựa chọn đó thay vì một câu chung chung.

**Eric Baumer (CHI 2015) — reflective informatics: breakdown, inquiry,
transformation.** Phê phán trúng đích: hệ thống self-tracking mặc định rằng
chỉ cần bày dữ liệu ra là phản tư sẽ tự xảy ra. Thực tế thì không.

*Áp dụng:* màn hình review không nên chỉ hiện `growthRatio`, mà nên dàn dựng
một **breakdown** — phơi ra một mâu thuẫn cụ thể: "loop này được chấm GROWTH
8 lần nhưng 6 tuần rồi không có ghi nhận nào." Đây là nguyên tắc thiết kế,
không phải metric, nhưng nó quyết định metric nào đáng tính.

**Phillippa Lally và cộng sự (2010) — habit formation.** Tự động hoá tăng
theo đường tiệm cận; trung vị 66 ngày để đạt 95% mức tiệm cận, nhưng dải
thực tế là 18–254 ngày. Và: **bỏ lỡ một lần không ảnh hưởng tới quá trình.**

Hai hệ quả cho app. Thứ nhất, loop MAINTENANCE *đáng ra* phải thưa dần entry
khi đã thành thói quen — đây là cơ sở có bằng chứng để "im lặng" mang nghĩa
ngược nhau giữa MAINTENANCE và GROWTH, thay vì phải đoán. Thứ hai, **không
làm metric streak**: bằng chứng nói streak đo sai thứ và phạt sai chỗ.

**LLM-as-coder reliability** (systematic review 2025; arXiv:2508.14764). Báo
cáo Cohen's κ thay vì accuracy, và κ **theo từng tiêu chí** chứ không gộp.
Các nghiên cứu này cho thấy độ đồng thuận với người khá tốt ở chủ đề ngữ
nghĩa nhưng tụt rõ ở chủ đề cần diễn giải theo ngữ cảnh.

Từ đó có một dự đoán kiểm chứng được: **`stateRetained` sẽ có κ tệ nhất
trong ba tiêu chí**, vì theo đúng định nghĩa nó là thuộc tính "qua nhiều
vòng" trong khi model chỉ nhìn thấy một transcript — giới hạn mà
`loop-framework.md` đã nêu nhưng chưa đo. `ModelBakeOffTest` đã có sẵn hạ
tầng để kiểm chứng gần như miễn phí.

**Gary Wolf & Martijn de Groot (2020) — A Conceptual Framework for Personal
Science.** Khung n-of-1 cho self-tracking. Gợi ý cụ thể: đánh dấu tường minh
các **can thiệp có chủ đích** ("tôi đang đổi X, xem chuyện gì xảy ra") để so
sánh trước/sau có ý nghĩa. Rẻ về schema, lợi lớn về phân tích — không có mốc
can thiệp thì mọi thay đổi quan sát được đều không quy được về nguyên nhân.

### Nhóm 3 — mạnh nhất về phương pháp, nhưng chưa đủ dữ liệu

**Critical slowing down / early warning signals** (van de Leemput và cộng
sự 2014, *PNAS*; Wichers và cộng sự 2016, *Psychotherapy and Psychosomatics*;
Curtiss và cộng sự 2021). Trước một chuyển pha trạng thái, **phương sai và
tự tương quan bậc 1 cùng tăng** trong chuỗi tự báo cáo — hệ thống hồi phục
chậm dần sau mỗi nhiễu loạn nhỏ. Áp dụng lý thuyết: cửa sổ trượt tính
variance và lag-1 autocorrelation trên chuỗi trạng thái của một loop sẽ biến
`trend` từ mô tả thành **dự báo**.

**Cảnh báo, và nó nghiêm túc.** Các nghiên cứu đó dùng 3–5 lần đo mỗi ngày
trong 3–6 tháng — cỡ 500 quan sát mỗi người — với **lịch lấy mẫu cố định**.
Entry loop thì thưa hơn nhiều bậc và **tự chọn**: người dùng ghi khi nghĩ
tới, tức chính quá trình lấy mẫu đã bị nhiễu bởi đúng trạng thái cần đo
(§2 mục 3). Chạy công thức EWS trên dữ liệu như vậy sẽ ra những con số trông
rất thuyết phục và không có nghĩa gì.

*Khuyến nghị: chưa xây EWS. Xây thứ làm cho EWS khả thi sau này — tức lấy
mẫu định kỳ với lịch cố định.*

**Idiographic network analysis / GVAR** (Borsboom, Bringmann, Epskamp;
scoping review 2025, *Cognitive Therapy and Research*). Mạng n=1 ước lượng
từ dữ liệu ESM: trạng thái của biến nào dự đoán trạng thái kế tiếp của biến
nào. Áp dụng: thay vì coi các loop độc lập, ước lượng ảnh hưởng chéo —
*"khi loop ngủ trì trệ, loop deep-work trì trệ theo sau khoảng 2 ngày"*. Đây
là phần thưởng dài hạn thú vị nhất và là thứ app hiện thiếu hoàn toàn.

Bản GVAR đầy đủ cần rất nhiều quan sát, nhưng **tương quan trễ thô trên
chuỗi loop-ngày thì tính được sớm hơn nhiều**, và đủ để phát hiện các cặp
loop đáng nhìn kỹ.

**MindScape (CHI 2024, Late-Breaking Work).** Hệ thống công bố gần với app
này nhất: LLM cộng chuỗi thời gian hành vi sinh ra prompt journaling theo
ngữ cảnh; thử nghiệm 8 tuần với 20 sinh viên, có cải thiện về affect và lo
âu. Đây là tiền lệ cho việc **đưa metric đã tính ngược trở lại vào prompt** —
hiện `ClassificationPrompt` chỉ gửi danh sách loop, hoàn toàn có thể gửi kèm
`LoopHealth`.

*Rủi ro phải nêu cùng lúc:* làm vậy tạo một vòng phản hồi có thể củng cố
chính sai lầm của model — nó thấy loop từng bị chấm DECAY thì dễ chấm DECAY
tiếp. Bắt buộc phải có tập nhãn tay làm chốt chặn trước khi bật.

---

## 4. Lộ trình

Chia theo chi phí schema, không theo giá trị — vì thứ tự này quyết định cái
gì làm được ngay.

**Giai đoạn A — không đụng schema.** Tính được từ dữ liệu hiện có:

1. ~~Hồ sơ tiêu chí hỏng per-loop (§1a)~~ — **xong**, `CriteriaFailureProfile`,
   và đã là phần dựng trước của bản review (`LocalReviewDigest`), nên bản review
   không còn rỗng khi lệnh gọi LLM thất bại. Xem `product.md` P7.
2. `trend` theo cửa sổ thời gian, song song với bản theo số lượng. Thêm
   index `createdAt` cho `loop_entries` (hiện chỉ có index trên `loopId`).
3. Ma trận chuyển 3×3 cấp can thiệp; phân biệt leo thang / mắc kẹt / dao
   động.
4. Thống kê nhịp ghi nhận per-loop và cờ "im lặng" theo baseline riêng của
   từng loop.
5. Đo tương quan thật giữa `stuckAtExecution` và `trend == WORSENING` trước
   khi báo cáo chúng như hai bằng chứng (§2 mục 1).
6. Từ điển từ nhân quả / thấu hiểu tiếng Việt và tỉ lệ theo thời gian (§1d).
7. Cohen's κ theo từng tiêu chí trong `ModelBakeOffTest`.

**Giai đoạn B — thêm schema, mỗi thứ một lý do riêng:**

- Lý do lapse với đúng bốn lựa chọn của Epstein, hỏi khi một loop im lặng
  quá baseline của nó. Vá lỗ hổng nghiêm trọng nhất (§2 mục 3).
- Bảng `loop_interventions` `{loopId, at, level, note, expectedEffect}` —
  đánh dấu can thiệp có chủ đích để so sánh trước/sau (Wolf & de Groot).
- Tuỳ chọn: một thang 1–5 về độ vất vả lúc capture. Đây là biến liên tục duy
  nhất khiến variance và autocorrelation có nghĩa, tức là điều kiện cần cho
  giai đoạn C.

**Giai đoạn C — cần mật độ dữ liệu:** EWS trên các loop tần suất cao nhất;
tương quan trễ liên loop; đưa `LoopHealth` vào prompt phân loại, có chốt
chặn bằng tập nhãn tay.

Mỗi thay đổi schema ở giai đoạn B phải cập nhật `shared/schema/*.json`,
`Migrations.kt` và schema export trong cùng một commit — xem
[architecture.md](architecture.md) §3.4.
