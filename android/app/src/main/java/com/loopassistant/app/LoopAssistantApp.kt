package com.loopassistant.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.loopassistant.app.work.ReviewCatchUp
import com.loopassistant.app.work.ReviewScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class LoopAssistantApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var reviewScheduler: ReviewScheduler

    @Inject lateinit var reviewCatchUp: ReviewCatchUp

    /**
     * Sống bằng vòng đời process, không có chỗ nào huỷ — đúng ý định: việc duy
     * nhất chạy ở đây là một lần đọc DB rồi xếp hàng WorkManager, và nếu process
     * chết giữa chừng thì lần mở app sau làm lại từ đầu.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * ClassifyWorker cần được tiêm repository, nên WorkManager phải dùng factory
     * của Hilt. Khởi tạo kiểu này đòi tắt initializer mặc định trong manifest.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Đặt lại ở mỗi lần khởi động vì WorkManager mất lịch khi người dùng xoá
        // dữ liệu app; policy KEEP nên lịch đang chạy không bị reset.
        reviewScheduler.schedulePeriodicReviews()
        // QUARTERLY không có lịch định kỳ, nên đây là con đường duy nhất nó
        // chạy. Xếp hàng WorkManager được phép từ nền, khác với foreground
        // service, nên đặt ở Application là an toàn.
        appScope.launch { reviewCatchUp.run() }
    }
}
