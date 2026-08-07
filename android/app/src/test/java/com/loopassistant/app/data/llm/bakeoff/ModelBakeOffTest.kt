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
import com.loopassistant.app.domain.loop.GrowthLoopCriteria
import com.loopassistant.app.domain.loop.InterventionLevel
import com.loopassistant.app.domain.loop.Loop
import com.loopassistant.app.domain.loop.LoopReference
import com.loopassistant.app.domain.loop.LoopStatus
import com.loopassistant.app.domain.loop.LoopType
import com.loopassistant.app.domain.loop.findByNormalizedLabel
import com.loopassistant.app.domain.loop.resolveLoopReference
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
     */
    @Test
    fun `distractor khong duoc dam len dap an cua fixture nao`() {
        val distractors = loadDistractors()
        val fixtures = loadFixtures()

        assertTrue("Cần đủ distractor để đệm tới quy mô 30", distractors.size >= 28)
        assertEquals("Id distractor bị trùng", distractors.size, distractors.map { it.id }.toSet().size)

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
        appendLine("| Model | Khớp đúng | Bỏ sót | Khớp nhầm | **Bịa id** |")
        appendLine("|---|---|---|---|---|")
        results.filter { it.rows.isNotEmpty() }.forEach { result ->
            val cluster = result.rows.mapNotNull { it.clusterOutcome }
            val counts = cluster.groupingBy { it }.eachCount()
            appendLine(
                "| %s | %s | %d | %d | %d |".format(
                    result.model,
                    pct(counts[ClusterOutcome.CORRECT] ?: 0, cluster.size),
                    counts[ClusterOutcome.MISSED] ?: 0,
                    counts[ClusterOutcome.WRONG_MATCH] ?: 0,
                    counts[ClusterOutcome.INVENTED] ?: 0,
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
        appendLine("## Gom cụm loop — SAU khi app xử lý")
        appendLine()
        // Bảng trên chấm thứ model NÓI; bảng này chấm thứ người dùng thật sự NHẬN.
        // Chúng khác nhau vì giữa hai bên có `resolveLoopReference` và bước tra
        // nhãn chuẩn hoá. Trước run 5 chưa có bảng này, nên mọi con số gom cụm đã
        // công bố đều đang phạt model nặng hơn thực tế.
        appendLine("| Model | Khớp đúng | Bỏ sót | **Khớp nhầm** |")
        appendLine("|---|---|---|---|")
        results.filter { it.rows.isNotEmpty() }.forEach { result ->
            val cluster = result.rows.mapNotNull { it.appClusterOutcome }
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
        appendLine()
        appendLine(
            "Không có cột **Bịa id** ở đây, và đó là cả nội dung của bảng: " +
                "`resolveLoopReference` biến mọi id bịa thành một lần tra nhãn, nên nó không bao " +
                "giờ tới được dữ liệu. Chênh lệch giữa hai bảng chính là phần lỗi mà lớp phòng vệ " +
                "cứu được. **Khớp nhầm** là ca duy nhất nó *không thể* đỡ — một id có thật nhưng " +
                "sai loop thì không phân biệt được với một id đúng.",
        )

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
                        cluster = row.clusterOutcome?.name,
                        appCluster = row.appClusterOutcome?.name,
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
    val filler = pool.filterNot { it.id in realIds }.shuffled(seeded).take(scale - real.size)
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
    /** CORRECT / MISSED / WRONG_MATCH / INVENTED, null khi lệnh gọi hỏng. */
    val cluster: String?,
    /** Kết cục sau `resolveLoopReference` + tra nhãn — thứ người dùng thật sự nhận. */
    val appCluster: String?,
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
 * Bốn kết cục của bước gom cụm, và chúng KHÔNG cùng mức độ tệ.
 *
 * [INVENTED] là cột đáng nhìn nhất: nó đo trực tiếp thứ mà
 * `ClassifyWorker.resolveLoop` sinh ra để chống — một id không nằm trong danh
 * sách vừa gửi đi. Cho tới trước lượt chạy này chưa có con số nào nói nó xảy ra
 * thường xuyên tới mức nào, nên lớp phòng vệ đó được viết hoàn toàn theo linh cảm.
 *
 * [MISSED] chỉ tạo ra một loop trùng — người dùng gộp tay được. [WRONG_MATCH]
 * tệ hơn: entry bị nhét vào nhầm loop và làm bẩn `LoopHealth` của cả hai.
 */
private enum class ClusterOutcome { CORRECT, MISSED, WRONG_MATCH, INVENTED }

/**
 * Ba kết cục còn lại SAU khi app xử lý xong. Không có `INVENTED`: id bịa đã bị
 * `resolveLoopReference` chuyển thành tra nhãn trước khi tới được đây.
 *
 * [WRONG_MATCH] là ca duy nhất lớp phòng vệ *không thể* đỡ, và cũng là ca nặng
 * nhất — một id có thật nhưng sai loop thì không phân biệt được với id đúng.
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

    /** null khi lệnh gọi hỏng — chưa trả lời thì không phải là gom cụm sai. */
    val clusterOutcome: ClusterOutcome?
        get() {
            val answered = outcome.getOrNull() ?: return null
            val actual = answered.matchedLoopId
            val expected = fixture.expected.matchedLoopId
            val known = sentLoops.map { it.id }.toSet()
            return when {
                actual == null -> if (expected == null) ClusterOutcome.CORRECT else ClusterOutcome.MISSED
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
     * xong `resolveLoopReference` và bước tra nhãn chuẩn hoá.
     *
     * [ClusterOutcome] chấm thứ model nói; cột này chấm thứ người dùng thật sự
     * nhận được. Hai con số khác nhau chính là giá trị đo được của lớp phòng vệ —
     * và [ClusterOutcome.INVENTED] biến mất ở đây theo đúng cấu tạo, vì id bịa rơi
     * về tra nhãn chứ không bao giờ thành một tham chiếu hỏng.
     *
     * Trong bake-off, `sentLoops` của fixture chính là toàn bộ dữ liệu tồn tại,
     * nên tra nhãn trong đó cho ra đúng câu trả lời mà `findOrCreateByLabel` sẽ
     * cho trên một DB chỉ chứa từng ấy loop.
     */
    val appClusterOutcome: AppClusterOutcome?
        get() {
            val answered = outcome.getOrNull() ?: return null
            val attached = when (
                val reference = resolveLoopReference(answered.matchedLoopId, answered.loopLabel, sentLoops)
            ) {
                is LoopReference.Matched -> reference.loop.id
                // null = app sẽ tạo loop mới, đúng nghĩa "không khớp vào loop nào".
                is LoopReference.ByLabel -> sentLoops.findByNormalizedLabel(reference.label)?.id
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
