/**
 * Chọn HTTP status cho từng ca hỏng.
 *
 * Đây là file nguy hiểm nhất trong worker, và lý do đã có tiền lệ ghi trong
 * `CLAUDE.md`: client map status sang `LlmException`, rồi `isTerminal` quyết
 * định `Result.failure()` hay `Result.retry()`. Chọn sai status ở đây không tạo
 * ra một lỗi nhìn thấy được — nó tạo ra một entry nằm im ở hàng chờ mãi mãi mà
 * người dùng không được báo, hoặc một vòng retry vô tận chỉ hao pin.
 *
 * Bảng client đang dùng (`LlmResponseValidation.kt`):
 *
 * | Status  | LlmException  | isTerminal |
 * |---------|---------------|------------|
 * | 401/403 | Unauthorized  | **true**   |
 * | 402     | OutOfCredit   | **true**   |
 * | 400     | Transport     | false      |
 * | 429/5xx | Transport     | false      |
 *
 * Nguyên tắc rút ra: **chỉ dùng status vĩnh viễn cho thứ không tự hết.** Hết
 * hạn mức là thứ tự hết khi cửa sổ trượt qua, nên nó phải là 429 chứ tuyệt đối
 * không phải 402 — 402 sẽ làm client bỏ cuộc vĩnh viễn và không bao giờ thử lại
 * sau khi hạn mức reset.
 */

export const Status = {
  /** Thân yêu cầu sai. Client map thành Transport (retry được) — chấp nhận: một
   *  bản app cũ gửi sai sẽ retry vài lần rồi thôi, và log ở đây mới là thứ nói
   *  cho ta biết có bản cũ đang chạy. */
  BAD_REQUEST: 400,

  /** Thiếu hoặc sai device id. Vĩnh viễn đúng: retry với cùng header sẽ sai y hệt. */
  UNAUTHENTICATED: 401,

  /**
   * Hết hạn mức — của thiết bị hoặc của cả hệ thống.
   *
   * KHÔNG dùng 402 dù nghĩa đen của nó ("hết tiền") nghe đúng hơn: hạn mức reset
   * theo cửa sổ, nên đây là ca tạm thời điển hình. Dùng 402 ở đây là tự tay tạo
   * lại đúng con bug mà `isTerminal` được viết ra để chặn.
   */
  QUOTA_EXCEEDED: 429,

  /** Upstream hỏng hoặc worker sai cấu hình. Tạm thời từ góc nhìn client. */
  UPSTREAM_UNAVAILABLE: 503,
} as const;

export function errorResponse(status: number, message: string, retryAfterSeconds?: number): Response {
  const headers: Record<string, string> = { 'content-type': 'application/json; charset=utf-8' };
  // Client hiện chưa đọc header này, nhưng nó là câu trả lời đúng theo chuẩn và
  // là thứ duy nhất cho phép sau này thay backoff mù bằng backoff có thông tin.
  if (retryAfterSeconds !== undefined) headers['retry-after'] = String(Math.ceil(retryAfterSeconds));
  return new Response(JSON.stringify({ error: message }), { status, headers });
}

/**
 * Status của upstream dịch sang status ta trả về.
 *
 * Điểm quan trọng nhất là **upstream 401/402 không được truyền thẳng xuống**.
 * Tài khoản OpenRouter của *ta* hết tiền hay sai key là lỗi vận hành của ta, còn
 * client thì lại đọc hai status đó là "vĩnh viễn" và bỏ cuộc. Người dùng sẽ mất
 * phân loại vĩnh viễn vì một sự cố mà ta sửa trong mười phút. Trả 503 để họ thử
 * lại, và để lỗi thật nằm ở log của ta, nơi nó thuộc về.
 */
export function mapUpstreamStatus(upstreamStatus: number): number {
  if (upstreamStatus === 429) return Status.QUOTA_EXCEEDED;
  return Status.UPSTREAM_UNAVAILABLE;
}
