import { afterEach, describe, expect, it, vi } from 'vitest';
import worker, { type Env } from '../src/index';
import { dayKey } from '../src/quota';

const DEVICE = 'a1b2c3d4-0000-4000-8000-000000000000';

function fakeKv(initial: Record<string, string> = {}) {
  const store = new Map(Object.entries(initial));
  return {
    store,
    kv: {
      get: async (key: string) => store.get(key) ?? null,
      put: async (key: string, value: string) => void store.set(key, value),
    } as unknown as KVNamespace,
  };
}

function envWith(kv: KVNamespace, overrides: Partial<Env> = {}): Env {
  return { QUOTA: kv, OPENROUTER_API_KEY: 'test-key', ...overrides } as Env;
}

function classifyRequest(body: unknown = undefined, headers: Record<string, string> = {}): Request {
  return new Request('https://w.example/v1/classify', {
    method: 'POST',
    headers: { 'x-device-id': DEVICE, 'content-type': 'application/json', ...headers },
    body: JSON.stringify(
      body ?? { task: 'CLASSIFY', systemPrompt: 'sys', userMessage: 'hôm nay đọc sách 30 phút' },
    ),
  });
}

/** Response mẫu của OpenRouter, đủ các field mà mapUpstreamPayload đọc. */
function upstreamOk(cost: number | null = 0.00011) {
  return new Response(
    JSON.stringify({
      model: 'google/gemini-2.5-flash-lite',
      choices: [{ message: { content: '{"ok":true}' }, finish_reason: 'stop' }],
      usage: { prompt_tokens: 100, completion_tokens: 20, ...(cost === null ? {} : { cost }) },
    }),
    { status: 200, headers: { 'content-type': 'application/json' } },
  );
}

afterEach(() => vi.unstubAllGlobals());

describe('auth and shape', () => {
  it('rejects a missing device id as permanent', async () => {
    const { kv } = fakeKv();
    const res = await worker.fetch(
      new Request('https://w.example/v1/classify', { method: 'POST', body: '{}' }),
      envWith(kv),
    );

    expect(res.status).toBe(401);
  });

  it('rejects a body whose task disagrees with the path', async () => {
    // Đoán bừa cái nào là ý định nghĩa là chọn sai model, tức chọn sai giá.
    const { kv } = fakeKv();
    const res = await worker.fetch(
      classifyRequest({ task: 'SUMMARIZE', systemPrompt: 's', userMessage: 'u' }),
      envWith(kv),
    );

    expect(res.status).toBe(400);
  });
});

describe('quota', () => {
  it('returns 429, never 402, when the device runs out', async () => {
    // 402 map sang OutOfCredit và isTerminal = true phía client, nên nó sẽ bỏ
    // cuộc VĨNH VIỄN dù hạn mức reset sau nửa đêm.
    const { kv } = fakeKv({ [`device:${DEVICE}:${dayKey(new Date())}`]: '200' });
    const res = await worker.fetch(classifyRequest(), envWith(kv));

    expect(res.status).toBe(429);
    expect(res.headers.get('retry-after')).not.toBeNull();
  });

  it('returns 429, never 402, when the global budget is spent', async () => {
    const { kv } = fakeKv({ [`spend:${dayKey(new Date())}`]: '99' });
    const res = await worker.fetch(classifyRequest(), envWith(kv, { GLOBAL_DAILY_BUDGET_USD: '1.0' }));

    expect(res.status).toBe(429);
  });

  it('does not call upstream once the budget is spent', async () => {
    const upstream = vi.fn();
    vi.stubGlobal('fetch', upstream);
    const { kv } = fakeKv({ [`spend:${dayKey(new Date())}`]: '99' });

    await worker.fetch(classifyRequest(), envWith(kv, { GLOBAL_DAILY_BUDGET_USD: '1.0' }));

    expect(upstream).not.toHaveBeenCalled();
  });
});

describe('happy path', () => {
  it('returns the client contract and records real spend', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => upstreamOk(0.00011)));
    const { store, kv } = fakeKv();

    const res = await worker.fetch(classifyRequest(), envWith(kv));
    const body = (await res.json()) as any;

    expect(res.status).toBe(200);
    expect(body.text).toBe('{"ok":true}');
    // modelId đọc từ response, không phải từ cấu hình: cột classifiedByModel
    // phía client dùng để theo dõi chi phí nên phải nói đúng model đã tính tiền.
    expect(body.modelId).toBe('google/gemini-2.5-flash-lite');
    expect(body.finishReason).toBe('STOP');
    expect(Number(store.get(`spend:${dayKey(new Date())}`))).toBeCloseTo(0.00011, 8);
  });

  it('leaves the budget untouched when the provider reports no price', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => upstreamOk(null)));
    const { store, kv } = fakeKv();

    await worker.fetch(classifyRequest(), envWith(kv));

    expect(store.has(`spend:${dayKey(new Date())}`)).toBe(false);
  });
});

describe('upstream failures never look permanent to the client', () => {
  it('turns our own out-of-credit into a retryable 503', async () => {
    // Tài khoản OpenRouter của TA hết tiền là sự cố vận hành ta sửa trong mười
    // phút. Truyền thẳng 402 xuống sẽ khiến người dùng mất phân loại vĩnh viễn.
    vi.stubGlobal('fetch', vi.fn(async () => new Response('no credit', { status: 402 })));
    const { kv } = fakeKv();

    const res = await worker.fetch(classifyRequest(), envWith(kv));

    expect(res.status).toBe(503);
  });

  it('turns our own bad key into a retryable 503', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('bad key', { status: 401 })));
    const { kv } = fakeKv();

    const res = await worker.fetch(classifyRequest(), envWith(kv));

    expect(res.status).toBe(503);
  });

  it('passes upstream rate limiting through as 429', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('slow down', { status: 429 })));
    const { kv } = fakeKv();

    const res = await worker.fetch(classifyRequest(), envWith(kv));

    expect(res.status).toBe(429);
  });

  it('treats an unreadable 200 as temporary', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('{"nope":1}', { status: 200 })));
    const { kv } = fakeKv();

    const res = await worker.fetch(classifyRequest(), envWith(kv));

    expect(res.status).toBe(503);
  });

  it('reports a missing server key as temporary, not as the client being wrong', async () => {
    const { kv } = fakeKv();
    const res = await worker.fetch(classifyRequest(), { QUOTA: kv } as Env);

    expect(res.status).toBe(503);
  });
});
