package com.loopassistant.app.di

import com.loopassistant.app.data.llm.LlmClient
import com.loopassistant.app.data.llm.LlmClientRouter
import com.loopassistant.app.data.repository.LoopClassifierRepositoryImpl
import com.loopassistant.app.data.repository.LoopEntryRepositoryImpl
import com.loopassistant.app.data.repository.LoopRepositoryImpl
import com.loopassistant.app.data.repository.LoopReviewRepositoryImpl
import com.loopassistant.app.domain.loop.LoopClassifierRepository
import com.loopassistant.app.domain.loop.LoopEntryRepository
import com.loopassistant.app.domain.loop.LoopRepository
import com.loopassistant.app.domain.loop.LoopReviewRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindLoopClassifierRepository(
        impl: LoopClassifierRepositoryImpl,
    ): LoopClassifierRepository

    @Binds
    @Singleton
    abstract fun bindLoopEntryRepository(
        impl: LoopEntryRepositoryImpl,
    ): LoopEntryRepository

    @Binds
    @Singleton
    abstract fun bindLoopRepository(
        impl: LoopRepositoryImpl,
    ): LoopRepository

    @Binds
    @Singleton
    abstract fun bindLoopReviewRepository(
        impl: LoopReviewRepositoryImpl,
    ): LoopReviewRepository

    @Binds
    @Singleton
    abstract fun bindLlmClient(
        impl: LlmClientRouter,
    ): LlmClient
}
