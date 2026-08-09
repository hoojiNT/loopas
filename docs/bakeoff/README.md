# Nhật ký bake-off

Sổ theo dõi việc chọn model cho tác vụ phân loại loop. Mỗi lượt chạy replay một
bộ transcript đã gắn nhãn tay qua nhiều model rồi chấm điểm — đây là chỗ ghi lại
kết quả đó **tiến triển thế nào theo thời gian**, chứ không chỉ kết quả lần cuối.

Chạy: `./gradlew :app:testDebugUnitTest --tests '*ModelBakeOffTest' -Pbakeoff` từ
`android/`. Không có `OPENROUTER_API_KEY` (trong `local.properties`, đã gitignored)
thì test tự bỏ qua, nên `./gradlew build` của CI không tốn xu nào.

**Lượt chạy thứ hai trong ngày phải thêm `--rerun`.** Biến môi trường không phải
input mà Gradle theo dõi, nên đổi `BAKEOFF_LOOP_SCALE` mà code không đổi thì task
được coi là UP-TO-DATE và **im lặng không chạy gì cả** — `BUILD SUCCESSFUL in
562ms`, không báo cáo mới, không dòng JSONL mới. Đã dính đúng một lần khi chạy
run 5b, và nguy hiểm nằm ở chỗ nếu không kiểm tra `runs/` thì rất dễ đọc bảng của
lượt trước như thể là kết quả của lượt sau.

Các biến điều khiển: `BAKEOFF_MODELS`, `BAKEOFF_FIXTURES` (lọc theo tiền tố id),
`BAKEOFF_REPEATS`, `BAKEOFF_LOOP_SCALE`, `BAKEOFF_BUDGET_USD`.

Đẩy `BAKEOFF_LOOP_SCALE` cao hơn 30 thì phải viết thêm distractor trước —
guard test nói thẳng ra fixture nào đệm không nổi, thay vì lặng lẽ đệm thiếu.

```
docs/bakeoff/
├── README.md      ← file này. Diễn giải, viết tay.
├── runs/*.md      ← bảng số, harness tự sinh. Không sửa tay.
└── calls.jsonl    ← một dòng một lệnh gọi, append. Dữ liệu để phân tích.
```

Số do máy sinh, diễn giải do người viết. Gộp hai thứ vào một file thì lượt chạy
sau ghi đè mất phần diễn giải.

## Mốc

Đọc theo lượt chạy, không theo ngày — mục này chỉ để tìm đường vào.

- **04/08** — [Run 1](#run-1--baseline-2026-08-04-684215c): baseline. Tìm ra bug
  schema (`required` thiếu key nullable) và trần token 1024 quá chặt.
- **05/08 sáng** — [Run 2](#run-2--cùng-prompt-cùng-nhãn-kết-quả-khác-hẳn-2026-08-05-cd86dad-dirty):
  cùng prompt cùng nhãn mà kết quả khác hẳn run 1. Kết luận số một của cả nhật ký:
  *không kết luận gì từ một lượt chạy*.
- **05/08 chiều** — [Run 3](#run-3--kết-quả-hai-bug-chết-hẳn-hai-dự-đoán-chết-theo-2026-08-05-defe012):
  ba bug chết hẳn, hai model OpenAI từ hỏng 20/20 xuống 0 lỗi. Phát hiện giá của
  việc suy luận: `gpt-5-nano` sinh gấp 22 lần token cho cùng một câu hỏi.
- **05/08 tối** — [Run 4](#run-4--kết-quả-gom-cụm-gần-như-không-hỏng-2026-08-05-fa24d28):
  con số đầu tiên cho bước gom cụm. Model **bóp méo một danh sách có thật** chứ
  không bịa từ hư không.
- **05/08 khuya** — [Run 5](#run-5--kết-quả-lớp-phòng-vệ-không-còn-thuần-là-phòng-vệ-2026-08-05-0f948a0):
  đo chính lớp phòng vệ của app, ở hai quy mô danh sách. Ở quy mô 30 nó **vừa cứu
  vừa phá**. Và một lần sửa nhãn fixture sai hướng, ghi lại nguyên vẹn.
  → **Đọc kèm run 6: kết luận "vừa cứu vừa phá" không tái lập được.**
- **07/08** — [Run 6](#run-6--kết-quả-phát-hiện-lớn-nhất-của-run-5-gần-như-bốc-hơi-2026-08-07-2b41de2):
  ba quy mô, ba chính sách chấm trên cùng bộ response. Phát hiện tiêu đề của run 5
  hoá ra là **hai lần lặp của một lỗi fixture**. Bịa id không tăng theo độ dài danh
  sách; thứ tăng là **chọn nhầm một id có thật**.

Chín lượt bake-off cộng lại tiêu **$1.7552**. Credit OpenRouter đi từ $10.0000
xuống $8.2083, tức **$1.7917** — chênh $0.0365 là tiền của những lần bấm "kiểm tra
kết nối" trong Settings, đúng như thiết kế: `LlmClientRouter` tính tiền mọi lệnh
gọi, kể cả lệnh gọi không phải bake-off. Khoảng chênh này giữ nguyên qua run 6,
tức không có nguồn chi nào lọt ra ngoài sổ.

## Đọc bảng thế nào

Cột đáng nhìn nhất **không phải** độ chính xác mà là **ba cột lỗi**. Chúng là chỗ
lộ ra nhà cung cấp âm thầm tụt `json_schema` xuống `json_object`, model từ chối
schema, hay response bị cắt vì trần token — những thứ làm app hỏng thật, trong khi
lệch vài phần trăm độ chính xác thì không.

Từ run 3 chúng tách làm ba, đặt tên theo **việc phải làm** chứ không theo ai có lỗi:

| Cột | Nghĩa | Hành động |
|---|---|---|
| **Lỗi ta** | schema bị từ chối (400), bị cắt token | sửa code |
| **Model hỏng** | JSON không đọc được, từ chối, 404 không endpoint nào nhận | bỏ model khỏi `models.txt` |
| **NCC bận** | 429, 5xx, timeout | chạy lại, đừng kết luận gì |

Gộp ba thứ này làm một là cách run 1 và run 2 đọc nhầm một đợt rate-limit của
`mistral-nemo` thành model tệ đi, trong khi bug schema thật thì chìm lẫn vào giữa.

Cột **"Ổn định"** đọc kèm mẫu số: `16/17` nghĩa là chỉ **17** fixture có đủ từ 2
lượt trả lời được để chấm, ba fixture còn lại hỏng hết. Model hỏng nhiều thì mẫu
số tự nhỏ đi, và đó là cảnh báo — không được đọc tử số như một tỉ lệ.

`interventionLevel` để cột riêng chứ không gộp vào điểm chung: đó là phần chủ quan
nhất của framework. Một model đọc đúng cấu trúc loop mà đoán lệch cấp can thiệp
vẫn hữu ích hơn nhiều so với model ngược lại.

## Khi nào hai lượt chạy KHÔNG so được với nhau

Mỗi run mang ba dấu: `gitSha`, `promptHash`, `fixturesHash`.

- **`promptHash` khác nhau** → đã đổi *câu hỏi*. Điểm số không so được.
- **`fixturesHash` khác nhau** → đã đổi *đáp án*. Cũng không so được, nhưng vì lý
  do khác.
- **`gitSha` có hậu tố `-dirty`** → chạy trên working tree bẩn, không tái lập được.

Đọc hai bảng có hash khác nhau rồi kết luận "model X tiến bộ" là sai. Muốn so thì
giữ nguyên prompt và fixture, chỉ đổi danh sách model.

---

## Run 1 — baseline (2026-08-04, `684215c`)

[Bảng đầy đủ](runs/2026-08-04-r1785863483.md) · 8 model × 20 fixture · $0.0107

| Model | loopType | 3 tiêu chí | Hỏng JSON | Độ trễ | /entry |
|---|---|---|---|---|---|
| **google/gemini-2.5-flash-lite** | **100%** | 88% | **0/20** | **1.3s** | $0.00011 |
| openai/gpt-oss-20b | 100% | 92% | 3/20 | 10.4s | $0.00011 |
| deepseek/deepseek-v4-flash | 100% | 93% | 2/20 | 8.1s | $0.00016 |
| meta-llama/llama-4-scout | 94% | 92% | 4/20 | 2.1s | $0.00012 |
| mistralai/mistral-nemo | 75% | 73% | 4/20 | 11.7s | $0.00002 |
| openai/gpt-5-nano | — | — | 20/20 | — | — |
| openai/gpt-5-mini | — | — | 20/20 | — | — |
| qwen/qwen3.7-flash | — | — | 20/20 | — | — |

**Model mặc định của preset hoá ra là lựa chọn đúng** — `gemini-2.5-flash-lite`
vừa chính xác nhất, vừa nhanh nhất, vừa không hỏng JSON lần nào. Trước run này đó
chỉ là phỏng đoán dựa trên bảng giá; giờ mới có bằng chứng.

Chi phí thật **$0.00011/entry**, thấp hơn con số $0.00018 đang ghi ở
`architecture.md` §3.3 — prompt caching ăn vào. Chưa sửa docs vì mới đo một lần.

### Ba phát hiện

**1. Có bug thật trong `classifyResponseJsonSchema()`.** Cả hai model OpenAI hỏng
20/20 với cùng một lỗi:

> `'required' is required to be supplied and to be an array including every key in properties. Missing 'interventionLevel'`

Strict mode của OpenAI đòi **mọi** property phải nằm trong `required`; ta chỉ liệt
kê 6/8, để `interventionLevel` và `matchedLoopId` ngoài danh sách vì chúng nullable.

Đáng ghi kèm: **dự đoán trước khi chạy đã sai hoàn toàn.** Rủi ro được cảnh báo là
kiểu union `["string","null"]` bị schema engine của Gemini từ chối, và cách sửa dự
kiến là đổi sang `anyOf`. Thực tế Gemini nhận union bình thường (100%, 0 lỗi), còn
thứ hỏng là strict mode của OpenAI — cơ chế khác hẳn, cách sửa cũng khác hẳn (thêm
đủ 8 key vào `required`, union giữ nguyên). Đây đúng là lý do phải đo thay vì suy
luận, nên nó thuộc về nhật ký này chứ không phải bị lặng lẽ sửa đi.

**2. `provider.require_parameters` đã tự chứng minh.** `qwen3.7-flash` trả

> `HTTP 404: No endpoints found that can handle the requested parameters`

Nó **từ chối route** thay vì âm thầm hạ xuống `json_object` rồi trả về JSON không
theo schema. Đó đúng là kịch bản hỏng-im-lặng mà cờ này sinh ra để chặn, và lần
chạy đầu tiên đã bắt được nó thật.

**3. `classifyMaxTokens = 1024` quá thấp cho model reasoning trên OpenRouter.**
`gpt-oss-20b` và `deepseek-v4-flash` bị cắt ở đúng 1024/1025 token. Cả hai vẫn đạt
100% loopType trên phần chạy được, nên đây là giới hạn cấu hình chứ không phải
giới hạn năng lực model.

> **Đính chính sau run 2.** Mục "Fixture khiến nhiều model sai nhất" trong file
> run 1 **không đáng tin** và kết luận rút ra từ nó ở đây đã sai. Bảng đó đếm gộp
> *lệnh gọi hỏng* vào *trả lời sai*. Run 1 có ba model hỏng 20/20, nên **mọi**
> fixture đều mặc định bị tính 3 lượt "sai" trước khi model nào kịp trả lời. Câu
> "`maintenance-commute` bị 4/8 model không cho là MAINTENANCE, chắc prompt chưa
> đủ dứt khoát" vì thế là sai: 3 trong 4 lượt đó là lỗi HTTP, thực tế chỉ **một**
> model phân loại nhầm. Đã sửa cách tính trong harness (chỉ đếm lệnh gọi trả lời
> được, và sắp theo tỉ lệ chứ không phải số tuyệt đối); bảng trong hai file run
> đầu tiên giữ nguyên làm bằng chứng, đừng dùng để kết luận.

### Hạn chế đã biết — checklist

Cố ý **chưa sửa** ở run 1: sửa chung thì mất baseline, và không còn cách nào chứng
minh bằng số là sửa đúng. Tick dần ở các run sau.

- [x] Thêm `interventionLevel` + `matchedLoopId` vào `required` của
      `classifyResponseJsonSchema()` — **run 3: đúng**, cả hai model OpenAI về 0 lỗi.
- [x] Nâng `classifyMaxTokens` cho preset OpenRouter — **run 3: đúng một nửa**.
      deepseek hết cắt hẳn; gpt-oss-20b còn 1/60 lần bị cắt, giờ ở mốc 4096.
- [x] ~~Xem lại 5 fixture bị nhiều model cùng sai~~ — **không có fixture nào khó
      thật**; danh sách đó là artefact của lỗi đếm, xem đính chính bên trên.
      Run 3 xác nhận lại: fixture tệ nhất chỉ 4/19.
- [x] Thêm fixture có `activeLoops` khác rỗng để kiểm được bước gom cụm loop —
      **run 4: gom cụm 98.6% đúng, 0 khớp nhầm, 0.6% bịa id**, và mọi lần bịa đều
      xảy ra khi danh sách KHÔNG rỗng.
- [ ] `calls.jsonl` chưa ghi lại `matchedLoopId` model trả về, nên khi nó bịa thì
      không biết nó bịa ra *cái gì* — id méo, nhãn thay vì id, hay id của một
      loop khác. Ba nguyên nhân đó cần ba cách sửa prompt khác nhau.
- [ ] Đo lại gom cụm với danh sách **10–30 loop** thay vì 2. Run 4 cho thấy model
      bịa bằng cách bóp méo danh sách có thật, nên rủi ro tăng theo số loop —
      kết quả ở quy mô 2 loop không ngoại suy được.
- [ ] Xem lại nhãn `cluster-label-case-variant`: `hasFeedbackSignal` nhiều khả
      năng phải là `false`. Xem mục run 4.
- [x] Chạy lặp mỗi fixture nhiều lần rồi lấy trung vị — **run 3 chạy 3 lượt**,
      thêm cột "Ổn định". Kết quả: model **không** thất thường như run 2 gợi ý;
      chênh lệch run 1 ↔ run 2 là do nhiễu nhà cung cấp và bug của ta.
- [x] Tách cột "Hỏng JSON" thành *lỗi của ta* / *nhiễu nhà cung cấp* — làm ở run
      3, và tách thành **ba** cột chứ không hai: thêm *model hỏng*, vì "loại
      model" là hành động thứ ba khác hẳn hai hành động kia.
- [ ] `gpt-oss-20b` trả JSON array thay vì object 7/60 lần — quyết định giữ hay
      bỏ khỏi `models.txt`.
- [ ] Bộ fixture 20 mẫu là ràng buộc lớn nhất còn lại. Mọi khoảng cách dưới 5%
      ở bảng run 3 đều nằm trong sai số của một entry.

---

## Run 2 — cùng prompt, cùng nhãn, kết quả khác hẳn (2026-08-05, `cd86dad-dirty`)

[Bảng đầy đủ](runs/2026-08-05-r1785894945.md) · 8 model × 20 fixture · $0.0101 ·
`promptHash 3628220b` · `fixturesHash 027dd8fb`

Lượt chạy đầu tiên dùng cơ chế ghi tự động, và mục đích ban đầu chỉ là kiểm chứng
cơ chế. Nó lại thành **kết quả có giá trị nhất tới giờ**, vì giữa run 1 và run 2
prompt lẫn nhãn **không đổi một byte** — mà bảng số thì đổi rất nhiều:

| Model | Hỏng JSON run 1 → run 2 | 3 tiêu chí run 1 → run 2 |
|---|---|---|
| google/gemini-2.5-flash-lite | 0/20 → **1/20** | 88% → **95%** |
| deepseek/deepseek-v4-flash | 2/20 → **3/20** | 93% → **82%** |
| meta-llama/llama-4-scout | 4/20 → **9/20** | 92% → 94% |
| openai/gpt-oss-20b | 3/20 → **10/20** | 92% → 93% |
| mistralai/mistral-nemo | 4/20 → **16/20** | 73% → 100% |

**Kết luận: phép đo này đang bị nhiễu chi phối, không phải đo năng lực model.**

Phần lớn chênh lệch đến từ phía nhà cung cấp chứ không phải model: `mistral-nemo`
đi từ 4/20 lên 16/20 hỏng thuần vì bị rate-limit upstream (429 từ cả Parasail lẫn
Novita) và 502. Con số "100% ba tiêu chí" của nó ở run 2 tính trên vỏn vẹn 4 lệnh
gọi sống sót — vô nghĩa, mà bảng lại không hề nói ra điều đó.

Ba thứ giữ nguyên tuyệt đối qua cả hai lượt, nên đây mới là những thứ đáng tin:

- `gpt-5-nano` và `gpt-5-mini`: **20/20 hỏng, cùng một lỗi schema.** Đây là bug
  thật của ta, không phải nhiễu.
- `qwen3.7-flash`: **20/20 lỗi 404**, `require_parameters` từ chối route.
- `gpt-oss-20b` và `deepseek-v4-flash`: vẫn bị cắt ở 1024 token.

Và một phát hiện mới, tự tay gây ra: **bảng "fixture khó nhất" bị hỏng logic**
(xem đính chính ở trên). Tính lại đúng cách từ `calls.jsonl` của run 2 thì fixture
tệ nhất chỉ là 1/3 — tức **không có fixture nào thật sự khó**, ngược hẳn với bức
tranh mà cả hai file run vẽ ra.

Prompt caching có hoạt động: 5.216 token đọc từ cache trên 160 lệnh gọi. Ít hơn
kỳ vọng — mỗi model là một cache riêng, mà bake-off đổi model liên tục.

`gitSha` có hậu tố `-dirty` vì lúc chạy còn một sửa đổi chưa commit trong
`architecture.md`. Đúng như thiết kế: lượt chạy này không tái lập chính xác được,
và dấu đó nói thẳng ra điều ấy thay vì để người đọc tưởng nó sạch.

### Rút ra cho các lượt sau

- **Không kết luận gì từ một lượt chạy.** Cần chạy lặp mỗi fixture nhiều lần, hoặc
  ít nhất chạy lại cả bảng vài lần rồi lấy trung vị.
- **Phải tách "model sai" khỏi "nhà cung cấp bận".** Đã sửa ở bảng fixture; cột
  "Hỏng JSON" thì vẫn đang gộp lỗi schema (bug của ta) với 429/502 (nhiễu) — lần
  sau nên tách hẳn hai cột.
- Model có tỉ lệ hỏng cao **không được đọc điểm chính xác của nó**: mẫu quá nhỏ.

---

## Run 3 — dự đoán, viết trước khi chạy

Mục này commit **trước** lượt chạy, có chủ đích: run 1 cho thấy dự đoán sai là
thứ đáng giá nhất trong cả nhật ký, nhưng chỉ khi không sửa lại được sau khi đã
biết kết quả. Lịch sử git là thứ chứng minh điều đó, không phải lời hứa.

Đã sửa ba thứ kể từ run 2:

1. `required` giờ liệt kê đủ 8 key, kể cả `interventionLevel` và `matchedLoopId`.
2. `classifyMaxTokens` của preset OpenRouter: 1024 → 4096.
3. Harness chạy **3 lượt** mỗi fixture, tách cột lỗi thành OURS / MODEL /
   PROVIDER, độ trễ đổi sang trung vị thật, thêm cột "Ổn định".

**`promptHash` đã đổi** vì sửa (1). Run 3 **không so được cột độ chính xác** với
run 1 và run 2 — nó là baseline mới. Thứ so được qua ranh giới này chỉ là *lớp
lỗi có biến mất hay không*, vì đó là câu hỏi về cơ chế chứ không phải về điểm số.
`fixturesHash` giữ nguyên, nên đáp án không đổi.

Dự đoán:

- **A.** `gpt-5-nano` và `gpt-5-mini` từ 20/20 hỏng xuống **0 lỗi OURS**. Đây là
  dự đoán tự tin nhất: lỗi 400 nói thẳng tên field còn thiếu.
- **B.** `gpt-oss-20b` và `deepseek-v4-flash` hết `Truncated`. Kém chắc hơn A —
  4096 là con số đo trên bonsai-27b, không phải trên hai model này. Sai theo kiểu
  "vẫn bị cắt, chỉ ở mốc cao hơn" là hoàn toàn có thể.
- **C.** `qwen3.7-flash` **vẫn 404** — không sửa gì cho nó, và `require_parameters`
  từ chối route là hành vi đúng như thiết kế.
- **D.** Không model nào đạt "Ổn định" tuyệt đối trên mọi fixture. Nếu có model
  nào ổn định 20/20 thì chính dự đoán này sai, và đó là tin tốt.
- **E.** Hai model OpenAI, sau khi hết lỗi schema, sẽ **không** đứng đầu bảng độ
  chính xác — `gemini-2.5-flash-lite` giữ vị trí. Đây là dự đoán yếu nhất; nó ở
  đây chính vì thế.

Rủi ro đã nghĩ tới và có thể vẫn sai: thêm `interventionLevel` vào `required`
buộc mọi model phải phát ra key đó kể cả khi `isMaintenance = true`. Nếu schema
engine nào coi `enum` có `null` là mâu thuẫn với `required`, sẽ có model đang
chạy tốt bỗng hỏng. Gemini nhận union bình thường ở run 1 và 2, nên khả năng
thấp — nhưng đúng kiểu suy luận đã sai ở run 1.

## Run 3 — kết quả: hai bug chết hẳn, hai dự đoán chết theo (2026-08-05, `defe012`)

[Bảng đầy đủ](runs/2026-08-05-r1785912282.md) · 8 model × 20 fixture × **3 lượt**
= 480 lệnh gọi · **$0.1960** · `promptHash 67027833` · `fixturesHash 027dd8fb`

| Model | loopType | 3 tiêu chí | Ổn định | Lỗi ta | Model hỏng | NCC bận | Độ trễ TV | /entry |
|---|---|---|---|---|---|---|---|---|
| **openai/gpt-5-mini** | **100%** | 88% | **20/20** | 0 | 0 | 0 | 9.2s | $0.00172 |
| google/gemini-2.5-flash-lite | 98% | 87% | 19/20 | 0 | 2 | 0 | **1.1s** | **$0.00011** |
| deepseek/deepseek-v4-flash | 98% | **92%** | 19/20 | 0 | 0 | 0 | 11.7s | $0.00019 |
| openai/gpt-oss-20b | 98% | 90% | 17/18 | 1 | 7 | 0 | 10.8s | $0.00014 |
| meta-llama/llama-4-scout | 96% | 93% | 18/20 | 0 | 6 | 0 | 1.7s | $0.00012 |
| openai/gpt-5-nano | 92% | 88% | 17/20 | 0 | 0 | 0 | 22.4s | $0.00096 |
| mistralai/mistral-nemo | 80% | 80% | 16/17 | 0 | 3 | 12 | 3.0s | $0.00002 |
| qwen/qwen3.7-flash | — | — | — | 0 | 60 | 0 | 0.1s | — |

### Chấm điểm năm dự đoán: hai đúng, một đúng một nửa, hai sai

**A — đúng, và dứt khoát.** `gpt-5-nano` và `gpt-5-mini` đi từ 20/20 hỏng xuống
**0 lỗi thuộc mọi lớp**, 60/60 lệnh gọi sạch cả hai. Bug schema đã chết hẳn.

**B — đúng một nửa, sai đúng kiểu đã lường trước.** `deepseek-v4-flash` hết cắt
hoàn toàn (0 lỗi). `gpt-oss-20b` thì **vẫn còn 1 lần bị cắt, giờ ở mốc 4096
token** — tức là "vẫn bị cắt, chỉ ở mốc cao hơn", đúng cái khả năng đã ghi trong
phần dự đoán. 1/60 so với 3/20 ở run 1 và 10/20 ở run 2, nên đây là cải thiện
thật chứ không phải hoà.

**C — đúng.** `qwen3.7-flash` vẫn 404 đủ 60/60. Giờ nó nằm ở cột **Model hỏng**
chứ không phải NCC bận, và đó là phân loại đúng: chạy lại vô ích, hành động duy
nhất còn lại là bỏ nó khỏi `models.txt`.

**D — SAI.** `gpt-5-mini` ổn định **20/20**: cùng một `loopType` ở cả ba lượt,
trên cả hai mươi fixture. Đúng như đã viết lúc dự đoán, dự đoán này sai là tin tốt.

**E — SAI, và sai ở đúng chỗ đáng ngại nhất.** `gpt-5-mini` dẫn đầu loopType
(100%) *và* ổn định tuyệt đối, còn `gemini-2.5-flash-lite` tụt xuống 98% và
19/20. Suy luận ngầm phía sau E là "model rẻ đã đủ tốt rồi" — nó dựa trên hai
lượt chạy mà hai model OpenAI **chưa từng trả lời được lần nào**. Loại một thí
sinh ra khỏi cuộc thi vì lỗi của trọng tài rồi kết luận về thứ hạng: đó là dạng
sai lầm mà cả run 1 lẫn run 2 đều đã mắc theo một kiểu khác nhau.

### Phát hiện mới: giá của việc suy luận

Cột đắt nhất không nằm trong bất kỳ dự đoán nào. Token trung bình mỗi lệnh gọi:

| Model | vào | ra | trong đó suy luận | /entry |
|---|---|---|---|---|
| google/gemini-2.5-flash-lite | 690 | **103** | 0 | $0.00011 |
| openai/gpt-5-mini | 801 | 762 | 612 | $0.00172 |
| openai/gpt-5-nano | 801 | **2296** | **2167** | $0.00096 |
| openai/gpt-oss-20b | 755 | 809 | 838 | $0.00014 |

`gpt-5-nano` sinh **22 lần** nhiều token hơn Gemini cho cùng một câu hỏi, và
94% số đó là chain-of-thought bị vứt đi. Nó vừa là model **kém chính xác nhất**
trong ba model OpenAI (92%) vừa **chậm nhất bảng** (22.4s) — trả tiền cho suy
luận mà không nhận lại được gì.

Đây cũng là lời giải thích ngược cho bug thứ hai: trần 1024 token không phải "hơi
chặt", nó chặn `gpt-5-nano` ở khoảng **một nửa** lượng token nó cần chỉ để nghĩ
xong.

**Và ước tính chi phí của chính lượt chạy này sai 6,5 lần.** Dự tính $0.03, thực
tế **$0.1960**. Lý do đúng là thứ vừa sửa: run 1 và run 2 rẻ một phần vì ba model
hỏng 20/20 nên gần như không tiêu gì. Sửa cho chúng chạy được thì chúng bắt đầu
tính tiền — chi phí đo được ở lượt trước là **chi phí của một bảng có bug**, và
đem nó đi ngoại suy là sai. Trần $0.50 đã làm đúng việc của nó: chặn tai nạn,
không phải để tiết kiệm.

### Cột "Ổn định" nói gì

Không có model nào ổn định dưới 80%, và bốn model đạt 19–20/20. Điều này **không**
xoá bỏ kết luận của run 2 — nó khoanh vùng lại: chênh lệch khổng lồ giữa run 1 và
run 2 đến từ **nhiễu nhà cung cấp và bug của ta**, không phải từ việc model trả
lời thất thường giữa các lần gọi.

`mistral-nemo` là ca minh hoạ, giờ đọc được ngay từ bảng: 12 lỗi PROVIDER, cột ổn
định `16/17` — mẫu số 17 chứ không phải 20 nói thẳng rằng ba fixture không đủ dữ
liệu để chấm. Ở run 2 đúng hiện tượng này hiện ra thành "100% ba tiêu chí" và suýt
bị đọc thành model tốt nhất bảng.

### Chưa đổi model mặc định, và vì sao

`gpt-5-mini` thắng ở bảng này, nhưng **giá gấp 15 lần** Gemini và khoảng cách là
**đúng một entry** trên 20 fixture. `docs/bakeoff/README.md` đã tự cảnh báo chính
xác tình huống này ở mục "Hạn chế của chính phép đo": một fixture sai kéo tụt 5%.

Đổi mặc định vì một entry, dựa trên một lượt chạy, với bộ fixture mà chính ta đã
ghi là quá nhỏ — đó là đúng cái sai lầm nhật ký này sinh ra để chặn. Điều kiện để
đổi: một bộ fixture lớn hơn, hoặc `gpt-5-mini` giữ khoảng cách qua vài lượt nữa.

Chi phí thật của Gemini vẫn là **$0.00011/entry**, xác nhận lần thứ ba (run 1,
run 2, run 3, ba lượt chạy khác prompt nhau). Prompt caching có chạy: 29.344
token đọc từ cache trên 480 lệnh gọi, gấp 5,6 lần run 2 — vì mỗi model chạy ba
lượt liên tiếp nên cache của nó còn nóng.

### Còn lại chưa xử lý

- `gpt-oss-20b` trả về **JSON array thay vì object** 7 lần (`Element class
  JsonArray is not a JsonObject`). Lỗi của model, không phải của ta.
- `llama-4-scout` vẫn trả JSON cụt đầu (6 lần), y như hai run trước.
- `gemini-2.5-flash-lite` có 2 lần response đứt giữa chừng. Không phải `Truncated`
  (trần token còn xa), nên là stream bị cắt — 2/60 ≈ 3%, cùng cỡ với 1/20 ở run 2.
  Chưa đủ để gọi là vấn đề, nhưng đáng đếm tiếp.
- **Không có fixture nào khó thật**, xác nhận lại lần nữa: fixture tệ nhất là
  `growth-call-mom` 4/19. Kết luận này giờ đã đứng vững qua ba lượt chạy.

---

## Run 4 — dự đoán, viết trước khi chạy

Đổi **duy nhất** bộ fixture: 20 → 26, sáu fixture mới mang theo `activeLoops`.
`promptHash` giữ nguyên `67027833`, `fixturesHash` đổi. Tức run 4 đổi *đáp án*
chứ không đổi *câu hỏi*, nên cột phân loại của nó không so được với run 3 —
nhưng bảng "Gom cụm loop" là bảng mới, không có gì để so.

Bước 4 của prompt chưa từng được đo qua ba lượt chạy. Đây là lần đầu.

- **F.** Bịa id sẽ **hiếm**, dưới 5% toàn bảng. Nếu đúng, `resolveLoop` là lớp
  phòng vệ rẻ mà ít khi phải dùng — giá trị của nó nằm ở chỗ chặn một ca hiếm
  nhưng hỏng nặng, không phải ở tần suất.
- **G.** Trên 20 fixture cũ (`activeLoops` rỗng) tỉ lệ bịa gần như bằng 0: không
  có danh sách nào thì cũng không có gì để bắt chước. Nếu **sai** — model trả về
  id trong khi ta gửi `(none yet)` — thì đó là phát hiện nặng nhất của run 4.
- **H.** `cluster-new-loop-despite-list` là fixture khó nhất, và hỏng theo kiểu
  **khớp nhầm** chứ không phải bịa. Prompt có câu "Prefer matching an existing
  loop over inventing a near-duplicate label", và fixture này dựng ra đúng để hỏi
  câu đó có bị đọc quá tay không.
- **I.** `cluster-near-duplicate-loops` (chạy bộ vs tập gym) đứng thứ hai về độ
  khó, cũng theo kiểu khớp nhầm.
- **J.** Thứ hạng gom cụm **không** trùng thứ hạng phân loại. Đọc đúng cấu trúc
  một loop và nhận ra hai entry cùng thuộc một loop là hai việc khác nhau.

Ước tính: 26 × 8 × 3 = 624 lệnh gọi. Chi phí **~$0.25** — lần này ngoại suy từ
run 3 chứ không từ bảng có bug, nên đáng tin hơn con số $0.03 đã sai 6,5 lần lần
trước.

## Run 4 — kết quả: gom cụm gần như không hỏng (2026-08-05, `fa24d28`)

[Bảng đầy đủ](runs/2026-08-05-r1785917240.md) · 8 model × 26 fixture × 3 lượt =
624 lệnh gọi · **$0.2521** · `promptHash 67027833` (**y hệt run 3**) ·
`fixturesHash dad10a93`

Trên **495 lệnh gọi trả lời được**:

| Kết cục | Số lần | Tỉ lệ |
|---|---|---|
| Khớp đúng | 488 | **98.6%** |
| Bỏ sót | 4 | 0.8% |
| **Khớp nhầm** | **0** | **0%** |
| Bịa id | 3 | 0.6% |

| Model | Khớp đúng | Bỏ sót | Khớp nhầm | Bịa id |
|---|---|---|---|---|
| google/gemini-2.5-flash-lite | **100%** | 0 | 0 | 0 |
| openai/gpt-5-nano | **100%** | 0 | 0 | 0 |
| openai/gpt-oss-20b | **100%** | 0 | 0 | 0 |
| deepseek/deepseek-v4-flash | **100%** | 0 | 0 | 0 |
| meta-llama/llama-4-scout | 99% | 0 | 0 | 1 |
| openai/gpt-5-mini | 97% | 0 | 0 | **2** |
| mistralai/mistral-nemo | 92% | 4 | 0 | 0 |

### Chấm điểm: hai đúng, một đúng rất mạnh, hai sai

**F — đúng.** Bịa id 3/495 = **0.6%**, dưới ngưỡng 5% rất xa.

**G — đúng, và đúng mạnh hơn dạng đã phát biểu.** Cả **ba** lần bịa đều xảy ra ở
fixture **có** danh sách loop. Trên khoảng 360 lệnh gọi mà ta gửi `(none yet)`,
**không model nào bịa ra một id nào**, một lần cũng không.

Đây là một phát hiện về *cơ chế*, không chỉ về tần suất: model không bịa id từ hư
không, nó **bóp méo một danh sách có thật**. Nghĩa là rủi ro tỉ lệ thuận với số
loop đang hoạt động — sẽ tăng theo thời gian sử dụng, chứ không phải hằng số. Bộ
fixture này chỉ gửi 2 loop mỗi lần; người dùng thật sau vài tháng sẽ có hàng chục.

**H — SAI, sai cả hai vế.** `cluster-new-loop-despite-list` không hề khó: không
model nào khớp bừa nó vào loop có sẵn. Và **cột "Khớp nhầm" bằng 0 với mọi model,
trên toàn bộ 624 lệnh gọi** — ca hỏng mà tôi cho là dễ xảy ra nhất đã không xảy ra
một lần nào. Câu "Prefer matching an existing loop over inventing a near-duplicate
label" trong prompt **không** bị đọc quá tay.

**I — SAI về cơ chế.** `cluster-near-duplicate-loops` đúng là fixture khó (đứng
thứ ba ở bảng loopType), nhưng nó hỏng theo kiểu **bỏ sót** và **bịa**, không phải
khớp nhầm. Dự đoán đúng chỗ đau, sai loại đau.

**J — đúng.** `gpt-5-mini` dẫn đầu phân loại (100% loopType) nhưng lại là model
**bịa id nhiều nhất** (2 lần). `gpt-5-nano` kém nhất trong ba model OpenAI về
loopType (85%) lại gom cụm hoàn hảo. Hai kỹ năng thật sự tách rời nhau.

### `resolveLoop` có đáng tồn tại không

Có, nhưng vì lý do khác lý do nó được viết ra.

Nó bắt được **0.6%** số lệnh gọi. Ai đọc con số đó rồi bảo "hiếm quá, bỏ đi" là
đang nhìn nhầm cột: một tham chiếu loop hỏng không tự sửa được và không có UI nào
để sửa, khác hẳn một loop trùng (gộp tay được). Chi phí của lớp phòng vệ là vài
dòng, chi phí của việc thiếu nó là dữ liệu hỏng vĩnh viễn.

Điều đáng chú ý hơn: **`resolveLoop` chưa từng phải xử lý ca khớp nhầm**, và nó
cũng *không thể* — một id có thật nhưng sai loop thì nó không phân biệt được với
một id đúng. Run 4 nói ca đó không xảy ra ở quy mô 2 loop; chưa nói gì về quy mô
30 loop.

### Nhãn của chính tôi đáng ngờ

`cluster-label-case-variant` là fixture **khó thứ hai** toàn bảng (5/18 model trả
lời được đã sai loopType) — và nó là fixture tôi vừa viết ở chính run này.

Theo đúng luật đã ghi ở mục "Hạn chế của phép đo": *fixture nào bị nhiều model
cùng sai thì nghi ngờ đầu tiên phải là nhãn của mình sai*. Transcript là "đọc 30
trang, ghi lại ba ý chính rồi thử áp dụng vào code hôm sau", tôi gắn cả ba tiêu
chí = true. Nhưng "thử áp dụng" **không phải là một phép đo kết quả** — không có
bằng chứng nào về việc áp dụng đó có tác dụng hay không. `hasFeedbackSignal` nhiều
khả năng phải là `false`, tức fixture này là DECAY chứ không phải GROWTH.

**Cố ý chưa sửa.** Sửa nhãn là đổi `fixturesHash` lần nữa, và ghi lại chỗ nghi ngờ
có giá trị hơn là lặng lẽ sửa cho bảng đẹp lên. Đây cũng là bằng chứng cho đúng
cái mà mục hạn chế đã cảnh báo: nhãn do một người gắn, chưa ai đối chứng.

### Những thứ ổn định qua cả run 3 và run 4

`promptHash` giống hệt nhau, nên hai bảng phân loại **không** so được (fixture
đổi) nhưng các lớp lỗi thì so được:

- `gemini-2.5-flash-lite`: **26/26 ổn định**, 100% loopType, và vẫn ~5% lệnh gọi
  trả JSON đứt giữa chừng (2/60 ở run 3, 4/78 ở run 4). Con số này giờ đã đủ nhất
  quán để gọi là đặc tính của model, không phải nhiễu.
- `gpt-oss-20b`: **vẫn đúng 1 lần** bị cắt ở 4096, và **vẫn** trả JSON array thay
  vì object (7 lần → 10 lần). Lỗi lặp lại y hệt qua hai lượt chạy khác bộ fixture.
- `qwen3.7-flash`: 78/78 lỗi 404. Đã đủ bằng chứng để bỏ khỏi `models.txt`.
- `mistral-nemo`: 27 lỗi PROVIDER. Cột ổn định `18/20` — mẫu số nói thẳng ra rằng
  sáu fixture không đủ dữ liệu để chấm.

Và ước tính chi phí lần này **trúng**: dự đoán ~$0.25, thực tế $0.2521. Khác biệt
so với lần trước không nằm ở kỹ năng ước tính mà ở chất lượng dữ liệu nền — run 3
là bảng đầu tiên không có model nào bị bug của ta loại khỏi cuộc chơi.

---

## Run 5 — dự đoán, viết trước khi chạy

Lượt đầu tiên chạy **hai lần**: 5a giữ nguyên quy mô cũ, 5b đẩy danh sách loop lên
30. Cùng code, cùng nhãn, khác đúng một biến.

Đổi so với run 4:

| | |
|---|---|
| Model | 8 → **7**, bỏ `qwen3.7-flash` (60/60 rồi 78/78 lỗi 404) |
| Parser | bóc `[{...}]` một phần tử — nhắm thẳng vào 10 lỗi JsonArray của `gpt-oss-20b` |
| Nhãn | `cluster-label-case-variant` sửa thành DECAY/STRUCTURE → `fixturesHash` **a5ea9252** (cũ `dad10a93`) |
| Bảng mới | "Gom cụm loop — SAU khi app xử lý", và cột `$/đáp án` |
| 5b | `BAKEOFF_LOOP_SCALE=30`, distractor `d1b91b85` |

`promptHash` giữ nguyên `67027833` qua cả run 3, 4, 5 — **câu hỏi** không đổi từ
run 3 tới giờ, chỉ đáp án và cách chấm đổi.

### 5a — quy mô cũ

- **K.** `gpt-oss-20b` mất sạch lỗi `JsonArray is not a JsonObject`: 10 → **0**.
  Đây là dự đoán về code của ta nên gần như chắc; nếu sai thì hình dạng nó trả về
  không phải `[{...}]` mà là thứ khác, và cái đó mới đáng đọc.
- **L.** Bảng "sau khi app xử lý" **tốt hơn** bảng thô, khớp đúng **≥99%**. Cụ thể
  ba ca INVENTED và bốn ca MISSED của run 4 phần lớn được cứu, vì `loopLabel` model
  đặt thường vẫn đúng ngay cả khi id nó chọn thì sai.
- **M.** `cluster-label-case-variant` **rời khỏi** top-5 fixture khó. Nếu nó vẫn
  đứng đó thì nhãn mới cũng sai, hoặc fixture mơ hồ theo một kiểu khác mà tôi chưa
  thấy — và lúc đó phải bỏ hẳn fixture chứ không sửa nhãn lần thứ ba.
- **N.** Cột `$/đáp án` gần bằng `/entry` với `gpt-5-mini` và `gpt-5-nano` (0 lỗi
  suốt run 3 và 4), nhưng chênh thấy rõ ở `llama-4-scout` và `gemini-2.5-flash-lite`.
  `gemini` vẫn rẻ nhất bảng **kể cả sau khi tính thuế ~5% JSON đứt**.

### 5b — 30 loop mỗi lệnh gọi

- **O.** Bịa id **tăng** nhưng vẫn dưới 5%, tức tăng **dưới tuyến tính** so với 15
  lần số loop. Cơ chế "bóp méo một danh sách có thật" nói rủi ro đi theo độ dài
  danh sách, nhưng chép đúng vẫn là việc dễ với model.
- **P.** **Khớp nhầm > 0** — dự đoán đáng lo nhất của cả lượt. Ở quy mô 2 nó bằng 0
  trên 624 lệnh gọi, nhưng đó là 0 trong điều kiện mỗi lệnh gọi chỉ có 2 ứng viên.
  Thêm dự đoán về *chỗ* nó xảy ra: chủ yếu ở 20 fixture cũ vốn đáng lẽ tạo loop
  mới, chứ không phải ở 6 fixture cluster. Đây là ca `resolveLoopReference` không
  đỡ được, nên nó là con số quyết định xem có cần lớp phòng vệ thứ ba hay không.
- **Q.** loopType **không** tụt đáng kể. Danh sách loop chỉ phục vụ bước 4 của
  prompt, không liên quan tới ba tiêu chí. Nếu nó tụt thật thì phát hiện đó nói về
  *prompt* — danh sách dài làm nhiễu cả phần phán quyết — chứ không nói về gom cụm.
- **R.** Chi phí mỗi lệnh gọi tăng **30–50%**: danh sách nằm ở user message nên
  không hưởng prompt caching, đúng theo thiết kế đã ghi ở mục "Prompt caching" của
  `CLAUDE.md`. Độ trễ tăng ít hơn nhiều so với chi phí.

Ước tính: mỗi lượt 26 × 7 × 3 = **546 lệnh gọi**. 5a **~$0.22**, 5b **~$0.32**,
tổng **~$0.54**. Trần $0.50 giữ nguyên cho *từng* lượt.

## Run 5 — kết quả: lớp phòng vệ không còn thuần là phòng vệ (2026-08-05, `0f948a0`)

[5a — quy mô cũ](runs/2026-08-05-r1785939327.md) · [5b — 30 loop](runs/2026-08-05-r1785946398.md)
Mỗi lượt 7 model × 26 fixture × 3 lượt = **546 lệnh gọi**. $0.2485 + $0.2624 =
**$0.5109**. `promptHash 67027833` (giống run 3, 4), `fixturesHash a5ea9252`.

> Báo cáo 5b ghi commit `0f948a0-dirty`. Cờ dirty là thật nhưng vô hại: lúc 5b
> khởi động, kết quả của 5a còn chưa commit. Code chạy đúng bằng `0f948a0`.

### Phát hiện chính, và nó không nằm trong dự đoán nào

Ở quy mô 30 loop, `resolveLoopReference` **vừa cứu vừa phá**:

| Thô → sau app | Số lần |
|---|---|
| CORRECT → CORRECT | 455 |
| **INVENTED → CORRECT** | **8** |
| WRONG_MATCH → WRONG_MATCH | 5 |
| **INVENTED → WRONG_MATCH** | **2** |

Tám lần nó làm đúng việc được giao. Nhưng **hai lần nó biến một id bịa thành một
tham chiếu sai**: `gemini` bịa id ở `maintenance-dishes` với nhãn "Nấu ăn cuối
tuần", bước tra nhãn tìm thấy đúng loop mang tên đó trong danh sách, và entry rửa
bát bị gắn vào loop nấu ăn.

Nên tổng khớp nhầm **tăng** sau khi app xử lý: 5 → **7**. Câu chú thích tôi tự
viết cho bảng mới — "chênh lệch giữa hai bảng chính là phần lỗi mà lớp phòng vệ
cứu được" — đúng ở quy mô 2 và **sai ở quy mô 30**.

Lý do thì hiển nhiên sau khi thấy: **bước tra nhãn tự nó cũng là một cơ chế
khớp**, và ở danh sách dài nó mắc đúng cái lỗi mà nó sinh ra để chặn, chỉ đổi
đường đi từ id sang nhãn. `resolveLoop` được viết với giả định ngầm rằng nhãn thì
đáng tin hơn id. Ở quy mô 2 giả định đó đúng; ở quy mô 30 thì không.

### Chấm điểm tám dự đoán: bốn đúng, hai sai, hai đúng một nửa

**K — SAI.** `gpt-oss-20b` không về 0 lỗi hình dạng JSON: 10 → **7**. Bóc mảng
cứu được vài ca, nhưng 6 ca còn lại là `[<literal>]` — mảng bọc một giá trị vô
nghĩa — nên bóc ra chỉ đổi thông báo từ `JsonArray` sang `JsonLiteral`. Kèm phát
hiện ngoài dự đoán: nó **bị cắt token 1 → 9 lần** dù request không đổi gì, và chỉ
trả lời được 55/78 lệnh gọi so với 65/78 ở run 4. Đây là biến động của nhà cung
cấp phía sau OpenRouter, không phải của ta — và nó nói `gpt-oss-20b` không đủ ổn
định để kết luận gì về nó qua một lượt chạy.

**L — ĐÚNG.** Ở 5a bảng sau-app đạt **474/475 = 99.8%**: 1 ca INVENTED được cứu,
1 ca MISSED thì không.

**M — SAI, và đây là chỗ tự phê nặng nhất của lượt này.** Xem mục dưới.

**N — ĐÚNG.** Thuế JSON hiện ra rõ ở cột `$/đáp án`: `gpt-oss-20b` +36%,
`mistral-nemo` ×3, `gemini` +9%. Ba model 0 lỗi thì hai cột bằng nhau.

**O — ĐÚNG.** Bịa id **0.41% → 2.1%** (gộp hai lượt quy mô 2: 4/970; quy mô 30:
10/470). Khoảng 5 lần, cho danh sách dài gấp 15 lần — **dưới tuyến tính**, và vẫn
dưới ngưỡng 5%.

**P — ĐÚNG, cả vế phụ.** Khớp nhầm từ **0/1119** (run 4 + 5a cộng lại) lên
**5/470**. Và đúng như đã đoán, cả 5 ca đều rơi vào **fixture cũ vốn đáng lẽ tạo
loop mới**, không ca nào ở 6 fixture cluster: `maintenance-dishes` ×3,
`maintenance-sleep`, `decay-piano-sunk-cost`.

**Q — ĐÚNG VỚI SÁU MODEL, SAI VỚI MỘT.** Bỏ fixture nhãn tranh cãi ra, 5a → 5b:

| Model | 5a | 5b |
|---|---|---|
| gemini-2.5-flash-lite | 100% | 100% |
| gpt-5-mini | 100% | 100% |
| gpt-oss-20b | 100% | 98.3% |
| deepseek-v4-flash | 93.3% | 96.0% |
| llama-4-scout | 97.2% | 95.7% |
| **gpt-5-nano** | **94.7%** | **86.7%** |

`gpt-5-nano` mất 8 điểm trên cùng 75 lệnh gọi. Danh sách loop chỉ phục vụ bước 4
của prompt, nhưng với model yếu nhất bảng nó **rỉ sang cả phần phán quyết**. Hai
model mạnh nhất không suy suyển. Đây là lý do thứ hai để không đọc "độ chính xác"
như một con số của riêng model: nó là con số của model *ở một độ dài ngữ cảnh*.

**R — ĐÚNG VỚI MODEL THƯỜNG, SAI VỚI MODEL SUY LUẬN.** Token vào tăng ~50%
(683 → 1025 với gemini). Chi phí: `gemini` +32%, `gpt-oss-20b` +37%,
`mistral-nemo` +44%, `llama-4-scout` +36% — đúng khoảng 30–50% đã đoán. Nhưng
`gpt-5-mini` **+0.4%** và `gpt-5-nano` **+0.5%**: token suy luận ở đầu ra áp đảo
tới mức thêm 378 token vào là nhiễu. Model suy luận miễn nhiễm với độ dài danh
sách về mặt giá — và đó là điều duy nhất chúng rẻ hơn.

### Nhãn tôi "sửa" ở run 5 là sửa sai

`cluster-label-case-variant` không rời top-5 như dự đoán M. Nó **leo lên hạng
nhất**: 12/19 model trả lời được đã sai loopType ở 5a, tệ hơn hẳn 5/18 lúc còn
mang nhãn cũ.

Và toàn bộ phần "tụt điểm" của bảng 5a là **đúng một fixture này**. Bỏ nó ra thì
run 4 và 5a gần như trùng khít:

| Model | run 4 | 5a |
|---|---|---|
| gemini-2.5-flash-lite | 100% | 100% |
| gpt-5-mini | 100% | 100% |
| gpt-oss-20b | 100% | 100% |
| llama-4-scout | 97.1% | 97.2% |
| mistral-nemo | 81.2% | 82.4% |
| gpt-5-nano | 88.0% | 94.7% |
| deepseek-v4-flash | 97.3% | 93.3% |

Sai lầm nằm ở chỗ áp luật. Nhật ký này có luật *"fixture nào bị nhiều model cùng
sai thì nghi ngờ đầu tiên phải là nhãn của mình sai"*, và tôi áp nó vào một
fixture có **5/18 sai — tức 72% model ĐỒNG Ý với nhãn cũ**. Đó là bằng chứng ủng
hộ nhãn, không phải chống lại nó. Luật thiếu ngưỡng, và thiếu ngưỡng thì nó biện
minh được cho việc sửa bất kỳ đáp án nào về phía thiểu số.

**Luật viết lại:** chỉ nghi nhãn của mình khi **quá nửa** số model trả lời được
cùng sai. Dưới mức đó, một fixture khó là một fixture khó.

Còn về nội dung: framework định nghĩa `hasFeedbackSignal` là *"tín hiệu phản hồi
thật, là bằng chứng chứ không phải cảm giác chủ quan"*. Transcript nói "thử áp
dụng luôn vào code hôm sau" mà không nói kết quả ra sao. Theo mặt chữ thì đó chưa
phải bằng chứng; 12/19 model đọc ngược lại. **Bất đồng này không phải model kém
— nó là chỗ prompt chưa định nghĩa.** Sửa prompt đổi `promptHash` nên để dành cho
run 6; fixture giữ nguyên tới lúc đó để 5a và 5b còn so được với nhau.

### Distractor của tôi có một cái hỏng

Bốn trong năm ca khớp nhầm dính cùng một cặp: `maintenance-dishes` (rửa bát) khớp
vào distractor **"Nấu ăn cuối tuần"**. Guard test chỉ chặn distractor **trùng
nhãn chuẩn hoá** với đáp án của fixture; nó không chặn được distractor **gần
nghĩa** với transcript.

Nên con số khớp nhầm 1.1% ở 5b không thuần tuý là hiệu ứng quy mô — phần lớn là
một distractor viết ẩu. Ca đáng tin là hai ca còn lại: `maintenance-sleep` →
"Thiền buổi sáng", và `decay-piano-sunk-cost` khớp vào một distractor trong khi
tự đặt nhãn "Học piano". Kết luận "khớp nhầm xuất hiện ở quy mô 30" vẫn đứng, chỉ
là biên độ chưa đo được sạch.

### Việc phải làm, theo thứ tự

1. **`resolveLoopReference` cần biết nó đang ở quy mô nào.** Bước tra nhãn nên
   đòi khớp chặt hơn khi danh sách dài, hoặc bỏ hẳn phần tra nhãn cho ca id bịa
   và chấp nhận tạo loop mới — vì loop trùng gộp tay được, còn entry gắn nhầm thì
   không ai phát hiện ra.
2. **Sửa prompt cho `hasFeedbackSignal`**, rồi chạy run 6 với `promptHash` mới.
3. **Viết lại distractor "Nấu ăn cuối tuần"** và thêm guard cho distractor gần
   nghĩa — có lẽ bằng cách khai báo tay danh sách cấm cho từng fixture.
4. `gpt-oss-20b` bị cắt token 9 lần ở 4096. Trần đã rộng gấp 4 lần lúc đầu mà vẫn
   không đủ, nên đây là model tiêu token vô hạn chứ không phải trần hẹp.

---

## Run 6 — dự đoán, viết trước khi chạy

Ba việc đầu của danh sách trên **không độc lập** như cách nó được viết ra, nên
run 6 làm cả ba cùng lúc chứ không lần lượt:

- Việc 3 (distractor hỏng) làm bẩn đúng con số mà việc 1 nhắm tới. Sửa việc 1
  trước là tự chỉnh theo một hiện vật của fixture.
- Việc 2 đổi `promptHash` kiểu gì cũng cắt đứt so sánh với run 3–5, nên đây là
  ranh giới baseline mới dù có muốn hay không.
- Và việc 1 hoá ra **không phải một bug để sửa**. Đọc lại `calls.jsonl` của 5b:
  cả 8 ca `INVENTED → CORRECT` lẫn 2 ca `INVENTED → WRONG_MATCH` đều cùng một
  hình dạng — id rác kèm một nhãn trùng khít một loop có thật. Không có tín hiệu
  cục bộ nào phân biệt được chúng. Đây là một **đánh đổi**, và 8:2 trên n=10 thì
  quá mỏng để chọn mù.

Nên thay vì chọn, run 6 **đo cả ba chính sách trong cùng một lượt**: cùng bộ
response thô, chỉ khác hàm thuần chấm sau đó. Phép so sánh này nằm gọn trong một
lượt chạy nên nó **miễn nhiễm** với việc hai hash vừa đổi.

Đổi so với run 5:

| | |
|---|---|
| `LoopReference` | tách `AfterInventedId` khỏi `ByLabel` — id bịa và id null không còn là một |
| Chính sách | `InventedIdPolicy`: `TRUST_LABEL` (đang ship) / `NEW_LOOP` / `TRUST_LABEL_WHEN_SHORT` (ngưỡng 8) |
| Báo cáo | một bảng "sau app" mỗi chính sách, **cộng ma trận chuyển thô → sau app** do máy sinh |
| Prompt | định nghĩa `hasFeedbackSignal`: áp dụng là HÀNH ĐỘNG, không phải bằng chứng → `promptHash` đổi khỏi `67027833` |
| Fixture | thêm `bannedDistractorLabels` cho 3 fixture → `fixturesHash` **7a60b993** (cũ `a5ea9252`) |
| Distractor | pool 30 → **36**, đủ đệm tới 30 sau khi lọc → `distractorsHash` **aa1e2ff1** (cũ `d1b91b85`) |
| Quy mô | chạy **ba** lượt: 0, **12**, 30 — mốc 12 là điểm mục "Hạn chế" tự ghi là chưa ai đo |

Nhãn `cluster-label-case-variant` **giữ nguyên DECAY**. Run 5 sai ở cách áp luật
(5/18 không phải "quá nửa"), không phải ở nội dung — và giờ prompt đã định nghĩa
thì bất đồng 12/19 trở thành một dự đoán kiểm chứng được chứ không còn là chỗ mờ.

### Dự đoán

- **S.** `cluster-label-case-variant` **rời khỏi top-5 fixture khó**. Đây là phép
  thử trực tiếp cho giả thuyết "bất đồng này là chỗ prompt chưa định nghĩa, không
  phải model kém". Nếu nó vẫn đứng đó thì giả thuyết sai, và lúc đó phải bỏ hẳn
  fixture chứ không sửa nhãn lần thứ ba.
- **T.** Khớp nhầm ở quy mô 30 **giảm mạnh** so với 5 ca của 5b — dự đoán 1–2 ca,
  vì 4/5 ca cũ đến từ cặp `maintenance-dishes` × "Nấu ăn cuối tuần" giờ đã bị lọc.
  Đây cũng là lời thú nhận rằng con số 1.1% của 5b phần lớn là hiện vật.
- **U.** `TRUST_LABEL` ở **quy mô 0 và 12** tốt hơn hoặc bằng hai chính sách kia;
  ở **quy mô 30** nó thua `NEW_LOOP` ở cột khớp nhầm nhưng vẫn hơn ở cột khớp
  đúng. Tức: không có chính sách nào thắng ở mọi quy mô, và đó chính là lý do
  `TRUST_LABEL_WHEN_SHORT` tồn tại.
- **V.** `TRUST_LABEL_WHEN_SHORT` (ngưỡng 8) cho ra kết quả **giống hệt**
  `TRUST_LABEL` ở quy mô 0 và giống hệt `NEW_LOOP` ở quy mô 30 — ngưỡng 8 nằm
  ngoài cả hai. Nên lượt 12 là lượt **duy nhất** nó nói được điều gì riêng, và nếu
  ở đó nó cũng trùng khít một trong hai thì ngưỡng đang đặt sai chỗ.
- **W.** Ma trận chuyển tái tạo được con số run 5b đã đếm tay dưới `TRUST_LABEL`.
  Không đúng y hệt — distractor đã đổi nên số ca sẽ khác — nhưng hình dạng phải
  còn: `INVENTED → CORRECT` nhiều hơn `INVENTED → WRONG_MATCH`, và ô thứ hai khác 0
  ở quy mô 30. Nếu ô đó bằng 0 thì hoặc distractor mới quá dễ, hoặc bảng đang
  chấm sai.
- **X.** Tổng khớp nhầm ở quy mô 12 **lớn hơn 0 nhưng nhỏ hơn quy mô 30**. Đây là
  con số nói được hình dạng đường cong mà hai điểm của run 4 và 5 không nói được.
- **Y.** loopType không tụt ở quy mô 12 với sáu model, và `gpt-5-nano` **lại tụt**
  — nó đã tụt 8 điểm từ 0 lên 30 ở run 5, nên ở 12 phải thấy khoảng nửa mức đó
  nếu hiệu ứng "danh sách dài rỉ sang phần phán quyết" là thật và đơn điệu.

Ước tính: 7 model × 26 fixture × 3 lượt = **546 lệnh gọi** mỗi quy mô.
~$0.25 + ~$0.27 + ~$0.28 = **~$0.80**. Trần $0.50 giữ nguyên cho *từng* lượt.

## Run 6 — kết quả: phát hiện lớn nhất của run 5 gần như bốc hơi (2026-08-07, `2b41de2`)

[6a — quy mô 0](runs/2026-08-07-r1786076647.md) ·
[6b — quy mô 12](runs/2026-08-07-r1786081549.md) ·
[6c — quy mô 30](runs/2026-08-07-r1786086736.md)

Mỗi lượt 546 lệnh gọi. $0.2523 + $0.2650 + $0.2581 = **$0.7754**.
`promptHash 91b03453` (mới), `fixturesHash 7a60b993`, `distractorsHash aa1e2ff1`.
Ước tính $0.80, thực tế $0.7754 — trúng lần thứ hai liên tiếp.

Cả ba lượt tốn **4 giờ 22 phút**. Không lượt nào chạm trần ngân sách; thứ chậm là
độ trễ model (`gpt-5-nano` 23s trung vị), không phải giới hạn nào của ta.

> Báo cáo 6b và 6c ghi commit `2b41de2-dirty`, y như run 5b đã từng. Cờ dirty là
> thật nhưng vô hại và lý do vẫn thế: lúc chúng khởi động, kết quả của lượt trước
> còn nằm trong working tree chưa commit. Code chạy đúng bằng `2b41de2`. Muốn hết
> dirty thì phải commit kết quả giữa hai lượt, mà làm vậy là commit một nửa lượt
> chạy — đắt hơn cái cờ này nhiều.

### Phát hiện chính: run 5 kết luận trên hai quan sát, và cả hai là hiện vật

Run 5 mở đầu bằng "lớp phòng vệ vừa cứu vừa phá": ở quy mô 30 nó biến 2 id bịa
thành tham chiếu **sai**. Run 6 chạy lại đúng quy mô đó, cùng chính sách:

| | run 5b | run 6c |
|---|---|---|
| `INVENTED → CORRECT` | 8 | 4 |
| `INVENTED → WRONG_MATCH` | **2** | **0** |

Bốc hơi sạch. Lý do đọc được ngay từ `calls.jsonl`: **cả 2 ca của 5b đều là**
`gemini` × `maintenance-dishes` × nhãn **"Nấu ăn cuối tuần"** — đúng cái distractor
mà chính run 5 đã gọi là viết ẩu. Lọc nó đi thì hiện tượng biến mất.

Nên câu kết của run 5 phải sửa: nó **không** dựa trên một cơ chế đo được ở quy mô
lớn, nó dựa trên hai lần lặp của một lỗi fixture. Đây là lần thứ hai nhật ký này
vấp đúng một kiểu: run 5 tự phê vì áp luật "quá nửa" sai, và giờ run 6 phải tự phê
vì đã nâng n=2 thành một tiêu đề.

### Nhưng hiện tượng đó có thật — ở quy mô **2**, không phải 30

Lọc distractor xong, `TRUST_LABEL` vẫn tạo ra đúng một ca `INVENTED → WRONG_MATCH`
trong cả run 6. Nó nằm ở **lượt 6a**:

```
llama-4-scout · cluster-maintenance-with-list · danh sách 2 loop
transcript: "Trưa nay ăn cơm văn phòng rồi ngủ trưa 20 phút như mọi hôm."
id bịa + nhãn "Tập gym"  →  entry ngủ trưa gắn vào loop tập gym
```

Run 5 viết: *"`resolveLoop` được viết với giả định ngầm rằng nhãn thì đáng tin hơn
id. Ở quy mô 2 giả định đó đúng; ở quy mô 30 thì không."* Vế sau không tái lập
được, còn vế trước thì **sai ngay tại quy mô 2**. Cơ chế là thật; thứ sai là việc
buộc nó vào độ dài danh sách.

### Bịa id KHÔNG tăng theo độ dài danh sách

Con số 0.4% → 2.1% của run 4+5 từng được đọc là "rủi ro đi theo số loop". Ba điểm
đo của run 6, cùng prompt, cùng nhãn, cùng distractor:

| Quy mô | Bịa id (thô) | Khớp nhầm (thô) |
|---|---|---|
| 0 (tức 0 hoặc 2) | 4 | **0** |
| 12 | **8** | 1 |
| 30 | 4 | **5** |

Bịa id **không đơn điệu** — 4 → 8 → 4. Cái *thật sự* tăng đều theo quy mô là
**khớp nhầm thô**: 0 → 1 → 5, tức model chọn một id **có thật nhưng sai loop**.
Đó là ca mà `resolveLoopReference` theo cấu tạo không đụng tới được, vì một id có
thật thì không phân biệt được với một id đúng.

Nói cách khác: run 4 và 5 đã đo đúng con số nhưng gán sai nhãn cho nó. Thứ đắt lên
theo số loop không phải trí tưởng tượng của model, mà là **khả năng chọn nhầm
trong một danh sách dài**.

### Kiểu hỏng thứ ba, không nằm trong dự đoán nào

Lượt 6b sinh ra một ô chưa từng xuất hiện: `CORRECT → WRONG_MATCH`.

```
gpt-oss-20b · cluster-maintenance-with-list · danh sách 12 loop
matchedLoopId: null          ← ĐÚNG, đây phải là loop mới
loopLabel: "Đọc sách kỹ thuật"  ← nhãn vô nghĩa, nhưng trùng khít một loop có thật
```

Bảng thô chấm `CORRECT` vì model trả null đúng như đáp án. Rồi bước tra nhãn tìm
thấy "Đọc sách kỹ thuật" và gắn entry ngủ trưa vào loop đọc sách.

Ca này nằm trên đường `ByLabel` — đường **dedup thông thường** — nên **cả ba chính
sách đều cho ra `WRONG_MATCH`**, và cột `appClusterByPolicy` chứng minh thẳng điều
đó. Toàn bộ `InventedIdPolicy` mà run 6 dựng lên để chọn **không có thẩm quyền** ở
đây. Run 5 tìm ra lớp phòng vệ phản tác dụng với id bịa; run 6 tìm ra một cửa thứ
hai mà lớp đó không canh.

Nó cũng lộ chỗ chấm điểm quá rộng lượng: `ClusterOutcome` cho `null == null` là
CORRECT mà **không nhìn `loopLabel`** — trong khi nhãn chính là thứ quyết định
entry rơi vào đâu.

### Chọn chính sách: `TRUST_LABEL`, và không sát nút

Gộp cả ba lượt (1638 lệnh gọi), so với `NEW_LOOP`:

| Quy mô | Khớp đúng TL / NL | Khớp nhầm TL / NL |
|---|---|---|
| 0 | **520** / 518 | **1** / 0 |
| 12 | **523** / 518 | 2 / 2 |
| 30 | **521** / 518 | 5 / 5 |

`TRUST_LABEL` mua **+10 khớp đúng** bằng **+1 khớp nhầm**. Lập luận "loop trùng gộp
tay được, entry gắn nhầm thì không" vẫn đúng về chất, nhưng tỉ số 10:1 thì không
đủ để trả. **Giữ `TRUST_LABEL`.**

`TRUST_LABEL_WHEN_SHORT` **không đo được gì**, và đó là lỗi thiết kế của tôi:
ngưỡng `SHORT_LIST_MAX = 8` nằm dưới cả 12 lẫn 30, nên nó trùng khít `TRUST_LABEL`
ở lượt 0 và trùng khít `NEW_LOOP` ở hai lượt kia — từng ô một. Ba quy mô đã chọn
không có quy mô nào rơi vào khoảng nó khác biệt. Muốn đo nó thì phải chạy ở quy mô
3–8, chứ không phải chạy lại ba lượt vừa rồi.

### Chấm bảy dự đoán: hai đúng, ba sai, hai đúng một nửa

**S — SAI, theo hướng có ích.** `cluster-label-case-variant` **không** rời top-5;
nó xuống hạng 3. Nhưng bất đồng giảm một nửa: **12/19 → 6/20**. Dưới ngưỡng "quá
nửa" nên theo luật của chính nhật ký, nhãn DECAY đứng vững — lần này bằng luật chứ
không bằng cảm tính.

**T — SAI.** Đoán khớp nhầm ở quy mô 30 tụt còn 1–2 ca. Thực tế **vẫn 5 ca**, y
như 5b. Nhưng **thành phần đổi hoàn toàn**:

| | run 5b | run 6c |
|---|---|---|
| 4/5 ca | `maintenance-dishes` → "Nấu ăn cuối tuần" | — |
| 3/5 ca | — | `growth-call-mom` → llama, nhãn "Gọi điện cho mẹ" |

Sửa distractor không hạ được tỉ lệ, nó **đổi cơ chế**: từ "distractor gần nghĩa
với transcript" sang "model chọn một id bất kỳ trong danh sách dài trong khi tự
đặt nhãn đúng". Cái sau mới là hiệu ứng quy mô thật. Và `llama-4-scout` chiếm 4/5.

**U — ĐÚNG MỘT NỬA.** Đoán `TRUST_LABEL` thua `NEW_LOOP` ở cột khớp nhầm tại quy
mô 30. Thực tế hai bên **bằng nhau** (5/5) ở đó, còn chỗ nó thua lại là **quy mô
0** (1 vs 0) — ngược hẳn hướng đã đoán.

**V — SAI, vì lỗi chọn ngưỡng.** Xem trên.

**W — SAI.** Ô `INVENTED → WRONG_MATCH` ở quy mô 30 bằng **0**, không phải khác 0
như đã đoán. Tôi có viết sẵn "nếu ô đó bằng 0 thì hoặc distractor mới quá dễ, hoặc
bảng đang chấm sai" — cả hai đều trật: distractor không dễ hơn (khớp nhầm thô vẫn
5 ca), bảng không sai (nó bắt được ô đó ở lượt 6a). Khả năng thứ ba tôi không viết
ra chính là đáp án: **hiện tượng ban đầu vốn không có thật ở quy mô đó.**

**X — ĐÚNG.** Khớp nhầm thô ở quy mô 12 nằm đúng giữa: **0 → 1 → 5**. Đây là con
số duy nhất trong cả lượt nói được hình dạng đường cong, và nó nói khớp nhầm tăng
**siêu tuyến tính** theo độ dài danh sách.

**Y — ĐÚNG MỘT NỬA.** `gpt-5-nano` tụt thật, nhưng tụt **hết ngay ở mốc 12** rồi
chững: 91% → 86% → 87%. Đoán "khoảng nửa mức ở 12" là sai; hiệu ứng không đơn điệu
mà bão hoà sớm.

### Cái giá của việc sửa prompt

Ở quy mô 0, `bannedDistractorLabels` **hoàn toàn trơ** — `loopsAtScale` trả thẳng
`activeLoops` mà không đệm. Fixture đổi nhưng phần đổi không đi vào một lệnh gọi
nào, nên **5a → 6a là phép so đúng một biến: prompt**. (`fixturesHash` khác nhau
vẫn phải ghi ra, nhưng ở đây nó cảnh báo một thứ không xảy ra.)

| Model | loopType 5a → 6a | 3 tiêu chí |
|---|---|---|
| gemini-2.5-flash-lite | 96 → **97** | 86 → **91** |
| gpt-5-mini | 96 → **99** | 85 → **90** |
| gpt-5-nano | 95 → **91** | 89 → 89 |
| deepseek-v4-flash | 92 → **87** | 90 → 88 |
| llama-4-scout | 93 → 92 | 91 → 89 |
| gpt-oss-20b | 97 → 98 | 89 → 87 |

`mistral-nemo` (83 → 73) **không tính**: ở 5a nó có 36 lỗi NCC và cột ổn định
`8/9`, tức 83% chấm trên chín fixture. Đúng cái bẫy mà luật "đọc cột ổn định kèm
mẫu số" sinh ra để chặn.

Hai model mạnh nhất được lợi rõ, mấy model tầm trung chịu thiệt. Và chỗ thiệt nhìn
thấy được: **`growth-call-mom` từ 3 lên 8 ca sai** ở quy mô 0, rồi **12/21** ở quy
mô 30 — giờ là fixture khó nhất bảng.

Luật mới siết `hasFeedbackSignal` chặt hơn, và nó siết cả những ca bằng chứng **có
thật nhưng mềm**: "mẹ kể chuyện sức khoẻ" là thông tin quay về thật, nhưng không
phải một phép đo, nên câu "transcript phải nói việc đó ra sao" cho model đường đọc
thành false. Tức chỗ mờ chưa được xoá mà bị **dời**: luật hiện chưa phân biệt
*"không có thông tin nào quay về"* với *"có thông tin nhưng không phải số đo"*.

### Việc phải làm, theo thứ tự

1. ~~**Kiểm chéo id với nhãn**~~ — **harness đã đo được, chờ run 7 để có số.** Prompt
   đã dặn rõ: khớp vào loop có sẵn thì phải chép **nguyên nhãn của loop đó**. Ở cả 5
   ca khớp nhầm thô của 6c, model trả id của một distractor nhưng tự đặt nhãn
   ("Gọi điện cho mẹ", "Khám răng định kỳ") **không trùng** nhãn của loop nó vừa
   chọn — tức nó tự mâu thuẫn, và đó là tín hiệu cục bộ, miễn phí, nhắm thẳng vào
   kiểu hỏng đang tăng theo quy mô, tức đúng ca `resolveLoopReference` mù theo cấu tạo.
   `calls.jsonl` giờ ghi `matchedLoopId` + `matchedLoopLabel` + `expectedLoopId` +
   `idLabelAgrees`, và báo cáo có bảng "Nhãn có tố giác được id sai không" — bảng 2×2
   giữa *nhãn khớp/lệch* và *kết cục đúng/nhầm*, kèm dòng tổng, vì mỗi model chỉ có
   vài ca thì đọc riêng từng dòng là đọc nhiễu.

   **Một chỗ trong mục này viết sai và phải sửa lại:** giả thuyết **không** kiểm lại
   được trên dữ liệu đã có. Dòng của run 1–6 không có `matchedLoopId`, và
   `sentLoops` cũng không dựng lại được từ file — nó phụ thuộc `fixtures.json` +
   `distractor-loops.json` tại đúng hash của lượt chạy đó. Con số đầu tiên phải chờ
   run 7. Đó chính là lý do ghi luôn `matchedLoopLabel` và `expectedLoopId` thay vì
   chỉ mỗi id: để lần sau không lặp lại đúng chỗ này.
2. ~~**Chấm cả `loopLabel` khi id là null.**~~ **Xong.** `null == null → CORRECT`
   đang bỏ qua nhãn, nên bảng thô gọi ca `cluster-maintenance-with-list` là đúng
   trong khi người dùng nhận một entry gắn nhầm. Giờ ca đó thành kết cục thứ năm,
   `LABEL_COLLISION`, với cột riêng **"Nhãn đụng"**.

   Tách thành biến thể mới chứ không gộp vào `WRONG_MATCH`, vì hai chuyện khác
   nhau: `WRONG_MATCH` là model *chọn* một id sai, còn đây là model nói "loop mới"
   đúng rồi tự đặt cho nó tên của một loop có sẵn. Gộp lại sẽ xoá mất ô
   `CORRECT → WRONG_MATCH` của ma trận chuyển — tức xoá đúng phát hiện đã sinh ra
   biến thể này. Cùng lý do đó, ô `LABEL_COLLISION → WRONG_MATCH` **không** in đậm:
   nó tất yếu theo định nghĩa, mà chữ đậm là để chỉ ca bảng thô nói không sao.

   **Cái giá:** cột "Khớp đúng" thô của run ≥7 **không so được** với run 1–6, vì
   một phần ca cũ tính là đúng nay tách sang cột mới. Đây là lần đầu `gitSha` một
   mình làm mất tính so sánh trong khi `promptHash` lẫn `fixturesHash` không hề
   đổi — hai hash đó canh *câu hỏi* và *đáp án*, không canh **thước đo**.
3. **Tách luật `hasFeedbackSignal`** thành hai vế: có thông tin quay về hay không,
   và thông tin đó có phải phép đo hay không. Rồi chạy run 7 với `promptHash` mới.
4. ~~**Đo `TRUST_LABEL_WHEN_SHORT` ở quy mô 3–8**~~ — **câu này sai, và sai cùng
   kiểu với dự đoán V.** Ở quy mô 3–8 thì `sentLoopCount <= 8` với **mọi** lệnh
   gọi, nên chính sách trùng khít `TRUST_LABEL`, y như ở quy mô 0. Nó không "chưa
   rơi trúng khoảng khác biệt" — **không có quy mô đơn nào rơi trúng cả**: một lượt
   chạy đệm mọi fixture về cùng một con số, nên chính sách này luôn thu về đúng một
   trong hai chính sách kia. Ba bảng, hai phép đo, ở mọi lượt chạy đã và sẽ chạy.

   **Vẫn giữ nó**, vì trên máy người dùng thật độ dài danh sách thay đổi theo thời
   gian, nên đó là một chính sách có thật chứ không phải lựa chọn giả — cái giả là
   *cách đo*. Hai việc đã làm thay: báo cáo giờ **tự nói ra khi hai chính sách cho
   kết cục giống hệt nhau ở từng lệnh gọi**, và con số riêng của nó lấy bằng cách
   **gộp nhiều lượt quy mô khác nhau** trong `calls.jsonl` (`appClusterByPolicy` +
   `sentLoopCount` đủ để dựng lại), đúng như run 6 đã gộp tay ba lượt để so
   `TRUST_LABEL` với `NEW_LOOP`.
5. ~~`gpt-oss-20b`~~ — **đã loại.** Hỏng hình dạng JSON ở cả ba lượt liên tiếp (run
   4, 5, 6), 8 lần chỉ riêng ở quy mô 30, cộng một lần bị cắt ở trần 4096. Dòng vẫn
   nằm trong `models.txt` dưới dạng comment kèm lý do, để không ai thêm lại.

## Run 7 — dự đoán, viết trước khi chạy

Cả năm việc của run 6 đã làm xong trước khi chạy, nên run 7 hỏi đúng một câu chính:
**bản sửa `hasFeedbackSignal` lần hai có trả lại chỗ mà bản sửa lần một siết quá tay
hay không**, mà không kéo lùi chỗ bản sửa lần một đã được.

Đổi so với run 6:

| | |
|---|---|
| Prompt | `hasFeedbackSignal` tách thành **hai vế**: (a) có thông tin quay về không, (b) thông tin đó có phải bằng chứng không → `promptHash` đổi khỏi `91b03453` |
| Fixture | **không đổi** — `fixturesHash` vẫn `7a60b993` |
| Distractor | **không đổi** — `distractorsHash` vẫn `aa1e2ff1` |
| Model | bỏ `gpt-oss-20b` → còn **6** model |
| Chấm điểm | `LABEL_COLLISION` tách khỏi `CORRECT`; log thêm `matchedLoopId` / `matchedLoopLabel` / `expectedLoopId` / `idLabelAgrees`; bảng "nhãn tố giác id sai"; cảnh báo hai chính sách trùng nhau |

Giữ nguyên fixture **là một lựa chọn**, không phải quên: run 6 chỉ đọc được cái giá
của bản sửa prompt vì lượt 5a → 6a tình cờ là phép so đúng một biến. Lần này thu xếp
để nó không còn là tình cờ — chỉ prompt đổi, nên **6a → 7a so được thẳng**, và
`growth-call-mom` với `cluster-label-case-variant` là hai đầu của cùng một sợi dây.

### Dự đoán

- **Z.** `growth-call-mom` **rời khỏi top-5 fixture khó**. Nó vào top vì bản sửa lần
  một, nên đây là phép thử trực tiếp. Nếu nó vẫn đứng đó thì vế (a) chưa gỡ được chỗ
  mờ, và lúc đó vấn đề nằm ở *nhãn của tôi* chứ không ở câu chữ.
- **AA.** `cluster-label-case-variant` **không quay lại** top-5. Đây là vế ngược:
  nới cho "thông tin người khác kể" đi qua mà vẫn chặn được "thử áp dụng". Hai dự
  đoán này phải cùng đúng mới nói được là luật tách đúng chỗ; một đúng một sai nghĩa
  là tôi vừa dời chỗ mờ lần thứ hai.
- **AB.** Cột **3 tiêu chí** ở quy mô 0 tăng với `gemini-2.5-flash-lite` và
  `gpt-5-mini` (91/90 ở 6a), và **không tụt quá 2 điểm** với ba model tầm trung —
  nhóm đã chịu thiệt ở bản sửa lần một.
- **AC.** Cột **Nhãn đụng** khác 0 ở quy mô 30 và **bằng hoặc gần 0** ở quy mô 0.
  Nó đo ca model đặt tên trùng một loop trong danh sách, mà danh sách càng dài thì
  càng dễ đụng. Nếu nó bằng 0 ở cả ba quy mô thì ca của run 6b là cá biệt, và cột
  này không đáng giữ.
- **AD.** Tín hiệu **nhãn lệch** bắt được **quá nửa** số ca khớp nhầm ở quy mô 30,
  và báo động nhầm **dưới 5%** số ca khớp đúng. Cả 5 ca của 6c đều có hình dạng đó,
  nhưng 5 quan sát đếm tay là mẫu tự chọn — nếu ở đây tỉ lệ bắt được thấp thì giả
  thuyết chết, và chết rẻ.
- **AE.** Cột "Khớp đúng" thô **tụt** so với run 6 ở ít nhất một model mà không model
  nào thật sự kém đi — đó chỉ là `LABEL_COLLISION` tách ra. Ghi trước để lượt sau
  không đọc nhầm chính con số mình vừa tạo ra.
- **AF.** Cảnh báo trùng chính sách **sẽ hiện ở cả ba lượt**: `TRUST_LABEL_WHEN_SHORT`
  ≡ `TRUST_LABEL` ở quy mô 0, ≡ `NEW_LOOP` ở 12 và 30. Đây là dự đoán *chắc chắn
  đúng theo cấu tạo* — nó ở đây để kiểm chính cái cảnh báo, không phải kiểm chính sách.

Ước tính: 6 model × 26 fixture × 3 lượt = **468 lệnh gọi** mỗi quy mô, ba quy mô
0 / 12 / 30 như run 6. Bỏ `gpt-oss-20b` bớt khoảng $0.013 mỗi lượt → **~$0.75** cả
ba. Trần $0.50 giữ nguyên cho *từng* lượt.

**Nhớ `--rerun`.** Ba lượt chỉ khác nhau ở biến môi trường, mà Gradle không coi biến
môi trường là input — lượt thứ hai sẽ báo `BUILD SUCCESSFUL` trong một giây mà không
gọi gì cả.

## Run 7 — kết quả: sửa prompt là một cuộc đổi chác, và có một tín hiệu miễn phí thật (2026-08-08, `3c60b39`)

[7a — quy mô 0](runs/2026-08-08-r1786208829.md) ·
[7b — quy mô 12](runs/2026-08-08-r1786212866.md) ·
[7c — quy mô 30](runs/2026-08-08-r1786217277.md)

`promptHash` **4dcdb7fa** (cũ `91b03453`), `fixturesHash` `7a60b993` và
`distractorsHash` `aa1e2ff1` **không đổi** — nên 6a → 7a là phép so đúng một biến,
lần này do thu xếp chứ không do may. 1404 lệnh gọi, **$0.778**.

### Phát hiện chính: nhãn tố giác được id sai, và tố giác gần như sạch

| Quy mô | Khớp nhầm (id có thật) | Tín hiệu bắt được | Báo động nhầm |
|---|---|---|---|
| 0 | 1 | 0 | 0 / 63 |
| 12 | 2 | **2** | 0 / 57 |
| 30 | 4 | **4** | 4 / 59 |
| **Cộng** | **7** | **6** | **4 / 179** |

Model trả một id có thật nhưng sai loop là **ca duy nhất mọi lớp phòng vệ hiện có
đều mù**, theo đúng cấu tạo: một id thật không phân biệt được với một id đúng. Giả
thuyết của run 6 — model tự mâu thuẫn, id trỏ vào loop A mà nhãn nó viết ra là B —
giờ có số: **6/7 ca bị bắt, đổi lấy 4 báo động nhầm trên 179 ca vốn đã đúng (2.2%)**.

Nhưng đọc kèm ba chỗ nó *không* nói:

- **Ca duy nhất lọt lưới nằm ở quy mô 0**, tức model chọn sai id *và* chép đúng nhãn
  của cái id sai đó. Tín hiệu này không có cách nào thấy được ca ấy.
- **Giá không đều theo quy mô.** Ở quy mô 30 là 4/59 = **6.8%**, không phải 2.2% —
  con số cộng gộp đang được ba lượt quy mô nhỏ kéo xuống. Dự đoán AD đặt ngưỡng 5%
  và **trượt ở đúng quy mô đáng lo nhất**.
- **Chưa ai biết phải LÀM gì khi tín hiệu kêu.** Bỏ id rồi tra nhãn thì rơi vào đúng
  cơ chế run 5 đã chứng minh là tự sinh khớp nhầm; bỏ hẳn thì 4 ca báo động nhầm
  biến thành 4 loop trùng. Đây mới là đo *tín hiệu*, chưa đo *hành động*.

### Prompt: gỡ được một fixture, mất một fixture khác

| Fixture | 6a | 7a | 7b | 7c |
|---|---|---|---|---|
| `growth-call-mom` | 8 ca sai | 3/17 | **rời top-5** | 3/15 |
| `cluster-label-case-variant` | rời top-5 | **11/16** | **11/17** | **13/17** |

Hai fixture này là hai đầu của cùng một sợi dây, và run 7 kéo đầu này thì đầu kia
tuột ra. `cluster-label-case-variant` đứng **đầu bảng ở cả ba quy mô** — nhất quán
tới mức không thể đổ cho nhiễu.

Cơ chế thì rõ: vế (a) nói "thông tin quay về không bắt buộc là kết quả của chính
hành động người dùng", và model đọc "thử áp dụng vào code hôm sau" như một thứ có
thông tin quay về. Bản run 6 chặn được ca đó bằng câu "transcript phải nói việc đó
ra sao", nhưng chính câu ấy giết `growth-call-mom`.

Nói thẳng: **tôi đã dời chỗ mờ lần thứ hai, theo hướng ngược lại.** Đây là lần thứ
ba cùng một chỗ trong framework được viết lại, và cả ba lần đều đổi một fixture lấy
một fixture. Điều đó gợi rằng vấn đề không nằm ở câu chữ nữa: hai fixture này đang
đòi hai luật khác nhau, và luật thật có lẽ phải phân biệt **thông tin về THẾ GIỚI**
(mẹ kể chuyện sức khoẻ) với **thông tin về HÀNH ĐỘNG của người dùng** (áp dụng có ăn
thua không) — chứ không phải phân biệt "có quay về" với "là bằng chứng".

### Hai kiểu hỏng vẫn không tăng theo độ dài danh sách

| Quy mô | Bịa id | Nhãn đụng | **Khớp nhầm** |
|---|---|---|---|
| 0 | 0 | 1 | 1 |
| 12 | 8 | 0 | 2 |
| 30 | 2 | 0 | 4 |

**Bịa id: 0 → 8 → 2.** Run 6 đo 4 → 8 → 4 trên cùng ba quy mô. Hai lượt chạy độc
lập, cùng một kết luận: không có xu hướng. Mốc 12 cao bất thường ở cả hai run là chi
tiết duy nhất đáng để ý, và chưa có lời giải.

**Khớp nhầm: 1 → 2 → 4.** Run 6 đo 0 → 1 → 5. Đường cong tăng được lặp lại độc lập —
đây là kết luận vững nhất của cả hai run, và cũng là kiểu hỏng nặng nhất.

**Nhãn đụng: 1 → 0 → 0.** Ngược hẳn dự đoán AC. Ca duy nhất của run 7 nằm ở danh
sách **2 loop**, và ca duy nhất của run 6 nằm ở danh sách 12 — nên `LABEL_COLLISION`
cũng không đi theo độ dài danh sách. Cột này giữ được (1 ca thật, không phải cá biệt
của một model) nhưng nó **không** phải hiệu ứng quy mô như tôi nghĩ khi tách nó ra.

### `TRUST_LABEL` thắng đậm hơn run 6

| Quy mô | `INVENTED →` dưới TL | dưới NL |
|---|---|---|
| 0 | *(không có ca nào)* | — |
| 12 | **CORRECT ×8** | MISSED ×8 |
| 30 | **CORRECT ×2** | MISSED ×2 |

**+10 khớp đúng, 0 khớp nhầm.** Run 6 là +10 đổi +1. Và **không có một ô
`INVENTED → WRONG_MATCH` nào trong cả 1404 lệnh gọi** — phát hiện lớn nhất của run 5
giờ đã hai run liên tiếp không tái hiện được. Giữ `TRUST_LABEL`, và lần này không
còn sát nút gì cả.

### Chấm bảy dự đoán: hai đúng, ba sai, hai đúng một nửa

- **Z** (call-mom rời top-5) — **đúng một nửa**. Số ca sai giảm mạnh (8 → 3) nhưng
  nó chỉ rời top-5 ở một trong ba quy mô. Lỗi ở *dự đoán*: "top-5" là một **thứ
  hạng**, mà đuôi bảng giờ mỏng (3/15, 3/17...) nên hạng gần như không nhúc nhích dù
  mức đã đổi hẳn. Lượt sau phải dự đoán con số, không dự đoán thứ hạng.
- **AA** (label-case-variant không quay lại) — **sai, dứt khoát**: đứng đầu cả ba
  quy mô. Vì Z và AA phải cùng đúng mới nói được là luật tách đúng chỗ, kết luận là
  **luật chưa tách đúng chỗ**.
- **AB** (3 tiêu chí tăng với hai model mạnh, không tụt quá 2 với tầm trung) —
  **sai vế đầu, đúng vế sau**. `gemini` 91 → 91 đứng im, `gpt-5-mini` 90 → **86**
  tụt. Tầm trung: `nano` 89 → 89, `deepseek` 88 → **92**, `llama` 89 → 88. Tức bản
  sửa này giúp nhóm tầm trung và làm hại model mạnh nhất — **ngược hẳn** bản sửa của
  run 6, vốn giúp hai model mạnh và làm hại tầm trung.
- **AC** (nhãn đụng ≠ 0 ở quy mô 30, ~0 ở quy mô 0) — **sai, và sai ngược**: 1 ở quy
  mô 0, 0 ở cả 12 lẫn 30.
- **AD** (bắt được quá nửa, báo động nhầm dưới 5% ở quy mô 30) — **đúng một nửa**:
  bắt 4/4, nhưng báo động nhầm 6.8% ở đúng quy mô đó.
- **AE** (cột Khớp đúng thô tụt vì `LABEL_COLLISION` tách ra) — **đúng**. `deepseek`
  ở 7a: 97% thô, gồm 1 khớp nhầm + 1 nhãn đụng; trước run 7 ca thứ hai đã nằm im
  trong cột đúng.
- **AF** (cảnh báo trùng chính sách hiện ở cả ba lượt) — **đúng**, và nó nói thêm
  một điều không dự đoán: ở quy mô 0 **cả ba** chính sách trùng nhau, vì lượt đó
  không có ca bịa id nào. Tức cảnh báo có hai nguyên nhân khác hẳn nhau — ngưỡng đặt
  sai chỗ, và *không có ca nào để chính sách khác nhau* — mà nó đang gộp làm một.

### Cờ `-dirty` đã vô nghĩa từ lâu, và giờ thì không

Cả ba báo cáo run 7 ghi `3c60b39-dirty` dù chúng chạy trong một worktree vừa
checkout sạch. Poll `git status --porcelain` suốt một lượt build cho câu trả lời:
trạng thái bẩn duy nhất từng xuất hiện là `?? android/.kotlin/` — thư mục Kotlin
dựng lúc build rồi xoá lúc xong, tức nó tồn tại **đúng** trong khoảng
`RunIdentity.gitSha()` chạy.

Cờ đó vốn có nghĩa "kết quả này không lặp lại được", nên một cờ bật vì lý do không
liên quan gì tới cây nguồn là tệ hơn không có cờ. Đã thêm `.kotlin/` vào
`.gitignore`. **Ba báo cáo run 7 giữ nguyên chữ `-dirty` sai đó** — sửa file máy
sinh sau khi chạy là một thói quen tệ hơn nhiều so với một dòng đính chính ở đây.

Cũng ghi luôn chỗ mong manh còn lại: `gitSha()` gộp stderr vào stdout rồi hỏi
`isNotBlank()`, nên **bất kỳ cảnh báo nào của git cũng sẽ biến một cây sạch thành
`-dirty`**. Chưa sửa, vì chưa gặp; ghi ra để lần sau không phải điều tra lại từ đầu.

### Hai model đáng loại tiếp

- **`mistral-nemo`**: 29 / 15 / 41 lỗi NCC bận qua ba lượt, cột ổn định `12/15`,
  `17/21`, `11/12`. Ba lượt liên tiếp không đọc được. Nó **không** phải model kém —
  đây là lỗi lớp NCC — nhưng một model mà mỗi lượt chạy đều không cho ra con số thì
  đang chiếm một dòng trong bảng để đổi lấy không gì cả.
- **`llama-4-scout`**: 9 / 7 / 9 lỗi lớp MODEL, đều là JSON vỡ hình dạng. Đúng hình
  dạng đã dùng để loại `gpt-oss-20b`. Điểm phân loại của nó lại đang tốt lên
  (3 tiêu chí 88 → 92 → 93), nên đây là một đánh đổi thật chứ không hiển nhiên.

### Việc phải làm, theo thứ tự

1. **Phân biệt thông tin về THẾ GIỚI với thông tin về HÀNH ĐỘNG của người dùng.** Ba
   lần viết lại `hasFeedbackSignal` đều đổi một fixture lấy một fixture, nên lần thứ
   tư phải đổi *trục* chứ không đổi câu chữ. Và trước khi sửa: viết ra **cả hai**
   fixture đang đòi gì, cạnh nhau, trong `loop-framework.md`.
2. ~~**Đo cái mà tín hiệu nhãn lệch sẽ LÀM**~~ — **xong, và có số trước cả run 8.**
   `LoopReference.MatchedButLabelDiffers` + `ConflictingLabelPolicy`
   (`TRUST_ID` đang ship / `TRUST_LABEL` / `NEW_LOOP`), chấm trong báo cáo ở mục
   "Nếu đem tín hiệu đó ra DÙNG".

   Hoá ra không phải chờ run 8 mới biết: `calls.jsonl` đã ghi `idLabelAgrees` +
   `expectedLoopId` + `cluster`, đủ để **chấm lại thẳng trên 1404 dòng của run 7**
   cho biến thể `NEW_LOOP`, không tốn một xu.

   | Trạng thái hiện tại | Nếu bỏ id khi nhãn lệch | Số ca |
   |---|---|---|
   | `WRONG_MATCH` | → **`CORRECT`** | **6** |
   | `CORRECT` | → `MISSED` | 4 |

   Không phải "đổi lỗi nặng lấy lỗi nhẹ" như tôi đoán: **cả 6 ca khớp nhầm đều có
   đáp án là loop mới**, nên bỏ id là về đúng đáp án. Còn cả 4 ca báo động nhầm đều
   một hình dạng — model khớp đúng id rồi viết nhãn **rút gọn** của chính loop đó
   ("Học online" so với "Khoá học online", "Chạy bộ" so với "Chạy bộ buổi sáng") —
   nên chúng thành loop trùng, thứ người dùng gộp tay được.

   Theo đúng thứ tự giá trị mà `InventedIdPolicy.NEW_LOOP` đã ghi từ trước, đây là
   một cái mua rẻ. **Vẫn chưa đổi `SHIPPED`**: đây là dữ liệu *chấm lại*, không
   phải một lượt chạy dựng riêng để hỏi câu này, và 10 quan sát thì mỏng. Run 8
   chấm cả ba chính sách trên response mới rồi mới đổi.

   Một chi tiết ghi riêng vì nó là kiểu hỏng thứ tư: một ca `deepseek` viết thẳng
   chuỗi **`"distractor-30"` vào ô `loopLabel`** — model đổ id vào trường nhãn.
   Tín hiệu nhãn lệch bắt được ca đó, nhưng nó bắt được vì lý do tình cờ.
3. **Tách hai nguyên nhân của cảnh báo trùng chính sách** — "ngưỡng nằm ngoài quy
   mô" khác hẳn "không có ca nào để mà khác nhau", và gộp chúng làm một là đúng kiểu
   nhập nhằng mà ba cột lỗi sinh ra để chống.
4. **Quyết `mistral-nemo` và `llama-4-scout`.** Cả hai đều đã ba lượt liên tiếp,
   nhưng vì hai lý do khác nhau, nên đừng xử lý chung một lần.
5. Dự đoán lượt sau phải là **con số**, không phải **thứ hạng** — xem chỗ chấm Z.

## Hạn chế của chính phép đo

Mục này bắt buộc phải có. Một nhật ký tiến triển không nói rõ nó *không* đo được
gì sẽ bị đọc quá tay, và những con số 100% ở trên rất dễ bị tin hơn mức chúng đáng
được tin.

- **20 fixture là quá ít.** Một fixture sai kéo tụt 5%. Khoảng cách giữa 94% và
  100% ở run 1 là **đúng một entry** — không đủ để nói model nào hơn model nào.
- **Nhãn do một người gắn, chưa ai đối chứng.** Fixture nào bị **quá nửa** số
  model trả lời được cùng sai thì nghi ngờ đầu tiên phải là *nhãn của mình sai
  hoặc prompt mơ hồ*, chứ không phải nhiều model cùng kém. Ngưỡng "quá nửa" là
  phần run 5 phải thêm vào sau khi luật thiếu ngưỡng đã dẫn tới một lần sửa đáp án
  về phía thiểu số — xem mục run 5.
- **Distractor chỉ được chặn ở mức trùng chữ, không phải trùng nghĩa.** Guard test
  so nhãn chuẩn hoá; nó không biết "Nấu ăn cuối tuần" đứng quá gần một transcript
  rửa bát. Bốn trong năm ca khớp nhầm của run 5b đến từ đúng cặp đó, nên biên độ
  của hiệu ứng quy mô vẫn chưa đo được sạch.
- ~~**Mỗi fixture chỉ gọi một lần**~~ — **đã sửa ở run 3**: 3 lượt mỗi fixture,
  cột "Ổn định" đo trực tiếp. Hoá ra đây *không* phải nguồn nhiễu chính; bug của
  ta và nhà cung cấp bận mới là. Vẫn giữ 3 lượt vì đó chính là thứ chứng minh
  được điều đó.
- ~~**`activeLoops` luôn rỗng**~~ — **run 6 đo ba mốc: 0, 12, 30**. Kết quả bác bỏ
  cách đọc của run 4+5: bịa id **không** đơn điệu theo độ dài danh sách (4 → 8 →
  4), thứ tăng đều là **khớp nhầm một id có thật** (0 → 1 → 5). Ba điểm nói được
  hướng, chưa nói được dạng hàm.
- ~~**Bảng không đo cái app thật sự làm sau khi model trả lời**~~ — **run 5 đo,
  run 6 sửa lại**. Câu "lớp phòng vệ tự tạo thêm khớp nhầm ở quy mô 30" **không
  tái lập được**; cả hai ca của run 5 đều là một distractor hỏng. Hiện tượng có
  thật nhưng xuất hiện ở **quy mô 2**, nên đừng buộc nó vào độ dài danh sách.
  Chưa đo: bất biến MAINTENANCE, và `findOrCreateByLabel` quét cả loop đã archive
  — thứ mà fixture không có, và là chỗ app còn nhiều cơ hội gắn nhầm hơn bake-off.
- **Chính sách `TRUST_LABEL_WHEN_SHORT` chưa từng được đo.** Ngưỡng 8 nằm dưới cả
  12 lẫn 30, nên ở mọi quy mô đã chạy nó trùng khít một trong hai chính sách kia.
  Một cột bảng trông như một lựa chọn thứ ba mà thực ra không phải.
- **Bảng thô chấm `null == null` là đúng mà không nhìn `loopLabel`.** Run 6b bắt
  được một ca model trả null đúng nhưng đặt nhãn trùng một loop có thật, và người
  dùng nhận về một entry gắn nhầm — bảng thô vẫn ghi CORRECT.
- **Chi phí đọc từ `usage.cost` của OpenRouter**, chỉ đúng cho OpenRouter. Anthropic
  và server local không báo giá.
- ~~**Bảng không phạt việc phải thử lại**~~ — **run 5 thêm cột `$/đáp án`**, chia
  cho số lệnh gọi parse được thay vì tổng số lệnh gọi.
- **Độ chính xác là con số của model *ở một độ dài ngữ cảnh*, không phải của riêng
  model.** Run 5b đo được `gpt-5-nano` mất 8 điểm loopType chỉ vì danh sách loop
  dài ra, trong khi `gemini` và `gpt-5-mini` không suy suyển.
- **`promptHash` và `fixturesHash` không canh được thước đo.** Chúng canh *câu hỏi*
  và *đáp án*; khi cách chấm điểm đổi thì hai hash vẫn y nguyên và bảng vẫn trông
  như so được. Run 7 tách `LABEL_COLLISION` khỏi `CORRECT` là ca đầu tiên: cột
  "Khớp đúng" thô tụt xuống mà không model nào kém đi. Chỉ `gitSha` nói ra điều đó,
  nên **đổi cách chấm thì phải ghi vào đây**, không có hash nào tự làm thay.

## Phân tích `calls.jsonl`

Một dòng một lệnh gọi, kể cả lệnh gọi hỏng — `error` giữ message, các cột điểm để
`null` để phân biệt với "model trả lời sai".

```bash
# tỉ lệ hỏng theo model, gộp mọi lượt chạy
jq -r 'select(.error != null) | .model' docs/bakeoff/calls.jsonl | sort | uniq -c | sort -rn

# fixture nào cả bảng cùng sai — thường là nhãn của mình sai
jq -r 'select(.loopTypeCorrect == false) | .fixtureId' docs/bakeoff/calls.jsonl | sort | uniq -c | sort -rn

# chi phí theo model theo từng lượt chạy
jq -r '[.runId, .model, .costUsd] | @tsv' docs/bakeoff/calls.jsonl \
  | awk -F'\t' '{c[$1" "$2]+=$3} END {for (k in c) printf "%s %.5f\n", k, c[k]}' | sort

# ca khớp nhầm: model chọn id nào, gọi nó là gì, đáng lẽ phải là gì
# (chỉ có từ run 7 — dòng cũ không có `matchedLoopId`)
jq -r 'select(.cluster == "WRONG_MATCH" and .matchedLoopId != null)
       | [.model, .fixtureId, .matchedLoopId, .matchedLoopLabel, .loopLabel, .expectedLoopId] | @tsv' \
  docs/bakeoff/calls.jsonl

# tín hiệu "nhãn lệch" bắt được bao nhiêu ca khớp nhầm, và báo động nhầm bao nhiêu
jq -r 'select(.idLabelAgrees != null) | [.idLabelAgrees, .cluster] | @tsv' docs/bakeoff/calls.jsonl \
  | sort | uniq -c
```

`cluster` có thêm giá trị thứ năm `LABEL_COLLISION` từ run 7, nên mọi công thức đếm
theo `cluster` viết trước đó đang gộp ca này vào `CORRECT` trên dòng cũ và tách ra
trên dòng mới.

`idLabelAgrees` là `null` ở **bốn** ca khác nhau — lệnh gọi hỏng, model không đưa id,
id bịa, và nhãn rỗng — nên `select(.idLabelAgrees != null)` không đọc được là "các
lệnh gọi thành công". Nhãn rỗng cố tình để `null` chứ không phải `false`: nó không
khẳng định gì để mà mâu thuẫn, gộp vào là thổi phồng đúng con số đang cần đọc chính xác.
