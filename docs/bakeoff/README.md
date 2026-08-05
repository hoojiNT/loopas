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

### Hạn chế đã biết — checklist

Cố ý **chưa sửa** ở run 1: sửa chung thì mất baseline, và không còn cách nào chứng
minh bằng số là sửa đúng. Tick dần ở các run sau.

- [ ] Thêm `interventionLevel` + `matchedLoopId` vào `required` của
      `classifyResponseJsonSchema()` → kỳ vọng gpt-5-nano và gpt-5-mini từ 20/20
      hỏng xuống 0/20.
- [ ] Nâng `classifyMaxTokens` cho preset OpenRouter → kỳ vọng gpt-oss-20b và
      deepseek-v4-flash hết bị cắt.
- [ ] Xem lại 5 fixture bị nhiều model cùng sai (xem mục dưới).
- [ ] Thêm fixture có `activeLoops` khác rỗng để kiểm được bước gom cụm loop.

---

## Hạn chế của chính phép đo

Mục này bắt buộc phải có. Một nhật ký tiến triển không nói rõ nó *không* đo được
gì sẽ bị đọc quá tay, và những con số 100% ở trên rất dễ bị tin hơn mức chúng đáng
được tin.

- **20 fixture là quá ít.** Một fixture sai kéo tụt 5%. Khoảng cách giữa 94% và
  100% ở run 1 là **đúng một entry** — không đủ để nói model nào hơn model nào.
- **Nhãn do một người gắn, chưa ai đối chứng.** Fixture nào bị 4-5/8 model cùng
  sai thì nghi ngờ đầu tiên phải là *nhãn của mình sai hoặc prompt mơ hồ*, chứ
  không phải 5 model cùng kém. Ở run 1 đó là: `growth-exam-retarget`,
  `decay-notes-never-reopened`, `decay-course-ignoring-quiz`,
  `maintenance-commute`, `maintenance-sleep`. Hai cái cuối đặc biệt đáng ngờ —
  "ăn sáng rồi đi làm" và "ngủ đủ 8 tiếng" mà 4/8 model không cho là MAINTENANCE
  thì nhiều khả năng bước 1 của prompt chưa đủ dứt khoát.
- **Mỗi fixture chỉ gọi một lần**, nhiệt độ mặc định — không đo được độ ổn định
  giữa các lần gọi. Một model 100% có thể chỉ đang may.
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
