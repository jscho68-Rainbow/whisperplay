package com.whisperplay.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface SettingsRepository {
    val settingsFlow: Flow<AppSettings>
    val lastExplorerPathFlow: Flow<String?>

    suspend fun setDoubleTapSeekSeconds(seconds: Int)
    suspend fun setDefaultLanguageCode(code: String)
    suspend fun setSttEngineMode(mode: SttEngineMode)
    suspend fun setTranslateToKorean(enabled: Boolean)
    suspend fun setSelectedModelId(modelId: String)
    suspend fun setSubtitleFontSizeSp(sizeSp: Int)
    suspend fun setSubtitleBgAlphaPercent(alphaPercent: Int)
    suspend fun setSubtitlesEnabledByDefault(enabled: Boolean)
    suspend fun setLastExplorerPath(path: String)
}

private val Context.whisperPlaySettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "whisperplay_settings",
)

class DataStoreSettingsRepository(
    private val context: Context,
) : SettingsRepository {

    private object Keys {
        val DOUBLE_TAP_SEEK_SECONDS = intPreferencesKey("double_tap_seek_seconds")
        val DEFAULT_LANGUAGE_CODE = stringPreferencesKey("default_language_code")
        val STT_ENGINE_MODE = stringPreferencesKey("stt_engine_mode")
        val TRANSLATE_TO_KOREAN = booleanPreferencesKey("translate_to_korean")
        val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
        val SUBTITLE_FONT_SIZE_SP = intPreferencesKey("subtitle_font_size_sp")
        val SUBTITLE_BG_ALPHA_PERCENT = intPreferencesKey("subtitle_bg_alpha_percent")
        val SUBTITLES_ENABLED_BY_DEFAULT = booleanPreferencesKey("subtitles_enabled_by_default")
        val LAST_EXPLORER_PATH = stringPreferencesKey("last_explorer_path")
    }

    override val lastExplorerPathFlow: Flow<String?> =
        context.whisperPlaySettingsDataStore.data.map { prefs ->
            prefs[Keys.LAST_EXPLORER_PATH]?.takeIf { it.isNotBlank() }
        }

    override val settingsFlow: Flow<AppSettings> =
        context.whisperPlaySettingsDataStore.data.map { prefs ->
            AppSettings(
                doubleTapSeekSeconds = prefs[Keys.DOUBLE_TAP_SEEK_SECONDS]
                    ?: AppSettings.DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
                defaultLanguageCode = prefs[Keys.DEFAULT_LANGUAGE_CODE]
                    ?: AppSettings.DEFAULT_LANGUAGE_CODE,
                sttEngineMode = SttEngineMode.fromId(prefs[Keys.STT_ENGINE_MODE]),
                translateToKorean = prefs[Keys.TRANSLATE_TO_KOREAN] ?: true,
                selectedModelId = prefs[Keys.SELECTED_MODEL_ID]
                    ?: AppSettings.DEFAULT_MODEL_ID,
                subtitleFontSizeSp = prefs[Keys.SUBTITLE_FONT_SIZE_SP]
                    ?: AppSettings.DEFAULT_SUBTITLE_FONT_SIZE_SP,
                subtitleBgAlphaPercent = prefs[Keys.SUBTITLE_BG_ALPHA_PERCENT]
                    ?: AppSettings.DEFAULT_SUBTITLE_BG_ALPHA_PERCENT,
                subtitlesEnabledByDefault = prefs[Keys.SUBTITLES_ENABLED_BY_DEFAULT] ?: true,
            )
        }

    override suspend fun setDoubleTapSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 120)
        context.whisperPlaySettingsDataStore.edit { it[Keys.DOUBLE_TAP_SEEK_SECONDS] = clamped }
    }

    override suspend fun setDefaultLanguageCode(code: String) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.DEFAULT_LANGUAGE_CODE] = code }
    }

    override suspend fun setSttEngineMode(mode: SttEngineMode) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.STT_ENGINE_MODE] = mode.id }
    }

    override suspend fun setTranslateToKorean(enabled: Boolean) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.TRANSLATE_TO_KOREAN] = enabled }
    }

    override suspend fun setSelectedModelId(modelId: String) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.SELECTED_MODEL_ID] = modelId }
    }

    override suspend fun setSubtitleFontSizeSp(sizeSp: Int) {
        val clamped = sizeSp.coerceIn(AppSettings.MIN_SUBTITLE_FONT_SIZE_SP, AppSettings.MAX_SUBTITLE_FONT_SIZE_SP)
        context.whisperPlaySettingsDataStore.edit { it[Keys.SUBTITLE_FONT_SIZE_SP] = clamped }
    }

    override suspend fun setSubtitleBgAlphaPercent(alphaPercent: Int) {
        val clamped = alphaPercent.coerceIn(0, 80)
        context.whisperPlaySettingsDataStore.edit { it[Keys.SUBTITLE_BG_ALPHA_PERCENT] = clamped }
    }

    override suspend fun setSubtitlesEnabledByDefault(enabled: Boolean) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.SUBTITLES_ENABLED_BY_DEFAULT] = enabled }
    }

    override suspend fun setLastExplorerPath(path: String) {
        context.whisperPlaySettingsDataStore.edit { prefs ->
            prefs[Keys.LAST_EXPLORER_PATH] = path
        }
    }
}
