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
    val savedVideoUrisFlow: Flow<List<String>>
    val savedFolderTreeUrisFlow: Flow<List<String>>

    suspend fun setDoubleTapSeekSeconds(seconds: Int)
    suspend fun setDefaultLanguageCode(code: String)
    suspend fun setSelectedModelId(modelId: String)
    suspend fun setSubtitleFontSizeSp(sizeSp: Int)
    suspend fun setSubtitlesEnabledByDefault(enabled: Boolean)
    suspend fun setSavedVideoUris(uris: List<String>)
    suspend fun setSavedFolderTreeUris(uris: List<String>)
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
        val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
        val SUBTITLE_FONT_SIZE_SP = intPreferencesKey("subtitle_font_size_sp")
        val SUBTITLES_ENABLED_BY_DEFAULT = booleanPreferencesKey("subtitles_enabled_by_default")
        val SAVED_VIDEO_URIS = stringPreferencesKey("saved_video_uris")
        val SAVED_FOLDER_TREE_URIS = stringPreferencesKey("saved_folder_tree_uris")
    }

    override val savedVideoUrisFlow: Flow<List<String>> =
        context.whisperPlaySettingsDataStore.data.map { prefs ->
            prefs[Keys.SAVED_VIDEO_URIS]
                ?.split('\n')
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        }

    override val savedFolderTreeUrisFlow: Flow<List<String>> =
        context.whisperPlaySettingsDataStore.data.map { prefs ->
            prefs[Keys.SAVED_FOLDER_TREE_URIS]
                ?.split('\n')
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        }

    override val settingsFlow: Flow<AppSettings> =
        context.whisperPlaySettingsDataStore.data.map { prefs ->
            AppSettings(
                doubleTapSeekSeconds = prefs[Keys.DOUBLE_TAP_SEEK_SECONDS]
                    ?: AppSettings.DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
                defaultLanguageCode = prefs[Keys.DEFAULT_LANGUAGE_CODE]
                    ?: AppSettings.DEFAULT_LANGUAGE_CODE,
                selectedModelId = prefs[Keys.SELECTED_MODEL_ID]
                    ?: AppSettings.DEFAULT_MODEL_ID,
                subtitleFontSizeSp = prefs[Keys.SUBTITLE_FONT_SIZE_SP]
                    ?: AppSettings.DEFAULT_SUBTITLE_FONT_SIZE_SP,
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

    override suspend fun setSelectedModelId(modelId: String) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.SELECTED_MODEL_ID] = modelId }
    }

    override suspend fun setSubtitleFontSizeSp(sizeSp: Int) {
        val clamped = sizeSp.coerceIn(10, 40)
        context.whisperPlaySettingsDataStore.edit { it[Keys.SUBTITLE_FONT_SIZE_SP] = clamped }
    }

    override suspend fun setSubtitlesEnabledByDefault(enabled: Boolean) {
        context.whisperPlaySettingsDataStore.edit { it[Keys.SUBTITLES_ENABLED_BY_DEFAULT] = enabled }
    }

    override suspend fun setSavedVideoUris(uris: List<String>) {
        context.whisperPlaySettingsDataStore.edit { prefs ->
            prefs[Keys.SAVED_VIDEO_URIS] = uris.distinct().joinToString("\n")
        }
    }

    override suspend fun setSavedFolderTreeUris(uris: List<String>) {
        context.whisperPlaySettingsDataStore.edit { prefs ->
            prefs[Keys.SAVED_FOLDER_TREE_URIS] = uris.distinct().joinToString("\n")
        }
    }
}
