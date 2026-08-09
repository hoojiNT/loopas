# Đề xuất kiến trúc: Loop Assistant (Android, open-source)

> **Ghi chú handoff cho Claude Code:** tài liệu này là kiến trúc đã chốt, dùng làm nguồn tham chiếu khi scaffold và implement project. Ưu tiên bắt đầu từ Giai đoạn 1 (mục 5) — chưa cần dựng Worker/D1 ngay, tập trung vào Android client + gọi Claude API trực tiếp trước.

**Mục tiêu:** sẵn sàng scale từ 1 người dùng (bạn) lên nhiều người dùng nếu open-source được đón nhận, đồng thời chi phí ở mức gần-0 khi ít người dùng và tăng tuyến tính (không tăng vọt) khi nhiều người dùng.

---

## 1. Nguyên tắc thiết kế nền tảng

1. **Local-first, cloud-optional** — App phải dùng được 100% offline. Cloud chỉ phục vụ: (a) gọi LLM để phân loại/tóm tắt, (b) sync đa thiết bị (optional, không bắt buộc ở v1).
2. **Serverless, không giữ server chạy 24/7** — Vì đây là app cá nhân/tải thấp, bất kỳ server nào chạy thường trực (EC2, ECS service kiểu long-running) đều là lãng phí. Dùng Lambda: trả tiền theo request, về 0 khi không ai dùng.
3. **Tách rõ chi phí cố định vs. chi phí biến đổi** — On-device STT/storage = chi phí cố định = 0đ dù có 1 hay 10,000 người dùng. Gọi LLM = chi phí biến đổi = phải kiểm soát bằng model tiering + caching.
4. **Không ship API key trong client open-source** — Đây là lỗi bảo mật phổ biến nhất khi mã nguồn mở một app có gọi LLM. Cần một backend proxy mỏng, dù chỉ 1 Lambda function.

---

## 2. Kiến trúc tổng quan (3 tầng, hạ tầng Cloudflare)

```
┌─────────────────────────┐
│   Android Client         │  Kotlin + Compose
│   (Room DB local-first)  │  Nguồn sự thật chính
└───────────┬──────────────┘
            │ HTTPS (chỉ khi cần gọi LLM hoặc sync)
┌───────────▼──────────────┐
│   Cloudflare Worker        │  TypeScript, native V8 isolate
│   (thin proxy, stateless) │  Scale-to-zero, cold start ~ms
└───────────┬──────────────┘
            │
┌───────────▼──────────────┐
│  D1 (SQLite tại edge)      │  Config, sync data, quota
│  + KV (cache, rate limit)  │
│  + Claude API               │
└────────────────────────────┘
```

**Điểm mấu chốt:** client KHÔNG bắt buộc phải gọi backend cho mọi thao tác. STT, lưu trữ local, review dashboard — tất cả chạy hoàn toàn trên máy, 0 round-trip mạng. Backend chỉ được gọi đúng lúc cần "trí tuệ" (phân loại loop, tóm tắt tuần) hoặc khi user bật đồng bộ.

**Vì sao Cloudflare Workers thay vì AWS Lambda:** Worker chạy trên V8 isolate, không phải container — cold start tính bằng mili-giây (Lambda cold start tính bằng trăm mili-giây đến giây). Với một proxy mỏng gọi liên tục theo thao tác người dùng (mỗi lần vuốt gesture), độ trễ này ảnh hưởng trực tiếp UX. Giá cũng rẻ hơn ở tier thấp: Workers có free tier hào phóng (100,000 request/ngày), phù hợp giai đoạn cá nhân/early open-source.

---

## 3. Chi tiết từng tầng

### 3.1 Client (Android)

| Thành phần | Công nghệ | Lý do |
|---|---|---|
| UI | Kotlin + Jetpack Compose | Chuẩn hiện đại, dễ tìm contributor cho open-source |
| Trigger gesture | Overlay window (`SYSTEM_ALERT_WINDOW`) do một foreground service `specialUse` giữ sống | Không cần role Assistant hệ thống. Trước đây bong bóng treo vào một `AccessibilityService` có `onAccessibilityEvent` rỗng — dùng API trợ năng cho việc không phải trợ năng là lý do bị gỡ khỏi Google Play, và nó bắt người dùng qua màn hình Cài đặt → Trợ năng để đổi lấy một service không xử lý sự kiện nào. Cái giá thay thế là một notification thường trực, thứ mô tả đúng những gì app đang làm |
| Ghi âm + STT | `SpeechRecognizer` (Android built-in) | Miễn phí, on-device, không tốn API call |
| Local DB | Room (SQLite) | Nguồn sự thật chính, hoạt động offline hoàn toàn |
| Background sync | WorkManager | Đẩy dữ liệu lên cloud khi có mạng, không chặn UI |
| Gọi API | Retrofit + OkHttp | Chuẩn, có interceptor để retry/cache |

**Quan trọng cho cost control ở phía client:** trước khi gọi LLM, client tự lọc — input rỗng, quá ngắn (<3 từ), hoặc trùng lặp với entry gần nhất thì không gọi API, tự lưu local với nhãn "chưa phân loại" để review thủ công sau. Giảm đáng kể số lượng call vô ích.

#### Lớp trừu tượng nhà cung cấp LLM (`data/llm/`)

Dưới `LoopClassifierRepository` có thêm một seam nữa: `LlmClient`. Repository lo nghiệp vụ (prompt gì, parse ra sao), `LlmClient` lo vận chuyển — nên đổi nhà cung cấp không đụng tới domain lẫn UI.

```
LoopClassifierRepository  (domain — nghiệp vụ)
   └── LlmClient          (data — vận chuyển, trung lập)
         ├── AnthropicLlmClient     → /v1/messages
         └── OpenAiCompatLlmClient  → /v1/chat/completions
               ├── LM Studio / Ollama / vLLM  (chạy local, dev)
               ├── Cloudflare Workers AI      (endpoint OpenAI-compatible)
               └── OpenRouter                 (cùng giao thức, khác chính sách)
```

**OpenRouter là một `LlmProvider` riêng, không phải một base URL khác của `OPENAI_COMPAT`.** Nó nói đúng giao thức `chat/completions` nên dùng chung client, nhưng khác ở *chính sách*, và cả hai khác biệt đều hỏng theo kiểu im lặng:

- `isConfigured` miễn API key cho `OPENAI_COMPAT` vì server local không xác thực. Gộp OpenRouter vào đó thì một cấu hình thiếu key vẫn được coi là hợp lệ và mọi lần ghi nhận đều ăn 401. Quy tắc "có cần key không" giờ là thuộc tính `LlmProvider.requiresApiKey`, để lần thêm provider sau phải trả lời câu hỏi đó ngay tại chỗ khai báo.
- **Structured output ở OpenRouter được hỗ trợ theo từng endpoint chứ không theo model.** Cùng một model id có thể được phục vụ bởi nhiều nhà cung cấp; route trúng nhà không hiểu `json_schema` thì OpenRouter tự hạ xuống `json_object`. Response vẫn HTTP 200 và vẫn là JSON hợp lệ, chỉ là các field không theo schema — lỗi nổ ở tận `parseClassificationResponse` mà không nói được vì sao. Phải gửi `provider.require_parameters = true`, và trường này lại rơi đúng vào bẫy `@EncodeDefault` đã ghi trong `OpenAiDtos.kt`, nên có test khoá hình dạng JSON gửi đi chứ không chỉ khoá kiểu Kotlin.

Ba quyết định đáng ghi lại:

1. **Request mang `LlmTask` (CLASSIFY/SUMMARIZE), không mang tên model.** Model tiering là chuyện riêng của từng nhà cung cấp — Anthropic map Haiku/Sonnet, LM Studio có thể chỉ nạp một model. Nhờ vậy nguyên tắc tiering ở mục 3.3 áp dụng được cho cả nhà cung cấp local.
2. **Base URL và auth header là tham số của lệnh gọi** (`@Url` + `@HeaderMap`), không phải cấu hình lúc dựng Retrofit — người dùng đổi nhà cung cấp trong Settings mà không cần build lại. Đây cũng là thứ hiện thực hoá "mỗi người tự nhập key riêng" ở Giai đoạn 2.
3. **`classifiedByModel` lấy từ response**, không phải hằng số biên dịch — cột này phục vụ theo dõi chi phí nên phải trung thực khi provider đổi.

**Phân loại chạy nền (WorkManager).** Ghi nhận lưu ngay với `classification = null` rồi enqueue `ClassifyWorker`; kết quả về bằng notification. Cần thiết vì độ trễ nhà cung cấp không kiểm soát được (đo thực tế: một reasoning model 27B chạy local mất 4 phút 44 giây cho một lần phân loại) và vì mất mạng là chuyện bình thường — trước đây lỗi mạng khiến entry mắc kẹt vĩnh viễn ở trạng thái chưa phân loại.

**Cái giá của việc chạy nền: thất bại cũng im lặng.** Hai lưới chắn cho việc đó. Thứ nhất, lỗi vĩnh viễn được tách khỏi lỗi tạm thời và worker `failure()` thay vì `retry()` — chưa nhập key thì thử lại bao nhiêu lần cũng vậy, chỉ tốn pin. Thứ hai, màn hình chính hiện băng cảnh báo khi `LlmConfig.isConfigured == false`: đây đúng là trạng thái của lần chạy đầu tiên, và nếu không nói ra thì người dùng chỉ thấy ghi nhận của mình biến mất vào hư không. Sửa Cài đặt xong, nút "Phân loại lại tất cả" kéo lại toàn bộ hàng chờ thay vì bắt chạm từng entry.

**Danh sách lỗi vĩnh viễn nằm ở đúng một chỗ (`LlmException.isTerminal`), với `when` không có `else`.** Trước đây `ClassifyWorker` và `ReviewWorker` mỗi bên chép tay danh sách đó, và mọi lỗi HTTP đều bị gói thành `Transport` — tức retry được. Nghĩa là một API key sai hoặc một tài khoản hết credit (HTTP 402) sinh ra vòng thử lại vô hạn mà người dùng không hề thấy: entry vẫn nằm im ở hàng chờ, không thông báo, chỉ có pin hao dần. Giờ 401/403 → `Unauthorized`, 402 → `OutOfCredit`, cả hai là vĩnh viễn; 429 và 5xx vẫn retry vì chúng tự hết. `EmptyContent` cố ý ở lại nhóm retry được: reasoning model có thể đốt hết ngân sách token vào chain-of-thought lần này nhưng trả lời bình thường ở lần sau.

**Review theo nhịp cũng chạy bằng WorkManager.** `ReviewWorker` gộp toàn bộ
entry trong cửa sổ của một cadence thành đúng **một** lệnh gọi SUMMARIZE — hiện
thực trực tiếp của mục 3.3.3 dưới đây. Lịch định kỳ đặt lại ở mỗi lần khởi động
app với policy `KEEP` (WorkManager mất lịch khi người dùng xoá dữ liệu app,
nhưng lịch đang chạy thì không bị reset). Người dùng vẫn bấm chạy ngay được;
lệnh thủ công dùng `REPLACE` vì ý định mới nhất mới là ý định hiện tại.

**Bẫy khi dev với server local trên emulator:** `10.0.2.2` là alias tới loopback của máy host, nhưng NAT user-mode của emulator ngắt kết nối khi server im lặng quá lâu (đo được: đứt sau 32 giây trong lúc model suy luận). Với model chậm, dựng `adb reverse tcp:1234 tcp:1234` rồi trỏ base URL vào `http://127.0.0.1:1234/v1/` để bỏ qua NAT.

### 3.2 Backend (Cloudflare Worker, TypeScript)

Chỉ cần 2-3 endpoint, viết thẳng bằng TypeScript trên Worker — không cần framework nặng, có thể dùng Hono (router nhẹ, chuẩn phổ biến cho Workers) nếu muốn cấu trúc route rõ ràng hơn:

**Trạng thái hiện tại (`worker/`, chưa deploy):** hai endpoint đã có, `/sync` thì chưa — ghép nó vào bây giờ là dựng hạ tầng đồng bộ trước khi có ai cần đồng bộ.

- `POST /v1/classify` và `POST /v1/summarize` — **đã có.** Thân yêu cầu và phản hồi phản chiếu `LlmRequest` / `LlmResponse` của client field-cho-field, tức là worker nhận một `LlmTask` chứ không nhận tên model, đúng quyết định 1 ở mục 3.1. Worker *là* một nhà cung cấp theo nghĩa đó, nên phía Android chỉ cần thêm một `LlmClient` mỏng chứ không phải một đường đi thứ hai xuyên qua domain. Đổi lại, worker **không biết gì** về framework loop: prompt, schema và cách parse đều ở client, nên đổi framework không cần deploy lại và một worker mới không thể làm sai lệch phân loại của một bản app cũ.
- `POST /sync` — **chưa có.** Chỉ cần nếu bật multi-device.
- Tổng hợp theo tuần đi qua `/v1/summarize` chứ không phải một endpoint riêng: chọn model theo `LlmTask` là đủ để tách hai tầng giá, còn cửa sổ thời gian nào thì client mới biết (`ReviewCadence`).

**Status code là hợp đồng với `isTerminal`, không phải trang trí.** Client map status sang `LlmException`, và `isTerminal` quyết định `Result.failure()` hay `Result.retry()` — nên chọn sai status ở worker không tạo ra một lỗi nhìn thấy được, nó tạo ra một entry nằm im ở hàng chờ mãi mãi. Hai hệ quả có test khoá lại: hết hạn mức trả **429 chứ tuyệt đối không phải 402** (hạn mức reset lúc nửa đêm, 402 sẽ khiến client bỏ cuộc vĩnh viễn), và **401/402 của upstream không truyền thẳng xuống** mà thành 503 — tài khoản OpenRouter của ta hết tiền là sự cố vận hành sửa trong mười phút, không phải lý do để người dùng mất phân loại vĩnh viễn.

**Vì sao TypeScript ở đây hợp lý:** đây là proxy mỏng — nhận request, gọi Claude API, format lại JSON trả về. Không có logic tính toán nặng, không cần hiệu năng CPU cao. TypeScript là ngôn ngữ native của Workers runtime — không qua bước biên dịch WASM như Rust/Go, nên vòng lặp phát triển (code → deploy → test) nhanh hơn, và không phải lo về giới hạn binding của workers-rs hay TinyGo.

**Auth đơn giản cho open-source:** mỗi install tự sinh một device id ở lần chạy đầu, gửi qua `X-Device-Id`; KV giữ `device-id → số lượt trong ngày`. Không cần OAuth cho v1 — bắt đăng ký sẽ dựng lại đúng cái cửa mà proxy sinh ra để dỡ bỏ (Đ1, `product.md`).

Nhưng phải nói thẳng giới hạn, vì đọc nhầm nó là "đã chống abuse xong" thì rất tốn: **device id do client tự sinh và tự gửi nên giả mạo được bằng một dòng curl.** Hạn mức theo thiết bị là *ma sát*, chỉ chặn một bản app hỏng gọi vòng lặp vô tận. Thứ thật sự bảo vệ ví là **trần chi tiêu ngày cho toàn hệ thống**, cộng dồn từ chi phí THẬT OpenRouter báo về (`usage.cost`) chứ không phải ước lượng từ bảng giá. Hệ quả: đổi sang một upstream không báo giá sẽ làm trần đó ngừng hoạt động trong im lặng — cùng nguyên tắc với sổ `llm_calls` phía client, `costUsd` null nghĩa là "không đo được", không phải "miễn phí". Bộ đếm KV cũng không nguyên tử (KV không có increment), nên hạn mức thực tế hơi rộng hơn con số cấu hình; đổi sang Durable Object là cái giá không đáng cho một hàng rào vốn đã giả mạo được.

### 3.3 Chiến lược tối ưu chi phí LLM (phần quan trọng nhất)

1. **Model tiering** — Việc phân loại loop (loại nào, cấp nào) là tác vụ đơn giản, dùng **Haiku**. Chỉ khi cần tóm tắt sâu, phát hiện pattern qua nhiều tuần mới escalate lên **Sonnet**. Chênh lệch giá giữa hai model đủ lớn để việc này quan trọng khi scale.
2. **Prompt caching** — Anthropic API hỗ trợ cache phần system prompt (định nghĩa framework loop, format JSON output) — phần này lặp lại y hệt mỗi lần gọi, cache giúp giảm chi phí input token đáng kể trên các lần gọi sau.
3. **Batch theo thời gian, không real-time cho mọi thứ** — Phân loại loop có thể real-time (cần phản hồi ngay để UX tốt), nhưng tóm tắt/pattern-detect nên gom theo batch (1 lần/ngày hoặc 1 lần/tuần) thay vì chạy ngay mỗi khi có entry mới.
4. **Giới hạn cứng theo user** — Mỗi device-id có quota (ví dụ 50 lần gọi/ngày) set ở API Gateway, tránh trường hợp 1 user (hoặc bug ở client) làm chi phí tăng đột biến.

#### Đo, chứ không chỉ suy luận

Bốn điểm trên là *ý định*. Cho tới trước bảng `llm_calls` thì không có ý định nào trong số đó từng được kiểm chứng: `TokenUsage` được cả hai client dựng lên đầy đủ rồi bị vứt đi ngay ở repository, không nơi nào đọc `.usage`.

Giờ mỗi lượt gọi thành công ghi một dòng vào `llm_calls` (`shared/schema/llm-call.json`): task, provider, model thật đã trả lời, token vào/ra, token reasoning, token đọc từ cache, chi phí USD, độ trễ đo phía client.

Ba quyết định của bảng này:

- **Bảng riêng, không phải cột trên `loop_entries`.** Một entry có thể được phân loại lại nhiều lần và mỗi lần tốn tiền riêng — cột trên entry chỉ giữ được lần cuối. Migration cũng nhờ đó chỉ là thêm bảng, không backfill, không đụng dữ liệu đang có. Và `loop-entry.json` là hợp đồng dùng chung với worker/D1 sau này, không nên nhét cột kế toán vào.
- **Ghi ở `LlmClientRouter`, không ở repository.** Router là điểm duy nhất *mọi* lệnh gọi đi qua; đặt ở repository thì lần thêm tác vụ mới sẽ quên, và nút "Kiểm tra kết nối" trong Cài đặt — cũng tốn tiền thật — sẽ không bao giờ được tính.
- **`costUsd` để `null` chứ không phải `0.0`** khi nhà cung cấp không báo giá (server local, Anthropic). "Chưa đo được" và "miễn phí" là hai sự thật khác nhau; gộp lại thì tổng chi tiêu trong Cài đặt trông như đã đo được trong khi chưa.

Sổ này là **cận dưới**, không phải hoá đơn: một response bị cắt hay bị từ chối vẫn có thể bị tính tiền, nhưng lúc đó `validated()` đã biến nó thành `Result.failure` nên không còn `LlmResponse` để ghi. Con số quyết toán đọc ở dashboard nhà cung cấp — với OpenRouter thì Cài đặt có nút gọi `GET /api/v1/key` để đối chiếu ngay.

`cachedInputTokens` là cột đáng nhìn nhất trong ba cột token: nguyên tắc "system prompt giữ nguyên byte-for-byte" ở mục dưới tới giờ chỉ được tuân theo bằng niềm tin, đây là chỗ đầu tiên nhìn thấy nó có ăn cache thật hay không.

#### Con số đo được (tháng 8/2026, OpenRouter)

Đo thật trên 480 lệnh gọi ở bake-off run 3: `google/gemini-2.5-flash-lite` dùng trung bình **690 token vào + 103 token ra**, thành **$0.00011 một entry** — tức $10 credit đủ cho khoảng **90.000 lần phân loại**. Con số $0.00018 ghi ở đây trước kia là ước tính từ bảng giá với 200 token ra; thực tế response ngắn hơn thế một nửa, và prompt caching ăn thêm vào phần input. Đã xác nhận qua ba lượt chạy độc lập. Một bản review tuần (≈3.000 vào / 800 ra trên `deepseek/deepseek-chat-v3.1`) khoảng $0.0015, chưa đo.

Cảnh báo đi kèm, vì nó suýt dẫn tới kết luận sai: **con số này chỉ đúng cho model không reasoning.** Cùng bộ fixture, `openai/gpt-5-nano` sinh trung bình 2.296 token ra, trong đó **2.167 là chain-of-thought bị vứt đi** — đắt gấp 9 lần và chậm gấp 20 lần mà độ chính xác lại thấp hơn. Chi phí một entry là thuộc tính của *model đang chọn*, không phải của tác vụ.

Kết luận thực tế cho quy mô cá nhân: **chi phí không phải ràng buộc.** Bốn cơ chế ở trên vẫn đúng khi scale lên nhiều người dùng, nhưng với một người dùng thì thứ khan hiếm là *dữ liệu có nhãn đúng* để biết model nào đọc đúng framework — chứ không phải credit. Đó là lý do có `ModelBakeOffTest`: nó replay một bộ transcript đã gắn nhãn tay qua nhiều model và in ra bảng độ chính xác / chi phí / độ trễ, chạy trên `src/test` và tự bỏ qua khi không có `OPENROUTER_API_KEY` để CI không tốn xu nào. Cột đáng nhìn nhất của bảng đó không phải độ chính xác mà là **ba cột lỗi** — tách theo việc phải làm: *lỗi ta* (sửa code), *model hỏng* (bỏ model), *NCC bận* (chạy lại). Gộp chúng lại là cách hai lượt chạy đầu tiên đọc nhầm một đợt rate-limit thành model tệ đi.

**Kết quả các lượt chạy nằm ở [`docs/bakeoff/README.md`](bakeoff/README.md)**, không phải ở `build/` — một nhật ký tiến triển mà `./gradlew clean` xoá được thì không phải nhật ký. Harness ghi thẳng vào `docs/bakeoff/`: `runs/*.md` là bảng số máy sinh, `calls.jsonl` là một dòng một lệnh gọi (kể cả lệnh gọi hỏng) để phân tích sau, còn `README.md` là phần diễn giải viết tay.

Mỗi lượt chạy mang bốn dấu — `gitSha`, `promptHash`, `fixturesHash`, `loopScale` — vì nếu không thì khi lượt sau khá hơn lượt trước, không cách nào biết là nhờ đổi model, nhờ sửa prompt hay nhờ sửa lại nhãn. Chúng tách riêng vì làm mất tính so sánh theo những kiểu khác nhau: prompt đổi là đổi *câu hỏi*, nhãn đổi là đổi *đáp án*, còn `loopScale` đổi là đổi *độ khó* — run 5b đo được `gpt-5-nano` mất 8 điểm loopType chỉ vì danh sách loop dài từ 2 lên 30, nên độ chính xác là con số của model *ở một độ dài ngữ cảnh* chứ không phải của riêng model.

Từ run 5, bảng còn chấm **kết cục sau khi app xử lý xong**, không chỉ response thô: cùng một response được cho chạy qua `resolveLoopReference` rồi tra nhãn chuẩn hoá, đúng như `ClassifyWorker` làm. Điều này đổi hẳn một kết luận tưởng đã chắc — ở quy mô 2 loop lớp phòng vệ chỉ cứu, còn ở quy mô 30 nó cứu 8 ca và **tự tạo thêm 2 ca gắn nhầm**, vì bước tra nhãn tự nó cũng là một cơ chế khớp. Xem mục run 5 của nhật ký trước khi làm nó "thông minh" hơn.

Lượt chạy đầu tiên (run 1, `684215c`) đã trả về đúng loại giá trị mong đợi: nó tìm ra một bug thật trong `classifyResponseJsonSchema()` (strict mode của OpenAI đòi **mọi** property nằm trong `required`, ta chỉ liệt kê 6/8 — hỏng 20/20 trên cả hai model OpenAI), xác nhận `require_parameters` chặn được kịch bản hỏng-im-lặng thật, và cho thấy `classifyMaxTokens = 1024` quá thấp cho model reasoning. Cũng ghi lại được một dự đoán sai: rủi ro cảnh báo trước khi chạy là kiểu union `["string","null"]` bị Gemini từ chối — thực tế Gemini nhận bình thường, thứ hỏng nằm ở chỗ hoàn toàn khác.

### 3.4 Data layer (Cloudflare)

- **D1 (SQLite tại edge), pay-per-request** — dùng cho sync data cần truy vấn có cấu trúc (timeline theo user, filter theo ngày/loại loop). Vì D1 là SQLite thật, schema thiết kế gần giống hệt Room DB ở client — giảm mismatch giữa local schema và remote schema, dễ maintain hơn so với NoSQL kiểu DynamoDB.
- **KV (key-value tại edge)** — dùng cho dữ liệu đơn giản, đọc nhiều/ghi ít: device-id → quota, cache system prompt, rate-limit counter. KV có độ trễ đọc cực thấp nhờ phân tán toàn cầu, phù hợp việc check quota trước mỗi lần gọi Claude.
- **Không cần Postgres/RDS riêng** — access pattern chỉ là "lấy timeline theo user", D1 xử lý tốt ở quy mô này mà không tốn chi phí cố định của một instance chạy 24/7.
- **R2 cho voice backup (optional, tắt mặc định)** — nếu user muốn giữ file âm thanh gốc, lưu R2 với lifecycle rule tự xoá sau 30 ngày. R2 không tính phí egress (khác S3), phù hợp nếu sau này cần cho client tải lại file gốc.

---

## 4. Ước tính chi phí thực tế

| Quy mô | Chi phí ước tính/tháng | Ghi chú |
|---|---|---|
| Chỉ mình bạn dùng | gần 0 — vài nghìn đồng | Đo thật qua OpenRouter: ~$0.00011/entry, tức vài trăm entry một tháng chưa tới $0.05. Workers free tier đủ dùng |
| ~100 người dùng active | Vài trăm nghìn đến 1-2 triệu đồng | D1/KV vẫn rẻ ở tier thấp, phần lớn chi phí là LLM |
| ~10,000 người dùng | Cần đánh giá lại — đây là lúc cân nhắc thu phí hoặc giới hạn free tier | Ở quy mô này, chi phí LLM sẽ là phần chi phối, không phải hạ tầng |

Điểm mạnh của kiến trúc serverless này: chi phí hạ tầng (Worker, D1, KV) gần như luôn nhỏ hơn nhiều so với chi phí LLM — nên việc "scale-ready" ở đây chủ yếu nằm ở việc kiểm soát LLM call, không phải lo hạ tầng sập.

---

## 5. Lộ trình triển khai theo giai đoạn (tránh over-engineer ngay từ đầu)

**Giai đoạn 1 — Chỉ mình bạn dùng:**
Client gọi thẳng Claude API bằng key riêng của bạn (lưu local, không commit vào git, dùng `local.properties` + `.gitignore`). Chưa cần backend. Chưa cần sync. Mục tiêu: chứng minh framework loop hoạt động tốt trong thực tế trước khi đầu tư hạ tầng.

**Giai đoạn 2 — Chuẩn bị open-source:**
Thêm Cloudflare Worker proxy để không ai phải tự có API key Anthropic mới dùng được app — hoặc, đơn giản hơn, để mỗi người tự nhập key riêng của họ trong Settings (giữ chi phí = 0 cho bạn, đơn giản hơn nhiều so với build backend). **Đây là lựa chọn hợp lý nhất cho open-source cá nhân** — tránh việc bạn phải gánh chi phí LLM cho người dùng khác.

**Giai đoạn 3 — Nếu có nhiều người dùng thật sự muốn dùng chung backend của bạn:**
Lúc đó mới bật quota system + rate limiting như mô tả ở mục 3.2-3.3.

---

## 7. Cấu trúc repo (monorepo)

Lý do chọn monorepo thay vì tách riêng: solo maintainer, mỗi lần đổi format response `/classify` cần sửa cả worker lẫn client cùng lúc — 1 PR duy nhất dễ review và deploy đồng bộ hơn tách 2 repo.

```
loop-assistant/
├── android/                          # Kotlin + Compose client
│   ├── app/src/main/java/.../
│   │   ├── ui/                       # Compose screens (dashboard, settings)
│   │   ├── service/                  # BubbleService (foreground), overlay bubble
│   │   ├── domain/                   # Logic thuần Kotlin, KHÔNG phụ thuộc Android
│   │   │   └── loop/                 # LoopType, InterventionLevel, classify rules
│   │   ├── data/
│   │   │   ├── local/                # Room: entities, DAO
│   │   │   ├── remote/               # Retrofit client gọi worker
│   │   │   └── repository/           # LoopClassifierRepository (interface + impl)
│   │   └── di/                       # Hilt modules
│   └── build.gradle.kts
│
├── worker/                           # Cloudflare Worker, TypeScript
│   ├── src/
│   │   ├── routes/
│   │   │   ├── classify.ts
│   │   │   ├── sync.ts
│   │   │   └── weekly-summary.ts
│   │   ├── lib/
│   │   │   ├── claude.ts             # Wrapper gọi Anthropic API + prompt caching
│   │   │   ├── quota.ts              # Rate limit qua KV
│   │   │   └── prompts.ts            # System prompt định nghĩa framework loop
│   │   ├── db/
│   │   │   ├── schema.sql            # D1 schema
│   │   │   └── migrations/
│   │   └── index.ts                  # Hono app entrypoint
│   ├── wrangler.toml
│   └── package.json
│
├── shared/schema/                    # Nguồn sự thật cho hợp đồng dữ liệu
│   ├── loop-entry.json               # JSON Schema — định nghĩa 1 lần
│   └── classify-response.json
│
├── docs/
│   ├── architecture.md               # chính tài liệu này
│   ├── loop-framework.md             # manifesto / triết lý loop
│   ├── analytics.md                  # phân tích được gì từ dữ liệu loop
│   └── bakeoff/                      # nhật ký so model qua thời gian
│       ├── README.md                 #   diễn giải, viết tay
│       ├── runs/*.md                 #   bảng số, harness tự sinh
│       └── calls.jsonl               #   một dòng một lệnh gọi, append
│
├── .github/workflows/
│   ├── android-ci.yml                # build + test APK mỗi PR
│   └── worker-deploy.yml             # wrangler deploy khi merge main
│
└── README.md
```

**`shared/schema/` là điểm mấu chốt:** định nghĩa `LoopEntry` và response format của `/classify` bằng JSON Schema một lần duy nhất, rồi codegen ra hai phía — Kotlin data class cho client (qua `kotlinx.serialization`), Zod schema cho worker. Cách này khiến build lỗi ngay nếu ai đổi field mà quên cập nhật bên kia, thay vì lỗi runtime khó debug — đồng thời giải quyết đúng vấn đề D1 schema và Room schema lệch nhau.

**`domain/` trong Android tách riêng khỏi Android framework:** chứa logic phân loại loop, quy tắc 3 cấp Execution/Structure/Existence, ở dạng Kotlin thuần không import `android.*`. Unit test nhanh không cần emulator, và tái sử dụng được nếu sau này port sang nền tảng khác.

---

## 8. Khuyến nghị cụ thể

Với mục tiêu vừa nêu (scale-ready + cost-optimized) nhưng đang ở giai đoạn cá nhân, khuyến nghị: **bắt đầu Giai đoạn 1 ngay**, thiết kế Room DB schema và luồng gọi LLM sao cho dễ tách ra thành Worker sau này (ví dụ: đặt toàn bộ logic gọi Claude vào một `LoopClassifierRepository` interface — sau này chỉ cần đổi implementation từ "gọi trực tiếp Anthropic API" sang "gọi Worker của mình" mà không phải sửa UI).
