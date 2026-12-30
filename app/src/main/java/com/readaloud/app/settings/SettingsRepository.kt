package com.readaloud.app.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "readaloud_settings"
)

data class AppSettings(
    /** 磁盘缓存上限，默认 1 GB（P4）。 */
    val cacheLimitMb: Long = 1024L,
    /** 预合成后续段落数量（D6：当前段 + 预取 3 段，避免缓冲停顿）。 */
    val prefetchAhead: Int = 3,
    /** 默认倍速（D5：播放器 playbackRate）。 */
    val playbackSpeed: Float = 1.0f,
    /** 正文默认字号，比原先 18sp 大一号。 */
    val fontSizeSp: Float = 20f,
    /** 正文默认行距，比原先 30sp 更窄。 */
    val lineHeightSp: Float = 28f,
    /** 当前选中的朗读音色；跨页面保持一致，避免界面与播放音色不一致。 */
    val selectedVoiceId: String = "preset-system-female",
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val CACHE_LIMIT_MB = longPreferencesKey("cache_limit_mb")
        val PREFETCH_AHEAD = intPreferencesKey("prefetch_ahead")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT_SP = floatPreferencesKey("line_height_sp")
        val SELECTED_VOICE_ID = stringPreferencesKey("selected_voice_id")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            cacheLimitMb = prefs[Keys.CACHE_LIMIT_MB] ?: 1024L,
            prefetchAhead = prefs[Keys.PREFETCH_AHEAD] ?: 3,
            playbackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f,
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 20f,
            lineHeightSp = prefs[Keys.LINE_HEIGHT_SP] ?: 28f,
            selectedVoiceId = prefs[Keys.SELECTED_VOICE_ID] ?: "preset-system-female",
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setCacheLimitMb(value: Long) {
        context.settingsDataStore.edit { it[Keys.CACHE_LIMIT_MB] = value.coerceAtLeast(64L) }
    }

    suspend fun setPrefetchAhead(value: Int) {
        context.settingsDataStore.edit { it[Keys.PREFETCH_AHEAD] = value.coerceIn(0, 8) }
    }

    suspend fun setPlaybackSpeed(value: Float) {
        context.settingsDataStore.edit { it[Keys.PLAYBACK_SPEED] = value.coerceIn(0.5f, 3.0f) }
    }

    suspend fun setFontSizeSp(value: Float) {
        context.settingsDataStore.edit { it[Keys.FONT_SIZE_SP] = value.coerceIn(14f, 32f) }
    }

    suspend fun setLineHeightSp(value: Float) {
        context.settingsDataStore.edit { it[Keys.LINE_HEIGHT_SP] = value.coerceIn(18f, 48f) }
    }

    /** 旧版离线音色统一切回系统「原女声」。 */
    suspend fun migrateLegacyDefaultVoice() {
        context.settingsDataStore.edit { prefs ->
            if (prefs[Keys.SELECTED_VOICE_ID] != "preset-system-female") {
                prefs[Keys.SELECTED_VOICE_ID] = "preset-system-female"
            }
        }
    }
}
