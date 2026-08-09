/**
 * Hạn mức theo thiết bị và trần chi tiêu toàn hệ thống.
 *
 * Phải nói thẳng giới hạn của thiết kế này: **device id do client tự sinh và tự
 * gửi, nên nó giả mạo được bằng một dòng curl.** Hạn mức theo thiết bị vì vậy là
 * *ma sát*, không phải *phòng thủ* — nó chặn một bản app hỏng gọi vòng lặp vô
 * tận, chứ không chặn một người cố tình. Thứ thật sự bảo vệ ví là
 * [checkGlobalBudget]: một trần chi tiêu ngày cho toàn hệ thống, đọc từ chi phí
 * upstream báo về chứ không phải ước lượng.
 *
 * Không dùng tài khoản là một lựa chọn có chủ đích của Đ1 (xem `docs/product.md`):
 * onboarding zero-config là toàn bộ lý do proxy tồn tại, và bắt đăng ký sẽ dựng
 * lại đúng cái cửa mà nó sinh ra để dỡ bỏ.
 */

export interface QuotaEnv {
  QUOTA: KVNamespace;
  /** Số lệnh gọi tối đa mỗi thiết bị trong một cửa sổ */
  DEVICE_DAILY_CALLS?: string;
  /** Trần chi tiêu toàn hệ thống mỗi ngày, USD */
  GLOBAL_DAILY_BUDGET_USD?: string;
}

export const DEFAULT_DEVICE_DAILY_CALLS = 200;

/**
 * Mặc định $1/ngày. Ở mức đo được của bake-off ($0.00011 một lần phân loại) thì
 * đó là khoảng 9000 lệnh gọi — thừa sức cho vài trăm người dùng thật, và vẫn là
 * số tiền mất đi mà không đau nếu ai đó tìm ra cách lạm dụng.
 */
export const DEFAULT_GLOBAL_DAILY_BUDGET_USD = 1.0;

const DAY_SECONDS = 86_400;

/** Khoá theo ngày UTC: cửa sổ tự hết hạn, không cần job dọn dẹp nào. */
export function dayKey(now: Date): string {
  return now.toISOString().slice(0, 10);
}

export interface QuotaDecision {
  allowed: boolean;
  message?: string;
  retryAfterSeconds?: number;
}

/** Số giây còn lại tới nửa đêm UTC — cũng chính là lúc cửa sổ reset. */
export function secondsUntilNextDay(now: Date): number {
  const next = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1);
  return Math.max(1, Math.round((next - now.getTime()) / 1000));
}

/**
 * Đếm trước, gọi sau.
 *
 * Tăng bộ đếm TRƯỚC khi gọi upstream chứ không phải sau: một lệnh gọi thất bại
 * vẫn có thể đã bị upstream tính tiền, và đếm sau sẽ để lọt đúng ca lạm dụng
 * đáng lo nhất — gọi liên tục rồi ngắt kết nối trước khi nhận response.
 *
 * Đây KHÔNG phải thao tác nguyên tử: KV không có increment, nên hai request song
 * song cùng đọc một giá trị sẽ cùng ghi đè. Chấp nhận được vì hậu quả là hạn mức
 * hơi rộng hơn con số ghi trong cấu hình, không phải mất tiền không kiểm soát —
 * trần thật nằm ở [checkGlobalBudget]. Cần chính xác thì phải đổi sang Durable
 * Object, và đó là một cái giá không đáng cho một hàng rào chống lạm dụng vốn đã
 * giả mạo được.
 */
export async function consumeDeviceQuota(
  env: QuotaEnv,
  deviceId: string,
  now: Date,
): Promise<QuotaDecision> {
  const limit = Number(env.DEVICE_DAILY_CALLS ?? DEFAULT_DEVICE_DAILY_CALLS);
  const key = `device:${deviceId}:${dayKey(now)}`;
  const used = Number((await env.QUOTA.get(key)) ?? 0);

  if (used >= limit) {
    const retryAfterSeconds = secondsUntilNextDay(now);
    return {
      allowed: false,
      message: `Thiết bị này đã dùng hết ${limit} lượt phân loại hôm nay. Thử lại sau.`,
      retryAfterSeconds,
    };
  }

  await env.QUOTA.put(key, String(used + 1), { expirationTtl: DAY_SECONDS * 2 });
  return { allowed: true };
}

/**
 * Trần chi tiêu ngày cho toàn hệ thống — hàng rào thật sự.
 *
 * Kiểm tra bằng chi phí đã ghi nhận *trước* lệnh gọi này, nên nó luôn vượt trần
 * một chút trước khi chặn. Đó là đánh đổi cố ý: biết chi phí chính xác đòi phải
 * gọi xong mới biết, còn chặn theo ước lượng thì lại tin vào một bảng giá có thể
 * đã cũ. Vượt một lệnh gọi ở mức $0.00011 không phải rủi ro.
 */
export async function checkGlobalBudget(env: QuotaEnv, now: Date): Promise<QuotaDecision> {
  const budget = Number(env.GLOBAL_DAILY_BUDGET_USD ?? DEFAULT_GLOBAL_DAILY_BUDGET_USD);
  const spent = Number((await env.QUOTA.get(`spend:${dayKey(now)}`)) ?? 0);

  if (spent >= budget) {
    return {
      allowed: false,
      message: 'Hệ thống đã chạm trần chi phí trong ngày. Thử lại sau, hoặc cắm API key riêng trong Cài đặt.',
      retryAfterSeconds: secondsUntilNextDay(now),
    };
  }
  return { allowed: true };
}

/**
 * Cộng dồn chi phí thật upstream báo về.
 *
 * `costUsd` null (nhà cung cấp không báo giá) thì **không cộng gì**, chứ không
 * quy về 0: cùng một nguyên tắc với sổ `llm_calls` phía client — "không đo được"
 * khác "miễn phí". Hệ quả phải biết: nếu đổi sang một upstream không báo giá thì
 * trần chi tiêu này ngừng hoạt động trong im lặng, và lúc đó hàng rào duy nhất
 * còn lại là hạn mức theo thiết bị vốn giả mạo được.
 */
export async function recordSpend(env: QuotaEnv, costUsd: number | null | undefined, now: Date): Promise<void> {
  if (costUsd === null || costUsd === undefined || !Number.isFinite(costUsd) || costUsd <= 0) return;
  const key = `spend:${dayKey(now)}`;
  const spent = Number((await env.QUOTA.get(key)) ?? 0);
  await env.QUOTA.put(key, String(spent + costUsd), { expirationTtl: DAY_SECONDS * 2 });
}

/**
 * Device id hợp lệ là một UUID. Ràng buộc hình dạng không chứng minh được ai gửi
 * nó, nhưng nó chặn được việc một bản app hỏng gửi chuỗi rỗng hay một hằng số
 * dùng chung — thứ sẽ gộp mọi người dùng vào cùng một hạn mức.
 */
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function parseDeviceId(header: string | null): string | null {
  if (header === null) return null;
  const trimmed = header.trim();
  return UUID_PATTERN.test(trimmed) ? trimmed.toLowerCase() : null;
}
