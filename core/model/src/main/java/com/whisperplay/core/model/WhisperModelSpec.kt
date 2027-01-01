package com.whisperplay.core.model

enum class SttModelFamily {
    SENSE_VOICE,
    WHISPER,
}

data class ModelExtraFile(
    val fileName: String,
    val downloadUrl: String,
    val minValidBytes: Long,
)

data class WhisperModelSpec(
    val id: String,
    val family: SttModelFamily,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val minValidBytes: Long,
    val description: String,
    val recommended: Boolean = false,
    val subDirectory: String? = null,
    val extraFiles: List<ModelExtraFile> = emptyList(),
)

object ModelCatalog {
    const val SENSE_VOICE_ID = "sensevoice-int8"
    const val DEFAULT_WHISPER_ID = "small-q5_1"

    private const val WHISPER_HF_BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main"
    private const val SENSEVOICE_HF_BASE =
        "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"

    val all: List<WhisperModelSpec> = listOf(
        WhisperModelSpec(
            id = SENSE_VOICE_ID,
            family = SttModelFamily.SENSE_VOICE,
            displayName = "SenseVoice (int8) · 초고속 추천",
            fileName = "model.int8.onnx",
            downloadUrl = "$SENSEVOICE_HF_BASE/model.int8.onnx",
            approxSizeMb = 228,
            minValidBytes = 180L * 1024 * 1024,
            description = "영어·일본어·한국어·중국어 전용 (Whisper 대비 5~10배 빠름)",
            recommended = true,
            subDirectory = SENSE_VOICE_ID,
            extraFiles = listOf(
                ModelExtraFile(
                    fileName = "tokens.txt",
                    downloadUrl = "$SENSEVOICE_HF_BASE/tokens.txt",
                    minValidBytes = 50_000L,
                ),
            ),
        ),
        WhisperModelSpec(
            id = "tiny-q5_1",
            family = SttModelFamily.WHISPER,
            displayName = "Whisper Tiny (q5_1)",
            fileName = "ggml-tiny-q5_1.bin",
            downloadUrl = "$WHISPER_HF_BASE/ggml-tiny-q5_1.bin",
            approxSizeMb = 32,
            minValidBytes = 25L * 1024 * 1024,
            description = "가장 가벼운 다국어 모델 (빠른 테스트용)",
        ),
        WhisperModelSpec(
            id = "base-q5_1",
            family = SttModelFamily.WHISPER,
            displayName = "Whisper Base (q5_1) · 빠른 다국어",
            fileName = "ggml-base-q5_1.bin",
            downloadUrl = "$WHISPER_HF_BASE/ggml-base-q5_1.bin",
            approxSizeMb = 60,
            minValidBytes = 45L * 1024 * 1024,
            description = "Small 대비 약 2.5~3배 빠름 (필리핀어·태국어·다국어 빠른 생성)",
        ),
        WhisperModelSpec(
            id = DEFAULT_WHISPER_ID,
            family = SttModelFamily.WHISPER,
            displayName = "Whisper Small (q5_1) · 다국어 추천",
            fileName = "ggml-small-q5_1.bin",
            downloadUrl = "$WHISPER_HF_BASE/ggml-small-q5_1.bin",
            approxSizeMb = 190,
            minValidBytes = 150L * 1024 * 1024,
            description = "필리핀어·태국어 등 99개 언어 정밀 인식 (+Silero VAD 가속)",
            recommended = true,
        ),
        WhisperModelSpec(
            id = "medium-q5_0",
            family = SttModelFamily.WHISPER,
            displayName = "Whisper Medium (q5_0)",
            fileName = "ggml-medium-q5_0.bin",
            downloadUrl = "$WHISPER_HF_BASE/ggml-medium-q5_0.bin",
            approxSizeMb = 539,
            minValidBytes = 450L * 1024 * 1024,
            description = "최고 정확도 다국어 모델 (시간 여유가 있을 때 권장)",
        ),
    )

    val senseVoiceModels: List<WhisperModelSpec>
        get() = all.filter { it.family == SttModelFamily.SENSE_VOICE }

    val whisperModels: List<WhisperModelSpec>
        get() = all.filter { it.family == SttModelFamily.WHISPER }

    fun findById(id: String): WhisperModelSpec =
        all.firstOrNull { it.id == id } ?: all.first { it.id == DEFAULT_WHISPER_ID }
}
