# Nhật ký bake-off

Sổ theo dõi việc chọn model cho tác vụ phân loại loop. Mỗi lượt chạy replay một
bộ transcript đã gắn nhãn tay qua nhiều model rồi chấm điểm — đây là chỗ ghi lại
kết quả đó **tiến triển thế nào theo thời gian**, chứ không chỉ kết quả lần cuối.

Chạy: `./gradlew :app:testDebugUnitTest --tests '*ModelBakeOffTest'` từ `android/`.
Không có `OPENROUTER_API_KEY` (trong `local.properties`, đã gitignored) thì test
tự bỏ qua, nên `./gradlew build` của CI không tốn xu nào.

```
docs/bakeoff/
├── README.md      ← file này. Diễn giải, viết tay.
├── runs/*.md      ← bảng số, harness tự sinh. Không sửa tay.
└── calls.jsonl    ← một dòng một lệnh gọi, append. Dữ liệu để phân tích.
```

Số do máy sinh, diễn giải do người viết. Gộp hai thứ vào một file thì lượt chạy
sau ghi đè mất phần diễn giải.

## Đọc bảng thế nào

Cột đáng nhìn nhất **không phải** độ chính xác mà là **"Hỏng JSON"**. Nó là chỗ
lộ ra nhà cung cấp âm thầm tụt `json_schema` xuống `json_object`, model từ chối
schema, hay response bị cắt vì trần token — những thứ làm app hỏng thật, trong khi
lệch vài phần trăm độ chính xác thì không.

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

- [ ] Thêm `interventionLevel` + `matchedLoopId` vào `required` của
      `classifyResponseJsonSchema()` → kỳ vọng gpt-5-nano và gpt-5-mini từ 20/20
      hỏng xuống 0/20.
- [ ] Nâng `classifyMaxTokens` cho preset OpenRouter → kỳ vọng gpt-oss-20b và
      deepseek-v4-flash hết bị cắt.
- [x] ~~Xem lại 5 fixture bị nhiều model cùng sai~~ — **không có fixture nào khó
      thật**; danh sách đó là artefact của lỗi đếm, xem đính chính bên trên.
- [ ] Thêm fixture có `activeLoops` khác rỗng để kiểm được bước gom cụm loop.
- [ ] Chạy lặp mỗi fixture nhiều lần rồi lấy trung vị — run 2 cho thấy một lượt
      chạy đơn lẻ không đủ để kết luận.
- [ ] Tách cột "Hỏng JSON" thành *lỗi của ta* (schema, trần token) và *nhiễu nhà
      cung cấp* (429, 502) — hai thứ này đòi hai hành động hoàn toàn khác nhau.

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

---

## Hạn chế của chính phép đo

Mục này bắt buộc phải có. Một nhật ký tiến triển không nói rõ nó *không* đo được
gì sẽ bị đọc quá tay, và những con số 100% ở trên rất dễ bị tin hơn mức chúng đáng
được tin.

- **20 fixture là quá ít.** Một fixture sai kéo tụt 5%. Khoảng cách giữa 94% và
  100% ở run 1 là **đúng một entry** — không đủ để nói model nào hơn model nào.
- **Nhãn do một người gắn, chưa ai đối chứng.** Fixture nào bị nhiều model cùng
  sai thì nghi ngờ đầu tiên phải là *nhãn của mình sai hoặc prompt mơ hồ*, chứ
  không phải nhiều model cùng kém. Nhưng xem cảnh báo ngay dưới đây trước khi tin
  bảng xếp hạng đó.
- **Mỗi fixture chỉ gọi một lần**, nhiệt độ mặc định — không đo được độ ổn định
  giữa các lần gọi. Run 1 và run 2 chạy trên **cùng prompt, cùng nhãn**, mà
  `gemini-2.5-flash-lite` ra 0/20 hỏng + 88% tiêu chí ở lần đầu, 1/20 hỏng + 95%
  ở lần sau. Một model "100%" hoàn toàn có thể chỉ đang may.
- **`activeLoops` luôn rỗng.** Nghĩa là bước 4 của prompt — gom entry vào loop đã
  có, trả `matchedLoopId` — **hoàn toàn chưa được kiểm tra**, mà đó lại đúng là chỗ
  model hay bịa id nhất và là lý do `ClassifyWorker.resolveLoop` phải đối chiếu id
  với danh sách đã gửi.
- **Chi phí đọc từ `usage.cost` của OpenRouter**, chỉ đúng cho OpenRouter. Anthropic
  và server local không báo giá.
- **Bảng không phạt việc phải thử lại.** Một model rẻ nhưng hay hỏng JSON sẽ tốn
  nhiều hơn con số ở cột "/entry", vì mỗi lần hỏng là một lần `ClassifyWorker` chạy
  lại.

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
```
