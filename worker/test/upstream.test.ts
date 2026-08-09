import { describe, expect, it } from 'vitest';
import {
  DEFAULT_CLASSIFY_MODEL,
  DEFAULT_SUMMARIZE_MODEL,
  buildUpstreamBody,
  mapFinishReason,
  mapUpstreamPayload,
  modelFor,
} from '../src/upstream';
import type { ProxyRequest } from '../src/contract';

const request: ProxyRequest = {
  task: 'CLASSIFY',
  systemPrompt: 'system',
  userMessage: 'user',
};

describe('model tiering', () => {
  it('picks a different model per task, which is why the contract carries a task', () => {
    expect(modelFor('CLASSIFY', {} as any)).toBe(DEFAULT_CLASSIFY_MODEL);
    expect(modelFor('SUMMARIZE', {} as any)).toBe(DEFAULT_SUMMARIZE_MODEL);
  });

  it('lets env override without a deploy of new code', () => {
    expect(modelFor('CLASSIFY', { CLASSIFY_MODEL: 'x/y' } as any)).toBe('x/y');
  });
});

describe('upstream body', () => {
  it('always asks OpenRouter to refuse endpoints that cannot honour the schema', () => {
    // Thiếu cờ này OpenRouter có thể tự hạ json_schema xuống json_object: response
    // vẫn 200 và vẫn là JSON hợp lệ, chỉ không theo schema — lỗi nổ tận bước parse.
    const body = buildUpstreamBody(request, 'm') as any;

    expect(body.provider.require_parameters).toBe(true);
  });

  it('asks for real cost, which the whole budget ceiling stands on', () => {
    const body = buildUpstreamBody(request, 'm') as any;

    expect(body.usage.include).toBe(true);
  });

  it('passes the system prompt through byte-for-byte', () => {
    // Client giữ chuỗi này giống hệt nhau giữa các lần gọi để prompt caching có
    // tác dụng; một khoảng trắng thêm vào đây làm hỏng cache của mọi người dùng.
    const systemPrompt = '  hai  khoảng trắng\nvà xuống dòng  ';
    const body = buildUpstreamBody({ ...request, systemPrompt }, 'm') as any;

    expect(body.messages[0].content).toBe(systemPrompt);
  });

  it('sends a strict json_schema only when the caller asked for one', () => {
    expect((buildUpstreamBody(request, 'm') as any).response_format).toBeUndefined();

    const withSchema = buildUpstreamBody(
      { ...request, jsonSchema: { type: 'object' }, schemaName: 'classify' },
      'm',
    ) as any;
    expect(withSchema.response_format.json_schema.name).toBe('classify');
    expect(withSchema.response_format.json_schema.strict).toBe(true);
  });
});

describe('response mapping', () => {
  it('maps a token ceiling to LENGTH so the client can tell it apart from a refusal', () => {
    expect(mapFinishReason('length')).toBe('LENGTH');
    expect(mapFinishReason('content_filter')).toBe('REFUSAL');
    expect(mapFinishReason('stop')).toBe('STOP');
    expect(mapFinishReason(undefined)).toBe('OTHER');
  });

  it('reports the model that actually answered, not the one we asked for', () => {
    const mapped = mapUpstreamPayload({
      model: 'google/gemini-2.5-flash-lite-preview',
      choices: [{ message: { content: 'hi' }, finish_reason: 'stop' }],
    });

    expect(mapped?.modelId).toBe('google/gemini-2.5-flash-lite-preview');
  });

  it('keeps cost null rather than zero when the provider is silent', () => {
    const mapped = mapUpstreamPayload({
      model: 'm',
      choices: [{ message: { content: 'hi' }, finish_reason: 'stop' }],
      usage: { prompt_tokens: 1, completion_tokens: 2 },
    });

    expect(mapped?.usage?.costUsd).toBeNull();
  });

  it('returns null for a payload with no choices so the caller can retry', () => {
    expect(mapUpstreamPayload({ model: 'm' })).toBeNull();
    expect(mapUpstreamPayload(null)).toBeNull();
  });
});
