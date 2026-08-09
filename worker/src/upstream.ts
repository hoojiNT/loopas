import type { FinishReason, LlmTask, ProxyRequest, ProxyResponse } from './contract';

/**
 * Gọi OpenRouter và dịch response về hợp đồng của ta.
 *
 * Vì sao OpenRouter chứ không phải thẳng Anthropic: đó là nhà cung cấp duy nhất
 * trong repo này **báo chi phí thật** của từng lệnh gọi (`usage.cost`), và trần
 * chi tiêu ở `quota.ts` đứng hoàn toàn trên con số đó. Đổi sang một upstream
 * không báo giá thì hàng rào ví tiền ngừng hoạt động trong im lặng.
 */

export interface UpstreamEnv {
  OPENROUTER_API_KEY: string;
  CLASSIFY_MODEL?: string;
  SUMMARIZE_MODEL?: string;
}

/**
 * Model tiering — mục 3.3 architecture.md, và là lý do hợp đồng nhận `task` chứ
 * không nhận tên model.
 *
 * CLASSIFY: `gemini-2.5-flash-lite` là con số đã đo, $0.00011 một lần phân loại
 * (bake-off, 8/2026). Con số đó là thuộc tính của *model*, không phải của tác vụ:
 * một reasoning model trên cùng bộ fixture đắt gấp 9 lần, chậm hơn và kém chính
 * xác hơn — nên đừng "nâng cấp" mặc định này mà không chạy lại bake-off.
 *
 * SUMMARIZE: **chưa đo.** Bake-off mới chỉ chấm đường phân loại. Đặt một model
 * mạnh hơn ở đây là suy luận từ mục 3.3 chứ không phải từ dữ liệu, và nó được ghi
 * ra như vậy để không ai trích lại nó như một con số đã đo.
 */
export const DEFAULT_CLASSIFY_MODEL = 'google/gemini-2.5-flash-lite';
export const DEFAULT_SUMMARIZE_MODEL = 'google/gemini-2.5-flash';

export function modelFor(task: LlmTask, env: UpstreamEnv): string {
  return task === 'CLASSIFY'
    ? (env.CLASSIFY_MODEL ?? DEFAULT_CLASSIFY_MODEL)
    : (env.SUMMARIZE_MODEL ?? DEFAULT_SUMMARIZE_MODEL);
}

const OPENROUTER_URL = 'https://openrouter.ai/api/v1/chat/completions';

export function buildUpstreamBody(request: ProxyRequest, model: string): Record<string, unknown> {
  const body: Record<string, unknown> = {
    model,
    messages: [
      { role: 'system', content: request.systemPrompt },
      { role: 'user', content: request.userMessage },
    ],
    // Cùng lý do đã ghi ở `LlmProvider.OPENROUTER` phía client: thiếu cờ này
    // OpenRouter có thể route sang một endpoint không hỗ trợ `json_schema` rồi
    // âm thầm hạ xuống `json_object` — response vẫn là JSON hợp lệ nhưng không
    // theo schema, và lỗi chỉ lộ ra ở bước parse.
    provider: { require_parameters: true },
    // Xin OpenRouter trả kèm chi phí thật. Không có nó thì `usage.cost` vắng mặt
    // và trần chi tiêu ngừng đếm mà không báo gì.
    usage: { include: true },
  };

  if (request.maxTokens !== undefined) body.max_tokens = request.maxTokens;

  if (request.jsonSchema) {
    body.response_format = {
      type: 'json_schema',
      json_schema: {
        name: request.schemaName ?? 'response',
        strict: true,
        schema: request.jsonSchema,
      },
    };
  }

  return body;
}

export function mapFinishReason(raw: string | null | undefined): FinishReason {
  switch (raw) {
    case 'stop':
      return 'STOP';
    case 'length':
      return 'LENGTH';
    case 'content_filter':
      return 'REFUSAL';
    default:
      return 'OTHER';
  }
}

export interface UpstreamSuccess {
  ok: true;
  response: ProxyResponse;
}

export interface UpstreamFailure {
  ok: false;
  status: number;
  detail: string;
}

export function mapUpstreamPayload(payload: unknown): ProxyResponse | null {
  if (typeof payload !== 'object' || payload === null) return null;
  const root = payload as Record<string, any>;
  const choice = Array.isArray(root.choices) ? root.choices[0] : undefined;
  if (!choice) return null;

  const usage = root.usage as Record<string, any> | undefined;
  return {
    text: typeof choice.message?.content === 'string' ? choice.message.content : '',
    // Đọc model từ response, không phải từ cái ta gửi đi: OpenRouter có thể route
    // sang một biến thể khác, và cột `classifiedByModel` phía client tồn tại để
    // theo dõi chi phí nên nó phải nói đúng model đã tính tiền.
    modelId: typeof root.model === 'string' ? root.model : 'unknown',
    finishReason: mapFinishReason(choice.finish_reason),
    usage: usage
      ? {
          inputTokens: Number(usage.prompt_tokens ?? 0),
          outputTokens: Number(usage.completion_tokens ?? 0),
          reasoningTokens: usage.completion_tokens_details?.reasoning_tokens ?? null,
          cachedInputTokens: usage.prompt_tokens_details?.cached_tokens ?? null,
          costUsd: typeof usage.cost === 'number' ? usage.cost : null,
        }
      : undefined,
  };
}

export async function callUpstream(
  request: ProxyRequest,
  env: UpstreamEnv,
  fetchImpl: typeof fetch = fetch,
): Promise<UpstreamSuccess | UpstreamFailure> {
  const model = modelFor(request.task, env);

  const upstream = await fetchImpl(OPENROUTER_URL, {
    method: 'POST',
    headers: {
      authorization: `Bearer ${env.OPENROUTER_API_KEY}`,
      'content-type': 'application/json',
    },
    body: JSON.stringify(buildUpstreamBody(request, model)),
  });

  if (!upstream.ok) {
    const detail = (await upstream.text().catch(() => '')).slice(0, 300);
    return { ok: false, status: upstream.status, detail };
  }

  const payload = await upstream.json().catch(() => null);
  const mapped = mapUpstreamPayload(payload);
  if (mapped === null) {
    // Upstream trả 200 nhưng hình dạng không đọc được. Với client đây phải là ca
    // tạm thời: đó thường là một model lỗi lúc đó, và lần sau OpenRouter có thể
    // route đi chỗ khác.
    return { ok: false, status: 502, detail: 'Upstream trả về hình dạng không đọc được.' };
  }

  return { ok: true, response: mapped };
}
