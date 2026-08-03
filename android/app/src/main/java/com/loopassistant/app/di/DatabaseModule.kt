package com.loopassistant.app.di

import android.content.Context
import androidx.room.Room
import com.loopassistant.app.data.local.LoopAssistantDatabase
import com.loopassistant.app.data.local.LoopEntryDao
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
        Room.databaseBuilder(context, LoopAssistantDatabase::class.java, "loop-assistant.db").build()

    @Provides
    fun provideLoopEntryDao(database: LoopAssistantDatabase): LoopEntryDao = database.loopEntryDao()
}
