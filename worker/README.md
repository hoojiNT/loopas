# Loop Assistant Worker

Proxy LLM chạy trên Cloudflare Workers. Đây là nhánh "proxy mặc định" của quyết
định **Đ1** trong [`docs/product.md`](../docs/product.md): người mới cài app
không phải nhập API key nào, còn ai muốn tự cắm key hoặc chạy model local thì
vẫn dùng đường `LlmProvider` cũ.

Chưa deploy. Chưa có client Android nào gọi vào đây — xem [Còn thiếu](#còn-thiếu).

## Chạy

```bash
npm install
npm run typecheck
npm test          # 31 test, không chạm mạng
npm run dev       # wrangler dev
```

Trước khi deploy lần đầu:

```bash
wrangler kv namespace create QUOTA   # rồi thay id vào wrangler.jsonc
wrangler secret put OPENROUTER_API_KEY
npm run deploy
```

`OPENROUTER_API_KEY` **không** nằm trong `wrangler.jsonc`: file đó được commit và
`vars` hiện ra trong dashboard. Một key nằm trong repo là một key đã lộ — đúng
nguyên tắc số 4 ở `architecture.md` §1, vốn là lý do proxy này tồn tại.

## API

| Đường dẫn | Task |
|---|---|
| `POST /v1/classify` | `CLASSIFY` |
| `POST /v1/summarize` | `SUMMARIZE` |
| `GET /health` | — |

Header bắt buộc: `X-Device-Id` (một UUID do client sinh ở lần chạy đầu).

Thân yêu cầu và phản hồi phản chiếu `LlmRequest` / `LlmResponse` của client
field-cho-field. Đó không phải trùng hợp: client gửi một **`LlmTask`, không bao
giờ gửi tên model**, vì "model tiering là chuyện riêng của từng nhà cung cấp".
Worker này *là* một nhà cung cấp theo đúng nghĩa đó, nên phía Android chỉ cần
thêm một `LlmClient` mỏng chứ không phải một đường đi thứ hai xuyên qua domain.

```jsonc
// POST /v1/classify
{
  "task": "CLASSIFY",
  "systemPrompt": "...",   // giữ nguyên byte-for-byte, worker không đụng vào
  "userMessage": "...",
  "jsonSchema": { },       // tuỳ chọn
  "schemaName": "classify",
  "maxTokens": 512
}
```

## Ba quyết định đáng đọc trước khi sửa

### 1. Status code là hợp đồng với `isTerminal`, không phải trang trí

`src/errors.ts` là file nguy hiểm nhất ở đây. Client map status sang
`LlmException`, rồi `isTerminal` quyết định `Result.failure()` hay
`Result.retry()`. Chọn sai status không tạo ra lỗi nhìn thấy được — nó tạo ra
một entry nằm im ở hàng chờ mãi mãi mà người dùng không được báo.

Hệ quả cụ thể, có test khoá lại: **hết hạn mức trả 429, tuyệt đối không phải
402.** Nghĩa đen của 402 nghe đúng hơn, nhưng client đọc 402 là vĩnh viễn và sẽ
bỏ cuộc kể cả sau khi hạn mức reset lúc nửa đêm.

Cùng lý do, **401/402 của upstream không được truyền thẳng xuống**. Tài khoản
OpenRouter của *ta* hết tiền là sự cố vận hành ta sửa trong mười phút; truyền
thẳng xuống thì người dùng mất phân loại vĩnh viễn. Trả 503 và để lỗi thật nằm
trong log.

### 2. Hạn mức thiết bị là ma sát, trần chi tiêu mới là phòng thủ

Device id do client tự sinh và tự gửi, nên **giả mạo được bằng một dòng curl**.
Hạn mức theo thiết bị chỉ chặn một bản app hỏng gọi vòng lặp vô tận. Thứ thật sự
bảo vệ ví là trần chi tiêu ngày cho toàn hệ thống, cộng dồn từ chi phí **thật**
OpenRouter báo về.

Không dùng tài khoản là lựa chọn có chủ đích: onboarding zero-config là toàn bộ
lý do proxy tồn tại, bắt đăng ký sẽ dựng lại đúng cái cửa nó sinh ra để dỡ.

Hai giới hạn đã biết:

- Bộ đếm KV **không nguyên tử** (KV không có increment), nên hai request song
  song có thể ghi đè nhau. Hậu quả là hạn mức hơi rộng hơn cấu hình, không phải
  mất tiền không kiểm soát. Muốn chính xác thì phải đổi sang Durable Object —
  cái giá đó không đáng cho một hàng rào vốn đã giả mạo được.
- `costUsd` null thì **không cộng gì**, chứ không quy về 0 ("không đo được" khác
  "miễn phí"). Nên đổi sang một upstream không báo giá sẽ làm trần chi tiêu
  ngừng hoạt động **trong im lặng**, và lúc đó hàng rào duy nhất còn lại là hạn
  mức thiết bị.

### 3. Worker không biết gì về framework loop

Prompt, JSON schema và cách parse đều ở client. Worker chỉ vận chuyển. Nhờ vậy
đổi framework không cần deploy lại, và một worker mới không thể làm sai lệch
phân loại của một bản app cũ.

Không có D1, không có `/sync`. `architecture.md` §3.2 mô tả chúng cho giai đoạn
sau; ghép vào bây giờ là dựng hạ tầng đồng bộ trước khi có ai cần đồng bộ.

## Model mặc định

| Task | Model | Cơ sở |
|---|---|---|
| CLASSIFY | `google/gemini-2.5-flash-lite` | **Đã đo** — $0.00011/lần (bake-off, 8/2026) |
| SUMMARIZE | `google/gemini-2.5-flash` | **Chưa đo** — suy từ mục 3.3, không phải từ dữ liệu |

Con số $0.00011 là thuộc tính của *model*, không phải của tác vụ: một reasoning
model trên cùng bộ fixture đắt gấp 9 lần, chậm hơn và kém chính xác hơn. Đừng
"nâng cấp" mặc định này mà không chạy lại bake-off.

## Còn thiếu

Đây mới là nửa server của Đ1. Để onboarding zero-config chạy được còn cần:

1. **`LlmProvider.LOOP_PROXY` phía client** — tách riêng vì nó khác về *chính
   sách* (không có key người dùng, có hạn mức), cùng lý do `OPENROUTER` tách khỏi
   `OPENAI_COMPAT`.
2. **Device id sinh và lưu ở client** (DataStore), gửi qua `X-Device-Id`.
3. **Onboarding (P2)** — bước "dùng mặc định hay tự cắm key?" chỉ tồn tại khi cả
   hai đường đều chạy.
4. **Deploy thật** rồi đo lại chi phí qua proxy: bake-off đo đường gọi thẳng, còn
   đây thêm một chặng mạng.
