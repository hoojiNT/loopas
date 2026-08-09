import { describe, expect, it } from 'vitest';
import {
  DEFAULT_DEVICE_DAILY_CALLS,
  checkGlobalBudget,
  consumeDeviceQuota,
  dayKey,
  parseDeviceId,
  recordSpend,
  secondsUntilNextDay,
  type QuotaEnv,
} from '../src/quota';

/** KV giả, đủ cho những gì quota.ts dùng: get/put dạng chuỗi. */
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

function envWith(kv: KVNamespace, overrides: Partial<QuotaEnv> = {}): QuotaEnv {
  return { QUOTA: kv, ...overrides };
}

const NOON = new Date('2026-08-09T12:00:00Z');

describe('device quota', () => {
  it('counts before the call, not after', async () => {
    // Đếm sau sẽ để lọt đúng ca lạm dụng đáng lo nhất: gọi liên tục rồi ngắt
    // kết nối trước khi nhận response.
    const { store, kv } = fakeKv();
    await consumeDeviceQuota(envWith(kv), 'a1b2c3d4-0000-4000-8000-000000000000', NOON);

    expect(store.get(`device:a1b2c3d4-0000-4000-8000-000000000000:${dayKey(NOON)}`)).toBe('1');
  });

  it('blocks once the limit is reached and says when to come back', async () => {
    const { kv } = fakeKv({
      [`device:a1b2c3d4-0000-4000-8000-000000000000:${dayKey(NOON)}`]: '5',
    });

    const decision = await consumeDeviceQuota(
      envWith(kv, { DEVICE_DAILY_CALLS: '5' }),
      'a1b2c3d4-0000-4000-8000-000000000000',
      NOON,
    );

    expect(decision.allowed).toBe(false);
    expect(decision.retryAfterSeconds).toBe(secondsUntilNextDay(NOON));
  });

  it('keeps devices in separate buckets', async () => {
    const { kv } = fakeKv({
      [`device:11111111-0000-4000-8000-000000000000:${dayKey(NOON)}`]: String(DEFAULT_DEVICE_DAILY_CALLS),
    });

    const other = await consumeDeviceQuota(envWith(kv), '22222222-0000-4000-8000-000000000000', NOON);

    expect(other.allowed).toBe(true);
  });

  it('starts a fresh window on the next UTC day', async () => {
    const { kv } = fakeKv({
      [`device:a1b2c3d4-0000-4000-8000-000000000000:${dayKey(NOON)}`]: '999',
    });

    const tomorrow = await consumeDeviceQuota(
      envWith(kv),
      'a1b2c3d4-0000-4000-8000-000000000000',
      new Date('2026-08-10T00:00:01Z'),
    );

    expect(tomorrow.allowed).toBe(true);
  });
});

describe('global budget', () => {
  it('blocks once recorded spend reaches the ceiling', async () => {
    const { kv } = fakeKv({ [`spend:${dayKey(NOON)}`]: '1.0' });

    const decision = await checkGlobalBudget(envWith(kv, { GLOBAL_DAILY_BUDGET_USD: '1.0' }), NOON);

    expect(decision.allowed).toBe(false);
  });

  it('adds up real reported cost', async () => {
    const { store, kv } = fakeKv();
    await recordSpend(envWith(kv), 0.00011, NOON);
    await recordSpend(envWith(kv), 0.00011, NOON);

    expect(Number(store.get(`spend:${dayKey(NOON)}`))).toBeCloseTo(0.00022, 8);
  });

  it('records nothing when the provider reports no price', async () => {
    // "Không đo được" khác "miễn phí" — quy null về 0 sẽ làm trần chi tiêu tin
    // rằng nó vẫn đang đếm trong khi thực ra đã mù.
    const { store, kv } = fakeKv();
    await recordSpend(envWith(kv), null, NOON);
    await recordSpend(envWith(kv), undefined, NOON);

    expect(store.has(`spend:${dayKey(NOON)}`)).toBe(false);
  });
});

describe('device id', () => {
  it('accepts a uuid and normalises case', () => {
    expect(parseDeviceId('A1B2C3D4-0000-4000-8000-000000000000')).toBe(
      'a1b2c3d4-0000-4000-8000-000000000000',
    );
  });

  it('rejects anything that would merge users into one bucket', () => {
    expect(parseDeviceId(null)).toBeNull();
    expect(parseDeviceId('')).toBeNull();
    expect(parseDeviceId('device')).toBeNull();
  });
});
