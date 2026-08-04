package com.loopassistant.app.domain.loop

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import javax.inject.Inject

/**
 * Dựng [LoopOverview] từ hai nguồn local — không tốn lệnh gọi LLM nào, đúng
 * tinh thần "[LoopHealth] tổng hợp cục bộ" ở mục 3.3 architecture.md.
 *
 * Đặt ở domain (Kotlin thuần, không import `android.*`) thay vì trong
 * ViewModel để quy tắc sắp xếp — thứ mang nghiệp vụ thật — test được bằng
 * JUnit thuần.
 */
class ObserveLoopOverview @Inject constructor(
    private val loopRepository: LoopRepository,
    private val entryRepository: LoopEntryRepository,
) {
    operator fun invoke(): Flow<LoopOverview> = combine(
        loopRepository.observeLoops(LoopStatus.ACTIVE),
        entryRepository.observeAllEntries(),
    ) { loops, entries ->
        val entriesByLoopId = entries.groupBy { it.loopId }

        LoopOverview(
            loops = loops
                .map { loop ->
                    val loopEntries = entriesByLoopId[loop.id].orEmpty()
                    LoopSummary(
                        loop = loop,
                        health = LoopHealth.from(loopEntries),
                        lastEntryAt = loopEntries.maxOfOrNull { it.createdAt },
                    )
                }
                .sortedWith(ATTENTION_FIRST),
            ungroupedEntries = entriesByLoopId[null].orEmpty().sortedByDescending { it.createdAt },
        )
    }

    private companion object {
        /**
         * Loop cần chú ý lên đầu, sau đó tới loop vừa động vào gần nhất. Sắp
         * theo thời gian đơn thuần sẽ chôn đúng những loop mắc kẹt — vì mắc
         * kẹt thường đi kèm với việc bỏ bê, tức entry cũ.
         */
        val ATTENTION_FIRST: Comparator<LoopSummary> =
            compareByDescending<LoopSummary> { it.needsAttention }
                .thenByDescending { it.lastEntryAt ?: Instant.EPOCH }
    }
}
