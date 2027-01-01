package com.whisperplay.app

import android.app.Application
import com.whisperplay.core.audio.AudioExtractor
import com.whisperplay.core.audio.MediaCodecAudioExtractor
import com.whisperplay.core.model.HttpModelManager
import com.whisperplay.core.model.ModelManager
import com.whisperplay.core.sensevoice.SenseVoiceEngine
import com.whisperplay.core.sensevoice.SherpaSenseVoiceEngine
import com.whisperplay.core.settings.DataStoreSettingsRepository
import com.whisperplay.core.settings.SettingsRepository
import com.whisperplay.core.subtitle.FileSubtitleCache
import com.whisperplay.core.subtitle.MediaStoreSubtitleExporter
import com.whisperplay.core.subtitle.SubtitleCache
import com.whisperplay.core.subtitle.SubtitleExporter
import com.whisperplay.core.translator.MlKitKoreanTranslator
import com.whisperplay.core.translator.SubtitleTranslator
import com.whisperplay.core.whisper.WhisperCppEngine
import com.whisperplay.core.whisper.WhisperEngine
import com.whisperplay.core.worker.SubtitleGenerationOrchestrator
import java.io.File

class AppContainer(application: Application) {
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(application)
    val subtitleCache: SubtitleCache = FileSubtitleCache(File(application.filesDir, "subtitles"))
    val subtitleExporter: SubtitleExporter = MediaStoreSubtitleExporter(application)
    val modelManager: ModelManager = HttpModelManager(File(application.filesDir, "models"))
    val audioExtractor: AudioExtractor = MediaCodecAudioExtractor(application)

    val whisperEngine: WhisperEngine = WhisperCppEngine(
        vadModelFileProvider = {
            AssetModelInstaller.ensureAssetFile(application, AssetModelInstaller.WHISPER_SILERO_VAD_ASSET)
        },
    )

    val senseVoiceEngine: SenseVoiceEngine = SherpaSenseVoiceEngine(
        sileroVadOnnxProvider = {
            AssetModelInstaller.ensureAssetFile(application, AssetModelInstaller.ONNX_SILERO_VAD_ASSET)
        },
    )

    val subtitleTranslator: SubtitleTranslator = MlKitKoreanTranslator()

    val subtitleOrchestrator: SubtitleGenerationOrchestrator = SubtitleGenerationOrchestrator(
        audioExtractor = audioExtractor,
        modelManager = modelManager,
        whisperEngine = whisperEngine,
        subtitleCache = subtitleCache,
        tempDir = File(application.cacheDir, "whisper_audio_tmp"),
        senseVoiceEngine = senseVoiceEngine,
        subtitleTranslator = subtitleTranslator,
        subtitleExporter = subtitleExporter,
    )
}

class WhisperPlayApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        container.whisperEngine.release()
        container.senseVoiceEngine.release()
    }
}
