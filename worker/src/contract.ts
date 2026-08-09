/**
 * Hợp đồng dây giữa client Android và worker.
 *
 * Cố tình phản chiếu `LlmRequest` / `LlmResponse` của client field-cho-field
 * (`android/.../data/llm/LlmClient.kt`) chứ không phát minh một hình dạng riêng.
 * Lý do nằm ở chính lớp trừu tượng đã có: client gửi một **`LlmTask`, không bao
 * giờ gửi tên model**, vì "model tiering là chuyện riêng của từng nhà cung cấp".
 * Worker này *là* một nhà cung cấp theo đúng nghĩa đó — nên nó nhận task rồi tự
 * chọn model, và phía client chỉ cần thêm một `LlmClient` mỏng, không phải một
 * đường đi thứ hai xuyên qua domain.
 *
 * Đổi hình dạng ở đây là đổi hợp đồng với mọi bản app đã cài. Thêm field mới thì
 * phải optional; bỏ field thì phải qua một version mới của đường dẫn.
 */

export type LlmTask = 'CLASSIFY' | 'SUMMARIZE';

export interface ProxyRequest {
  task: LlmTask;
  /**
   * Phần tĩnh. Client giữ nó byte-for-byte giống nhau giữa các lần gọi để prompt
   * caching có tác dụng, nên worker **không được** chèn, cắt hay chuẩn hoá gì vào
   * chuỗi này — một khoảng trắng thêm vào ở đây làm hỏng cache của mọi người dùng.
   */
  systemPrompt: string;
  userMessage: string;
  /** null/thiếu nghĩa là trả text tự do, không ràng buộc schema */
  jsonSchema?: Record<string, unknown> | null;
  schemaName?: string;
  maxTokens?: number;
}

export type FinishReason = 'STOP' | 'LENGTH' | 'REFUSAL' | 'OTHER';

export interface ProxyResponse {
  text: string;
  /**
   * Model THẬT SỰ đã trả lời, đọc từ response của upstream chứ không phải hằng
   * số cấu hình. Giá trị này đi thẳng vào `LoopClassification.classifiedByModel`
   * của client, vốn tồn tại để theo dõi chi phí — nên nó phải trung thực kể cả
   * khi upstream route sang một model khác cái ta yêu cầu.
   */
  modelId: string;
  finishReason: FinishReason;
  usage?: {
    inputTokens: number;
    outputTokens: number;
    reasoningTokens?: number | null;
    cachedInputTokens?: number | null;
    /** null chứ không phải 0 khi không đo được: "không biết" khác "miễn phí" */
    costUsd?: number | null;
  };
}

/** Lỗi trả về cho client. `message` là tiếng Việt vì nó có thể tới thẳng UI. */
export interface ProxyError {
  error: string;
}

const MAX_SYSTEM_PROMPT_CHARS = 20_000;
const MAX_USER_MESSAGE_CHARS = 100_000;

/**
 * @returns thông báo lỗi, hoặc null nếu hợp lệ.
 *
 * Trần độ dài là chặn abuse, không phải chặn lỗi lập trình: không có nó thì một
 * request duy nhất có thể đốt hết ngân sách ngày của cả hệ thống. Con số chọn
 * rộng rãi so với thực tế (một transcript dài nhất trong fixture bake-off chưa
 * tới 1000 ký tự) để không bao giờ chặn nhầm người dùng thật.
 */
export function validateProxyRequest(body: unknown): string | null {
  if (typeof body !== 'object' || body === null) return 'Thân yêu cầu phải là JSON object.';
  const request = body as Partial<ProxyRequest>;

  if (request.task !== 'CLASSIFY' && request.task !== 'SUMMARIZE') {
    return 'Trường "task" phải là CLASSIFY hoặc SUMMARIZE.';
  }
  if (typeof request.systemPrompt !== 'string' || request.systemPrompt.length === 0) {
    return 'Thiếu "systemPrompt".';
  }
  if (typeof request.userMessage !== 'string' || request.userMessage.length === 0) {
    return 'Thiếu "userMessage".';
  }
  if (request.systemPrompt.length > MAX_SYSTEM_PROMPT_CHARS) {
    return `"systemPrompt" vượt quá ${MAX_SYSTEM_PROMPT_CHARS} ký tự.`;
  }
  if (request.userMessage.length > MAX_USER_MESSAGE_CHARS) {
    return `"userMessage" vượt quá ${MAX_USER_MESSAGE_CHARS} ký tự.`;
  }
  if (request.maxTokens !== undefined && (!Number.isInteger(request.maxTokens) || request.maxTokens <= 0)) {
    return '"maxTokens" phải là số nguyên dương.';
  }
  return null;
}
