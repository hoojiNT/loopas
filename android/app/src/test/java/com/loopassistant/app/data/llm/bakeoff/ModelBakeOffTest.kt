package com.loopassistant.app.data.llm.bakeoff

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loopassistant.app.data.llm.LlmConfig
import com.loopassistant.app.data.llm.LlmResponse
import com.loopassistant.app.data.llm.OpenAiCompatHttpApi
import com.loopassistant.app.data.llm.OpenAiCompatLlmClient
import com.loopassistant.app.data.llm.OpenRouterHttpApi
import com.loopassistant.app.data.llm.parseClassificationResponse
import com.loopassistant.app.data.llm.prompt.buildClassifyRequest
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.LoopType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/**
 * So nhiều model trên cùng một bộ transcript đã gắn nhãn tay.
 *
 * TỐN TIỀN THẬT, nên chỉ chạy khi có `OPENROUTER_API_KEY` trong môi trường —
 * `./gradlew build` của CI sẽ bỏ qua và không mất xu nào.
 *
 *     export OPENROUTER_API_KEY=sk-or-...
 *     ./gradlew :app:testDebugUnitTest --tests '*ModelBakeOffTest' --info
 *
 * Cố tình đi qua đúng [OpenAiCompatLlmClient] và [parseClassificationResponse]
 * mà app dùng, chứ không dựng lại một đường gọi riêng: nếu harness tự viết
 * request thì nó sẽ đo một hệ thống khác với hệ thống chạy trên máy người dùng,
 * và những thứ quan trọng nhất — `provider.require_parameters`, `strict`, cách
 * bỏ `reasoning_content` — sẽ không nằm trong phép đo.
 *
 * Cột đáng nhìn nhất KHÔNG phải độ chính xác mà là "hỏng JSON": đó là chỗ lộ ra
 * model/nhà cung cấp nào âm thầm tụt xuống `json_object` hoặc từ chối schema có
 * kiểu union `["string","null"]`.
 */
class ModelBakeOffTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun `so cac model tren bo fixture da gan nhan tay`() {
        val apiKey = System.getenv("OPENROUTER_API_KEY")
        assumeTrue("Bỏ qua: chưa đặt OPENROUTER_API_KEY", !apiKey.isNullOrBlank())

        val budgetUsd = System.getenv("BAKEOFF_BUDGET_USD")?.toDoubleOrNull() ?: DEFAULT_BUDGET_USD
        val fixtures = loadFixtures()
        val models = loadModels()

        val retrofit = buildRetrofit()
        val client = OpenAiCompatLlmClient(retrofit.create(OpenAiCompatHttpApi::class.java))
        val openRouter = retrofit.create(OpenRouterHttpApi::class.java)
        val baseConfig = LlmConfig.openRouter(apiKey = apiKey)

        val before = runBlocking { readRemainingCredit(openRouter, baseConfig) }
        println("== Bake-off ${fixtures.size} fixture × ${models.size} model, trần \$$budgetUsd ==")
        before?.let { println("Credit còn trước khi chạy: \$%.4f".format(it)) }

        var spentUsd = 0.0
        val results = models.map { model ->
            // Trần ngân sách kiểm ở ranh giới model chứ không giữa chừng: một
            // bảng thiếu vài model vẫn đọc được, một model chạy dở thì con số
            // độ chính xác của nó vô nghĩa mà lại trông như thật.
            if (spentUsd >= budgetUsd) {
                println("Dừng trước $model: đã tiêu \$%.4f, chạm trần \$%.4f".format(spentUsd, budgetUsd))
                return@map ModelResult(model, emptyList())
            }

            val config = baseConfig.copy(classifyModel = model)
            val rows = fixtures.map { fixture ->
                var response: Result<LlmResponse>
                val latency = measureTimeMillis {
                    response = runBlocking {
                        client.complete(buildClassifyRequest(fixture.transcript, emptyList()), config)
                    }
                }
                val outcome = response.mapCatching { parseClassificationResponse(json, it).getOrThrow() }
                spentUsd += response.getOrNull()?.usage?.costUsd ?: 0.0
                CallRow(fixture, outcome, response.getOrNull(), latency)
            }
            println("  $model xong — tổng đã tiêu \$%.4f".format(spentUsd))
            ModelResult(model, rows)
        }

        val after = runBlocking { readRemainingCredit(openRouter, baseConfig) }
        val report = buildReport(results, fixtures.size, spentUsd, before, after)
        println(report)
        writeReport(report)
    }

    /**
     * Chạy được không cần key, nên CI vẫn bắt được fixture hỏng.
     *
     * Nếu để tới lúc bake-off mới phát hiện file JSON sai cú pháp hay nhãn mâu
     * thuẫn thì đã tốn tiền cho một bảng kết quả vô nghĩa rồi.
     */
    @Test
    fun `bo fixture doc duoc va co du ca ba loai loop`() {
        val fixtures = loadFixtures()

        assertTrue("Cần ít nhất 10 fixture mới nói được gì", fixtures.size >= 10)
        assertEquals("Id fixture phải là duy nhất", fixtures.size, fixtures.map { it.id }.toSet().size)

        // Một bộ toàn DECAY sẽ cho điểm cao giả cho model nào chỉ đoán bừa DECAY.
        val types = fixtures.map { it.expected.loopType }.toSet()
        assertEquals(LoopType.entries.toSet(), types)

        fixtures.forEach { fixture ->
            assertTrue("${fixture.id}: transcript rỗng", fixture.transcript.isNotBlank())
            assertTrue("${fixture.id}: thiếu ghi chú vì sao nhãn này đúng", fixture.note.isNotBlank())

            // Luật cứng của framework, ép ở cả hai đường LLM lẫn sửa tay: MAINTENANCE
            // không có cấp can thiệp, và DECAY thì luôn mắc kẹt ở đâu đó.
            if (fixture.expected.isMaintenance) {
                assertNull("${fixture.id}: MAINTENANCE không có cấp can thiệp", fixture.expected.interventionLevel)
            }
            if (fixture.expected.loopType == LoopType.DECAY) {
                assertNotNull("${fixture.id}: DECAY phải nêu cấp can thiệp", fixture.expected.interventionLevel)
            }
            fixture.expected.interventionLevel?.let { level ->
                assertTrue(
                    "${fixture.id}: cấp can thiệp '$level' không hợp lệ",
                    InterventionLevel.entries.any { it.name == level },
                )
            }
        }

        assertTrue("models.txt không có model nào", loadModels().isNotEmpty())
    }

    // ---- chấm điểm ----

    private fun buildReport(
        results: List<ModelResult>,
        fixtureCount: Int,
        spentUsd: Double,
        creditBefore: Double?,
        creditAfter: Double?,
    ): String = buildString {
        appendLine("# Bake-off phân loại loop")
        appendLine()
        appendLine("Chạy lúc ${Instant.now()} trên $fixtureCount fixture.")
        appendLine()
        appendLine("| Model | loopType | 3 tiêu chí | interventionLevel | Hỏng JSON | Độ trễ TB | Chi phí | /entry |")
        appendLine("|---|---|---|---|---|---|---|---|")

        results.filter { it.rows.isNotEmpty() }.forEach { result ->
            val scored = result.rows.filter { it.outcome.isSuccess }
            val broken = result.rows.size - scored.size
            val cost = result.rows.sumOf { it.response?.usage?.costUsd ?: 0.0 }

            appendLine(
                "| %s | %s | %s | %s | %d/%d | %.1fs | $%.4f | $%.5f |".format(
                    result.model,
                    pct(scored.count { it.loopTypeMatches }, scored.size),
                    pct(scored.sumOf { it.criteriaMatches }, scored.size * 3),
                    pct(scored.count { it.interventionMatches }, scored.size),
                    broken,
                    result.rows.size,
                    result.rows.map { it.latencyMs }.average() / 1000,
                    cost,
                    cost / result.rows.size,
                ),
            )
        }

        appendLine()
        appendLine("Tổng đã tiêu trong lượt chạy này: **$%.4f**.".format(spentUsd))
        if (creditBefore != null && creditAfter != null) {
            appendLine("Credit OpenRouter: \$%.4f → \$%.4f.".format(creditBefore, creditAfter))
        }

        appendLine()
        appendLine("## Fixture khiến nhiều model sai nhất")
        appendLine()
        // Một fixture cả bảng cùng sai thường là nhãn của mình sai hoặc prompt mơ
        // hồ, chứ không phải model kém — nên nó phải nổi lên đầu để xem lại.
        val perFixture = results.flatMap { it.rows }
            .groupBy { it.fixture.id }
            .mapValues { (_, rows) -> rows.count { !it.outcome.isSuccess || !it.loopTypeMatches } to rows.size }
            .toList()
            .sortedByDescending { it.second.first }

        perFixture.take(5).forEach { (id, counts) ->
            appendLine("- `$id` — ${counts.first}/${counts.second} model sai loopType")
        }

        appendLine()
        appendLine("## Lỗi thô")
        appendLine()
        results.flatMap { r -> r.rows.mapNotNull { row -> row.outcome.exceptionOrNull()?.let { r.model to it } } }
            .groupBy({ it.first }, { it.second.message })
            .forEach { (model, messages) ->
                appendLine("- **$model**: ${messages.distinct().joinToString("; ")}")
            }
    }

    private fun pct(hits: Int, total: Int): String =
        if (total == 0) "—" else "%.0f%%".format(hits * 100.0 / total)

    private fun writeReport(report: String) {
        val dir = File("build/reports/bakeoff").apply { mkdirs() }
        val file = File(dir, "${Instant.now().toEpochMilli()}.md")
        file.writeText(report)
        println("Báo cáo: ${file.absolutePath}")
    }

    // ---- hạ tầng, sao chép có chủ đích từ NetworkModule ----

    private fun buildRetrofit(): Retrofit = Retrofit.Builder()
        .baseUrl("http://localhost/")
        .client(
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.MINUTES)
                .callTimeout(10, TimeUnit.MINUTES)
                .build(),
        )
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    private suspend fun readRemainingCredit(api: OpenRouterHttpApi, config: LlmConfig): Double? =
        runCatching {
            api.key(
                url = config.endpoint("key"),
                headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
            )
        }.getOrNull()?.data?.limit_remaining

    private fun loadFixtures(): List<BakeOffFixture> =
        json.decodeFromString(readResource("bakeoff/fixtures.json"))

    private fun loadModels(): List<String> =
        System.getenv("BAKEOFF_MODELS")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: readResource("bakeoff/models.txt")
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .toList()

    private fun readResource(path: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(path)) { "Thiếu resource $path" }
            .bufferedReader().use { it.readText() }

    private companion object {
        /**
         * Cả bảng model chạy hết bộ fixture chỉ hết vài xu, nên trần này rộng gấp
         * nhiều lần một lượt chạy bình thường. Nó ở đây để chặn tai nạn — gõ nhầm
         * một model đắt, hay vòng lặp chạy nhiều hơn dự tính — chứ không phải để
         * tiết kiệm.
         */
        const val DEFAULT_BUDGET_USD = 0.50
    }
}

// ---- kiểu dữ liệu ----

@Serializable
data class BakeOffFixture(
    val id: String,
    val transcript: String,
    /** Vì sao nhãn dưới đây là đúng — để người sửa nhãn sau này không phải đoán */
    val note: String = "",
    val expected: ExpectedVerdict,
)

@Serializable
data class ExpectedVerdict(
    val isMaintenance: Boolean,
    val stateRetained: Boolean,
    val hasFeedbackSignal: Boolean,
    val adjustsBasedOnFeedback: Boolean,
    val interventionLevel: String? = null,
) {
    /**
     * Suy ra loopType bằng đúng luật của domain thay vì ghi sẵn trong fixture:
     * ghi sẵn thì nhãn có thể mâu thuẫn với ba tiêu chí ngay bên cạnh nó, và
     * lúc đó bảng kết quả đang chấm model theo một framework thứ hai.
     */
    val loopType: LoopType
        get() = if (isMaintenance) {
            LoopType.MAINTENANCE
        } else {
            GrowthLoopCriteria(stateRetained, hasFeedbackSignal, adjustsBasedOnFeedback).resolveLoopType()
        }
}

private data class ModelResult(val model: String, val rows: List<CallRow>)

private data class CallRow(
    val fixture: BakeOffFixture,
    val outcome: Result<ClassificationOutcome>,
    val response: LlmResponse?,
    val latencyMs: Long,
) {
    private val actual get() = outcome.getOrNull()?.classification

    val loopTypeMatches: Boolean get() = actual?.loopType == fixture.expected.loopType

    val criteriaMatches: Int
        get() {
            val c = actual?.criteria ?: return 0
            val e = fixture.expected
            return listOf(
                c.stateRetained == e.stateRetained,
                c.hasFeedbackSignal == e.hasFeedbackSignal,
                c.adjustsBasedOnFeedback == e.adjustsBasedOnFeedback,
            ).count { it }
        }

    /**
     * Cấp can thiệp là phần chủ quan nhất của framework, nên nó có cột riêng chứ
     * không gộp vào điểm chung: một model đọc đúng cấu trúc loop mà đoán lệch cấp
     * can thiệp vẫn hữu ích hơn nhiều so với một model ngược lại.
     */
    val interventionMatches: Boolean
        get() = actual?.interventionLevel?.name == fixture.expected.interventionLevel
}
