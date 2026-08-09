package com.loopassistant.app.data.llm.bakeoff

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loopassistant.app.data.llm.LlmConfig
import com.loopassistant.app.data.llm.LlmException
import com.loopassistant.app.data.llm.LlmProvider
import com.loopassistant.app.data.llm.LlmResponse
import com.loopassistant.app.data.llm.OpenAiCompatHttpApi
import com.loopassistant.app.data.llm.OpenAiCompatLlmClient
import com.loopassistant.app.data.llm.OpenRouterHttpApi
import com.loopassistant.app.data.llm.parseClassificationResponse
import com.loopassistant.app.data.llm.prompt.buildClassifyRequest
import com.loopassistant.app.domain.loop.ClassificationOutcome
import com.loopassistant.app.domain.loop.ClassificationSource
import com.loopassistant.app.domain.loop.ConflictingLabelPolicy
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.InventedIdPolicy
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopClassification
import com.loopassistant.app.domain.loop.LoopReference
import com.loopassistant.app.domain.loop.LoopStatus
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.domain.loop.findByNormalizedLabel
import com.loopassistant.app.domain.loop.resolveLoopReference
import com.loopassistant.app.domain.loop.underLabelPolicy
import com.loopassistant.app.domain.loop.underPolicy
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
import kotlin.random.Random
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
        val repeats = System.getenv("BAKEOFF_REPEATS")?.toIntOrNull()?.coerceAtLeast(1) ?: DEFAULT_REPEATS
        val loopScale = System.getenv("BAKEOFF_LOOP_SCALE")?.toIntOrNull()?.coerceAtLeast(0) ?: NO_PADDING
        val fixtures = loadFixtures().filterByEnv()
        val distractors = loadDistractors()
        val models = loadModels()
        assumeTrue("Bỏ qua: BAKEOFF_FIXTURES lọc hết sạch fixture", fixtures.isNotEmpty())

        val retrofit = buildRetrofit()
        val client = OpenAiCompatLlmClient(retrofit.create(OpenAiCompatHttpApi::class.java))
        val openRouter = retrofit.create(OpenRouterHttpApi::class.java)
        val baseConfig = LlmConfig.openRouter(apiKey = apiKey)
        val identity = RunIdentity.of(fixtures.first().transcript, loopScale)

        val before = runBlocking { readRemainingCredit(openRouter, baseConfig) }
        println(
            "== Bake-off ${fixtures.size} fixture × ${models.size} model × $repeats lượt, trần \$$budgetUsd ==",
        )
        println("   $identity")
        before?.let { println("Credit còn trước khi chạy: \$%.4f".format(it)) }

        var spentUsd = 0.0
        val results = models.map { model ->
            // Trần ngân sách kiểm ở ranh giới model VÀ ranh giới lượt lặp, không
            // giữa chừng một lượt: một bảng thiếu vài model vẫn đọc được, một
            // model chạy dở thì con số độ chính xác của nó vô nghĩa mà lại trông
            // như thật.
            if (spentUsd >= budgetUsd) {
                println("Dừng trước $model: đã tiêu \$%.4f, chạm trần \$%.4f".format(spentUsd, budgetUsd))
                return@map ModelResult(model, emptyList())
            }

            val config = baseConfig.copy(classifyModel = model)
            val rows = mutableListOf<CallRow>()
            for (repeat in 1..repeats) {
                if (spentUsd >= budgetUsd) {
                    println("  Dừng $model sau lượt ${repeat - 1}/$repeats: chạm trần ngân sách")
                    break
                }
                // Lặp theo LƯỢT chứ không theo fixture: gọi cùng một prompt ba lần
                // liên tiếp thì có nhà cung cấp trả lại đúng response đã cache, và
                // cột "Ổn định" sẽ đo cache của họ thay vì đo model.
                fixtures.forEach { fixture ->
                    // Danh sách gửi đi được giữ lại nguyên vẹn vào [CallRow] chứ
                    // không dựng lại lúc chấm điểm: chấm bằng một danh sách khác
                    // với danh sách đã gửi thì một id hợp lệ có thể bị gọi là bịa.
                    val sentLoops = fixture.loopsAtScale(loopScale, distractors)
                    var response: Result<LlmResponse>
                    val latency = measureTimeMillis {
                        response = runBlocking {
                            client.complete(buildClassifyRequest(fixture.transcript, sentLoops), config)
                        }
                    }
                    val outcome = response.mapCatching { parseClassificationResponse(json, it).getOrThrow() }
                    spentUsd += response.getOrNull()?.usage?.costUsd ?: 0.0
                    rows += CallRow(fixture, sentLoops, repeat, outcome, response.getOrNull(), latency)
                }
            }
            println("  $model xong — tổng đã tiêu \$%.4f".format(spentUsd))
            ModelResult(model, rows)
        }

        val after = runBlocking { readRemainingCredit(openRouter, baseConfig) }
        val report = buildReport(results, identity, fixtures.size, repeats, spentUsd, before, after)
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

            val loopIds = fixture.activeLoops.map { it.id }
            assertEquals("${fixture.id}: id loop bị trùng", loopIds.size, loopIds.toSet().size)

            // Không có assert này thì một đáp án gõ sai sẽ chấm CẢ BẢNG model là
            // "bịa id" trong khi lỗi nằm ở nhãn của mình — đúng kiểu ngộ nhận mà
            // bảng "fixture khó nhất" của run 1 đã mắc một lần rồi.
            fixture.expected.matchedLoopId?.let { expected ->
                assertTrue(
                    "${fixture.id}: đáp án matchedLoopId '$expected' không có trong activeLoops",
                    expected in loopIds,
                )
            }
        }

        // Bước 4 của prompt chỉ được đo khi có fixture mang theo loop. Run 1 và run
        // 2 chạy với activeLoops rỗng toàn bộ, nên phần model hay bịa id nhất lại
        // là phần chưa từng có một con số nào — chốt lại để không tụt về như cũ.
        assertTrue(
            "Cần ít nhất một fixture có activeLoops, nếu không bước gom cụm hoàn toàn không được đo",
            fixtures.any { it.activeLoops.isNotEmpty() },
        )

        assertTrue("models.txt không có model nào", loadModels().isNotEmpty())
    }

    /**
     * Cũng chạy được không cần key. Một distractor sai không làm bake-off hỏng —
     * nó làm bake-off *im lặng đo sai*, vì đáp án của fixture bỗng có hai loop
     * cùng đúng và model chọn cái nào cũng bị chấm là khớp nhầm.
     *
     * Test này chỉ tốt bằng danh sách khai tay ở [BakeOffFixture.bannedDistractorLabels]:
     * nó bắt được trùng chữ, không bắt được trùng nghĩa. Lưới đỡ thứ hai là mục
     * "Fixture khiến nhiều model sai nhất" trong báo cáo — run 5 là bằng chứng
     * lưới đó cần thiết, vì đúng lỗi này lọt qua guard rồi mới bị bảng bắt.
     */
    @Test
    fun `distractor khong duoc dam len dap an cua fixture nao`() {
        val distractors = loadDistractors()
        val fixtures = loadFixtures()

        assertEquals("Id distractor bị trùng", distractors.size, distractors.map { it.id }.toSet().size)

        // Kiểm theo TỪNG fixture sau khi lọc, không kiểm tổng pool: fixture cấm
        // nhiều nhất mới là fixture quyết định pool phải to bao nhiêu.
        fixtures.forEach { fixture ->
            val available = fixture.loopsAtScale(MAX_TESTED_SCALE, distractors)
            assertEquals(
                "Sau khi lọc ${fixture.bannedDistractorLabels.size} distractor bị cấm, " +
                    "'${fixture.id}' không đệm nổi tới $MAX_TESTED_SCALE — cần viết thêm distractor",
                MAX_TESTED_SCALE,
                available.size,
            )
        }

        // Cấm một nhãn không có trong pool là một lời khai chết: nó trông như đang
        // bảo vệ fixture trong khi chẳng chặn gì, và sẽ im lặng như vậy mãi.
        val poolLabels = distractors.map { Loop.normalizeLabel(it.label) }.toSet()
        fixtures.forEach { fixture ->
            fixture.bannedDistractorLabels.forEach { banned ->
                assertTrue(
                    "'${fixture.id}' cấm '$banned' nhưng pool không có nhãn đó — " +
                        "lời cấm thừa, hoặc distractor đã bị đổi tên",
                    Loop.normalizeLabel(banned) in poolLabels,
                )
            }
        }

        val fixtureLabels = fixtures.flatMap { it.activeLoops }
            .associateBy({ Loop.normalizeLabel(it.label) }, { it.id })
        distractors.forEach { distractor ->
            val collision = fixtureLabels[Loop.normalizeLabel(distractor.label)]
            assertNull(
                "Distractor '${distractor.label}' trùng nhãn với loop '$collision' của fixture — " +
                    "đệm nó vào là đổi ĐÁP ÁN chứ không phải đổi quy mô",
                collision,
            )
        }

        // Trùng id thì tệ hơn nữa: `loopsAtScale` lọc theo id, nên một distractor
        // mang id thật sẽ vừa bị loại khỏi phần đệm vừa làm sai số lượng.
        val fixtureIds = fixtures.flatMap { it.activeLoops }.map { it.id }.toSet()
        distractors.forEach {
            assertTrue("Distractor '${it.id}' trùng id với loop của fixture", it.id !in fixtureIds)
        }
    }

    /**
     * Đệm phải TẤT ĐỊNH, nếu không cột "Ổn định" đang đo phép đệm chứ không đo
     * model: ba lượt của cùng một fixture sẽ nhìn thấy ba danh sách khác nhau.
     */
    @Test
    fun `dem loop tat dinh va giu nguyen dap an`() {
        val distractors = loadDistractors()
        val fixture = loadFixtures().first { it.id == "cluster-gym-match" }

        val first = fixture.loopsAtScale(scale = 12, pool = distractors)
        val second = fixture.loopsAtScale(scale = 12, pool = distractors)

        assertEquals("Cùng fixture, cùng quy mô phải ra cùng danh sách", first, second)
        assertEquals(12, first.size)
        assertTrue(
            "Đáp án phải còn trong danh sách sau khi đệm",
            first.any { it.id == fixture.expected.matchedLoopId },
        )
        // Quy mô nhỏ hơn số loop sẵn có thì không cắt bớt: cắt là bỏ mất đáp án.
        assertEquals(fixture.activeLoops.size, fixture.loopsAtScale(scale = 0, pool = distractors).size)
    }

    /**
     * Cũng chạy được không cần key. Tín hiệu "model tự mâu thuẫn" là thứ sẽ được đọc
     * để quyết có dựng lớp phòng vệ mới hay không, nên ba ca biên của nó — id bịa,
     * không id, nhãn rỗng — phải là `null` chứ không phải `false`. Đếm nhầm một trong
     * ba ca đó vào cột "lệch" là thổi phồng đúng con số đang cần đọc chính xác.
     */
    @Test
    fun `tin hieu nhan lech chi noi ve ca co id that va co nhan`() {
        val sent = listOf(
            FixtureLoop("loop-gym", "Tập gym buổi sáng").toLoop(),
            FixtureLoop("loop-mom", "Gọi điện cho mẹ").toLoop(),
        )

        // Chuẩn hoá nhãn, nên hoa/thường và khoảng trắng thừa không tính là lệch:
        // model chép đúng tên loop mà bị chấm là mâu thuẫn thì tín hiệu vô dụng.
        assertEquals(true, signalRow(sent, matchedLoopId = "loop-gym", loopLabel = "  tập   gym buổi sáng ").idLabelAgrees)
        assertEquals(false, signalRow(sent, matchedLoopId = "loop-gym", loopLabel = "Gọi điện cho mẹ").idLabelAgrees)
        assertNull(signalRow(sent, matchedLoopId = "loop-khong-co", loopLabel = "Tập gym buổi sáng").idLabelAgrees)
        assertNull(signalRow(sent, matchedLoopId = null, loopLabel = "Tập gym buổi sáng").idLabelAgrees)
        assertNull(signalRow(sent, matchedLoopId = "loop-gym", loopLabel = "   ").idLabelAgrees)
    }

    /**
     * `null == null` không đủ để gọi là đúng, và run 6b trả giá cho chỗ đó: model trả
     * null cho một entry ngủ trưa — đúng đáp án — rồi đặt tên nó là "Đọc sách kỹ
     * thuật", trùng khít một loop có sẵn, nên bước tra nhãn gắn entry vào đó. Bảng
     * thô khi ấy ghi CORRECT.
     */
    @Test
    fun `noi loop moi ma dat ten mot loop co san khong phai la dung`() {
        val sent = listOf(
            FixtureLoop("loop-gym", "Tập gym buổi sáng").toLoop(),
            FixtureLoop("loop-mom", "Gọi điện cho mẹ").toLoop(),
        )

        assertEquals(
            ClusterOutcome.LABEL_COLLISION,
            signalRow(sent, matchedLoopId = null, loopLabel = "tập gym buổi sáng").clusterOutcome,
        )
        assertEquals(
            ClusterOutcome.CORRECT,
            signalRow(sent, matchedLoopId = null, loopLabel = "Ngủ trưa").clusterOutcome,
        )
        // Nhãn rỗng đi đường `LoopReference.None` — không tra nhãn thì không đụng
        // được vào loop nào, nên đây vẫn là loop mới thật.
        assertEquals(
            ClusterOutcome.CORRECT,
            signalRow(sent, matchedLoopId = null, loopLabel = "  ").clusterOutcome,
        )
        // Khi ĐÁP ÁN là một loop có sẵn thì trả null vẫn là bỏ sót, dù nhãn có trùng
        // khít — bảng thô chấm thứ model nói, còn việc tra nhãn cứu được ca này là
        // câu chuyện của bảng "sau khi app xử lý".
        assertEquals(
            ClusterOutcome.MISSED,
            signalRow(sent, matchedLoopId = null, loopLabel = "Tập gym buổi sáng", expectedLoopId = "loop-gym")
                .clusterOutcome,
        )
    }

    private fun signalRow(
        sent: List<Loop>,
        matchedLoopId: String?,
        loopLabel: String,
        expectedLoopId: String? = null,
    ): CallRow = CallRow(
        fixture = BakeOffFixture(
            id = "signal-probe",
            transcript = "không đi vào phép kiểm này",
            expected = ExpectedVerdict(
                isMaintenance = true,
                stateRetained = true,
                hasFeedbackSignal = false,
                adjustsBasedOnFeedback = false,
                matchedLoopId = expectedLoopId,
            ),
        ),
        sentLoops = sent,
        repeat = 1,
        outcome = Result.success(
            ClassificationOutcome(
                classification = LoopClassification(
                    loopType = LoopType.MAINTENANCE,
                    interventionLevel = null,
                    criteria = GrowthLoopCriteria(true, false, false),
                    summary = "",
                    classifiedByModel = "probe",
                    source = ClassificationSource.LLM,
                ),
                loopLabel = loopLabel,
                matchedLoopId = matchedLoopId,
            ),
        ),
        response = null,
        latencyMs = 0,
    )

    // ---- chấm điểm ----

    private fun buildReport(
        results: List<ModelResult>,
        identity: RunIdentity,
        fixtureCount: Int,
        repeats: Int,
        spentUsd: Double,
        creditBefore: Double?,
        creditAfter: Double?,
    ): String = buildString {
        appendLine("# Bake-off phân loại loop — run ${identity.runId}")
        appendLine()
        appendLine("Chạy lúc ${identity.runAt} trên $fixtureCount fixture, mỗi fixture $repeats lượt.")
        appendLine()
        // Khối này quyết định bảng dưới có so được với run trước hay không. Hai
        // run khác promptHash hoặc fixturesHash là đang đo hai thứ khác nhau —
        // đặt ngay đầu file để không ai so nhầm rồi kết luận sai.
        appendLine("| Danh tính | |")
        appendLine("|---|---|")
        appendLine("| Commit | `${identity.gitSha}` |")
        appendLine("| promptHash | `${identity.promptHash}` |")
        appendLine("| fixturesHash | `${identity.fixturesHash}` |")
        appendLine(
            "| Quy mô danh sách loop | ${
                if (identity.loopScale == 0) {
                    "nguyên bản (0 hoặc 2 tuỳ fixture)"
                } else {
                    "**${identity.loopScale}** loop mỗi lệnh gọi, đệm bằng distractor `${identity.distractorsHash}`"
                }
            } |",
        )
        appendLine()
        // Ba cột lỗi chứ không một, vì ba nhóm đòi ba hành động khác hẳn nhau —
        // xem [ErrorClass]. Gộp làm một cột "Hỏng JSON" là cách run 1 và run 2 đọc
        // nhầm một đợt rate-limit của mistral-nemo thành model kém đi.
        appendLine(
            "| Model | loopType | 3 tiêu chí | interventionLevel | Ổn định | Lỗi ta | Model hỏng | " +
                "NCC bận | Độ trễ TV | Chi phí | /entry | /đáp án |",
        )
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")

        results.filter { it.rows.isNotEmpty() }.forEach { result ->
            val scored = result.rows.filter { it.outcome.isSuccess }
            val errors = result.rows.mapNotNull { it.errorClass }.groupingBy { it }.eachCount()
            val cost = result.rows.sumOf { it.response?.usage?.costUsd ?: 0.0 }
            val stability = result.stability()

            appendLine(
                "| %s | %s | %s | %s | %s | %d | %d | %d | %.1fs | $%.4f | $%.5f | %s |".format(
                    result.model,
                    pct(scored.count { it.loopTypeMatches }, scored.size),
                    pct(scored.sumOf { it.criteriaMatches }, scored.size * 3),
                    pct(scored.count { it.interventionMatches }, scored.size),
                    // Mẫu số là số fixture ĐO ĐƯỢC (có từ 2 lượt trả lời trở lên),
                    // không phải tổng số fixture: một model hỏng gần hết mà "ổn
                    // định 2/2" phải nhìn ra ngay là chưa đo được gì.
                    if (stability.second == 0) "—" else "${stability.first}/${stability.second}",
                    errors[ErrorClass.OURS] ?: 0,
                    errors[ErrorClass.MODEL] ?: 0,
                    errors[ErrorClass.PROVIDER] ?: 0,
                    // Trung vị, không phải trung bình: một lần 60s vì provider treo
                    // kéo lệch hẳn số trung bình của 60 lệnh gọi còn lại.
                    median(result.rows.map { it.latencyMs }) / 1000,
                    cost,
                    cost / result.rows.size,
                    // Mẫu số là số lệnh gọi PARSE ĐƯỢC. Một model rẻ mà hay hỏng
                    // JSON thì `ClassifyWorker` gọi lại, và tiền của những lần hỏng
                    // đó hiện đang tàng hình trong cột `/entry` — đây là chỗ nó
                    // hiện ra. Hai cột bằng nhau nghĩa là không hỏng lần nào.
                    if (scored.isEmpty()) "—" else "$%.5f".format(cost / scored.size),
                ),
            )
        }

        appendLine()
        appendLine(
            "Cột lỗi: **Lỗi ta** = schema bị từ chối / bị cắt token → sửa code · " +
                "**Model hỏng** = JSON không đọc được, từ chối, không có endpoint làm được → loại model · " +
                "**NCC bận** = 429/5xx/timeout → chạy lại.",
        )
        appendLine()
        appendLine(
            "Cột giá: **/entry** = chi phí mỗi lệnh gọi · **/đáp án** = chi phí mỗi câu trả lời " +
                "dùng được, tức đã tính cả tiền trả cho những lần hỏng phải gọi lại. Khoảng cách " +
                "giữa hai cột chính là thuế mà một model hay hỏng JSON bắt ta trả.",
        )
        appendLine()
        appendLine("Tổng đã tiêu trong lượt chạy này: **$%.4f**.".format(spentUsd))
        if (creditBefore != null && creditAfter != null) {
            appendLine("Credit OpenRouter: \$%.4f → \$%.4f.".format(creditBefore, creditAfter))
        }

        appendLine()
        appendLine("## Gom cụm loop")
        appendLine()
        // Bảng riêng chứ không thêm cột vào bảng trên: đây là câu hỏi khác, với
        // mẫu số khác. Bước 4 của prompt (gom entry vào loop đã có) là chỗ duy
        // nhất trong toàn bộ đường phân loại mà model được phép tham chiếu tới
        // dữ liệu có sẵn, và cũng là chỗ nó hay bịa nhất.
        appendLine("| Model | Khớp đúng | Bỏ sót | Khớp nhầm | **Bịa id** | Nhãn đụng |")
        appendLine("|---|---|---|---|---|---|")
        results.filter { it.rows.isNotEmpty() }.forEach { result ->
            val cluster = result.rows.mapNotNull { it.clusterOutcome }
            val counts = cluster.groupingBy { it }.eachCount()
            appendLine(
                "| %s | %s | %d | %d | %d | %d |".format(
                    result.model,
                    pct(counts[ClusterOutcome.CORRECT] ?: 0, cluster.size),
                    counts[ClusterOutcome.MISSED] ?: 0,
                    counts[ClusterOutcome.WRONG_MATCH] ?: 0,
                    counts[ClusterOutcome.INVENTED] ?: 0,
                    counts[ClusterOutcome.LABEL_COLLISION] ?: 0,
                ),
            )
        }
        appendLine()
        appendLine(
            "**Bịa id** = trả về một id KHÔNG nằm trong danh sách vừa gửi. Đây là thứ " +
                "`ClassifyWorker.resolveLoop` sinh ra để chống; cột này là con số đầu tiên nói " +
                "lớp phòng vệ đó có cần thật hay không. **Bỏ sót** = trả null trong khi lẽ ra " +
                "phải khớp, hậu quả là một loop trùng. **Khớp nhầm** = khớp vào loop khác, " +
                "hậu quả nặng hơn vì làm bẩn `LoopHealth` của cả hai loop.",
        )
        appendLine()
        appendLine(
            "**Nhãn đụng** = nói \"loop mới\" đúng như đáp án nhưng đặt cho nó nhãn của một " +
                "loop đang có trong danh sách, nên bước tra nhãn sẽ gắn entry vào loop đó. " +
                "Tách khỏi **Khớp đúng** từ run 7 — trước đó nó nằm im trong cột ấy, và vì vậy " +
                "**cột Khớp đúng thô của run ≥7 không so được với run 1–6** dù prompt lẫn nhãn " +
                "không đổi.",
        )

        appendLine()
        appendLine("## Gom cụm loop — SAU khi app xử lý")
        appendLine()
        // Bảng trên chấm thứ model NÓI; các bảng dưới chấm thứ người dùng thật sự
        // NHẬN. Chúng khác nhau vì giữa hai bên có `resolveLoopReference` và bước
        // tra nhãn chuẩn hoá. Trước run 5 chưa có bảng này, nên mọi con số gom cụm
        // đã công bố đều đang phạt model nặng hơn thực tế.
        appendLine(
            "Một bảng cho mỗi [InventedIdPolicy] — cùng bộ response thô, chỉ khác hàm thuần " +
                "chấm sau đó, nên phép so sánh này nằm gọn trong một lượt chạy và **không** bị " +
                "`promptHash`/`fixturesHash` đổi làm mất hiệu lực.",
        )
        InventedIdPolicy.entries.forEach { policy ->
            appendLine()
            val marker = if (policy == InventedIdPolicy.SHIPPED) " *(đang ship)*" else ""
            appendLine("### `$policy`$marker")
            appendLine()
            appendLine("| Model | Khớp đúng | Bỏ sót | **Khớp nhầm** |")
            appendLine("|---|---|---|---|")
            results.filter { it.rows.isNotEmpty() }.forEach { result ->
                val cluster = result.rows.mapNotNull { it.appClusterOutcome(policy) }
                val counts = cluster.groupingBy { it }.eachCount()
                appendLine(
                    "| %s | %s | %d | %d |".format(
                        result.model,
                        pct(counts[AppClusterOutcome.CORRECT] ?: 0, cluster.size),
                        counts[AppClusterOutcome.MISSED] ?: 0,
                        counts[AppClusterOutcome.WRONG_MATCH] ?: 0,
                    ),
                )
            }
        }
        appendLine()
        appendLine(
            "Không có cột **Bịa id** ở đây, và đó là cả cấu tạo của bảng: mọi id bịa đã bị " +
                "chính sách xử lý xong trước khi tới được dữ liệu. Nhưng **đừng đọc chênh lệch " +
                "giữa hai bảng như phần lỗi mà lớp phòng vệ cứu được** — run 5b chứng minh câu " +
                "đó sai ở quy mô 30: bước tra nhãn tự nó cũng là một cơ chế khớp, nên nó vừa cứu " +
                "vừa tự sinh thêm khớp nhầm. Ma trận ngay dưới mới là chỗ đọc được cả hai chiều.",
        )

        // Run 6 công bố ba bảng chính sách như ba phép đo, rồi mới phát hiện
        // `TRUST_LABEL_WHEN_SHORT` trùng khít `TRUST_LABEL` ở lượt quy mô 0 và trùng
        // khít `NEW_LOOP` ở hai lượt còn lại — ngưỡng `SHORT_LIST_MAX` không nằm giữa
        // quy mô nào đã chạy. Ba cột giống hệt nhau vẫn trông y như ba con số độc lập,
        // nên chỗ đó phải do máy nói ra chứ không chờ ai đối chiếu từng ô.
        val outcomeVectors = InventedIdPolicy.entries.associateWith { policy ->
            results.flatMap { it.rows }.map { it.appClusterOutcome(policy) }
        }
        val collapsed = InventedIdPolicy.entries.flatMapIndexed { index, policy ->
            InventedIdPolicy.entries.drop(index + 1)
                .filter { outcomeVectors[policy] == outcomeVectors[it] }
                .map { policy to it }
        }
        appendLine()
        if (collapsed.isEmpty()) {
            appendLine("Ba chính sách cho ra kết cục khác nhau trong lượt chạy này.")
        } else {
            collapsed.forEach { (a, b) ->
                appendLine(
                    "⚠️ `$a` và `$b` cho ra **kết cục giống hệt nhau ở từng lệnh gọi** trong lượt " +
                        "chạy này: hai cột nhưng một phép đo. Quy mô danh sách đã chọn không rơi " +
                        "vào khoảng hai chính sách khác nhau — ngưỡng là " +
                        "`SHORT_LIST_MAX = ${InventedIdPolicy.SHORT_LIST_MAX}`.",
                )
            }
        }

        appendLine()
        appendLine("## Ma trận chuyển: thô → sau khi app xử lý")
        appendLine()
        // Run 5 phải đếm tay từ `calls.jsonl` mới thấy được ca `INVENTED → WRONG_MATCH`,
        // và đó là phát hiện lớn nhất của cả lượt chạy. Một phát hiện phải đếm tay
        // mới thấy thì lượt sau sẽ không ai thấy — nên nó thành bảng do máy sinh.
        appendLine(
            "Ô đáng nhìn nhất **không** phải đường chéo mà là `INVENTED → WRONG_MATCH`: " +
                "chính sách nhận vào một id vô nghĩa và trả ra một tham chiếu sai *có thật*, " +
                "tức nó vừa biến một lỗi nhìn thấy được thành một lỗi không ai phát hiện ra.",
        )
        InventedIdPolicy.entries.forEach { policy ->
            val transitions = results.flatMap { it.rows }
                .mapNotNull { row ->
                    val raw = row.clusterOutcome ?: return@mapNotNull null
                    val after = row.appClusterOutcome(policy) ?: return@mapNotNull null
                    raw to after
                }
                .groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }
            appendLine()
            appendLine("### `$policy`")
            appendLine()
            appendLine("| Thô | → Sau app | Số lần |")
            appendLine("|---|---|---|")
            transitions.forEach { (transition, count) ->
                val (raw, after) = transition
                // [ClusterOutcome.LABEL_COLLISION] cũng ra WRONG_MATCH, nhưng theo
                // ĐỊNH NGHĨA: bảng thô đã gọi tên ca đó rồi. In đậm một ô tất yếu là
                // làm loãng đúng thứ chữ đậm sinh ra để chỉ — ca bảng thô nói không
                // sao mà người dùng vẫn nhận entry gắn nhầm.
                val emphasise = after == AppClusterOutcome.WRONG_MATCH &&
                    raw != ClusterOutcome.WRONG_MATCH &&
                    raw != ClusterOutcome.LABEL_COLLISION
                val row = if (emphasise) "| **%s** | **%s** | **%d** |" else "| %s | %s | %d |"
                appendLine(row.format(raw, after, count))
            }
        }

        appendLine()
        appendLine("## Nhãn có tố giác được id sai không")
        appendLine()
        // Bảng này hỏi về đúng khoảng mà mọi lớp phòng vệ hiện có đều mù: id CÓ THẬT
        // nhưng sai loop. `resolveLoopReference` không thể chạm tới nó theo cấu tạo —
        // một id thật không phân biệt được với một id đúng — và nó lại là kiểu hỏng
        // duy nhất tăng theo quy mô danh sách (0 → 1 → 5 ở run 6).
        appendLine(
            "Chỉ tính lệnh gọi trả về một id **có thật**. Prompt bắt khớp vào loop có sẵn " +
                "thì phải chép nguyên nhãn của loop đó, nên **nhãn lệch = model tự mâu thuẫn** — " +
                "một tín hiệu cục bộ, không cần gọi thêm và không cần biết đáp án. Cột cuối là " +
                "chỗ nó có ích; cột \"lệch → đúng\" là giá phải trả nếu đem tín hiệu này ra dùng.",
        )
        appendLine()
        appendLine("| Model | Nhãn khớp → đúng | Nhãn khớp → nhầm | Nhãn lệch → đúng | **Nhãn lệch → nhầm** |")
        appendLine("|---|---|---|---|---|")

        // (nhãn có khớp id không) → (kết cục thô có đúng không). Lệnh gọi hỏng, không
        // id, id bịa và nhãn rỗng đều rơi ra ngoài — xem [CallRow.idLabelAgrees].
        fun List<CallRow>.idLabelSignal(): List<Pair<Boolean, Boolean>> = mapNotNull { row ->
            val agrees = row.idLabelAgrees ?: return@mapNotNull null
            val correct = when (row.clusterOutcome) {
                ClusterOutcome.CORRECT -> true
                ClusterOutcome.WRONG_MATCH -> false
                // Id có thật thì chỉ ra được hai kết cục trên; hai cái còn lại đã bị
                // `idLabelAgrees` loại từ trước.
                else -> return@mapNotNull null
            }
            agrees to correct
        }

        val perModelSignal = results.filter { it.rows.isNotEmpty() }
            .map { it.model to it.rows.idLabelSignal() }
        perModelSignal.forEach { (model, signal) ->
            appendLine(
                "| %s | %d | %d | %d | %d |".format(
                    model,
                    signal.count { it.first && it.second },
                    signal.count { it.first && !it.second },
                    signal.count { !it.first && it.second },
                    signal.count { !it.first && !it.second },
                ),
            )
        }

        val allSignal = perModelSignal.flatMap { it.second }
        appendLine(
            "| **Tổng** | **%d** | **%d** | **%d** | **%d** |".format(
                allSignal.count { it.first && it.second },
                allSignal.count { it.first && !it.second },
                allSignal.count { !it.first && it.second },
                allSignal.count { !it.first && !it.second },
            ),
        )
        appendLine()
        // Con số mỗi model quá nhỏ để đọc riêng (run 6c: 5 ca khớp nhầm trên CẢ bảng),
        // nên hai câu dưới đây tính trên tổng — và nói thẳng cả hai chiều, vì một tín
        // hiệu bắt được 5/5 mà báo động nhầm 200 lần thì không dùng được.
        val wrong = allSignal.count { !it.second }
        val caught = allSignal.count { !it.first && !it.second }
        val correct = allSignal.count { it.second }
        val falseAlarms = allSignal.count { !it.first && it.second }
        if (wrong == 0) {
            appendLine("Chưa có ca khớp nhầm nào với id có thật, nên lượt chạy này không nói được gì về tín hiệu.")
        } else {
            appendLine(
                "Bắt được **$caught/$wrong** ca khớp nhầm. Đổi lại báo động nhầm " +
                    "**$falseAlarms/$correct** ca vốn đã khớp đúng.",
            )
        }

        appendLine()
        appendLine("### Nếu đem tín hiệu đó ra DÙNG")
        appendLine()
        // Bảng trên nói tín hiệu kêu đúng chỗ nào; bảng này nói cái giá của việc
        // nghe nó. Run 7 chỉ trả lời được câu đầu, và một tín hiệu chưa biết phải
        // làm gì khi nó kêu thì chưa phải một lớp phòng vệ.
        appendLine(
            "Cùng bộ response thô, chỉ khác [ConflictingLabelPolicy] áp sau đó — nên bảng này " +
                "**không tốn thêm lệnh gọi nào** và nằm gọn trong một lượt chạy. Cột **Khớp nhầm** " +
                "là ca nặng nhất: entry nằm trong một loop có thật nhưng sai, không màn hình nào " +
                "bày ra để sửa. **Bỏ sót** chỉ đẻ ra một loop trùng, gộp tay được.",
        )
        appendLine()
        appendLine("| Chính sách | Khớp đúng | Bỏ sót | **Khớp nhầm** |")
        appendLine("|---|---|---|---|")
        ConflictingLabelPolicy.entries.forEach { labelPolicy ->
            val cluster = results.flatMap { it.rows }
                .mapNotNull { it.appClusterOutcome(InventedIdPolicy.SHIPPED, labelPolicy) }
            val counts = cluster.groupingBy { it }.eachCount()
            val marker = if (labelPolicy == ConflictingLabelPolicy.SHIPPED) " *(đang ship)*" else ""
            appendLine(
                "| `%s`%s | %d | %d | %d |".format(
                    labelPolicy,
                    marker,
                    counts[AppClusterOutcome.CORRECT] ?: 0,
                    counts[AppClusterOutcome.MISSED] ?: 0,
                    counts[AppClusterOutcome.WRONG_MATCH] ?: 0,
                ),
            )
        }
        appendLine()
        // Cùng lý do như cảnh báo của InventedIdPolicy: ba dòng giống hệt nhau vẫn
        // trông y như ba phép đo.
        val labelVectors = ConflictingLabelPolicy.entries.associateWith { labelPolicy ->
            results.flatMap { it.rows }
                .map { it.appClusterOutcome(InventedIdPolicy.SHIPPED, labelPolicy) }
        }
        val labelCollapsed = ConflictingLabelPolicy.entries.flatMapIndexed { index, policy ->
            ConflictingLabelPolicy.entries.drop(index + 1)
                .filter { labelVectors[policy] == labelVectors[it] }
                .map { policy to it }
        }
        labelCollapsed.forEach { (a, b) ->
            appendLine(
                "⚠️ `$a` và `$b` cho ra **kết cục giống hệt nhau ở từng lệnh gọi** trong lượt chạy " +
                    "này — hoặc không có ca nhãn lệch nào, hoặc nhãn model viết ra không trùng " +
                    "loop nào nên tra nhãn với tạo loop mới ra cùng một chỗ.",
            )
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
        // Gắn nhãn nhóm vào từng message: cùng một model thường hỏng theo nhiều
        // kiểu cùng lúc (gpt-oss-20b ở run 2 vừa bị cắt token vừa trả JSON sai
        // hình dạng), và nhìn con số ở bảng trên thì không biết dòng nào là dòng nào.
        results.forEach { result ->
            val byClass = result.rows
                .mapNotNull { row -> row.outcome.exceptionOrNull()?.let { row.errorClass to it.message } }
                .groupBy({ it.first }, { it.second })
            if (byClass.isEmpty()) return@forEach

            appendLine("- **${result.model}**")
            byClass.forEach { (errorClass, messages) ->
                appendLine("  - `$errorClass` (${messages.size}): ${messages.distinct().joinToString("; ")}")
            }
        }
    }

    private fun pct(hits: Int, total: Int): String =
        if (total == 0) "—" else "%.0f%%".format(hits * 100.0 / total)

    /**
     * Trung vị thật. `docs/analytics.md` §2 mục 6 đã bắt được đúng lỗi gọi trung
     * bình là "median" ở `LlmCallDao` — đừng lặp lại nó ở đây, nhất là với độ trễ
     * vốn có đuôi rất dài.
     */
    private fun median(values: List<Long>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid].toDouble()
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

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
                        loopScale = identity.loopScale,
                        sentLoopCount = row.sentLoops.size,
                        provider = LlmProvider.OPENROUTER.name,
                        model = result.model,
                        fixtureId = row.fixture.id,
                        repeat = row.repeat,
                        costUsd = row.response?.usage?.costUsd,
                        inputTokens = row.response?.usage?.inputTokens,
                        outputTokens = row.response?.usage?.outputTokens,
                        cachedInputTokens = row.response?.usage?.cachedInputTokens,
                        reasoningTokens = row.response?.usage?.reasoningTokens,
                        latencyMs = row.latencyMs,
                        loopTypeCorrect = row.outcome.getOrNull()?.let { row.loopTypeMatches },
                        criteriaCorrect = row.outcome.getOrNull()?.let { row.criteriaMatches },
                        interventionCorrect = row.outcome.getOrNull()?.let { row.interventionMatches },
                        loopLabel = row.outcome.getOrNull()?.loopLabel,
                        matchedLoopId = row.rawMatchedLoopId,
                        matchedLoopLabel = row.pickedLoop?.label,
                        expectedLoopId = row.fixture.expected.matchedLoopId,
                        idLabelAgrees = row.idLabelAgrees,
                        cluster = row.clusterOutcome?.name,
                        // `appCluster` giữ nghĩa cũ — kết cục theo chính sách ĐANG
                        // SHIP — để các công thức `jq` đã ghi trong README còn chạy
                        // được trên cả dòng cũ lẫn dòng mới.
                        appCluster = row.appClusterOutcome(InventedIdPolicy.SHIPPED)?.name,
                        appClusterByPolicy = InventedIdPolicy.entries
                            .mapNotNull { policy -> row.appClusterOutcome(policy)?.let { policy.name to it.name } }
                            .toMap()
                            .takeIf { it.isNotEmpty() },
                        // Hai bản đồ rời nhau chứ không phải tích 3×3: hai chính sách
                        // nói về hai ca rời nhau, nên chín tổ hợp chỉ làm dòng log to
                        // gấp ba mà không thêm một sự thật nào.
                        appClusterByLabelPolicy = ConflictingLabelPolicy.entries
                            .mapNotNull { p ->
                                row.appClusterOutcome(InventedIdPolicy.SHIPPED, p)?.let { p.name to it.name }
                            }
                            .toMap()
                            .takeIf { it.isNotEmpty() },
                        error = row.outcome.exceptionOrNull()?.message?.take(300),
                        errorClass = row.errorClass?.name,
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

    private fun loadDistractors(): List<FixtureLoop> =
        json.decodeFromString(readResource("bakeoff/distractor-loops.json"))

    /**
     * `BAKEOFF_FIXTURES=cluster-,decay-guitar` — lọc theo tiền tố id.
     *
     * Có mặt để chạy lại một nhóm fixture mà không phải trả tiền cho cả bảng: câu
     * hỏi về gom cụm chỉ cần 6 fixture, và bắt nó kéo theo 20 fixture còn lại là
     * nhân bốn hoá đơn cho cùng một câu trả lời.
     */
    private fun List<BakeOffFixture>.filterByEnv(): List<BakeOffFixture> {
        val prefixes = System.getenv("BAKEOFF_FIXTURES")
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: return this
        return filter { fixture -> prefixes.any { fixture.id.startsWith(it) } }
    }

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

        /**
         * Kết luận số một của run 2: *không kết luận gì từ một lượt chạy*. Cùng
         * prompt, cùng nhãn, mà `gemini-2.5-flash-lite` ra 0/20 hỏng + 88% tiêu chí
         * ở run 1, rồi 1/20 hỏng + 95% ở run 2.
         *
         * Ba là mức tối thiểu để phân biệt "ổn định" với "may": hai lượt trùng nhau
         * vẫn có thể là trùng hợp, ba lượt thì bắt đầu nói được điều gì đó. Cả bảng
         * chạy ba lượt vẫn chỉ khoảng $0.03.
         */
        const val DEFAULT_REPEATS = 3

        /**
         * Không đệm — mỗi fixture đi với đúng `activeLoops` của chính nó (0 hoặc 2).
         *
         * Mặc định phải tái tạo được run 4 nguyên vẹn, nếu không thì mọi so sánh
         * với lượt chạy trước đều hỏng ngay từ mặc định. `BAKEOFF_LOOP_SCALE=30`
         * mới bật phần đệm.
         */
        const val NO_PADDING = 0

        /**
         * Quy mô lớn nhất từng đem ra chạy. Guard đòi pool đệm nổi tới đây cho MỌI
         * fixture; đẩy `BAKEOFF_LOOP_SCALE` cao hơn số này thì phải viết thêm
         * distractor trước, và test sẽ nói ra điều đó thay vì lặng lẽ đệm thiếu.
         */
        const val MAX_TESTED_SCALE = 30
    }
}

/**
 * Đệm danh sách loop lên [scale] phần tử bằng distractor.
 *
 * Run 4 tìm ra cơ chế chứ không chỉ tần suất: model **bóp méo một danh sách có
 * thật** chứ không bịa id từ hư không — cả ba lần bịa đều rơi vào fixture có danh
 * sách, còn ~360 lệnh gọi với `(none yet)` thì không lần nào. Nghĩa là rủi ro đi
 * theo số loop đang hoạt động, và 0.6% đo được là con số **của quy mô 2 loop**.
 * Người dùng thật sau vài tháng có hàng chục.
 *
 * Đệm cả fixture đang rỗng, và đó mới là phần đáng giá nhất: 20 fixture đáng lẽ
 * tạo loop mới, khi đứng trước 30 ứng viên, là phép thử trực tiếp cho cột "Khớp
 * nhầm" — ca duy nhất mà `resolveLoopReference` không thể đỡ.
 *
 * TẤT ĐỊNH theo `fixture.id`: đệm ngẫu nhiên lại mỗi lượt thì cột "Ổn định" đang
 * đo phép đệm chứ không đo model. Trộn chứ không nối đuôi, để đáp án đúng không
 * luôn nằm đầu danh sách — vị trí là thứ model rất nhạy.
 */
private fun BakeOffFixture.loopsAtScale(scale: Int, pool: List<FixtureLoop>): List<Loop> {
    val real = activeLoops
    if (scale <= real.size) return real.map { it.toLoop() }

    val seeded = Random(id.hashCode())
    val realIds = real.map { it.id }.toSet()
    // Lọc [BakeOffFixture.bannedDistractorLabels] ở ĐÂY chứ không chỉ khẳng định
    // trong guard test: một distractor gần nghĩa phải thật sự không đi vào lệnh
    // gọi thì con số khớp nhầm mới sạch.
    val banned = bannedDistractorLabels.map { Loop.normalizeLabel(it) }.toSet()
    val filler = pool
        .filterNot { it.id in realIds || Loop.normalizeLabel(it.label) in banned }
        .shuffled(seeded)
        .take(scale - real.size)
    return (real + filler).shuffled(seeded).map { it.toLoop() }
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
    /**
     * Số loop gửi kèm mỗi lệnh gọi sau khi đệm; 0 = không đệm.
     *
     * Ở cùng hạng với hai hash trên và vì cùng lý do: hai lượt chạy khác quy mô
     * danh sách đang hỏi model một câu khó khác hẳn nhau. Thiếu trường này thì
     * chúng trông như so được với nhau — đúng cái sai mà promptHash/fixturesHash
     * sinh ra để chặn.
     */
    val loopScale: Int,
    val distractorsHash: String,
) {
    override fun toString() =
        "run $runId · commit $gitSha · prompt $promptHash · fixtures $fixturesHash · quy mô $loopScale"

    companion object {
        fun of(sampleTranscript: String, loopScale: Int): RunIdentity {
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
                fixturesHash = sha8(resourceText("bakeoff/fixtures.json")),
                loopScale = loopScale,
                distractorsHash = sha8(resourceText("bakeoff/distractor-loops.json")),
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

        private fun resourceText(path: String): String =
            checkNotNull(RunIdentity::class.java.classLoader?.getResourceAsStream(path))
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
    /** Quy mô đặt ra cho lượt chạy; 0 = không đệm. Dòng ghi trước run 5 thiếu key này. */
    val loopScale: Int,
    /** Số loop THẬT SỰ gửi trong lệnh gọi này — khác loopScale ở fixture rỗng khi không đệm. */
    val sentLoopCount: Int,
    val provider: String,
    val model: String,
    val fixtureId: String,
    /** Lượt thứ mấy của cùng fixture+model. Dòng ghi trước khi có repeats thiếu key này. */
    val repeat: Int,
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
    /**
     * Nhãn loop model đặt. Có mặt ở đây vì thiếu nó thì không dựng lại được cột
     * `appCluster` từ file này — bước tra nhãn chuẩn hoá cần đúng chuỗi đó.
     */
    val loopLabel: String?,
    /**
     * Id model trả về, THÔ — chưa qua [InventedIdPolicy] hay bước tra nhãn.
     *
     * Thiếu nó thì `cluster` là một chữ đã chấm xong mà không truy ngược được: run 6
     * phải mở lại từng response bằng tay mới thấy được 5 ca khớp nhầm trỏ vào
     * distractor nào. Có mặt từ run 7; dòng của run 1–6 không có khoá này.
     */
    val matchedLoopId: String?,
    /**
     * Nhãn của loop mà [matchedLoopId] trỏ tới **trong danh sách đã gửi** — khác hẳn
     * [loopLabel] là nhãn model tự viết ra. null khi không có id, id bịa, hoặc lệnh
     * gọi hỏng.
     *
     * Ghi cả nhãn chứ không chỉ id vì `sentLoops` không dựng lại được từ file này:
     * nó phụ thuộc `fixtures.json` + `distractor-loops.json` tại đúng hash của lượt
     * chạy đó, mà hai file ấy còn đổi tiếp.
     */
    val matchedLoopLabel: String?,
    /** Đáp án tại thời điểm chạy. `fixturesHash` nói nhãn có đổi không, cột này nói nó là gì. */
    val expectedLoopId: String?,
    /** Xem [CallRow.idLabelAgrees] — tín hiệu "model tự mâu thuẫn". */
    val idLabelAgrees: Boolean?,
    /** CORRECT / MISSED / WRONG_MATCH / INVENTED, null khi lệnh gọi hỏng. */
    val cluster: String?,
    /**
     * Kết cục sau `resolveLoopReference` + tra nhãn — thứ người dùng thật sự nhận,
     * theo chính sách **đang ship**. Nghĩa của khoá này cố định như vậy để đổi mặc
     * định không âm thầm đổi nghĩa cả file lịch sử.
     */
    val appCluster: String?,
    /**
     * Cùng câu hỏi, chấm theo cả ba [InventedIdPolicy]. Có mặt từ run 6 trở đi;
     * dòng của run 1–5 không có khoá này.
     */
    val appClusterByPolicy: Map<String, String>? = null,
    /**
     * Cùng câu hỏi, chấm theo cả ba [ConflictingLabelPolicy] ở ca id thật mà nhãn
     * lệch. Có mặt từ run 8; dòng của run 1–7 không có khoá này.
     */
    val appClusterByLabelPolicy: Map<String, String>? = null,
    val error: String?,
    /** OURS / MODEL / PROVIDER, null khi lệnh gọi thành công — xem [ErrorClass]. */
    val errorClass: String?,
)

@Serializable
data class BakeOffFixture(
    val id: String,
    val transcript: String,
    /** Vì sao nhãn dưới đây là đúng — để người sửa nhãn sau này không phải đoán */
    val note: String = "",
    /**
     * Loop "đã có" gửi kèm entry này, đúng như app gửi ở bước 4 của prompt.
     *
     * Mặc định rỗng nên 20 fixture đầu tiên không phải sửa — và với chúng, danh
     * sách rỗng biến mọi `matchedLoopId` khác null thành id bịa, tức là chúng
     * cũng đang đo bước gom cụm mà không tốn thêm gì.
     */
    val activeLoops: List<FixtureLoop> = emptyList(),
    /**
     * Distractor **cấm** đệm vào riêng fixture này, so theo nhãn chuẩn hoá.
     *
     * Guard trùng-nhãn-chính-xác không đủ, và run 5b trả giá cho chỗ đó: transcript
     * `maintenance-dishes` là *"tối nay **nấu cơm** ăn, rửa bát..."*, nên distractor
     * "Nấu ăn cuối tuần" không chỉ gần nghĩa mà khớp cả mặt chữ — 4 trong 5 ca khớp
     * nhầm của cả lượt chạy rơi vào đúng cặp đó. Khi hai loop cùng đúng thì model
     * chọn cái nào cũng bị chấm sai, và bảng đang đo cách viết distractor chứ không
     * đo model.
     *
     * Cấm theo fixture chứ không xoá khỏi pool: "Nấu ăn cuối tuần" chỉ độc với vài
     * fixture, bỏ hẳn là phí một distractor cho 20-mấy fixture còn lại.
     */
    val bannedDistractorLabels: List<String> = emptyList(),
    val expected: ExpectedVerdict,
)

@Serializable
data class FixtureLoop(val id: String, val label: String) {
    /** `createdAt` không đi vào prompt (chỉ `[id] label` đi), nên giá trị nào cũng được. */
    fun toLoop(): Loop = Loop(
        id = id,
        label = label,
        createdAt = Instant.EPOCH,
        status = LoopStatus.ACTIVE,
    )
}

/**
 * Năm kết cục của bước gom cụm, và chúng KHÔNG cùng mức độ tệ.
 *
 * [INVENTED] là cột đáng nhìn nhất: nó đo trực tiếp thứ mà
 * `ClassifyWorker.resolveLoop` sinh ra để chống — một id không nằm trong danh
 * sách vừa gửi đi. Cho tới trước lượt chạy này chưa có con số nào nói nó xảy ra
 * thường xuyên tới mức nào, nên lớp phòng vệ đó được viết hoàn toàn theo linh cảm.
 *
 * [MISSED] chỉ tạo ra một loop trùng — người dùng gộp tay được. [WRONG_MATCH]
 * tệ hơn: entry bị nhét vào nhầm loop và làm bẩn `LoopHealth` của cả hai.
 */
private enum class ClusterOutcome {
    CORRECT,
    MISSED,
    WRONG_MATCH,
    INVENTED,

    /**
     * Model nói "loop mới" đúng như đáp án, nhưng **đặt cho nó nhãn của một loop
     * đang có trong danh sách vừa gửi**.
     *
     * Tách khỏi [CORRECT] từ run 7 vì gộp vào là chấm quá rộng lượng: id null đúng
     * thật, nhưng nhãn mới là thứ quyết định entry rơi vào đâu, và bước tra nhãn sẽ
     * gắn nó vào loop có sẵn đó. Run 6b bắt được ca đầu tiên — `gpt-oss-20b` trả
     * null cho một entry ngủ trưa rồi gọi nó là "Đọc sách kỹ thuật", trùng khít một
     * distractor — và bảng thô khi ấy ghi CORRECT.
     *
     * Tách khỏi [WRONG_MATCH] vì đó là chuyện khác: [WRONG_MATCH] là model *chọn*
     * một id sai. Gộp hai cái làm một sẽ xoá mất ô `CORRECT → WRONG_MATCH` của ma
     * trận chuyển, tức xoá đúng phát hiện đã sinh ra biến thể này.
     *
     * Hệ quả phải nhớ khi đọc bảng: cột "Khớp đúng" thô của run ≥7 **không so được**
     * với run 1–6, vì một phần ca cũ tính là đúng nay tách sang đây. Đây là lần đầu
     * `gitSha` một mình làm mất tính so sánh mà `promptHash`/`fixturesHash` không hề
     * đổi.
     */
    LABEL_COLLISION,
}

/**
 * Ba kết cục còn lại SAU khi app xử lý xong. Không có `INVENTED`: [InventedIdPolicy]
 * đã giải quyết xong ca đó trước khi tới được đây.
 *
 * [WRONG_MATCH] là ca nặng nhất — entry nằm trong một loop có thật nhưng sai, nên
 * không có màn hình nào bày nó ra để mà sửa, khác hẳn [MISSED] chỉ đẻ ra một loop
 * trùng mà người dùng gộp tay được.
 *
 * Đừng đọc nó như "ca lớp phòng vệ không đỡ được": run 5b đo được lớp phòng vệ
 * **tự sinh ra** ca này ở quy mô 30, chứ không chỉ để lọt.
 */
private enum class AppClusterOutcome { CORRECT, MISSED, WRONG_MATCH }

@Serializable
data class ExpectedVerdict(
    val isMaintenance: Boolean,
    val stateRetained: Boolean,
    val hasFeedbackSignal: Boolean,
    val adjustsBasedOnFeedback: Boolean,
    val interventionLevel: String? = null,
    /** null = phải tạo loop mới. Phải là một id có trong `activeLoops` của chính fixture. */
    val matchedLoopId: String? = null,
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

/**
 * Ba lớp lỗi, đặt tên theo VIỆC PHẢI LÀM chứ không theo ai có lỗi — vì đó mới là
 * thứ bảng kết quả cần trả lời.
 *
 * Run 1 và run 2 gộp cả ba vào một cột "Hỏng JSON", và hậu quả đã đo được: một
 * đợt rate-limit upstream của `mistral-nemo` (16/20 hỏng) trông y hệt một model
 * tệ đi, trong khi bug schema thật của ta thì chìm lẫn vào giữa.
 *
 * Cố tình KHÔNG dùng lại `LlmException.isTerminal`: đó là trục "worker có nên
 * thử lại không", trục khác hẳn. `EmptyContent` thử lại được nhưng là model kém;
 * `Truncated` không thử lại được nhưng là lỗi cấu hình của ta.
 */
private enum class ErrorClass {
    /** Schema bị từ chối, response bị cắt, cấu hình sai → sửa code. */
    OURS,

    /** JSON không đọc được, model từ chối, không endpoint nào làm được → loại model. */
    MODEL,

    /** 429, 5xx, mạng đứt → chạy lại, đừng kết luận gì. */
    PROVIDER,
}

private fun classifyError(error: Throwable): ErrorClass = when (error) {
    // Bị cắt token là trần cấu hình của ta, không phải model kém — run 1 đã chứng
    // minh: cả hai model bị cắt vẫn đạt 100% loopType trên phần chạy được.
    is LlmException.Truncated,
    is LlmException.Unauthorized,
    is LlmException.OutOfCredit,
    is LlmException.NotConfigured,
    -> ErrorClass.OURS

    is LlmException.Refused, is LlmException.EmptyContent -> ErrorClass.MODEL

    is LlmException.Transport -> when (error.status) {
        // 400 gần như luôn là schema của ta bị từ chối.
        400 -> ErrorClass.OURS
        // 404 của OpenRouter = "No endpoints found that can handle the requested
        // parameters", tức `require_parameters` từ chối route. Chạy lại vô ích;
        // hành động đúng là bỏ model khỏi models.txt.
        404 -> ErrorClass.MODEL
        // null = lỗi tầng dưới (mạng đứt, timeout) — cũng là thứ tự hết.
        null -> ErrorClass.PROVIDER
        else -> ErrorClass.PROVIDER
    }

    // Còn lại là SerializationException từ parseClassificationResponse: model trả
    // JSON cụt hoặc thiếu key.
    else -> ErrorClass.MODEL
}

private data class ModelResult(val model: String, val rows: List<CallRow>) {

    /**
     * (số fixture cho cùng một `loopType` ở mọi lượt, số fixture ĐO ĐƯỢC).
     *
     * "Đo được" là có từ hai lượt trả lời được trở lên. Một lượt duy nhất không
     * nói gì về độ ổn định, và gộp nó vào tử số sẽ biến một model hỏng gần hết
     * thành "ổn định 100%" — đúng kiểu ngộ nhận mà run 2 đã mắc.
     */
    fun stability(): Pair<Int, Int> {
        val measurable = rows
            .filter { it.outcome.isSuccess }
            .groupBy { it.fixture.id }
            .filterValues { it.size >= 2 }
        val stable = measurable.count { (_, calls) ->
            calls.map { it.outcome.getOrNull()?.classification?.loopType }.distinct().size == 1
        }
        return stable to measurable.size
    }
}

private data class CallRow(
    val fixture: BakeOffFixture,
    /** Đúng danh sách loop đã đi vào user message của lệnh gọi này. */
    val sentLoops: List<Loop>,
    val repeat: Int,
    val outcome: Result<ClassificationOutcome>,
    val response: LlmResponse?,
    val latencyMs: Long,
) {
    val errorClass: ErrorClass? get() = outcome.exceptionOrNull()?.let(::classifyError)

    /** Id model trả về, chưa qua lớp phòng vệ nào. */
    val rawMatchedLoopId: String? get() = outcome.getOrNull()?.matchedLoopId

    /** Loop mà id đó trỏ tới trong danh sách ĐÃ GỬI; null nếu id bịa hoặc không có id. */
    val pickedLoop: Loop?
        get() = rawMatchedLoopId?.let { id -> sentLoops.firstOrNull { it.id == id } }

    /**
     * Model có tự mâu thuẫn không: id trỏ vào loop A trong khi nhãn nó viết ra là B.
     *
     * Prompt dặn rõ là khớp vào loop có sẵn thì phải chép nguyên nhãn của loop đó,
     * nên lệch nhau là một tín hiệu **cục bộ và miễn phí** — không cần gọi thêm, không
     * cần biết đáp án. Nó có mặt ở đây để đo, chưa phải để dùng: cả 5 ca khớp nhầm thô
     * của run 6c đều có hình dạng này, nhưng 5 quan sát đếm tay chưa đủ để dựng một
     * lớp phòng vệ trên đó — và ca khớp nhầm là ca đang tăng theo quy mô danh sách,
     * tức cũng là ca `resolveLoopReference` không chạm tới được.
     *
     * null = không so được: lệnh gọi hỏng, model không đưa id, id bịa (không có loop
     * nào để so), hoặc nhãn rỗng. Nhãn rỗng tính là không so được chứ không phải lệch:
     * nó không khẳng định điều gì để mà mâu thuẫn, và gộp nó vào sẽ thổi phồng đúng
     * con số đang cần đọc chính xác.
     */
    val idLabelAgrees: Boolean?
        get() {
            val answered = outcome.getOrNull() ?: return null
            if (pickedLoop == null) return null
            if (answered.loopLabel.isBlank()) return null
            // Hỏi thẳng hàm của domain thay vì so nhãn lại ở đây: từ run 8 luật này
            // điều khiển một chính sách có thể ship, nên hai định nghĩa song song
            // lệch nhau một lần là bảng đang chấm một app không tồn tại.
            val reference =
                resolveLoopReference(answered.matchedLoopId, answered.loopLabel, sentLoops)
            return reference !is LoopReference.MatchedButLabelDiffers
        }

    /** null khi lệnh gọi hỏng — chưa trả lời thì không phải là gom cụm sai. */
    val clusterOutcome: ClusterOutcome?
        get() {
            val answered = outcome.getOrNull() ?: return null
            val actual = answered.matchedLoopId
            val expected = fixture.expected.matchedLoopId
            val known = sentLoops.map { it.id }.toSet()
            return when {
                actual == null && expected != null -> ClusterOutcome.MISSED
                // Không id và đáp án cũng là "loop mới" — nhưng chưa chấm đúng vội:
                // nhãn model đặt mới là thứ quyết định entry rơi vào đâu, và một nhãn
                // trùng khít loop có sẵn sẽ kéo entry vào đúng loop đó.
                actual == null -> {
                    // Nhãn rỗng đi đường `LoopReference.None`, không tra nhãn, nên
                    // không đụng được vào loop nào — đó vẫn là loop mới thật.
                    val label = answered.loopLabel.trim()
                    if (label.isNotEmpty() && sentLoops.findByNormalizedLabel(label) != null) {
                        ClusterOutcome.LABEL_COLLISION
                    } else {
                        ClusterOutcome.CORRECT
                    }
                }
                // Kiểm id có thật TRƯỚC khi so với đáp án: một id bịa trùng tình cờ
                // với đáp án vẫn là bịa, và fixture nào cũng đảm bảo đáp án nằm
                // trong activeLoops nên nhánh này không thể nuốt mất ca đúng.
                actual !in known -> ClusterOutcome.INVENTED
                actual == expected -> ClusterOutcome.CORRECT
                else -> ClusterOutcome.WRONG_MATCH
            }
        }

    /**
     * Cùng câu hỏi, nhưng hỏi về ENTRY CUỐI CÙNG NẰM Ở ĐÂU sau khi app đã chạy
     * xong `resolveLoopReference`, [policy] và bước tra nhãn chuẩn hoá.
     *
     * [ClusterOutcome] chấm thứ model nói; hàm này chấm thứ người dùng thật sự
     * nhận được. [ClusterOutcome.INVENTED] biến mất ở đây theo đúng cấu tạo, vì
     * chính sách đã giải quyết xong ca đó trước khi tới nơi.
     *
     * Nhận [policy] làm tham số chứ không đọc mặc định của app: cả ba chính sách
     * đều là hàm thuần trên cùng một response đã ghi, nên chấm hết cả ba trong một
     * lượt chạy **không tốn thêm lệnh gọi nào**. Đó là lý do chọn được chính sách
     * mà không cần một lượt chạy cho mỗi phương án.
     *
     * Trong bake-off, `sentLoops` của fixture chính là toàn bộ dữ liệu tồn tại,
     * nên tra nhãn trong đó cho ra đúng câu trả lời mà `findOrCreateByLabel` sẽ
     * cho trên một DB chỉ chứa từng ấy loop.
     */
    fun appClusterOutcome(
        policy: InventedIdPolicy,
        labelPolicy: ConflictingLabelPolicy = ConflictingLabelPolicy.SHIPPED,
    ): AppClusterOutcome? {
        val answered = outcome.getOrNull() ?: return null
        val reference = resolveLoopReference(answered.matchedLoopId, answered.loopLabel, sentLoops)
            .underPolicy(policy, sentLoops.size)
            .underLabelPolicy(labelPolicy)
        val attached = when (reference) {
            is LoopReference.Matched -> reference.loop.id
            // null = app sẽ tạo loop mới, đúng nghĩa "không khớp vào loop nào".
            is LoopReference.ByLabel -> sentLoops.findByNormalizedLabel(reference.label)?.id
            is LoopReference.AfterInventedId -> error("underPolicy phải giải quyết xong ca bịa id")
            is LoopReference.MatchedButLabelDiffers ->
                error("underLabelPolicy phải giải quyết xong ca nhãn lệch")
            LoopReference.None -> null
        }
        return when {
            attached == fixture.expected.matchedLoopId -> AppClusterOutcome.CORRECT
            attached == null -> AppClusterOutcome.MISSED
            else -> AppClusterOutcome.WRONG_MATCH
        }
    }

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
