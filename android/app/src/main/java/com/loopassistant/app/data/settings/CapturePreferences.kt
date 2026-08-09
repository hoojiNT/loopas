package com.loopassistant.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.captureDataStore: DataStore<Preferences> by preferencesDataStore(name = "capture_settings")

/**
 * Tuỳ chọn của mặt ghi nhận. Tách khỏi [LlmSettingsRepository] vì hai thứ có
 * vòng đời khác nhau: cấu hình LLM đi theo nhà cung cấp và xoá đi là app ngừng
 * phân loại, còn đây là sở thích giao diện.
 */
@Singleton
class CapturePreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Mặc định tắt: bong bóng cần quyền vẽ đè, và bật sẵn một foreground service
     * có notification thường trực cho người vừa cài app là cách nhanh nhất để bị
     * gỡ.
     */
    val bubbleEnabled: Flow<Boolean> =
        context.captureDataStore.data.map { it[Keys.BUBBLE_ENABLED] ?: false }

    suspend fun isBubbleEnabled(): Boolean = bubbleEnabled.first()

    suspend fun setBubbleEnabled(enabled: Boolean) {
        context.captureDataStore.edit { it[Keys.BUBBLE_ENABLED] = enabled }
    }

    private object Keys {
        val BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
    }
}
