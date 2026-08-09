import { validateProxyRequest, type ProxyRequest } from './contract';
import { Status, errorResponse, mapUpstreamStatus } from './errors';
import { callUpstream, type UpstreamEnv } from './upstream';
import {
  checkGlobalBudget,
  consumeDeviceQuota,
  parseDeviceId,
  recordSpend,
  type QuotaEnv,
} from './quota';

export type Env = UpstreamEnv & QuotaEnv;

/**
 * Proxy LLM cho Loop Assistant.
 *
 * Đây là nhánh "proxy mặc định" của quyết định Đ1 (`docs/product.md`): người mới
 * cài app không phải nhập API key nào, còn ai muốn tự cắm key hay chạy model
 * local thì vẫn dùng đường `LlmProvider` cũ. Worker cố tình **không** biết gì về
 * framework loop — prompt, schema và cách parse đều ở client, nên đổi framework
 * không cần deploy lại và một bản app cũ không bị một worker mới làm sai lệch
 * phân loại.
 *
 * Không có D1, không có `/sync`. `architecture.md` §3.2 mô tả chúng cho giai
 * đoạn sau; ghép vào đây bây giờ là dựng hạ tầng đồng bộ trước khi có ai cần
 * đồng bộ.
 */
const ROUTES: Record<string, true> = {
  '/v1/classify': true,
  '/v1/summarize': true,
};

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === '/health') {
      return new Response(JSON.stringify({ ok: true }), {
        headers: { 'content-type': 'application/json; charset=utf-8' },
      });
    }

    if (!ROUTES[url.pathname]) return errorResponse(404, 'Không có đường dẫn này.');
    if (request.method !== 'POST') return errorResponse(405, 'Chỉ nhận POST.');

    if (!env.OPENROUTER_API_KEY) {
      // Sai cấu hình của ta, không phải của client — nên là ca tạm thời với họ.
      console.error('OPENROUTER_API_KEY chưa được đặt');
      return errorResponse(Status.UPSTREAM_UNAVAILABLE, 'Máy chủ chưa sẵn sàng.');
    }

    const deviceId = parseDeviceId(request.headers.get('x-device-id'));
    if (deviceId === null) {
      return errorResponse(Status.UNAUTHENTICATED, 'Thiếu hoặc sai header X-Device-Id.');
    }

    const body = await request.json().catch(() => null);
    const invalid = validateProxyRequest(body);
    if (invalid !== null) return errorResponse(Status.BAD_REQUEST, invalid);
    const proxyRequest = body as ProxyRequest;

    // Đường dẫn phải khớp với task: nhận `/v1/classify` mà thân yêu cầu nói
    // SUMMARIZE thì không rõ cái nào mới là ý định, và đoán sai ở đây nghĩa là
    // chọn sai model — tức chọn sai giá.
    const expectedTask = url.pathname === '/v1/classify' ? 'CLASSIFY' : 'SUMMARIZE';
    if (proxyRequest.task !== expectedTask) {
      return errorResponse(Status.BAD_REQUEST, `Đường dẫn này chỉ nhận task ${expectedTask}.`);
    }

    const now = new Date();

    const budget = await checkGlobalBudget(env, now);
    if (!budget.allowed) {
      return errorResponse(Status.QUOTA_EXCEEDED, budget.message!, budget.retryAfterSeconds);
    }

    const quota = await consumeDeviceQuota(env, deviceId, now);
    if (!quota.allowed) {
      return errorResponse(Status.QUOTA_EXCEEDED, quota.message!, quota.retryAfterSeconds);
    }

    const result = await callUpstream(proxyRequest, env);

    if (!result.ok) {
      // Log nguyên trạng status thật của upstream: đây là chỗ duy nhất phân biệt
      // được "tài khoản ta hết tiền" với "model đang sập", và cả hai đều ra 503
      // ở phía client theo đúng chủ ý (xem errors.ts).
      console.error(`upstream ${result.status}: ${result.detail}`);
      return errorResponse(mapUpstreamStatus(result.status), 'Nhà cung cấp LLM đang lỗi. Thử lại sau.');
    }

    await recordSpend(env, result.response.usage?.costUsd, now);

    return new Response(JSON.stringify(result.response), {
      headers: { 'content-type': 'application/json; charset=utf-8' },
    });
  },
};
