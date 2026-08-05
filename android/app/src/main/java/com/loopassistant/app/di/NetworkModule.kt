package com.loopassistant.app.di

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loopassistant.app.BuildConfig
import com.loopassistant.app.data.llm.AnthropicHttpApi
import com.loopassistant.app.data.llm.OpenAiCompatHttpApi
import com.loopassistant.app.data.llm.OpenRouterHttpApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Chỉ là chỗ giữ chỗ — mọi lệnh gọi đều truyền URL tuyệt đối qua `@Url`, vì
 * người dùng đổi được nhà cung cấp trong Settings mà không dựng lại Retrofit.
 */
private const val PLACEHOLDER_BASE_URL = "http://localhost/"

/**
 * Model chạy local có thể mất vài phút cho một lệnh gọi (đo được 4 phút 44 giây
 * trên một reasoning model 27B), nên timeout mặc định 10 giây của OkHttp quá
 * ngắn. Classify đã chuyển sang chạy nền nên độ trễ này không chặn UI.
 */
private const val LLM_TIMEOUT_MINUTES = 10L

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY else HttpLoggingInterceptor.Level.NONE
        }
        return OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(LLM_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(LLM_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(PLACEHOLDER_BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides
    @Singleton
    fun provideAnthropicHttpApi(retrofit: Retrofit): AnthropicHttpApi =
        retrofit.create(AnthropicHttpApi::class.java)

    @Provides
    @Singleton
    fun provideOpenAiCompatHttpApi(retrofit: Retrofit): OpenAiCompatHttpApi =
        retrofit.create(OpenAiCompatHttpApi::class.java)

    @Provides
    @Singleton
    fun provideOpenRouterHttpApi(retrofit: Retrofit): OpenRouterHttpApi =
        retrofit.create(OpenRouterHttpApi::class.java)
}
