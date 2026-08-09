package com.loopassistant.app.service

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Ngôn ngữ nhận dạng, khoá cứng thay vì để hệ thống lấy theo locale máy.
 *
 * Máy đặt tiếng Anh mà nói tiếng Việt thì cho ra transcript rác — và rác kiểu
 * này [com.loopassistant.app.domain.loop.InputPreFilter] không chặn được, vì nó
 * vẫn đủ 3 từ và không trùng entry nào. Tức là một dòng cấu hình thiếu ở client
 * biến thẳng thành tiền gọi LLM để phân loại một câu vô nghĩa.
 */
private const val RECOGNITION_LANGUAGE = "vi-VN"

class SpeechRecognitionManager(private val context: Context) {

    /**
     * @param onPartial nhận kết quả tạm thời trong lúc người dùng còn đang nói.
     *   Không có nó thì màn hình đứng im từ lúc mở tới lúc xong, và người dùng
     *   không phân biệt được "máy đang nghe" với "máy hỏng" — trường hợp thứ hai
     *   xảy ra thật khi thiết bị không có engine nhận dạng.
     */
    suspend fun listen(onPartial: (String) -> Unit = {}): String =
        suspendCancellableCoroutine { continuation ->
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                continuation.resumeWithException(
                    IllegalStateException("Máy này không có nhận dạng giọng nói — dùng nút + để nhập tay."),
                )
                return@suspendCancellableCoroutine
            }

            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, RECOGNITION_LANGUAGE)
                // EXTRA_LANGUAGE_PREFERENCE là thứ vài engine đọc thay cho
                // EXTRA_LANGUAGE; đặt cả hai rẻ hơn là đoán engine nào đang chạy.
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, RECOGNITION_LANGUAGE)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    val text = results.firstMatch()
                    recognizer.destroy()
                    if (continuation.isActive) continuation.resume(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.firstMatch()?.takeIf { it.isNotBlank() }?.let(onPartial)
                }

                override fun onError(error: Int) {
                    recognizer.destroy()
                    if (continuation.isActive) {
                        continuation.resumeWithException(IllegalStateException(messageFor(error)))
                    }
                }

                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            continuation.invokeOnCancellation { recognizer.destroy() }
            recognizer.startListening(intent)
        }

    private fun Bundle.firstMatch(): String =
        getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
}

/**
 * Mã lỗi của [SpeechRecognizer] dịch sang câu nói được người dùng phải làm gì.
 *
 * Trước đây chỗ này hiện thẳng "Lỗi nhận dạng giọng nói (mã 7)" — một con số chỉ
 * có nghĩa với người đọc source. Phân biệt quan trọng nhất là giữa lỗi tự hết
 * (mạng, engine bận) và lỗi phải đi làm gì đó (thiếu quyền, thiếu gói tiếng Việt),
 * vì hai loại đó dẫn tới hai hành động khác hẳn nhau.
 */
private fun messageFor(error: Int): String = when (error) {
    SpeechRecognizer.ERROR_NO_MATCH,
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
    -> "Không nghe rõ. Thử nói lại gần micro hơn."

    SpeechRecognizer.ERROR_AUDIO -> "Không đọc được micro. Kiểm tra xem app khác có đang ghi âm không."
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
        "Chưa có quyền micro — bật trong Cài đặt để ghi nhận bằng giọng nói."

    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    -> "Mất mạng khi đang nhận dạng. Thử lại, hoặc dùng nút + để nhập tay."

    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Engine nhận dạng đang bận. Thử lại sau vài giây."
    SpeechRecognizer.ERROR_SERVER,
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    -> "Máy chủ nhận dạng đang lỗi. Thử lại sau, hoặc dùng nút + để nhập tay."

    // Hai mã này chỉ có từ API 33; hằng số là compile-time constant nên được
    // nội tuyến, chạy an toàn trên máy cũ (ở đó chúng đơn giản không bao giờ tới).
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    -> "Máy chưa có gói nhận dạng tiếng Việt. Tải trong Cài đặt hệ thống, " +
        "hoặc dùng nút + để nhập tay."

    else -> "Không nhận được giọng nói. Dùng nút + để nhập tay."
}
