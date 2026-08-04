package com.loopassistant.app.di

import android.content.Context
import androidx.room.Room
import com.loopassistant.app.data.local.LlmCallDao
import com.loopassistant.app.data.local.LoopAssistantDatabase
import com.loopassistant.app.data.local.LoopDao
import com.loopassistant.app.data.local.LoopEntryDao
import com.loopassistant.app.data.local.LoopReviewDao
import com.loopassistant.app.data.local.MIGRATION_1_2
import com.loopassistant.app.data.local.MIGRATION_2_3
import com.loopassistant.app.data.local.MIGRATION_3_4
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): LoopAssistantDatabase =
        Room.databaseBuilder(context, LoopAssistantDatabase::class.java, "loop-assistant.db")
            // Cố tình KHÔNG dùng fallbackToDestructiveMigration: đây là nhật ký
            // cá nhân của người dùng, mất một bản ghi là mất vĩnh viễn.
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()

    @Provides
    fun provideLoopEntryDao(database: LoopAssistantDatabase): LoopEntryDao = database.loopEntryDao()

    @Provides
    fun provideLoopDao(database: LoopAssistantDatabase): LoopDao = database.loopDao()

    @Provides
    fun provideLoopReviewDao(database: LoopAssistantDatabase): LoopReviewDao = database.loopReviewDao()

    @Provides
    fun provideLlmCallDao(database: LoopAssistantDatabase): LlmCallDao = database.llmCallDao()
}
