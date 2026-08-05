package com.loopassistant.app.data.llm.bakeoff

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loopassistant.app.data.llm.LlmConfig
import com.loopassistant.app.data.llm.LlmProvider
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
import kotlinx.serialization.encodeToString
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
import java.security.MessageDigest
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

    /**
     * Riêng cho JSONL: `explicitNulls = true` để field null vẫn được ghi ra.
     * Bỏ hẳn key thì mỗi dòng có một tập cột khác nhau, và `jq` / pandas đọc vào
     * sẽ không phân biệt được "lệnh gọi hỏng nên không có giá" với "quên ghi".
     */
    private val logJson = Json { explicitNulls = true }

    @Test
    fun `so cac model tren bo fixture da gan nhan tay`() {
        // HAI điều kiện, và thứ tự này quan trọng: ý định trước, key sau.
        //
        // Chỉ kiểm key là chưa đủ — task Test của Gradle kế thừa môi trường của
        // shell, nên bất kỳ ai `export OPENROUTER_API_KEY` rồi chạy
        // `./gradlew build` sẽ gọi thật 320 lượt LLM mà không hề định làm vậy.
        // Đã xảy ra thật và tiêu $0.026.
        assumeTrue(
            "Bỏ qua: bake-off tốn tiền thật, chạy lại với -Pbakeoff nếu thực sự muốn",
            System.getProperty("bakeoff.enabled") == "true",
        )
        val apiKey = System.getenv("OPENROUTER_API_KEY")
        assumeTrue("Bỏ qua: chưa đặt OPENROUTER_API_KEY", !apiKey.isNullOrBlank())

        val budgetUsd = System.getenv("BAKEOFF_BUDGET_USD")?.toDoubleOrNull() ?: DEFAULT_BUDGET_USD
        val fixtures = loadFixtures()
        val models = loadModels()

        val retrofit = buildRetrofit()
        val client = OpenAiCompatLlmClient(retrofit.create(OpenAiCompatHttpApi::class.java))
        val openRouter = retrofit.create(OpenRouterHttpApi::class.java)
        val baseConfig = LlmConfig.openRouter(apiKey = apiKey)
        val identity = RunIdentity.of(fixtures.first().transcript)

        val before = runBlocking { readRemainingCredit(openRouter, baseConfig) }
        println("== Bake-off ${fixtures.size} fixture × ${models.size} model, trần \$$budgetUsd ==")
        println("   $identity")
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
        val report = buildReport(results, identity, fixtures.size, spentUsd, before, after)
        println(report)
        writeReport(report, identity)
        appendCallLog(results, identity)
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
        identity: RunIdentity,
        fixtureCount: Int,
        spentUsd: Double,
        creditBefore: Double?,
        creditAfter: Double?,
    ): String = buildString {
        appendLine("# Bake-off phân loại loop — run ${identity.runId}")
        appendLine()
        appendLine("Chạy lúc ${identity.runAt} trên $fixtureCount fixture.")
        appendLine()
        // Khối này quyết định bảng dưới có so được với run trước hay không. Hai
        // run khác promptHash hoặc fixturesHash là đang đo hai thứ khác nhau —
        // đặt ngay đầu file để không ai so nhầm rồi kết luận sai.
        appendLine("| Danh tính | |")
        appendLine("|---|---|")
        appendLine("| Commit | `${identity.gitSha}` |")
        appendLine("| promptHash | `${identity.promptHash}` |")
        appendLine("| fixturesHash | `${identity.fixturesHash}` |")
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
        //
        // CHỈ đếm lệnh gọi trả lời được. Bản đầu gộp cả lệnh gọi hỏng vào đây, và
        // hai lượt chạy đầu tiên cho thấy sai lầm đó phá hỏng hẳn bảng: khi
        // mistral-nemo bị rate-limit 16/20 thì 16 fixture kia bỗng thành "khó",
        // nên thứ hạng đảo lộn hoàn toàn giữa hai lượt chạy dù prompt và nhãn y
        // hệt. Nhà cung cấp bận không nói gì về việc fixture có mơ hồ hay không.
        val perFixture = results.flatMap { it.rows }
            .groupBy { it.fixture.id }
            .mapValues { (_, rows) ->
                val answered = rows.filter { it.outcome.isSuccess }
                answered.count { !it.loopTypeMatches } to answered.size
            }
            .toList()
            .sortedByDescending { (_, counts) ->
                // Sắp theo TỈ LỆ sai, không phải số tuyệt đối: một fixture chỉ có
                // 2 model trả lời được mà sai cả 2 đáng ngờ hơn hẳn một fixture 8
                // model trả lời được và sai 3.
                if (counts.second == 0) -1.0 else counts.first.toDouble() / counts.second
            }

        perFixture.take(5).forEach { (id, counts) ->
            appendLine("- `$id` — ${counts.first}/${counts.second} model **trả lời được** đã sai loopType")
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

    private fun writeReport(report: String, identity: RunIdentity) {
        val dir = File(outputDir(), "runs").apply { mkdirs() }
        // Ngày đứng trước để `ls` ra đúng thứ tự thời gian; runId đứng sau để hai
        // lượt chạy cùng ngày không đè lên nhau.
        val file = File(dir, "${identity.runAt.toString().take(10)}-r${identity.runId}.md")
        file.writeText(report)
        println("Báo cáo: ${file.absolutePath}")
    }

    /**
     * Một dòng một LỆNH GỌI, không phải một model: gộp lại thì lúc nào cũng được,
     * còn tách ra thì không. `fixtureId` mới trả lời được câu đáng hỏi nhất —
     * *fixture nào cả bảng cùng sai*, vốn thường là nhãn của mình sai chứ không
     * phải model kém.
     *
     * Append chứ không ghi đè: chuỗi theo thời gian mới là thứ trả lời được câu
     * hỏi tiến triển. Và ghi cả lệnh gọi HỎNG — lượt chạy đầu tiên có 60/160 lệnh
     * hỏng, cả hai bug tìm ra đều lộ từ đó.
     */
    private fun appendCallLog(results: List<ModelResult>, identity: RunIdentity) {
        val file = File(outputDir().apply { mkdirs() }, "calls.jsonl")
        val lines = results.flatMap { result ->
            result.rows.map { row ->
                logJson.encodeToString(
                    CallLogLine(
                        runId = identity.runId,
                        runAt = identity.runAt.toString(),
                        gitSha = identity.gitSha,
                        promptHash = identity.promptHash,
                        fixturesHash = identity.fixturesHash,
                        provider = LlmProvider.OPENROUTER.name,
                        model = result.model,
                        fixtureId = row.fixture.id,
                        costUsd = row.response?.usage?.costUsd,
                        inputTokens = row.response?.usage?.inputTokens,
                        outputTokens = row.response?.usage?.outputTokens,
                        cachedInputTokens = row.response?.usage?.cachedInputTokens,
                        reasoningTokens = row.response?.usage?.reasoningTokens,
                        latencyMs = row.latencyMs,
                        loopTypeCorrect = row.outcome.getOrNull()?.let { row.loopTypeMatches },
                        criteriaCorrect = row.outcome.getOrNull()?.let { row.criteriaMatches },
                        interventionCorrect = row.outcome.getOrNull()?.let { row.interventionMatches },
                        error = row.outcome.exceptionOrNull()?.message?.take(300),
                    ),
                )
            }
        }
        file.appendText(lines.joinToString(separator = "\n", postfix = "\n"))
        println("Log: ${file.absolutePath} (+${lines.size} dòng)")
    }

    /**
     * `build/` bị gitignored và bị `./gradlew clean` xoá — một nhật ký tiến triển
     * mà lịch sử bốc hơi thì không phải nhật ký. Đi ngược lên tìm thư mục chứa
     * `docs/` để ghi vào repo; không thấy thì lùi về `build/` chứ không ngã, vì
     * test không được hỏng chỉ vì layout thư mục đổi.
     */
    private fun outputDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val docs = File(dir, "docs")
            if (docs.isDirectory) return File(docs, "bakeoff")
            dir = dir.parentFile
        }
        return File("build/reports/bakeoff")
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

/**
 * Buộc một bảng kết quả vào đúng thứ đã sinh ra nó.
 *
 * Không có khối này thì khi run 2 khá hơn run 1, không cách nào biết là nhờ đổi
 * model, nhờ sửa prompt, hay nhờ sửa lại nhãn fixture — và cả nhật ký chỉ còn là
 * một chồng bảng số không liên hệ được với nhau.
 *
 * Prompt và fixture tách thành hai hash riêng vì chúng làm mất tính so sánh theo
 * hai kiểu khác nhau: prompt đổi là đổi *câu hỏi*, nhãn đổi là đổi *đáp án*.
 */
data class RunIdentity(
    val runId: String,
    val runAt: Instant,
    val gitSha: String,
    val promptHash: String,
    val fixturesHash: String,
) {
    override fun toString() =
        "run $runId · commit $gitSha · prompt $promptHash · fixtures $fixturesHash"

    companion object {
        fun of(sampleTranscript: String): RunIdentity {
            val now = Instant.now()
            // Lấy prompt + schema qua chính hàm dựng request mà app dùng, nên
            // không phải mở visibility của CLASSIFY_SYSTEM_PROMPT, và cũng không
            // thể hash nhầm một bản sao đã lỗi thời.
            val request = buildClassifyRequest(sampleTranscript, emptyList())
            return RunIdentity(
                runId = (now.toEpochMilli() / 1000).toString(),
                runAt = now,
                gitSha = gitSha(),
                promptHash = sha8(request.systemPrompt + request.jsonSchema.toString()),
                fixturesHash = sha8(fixturesText()),
            )
        }

        /** Cờ `-dirty` quan trọng ngang chính SHA: kết quả từ working tree bẩn không lặp lại được. */
        private fun gitSha(): String = runCatching {
            val sha = git("rev-parse", "--short", "HEAD")
            val dirty = git("status", "--porcelain").isNotBlank()
            if (dirty) "$sha-dirty" else sha
        }.getOrDefault("unknown")

        private fun git(vararg args: String): String =
            ProcessBuilder(listOf("git", *args))
                .redirectErrorStream(true)
                .start()
                .inputStream.bufferedReader().use { it.readText() }
                .trim()

        private fun fixturesText(): String =
            checkNotNull(RunIdentity::class.java.classLoader?.getResourceAsStream("bakeoff/fixtures.json"))
                .bufferedReader().use { it.readText() }

        private fun sha8(input: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(8)
    }
}

/** Một dòng JSONL. Tên trường ngắn và phẳng để `jq` / pandas đọc thẳng được. */
@Serializable
private data class CallLogLine(
    val runId: String,
    val runAt: String,
    val gitSha: String,
    val promptHash: String,
    val fixturesHash: String,
    val provider: String,
    val model: String,
    val fixtureId: String,
    val costUsd: Double?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val cachedInputTokens: Int?,
    val reasoningTokens: Int?,
    val latencyMs: Long,
    /** null khi lệnh gọi hỏng — phân biệt với `false` nghĩa là model trả lời sai */
    val loopTypeCorrect: Boolean?,
    val criteriaCorrect: Int?,
    val interventionCorrect: Boolean?,
    val error: String?,
)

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
