package com.loopassistant.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.loopassistant.app.work.ReviewScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class LoopAssistantApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var reviewScheduler: ReviewScheduler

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
    }
}
