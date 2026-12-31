package com.whisperplay.core.model

data class WhisperModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val minValidBytes: Long,
    val description: String,
    val recommended: Boolean = false,
)

object ModelCatalog {
    private const val HF_BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main"

    val all: List<WhisperModelSpec> = listOf(
        WhisperModelSpec(
            id = "tiny-q5_1",
            displayName = "Tiny (q5_1)",
            fileName = "ggml-tiny-q5_1.bin",
            downloadUrl = "$HF_BASE/ggml-tiny-q5_1.bin",
            approxSizeMb = 32,
            minValidBytes = 25L * 1024 * 1024,
            description = "가장 빠르고 가벼움 (영어·테스트용)",
        ),
        WhisperModelSpec(
            id = "base-q5_1",
            displayName = "Base (q5_1)",
            fileName = "ggml-base-q5_1.bin",
            downloadUrl = "$HF_BASE/ggml-base-q5_1.bin",
            approxSizeMb = 60,
            minValidBytes = 45L * 1024 * 1024,
            description = "빠른 속도와 무난한 정확도 (영어·일본어 기본)",
        ),
        WhisperModelSpec(
            id = "small-q5_1",
            displayName = "Small (q5_1) · 추천",
            fileName = "ggml-small-q5_1.bin",
            downloadUrl = "$HF_BASE/ggml-small-q5_1.bin",
            approxSizeMb = 190,
            minValidBytes = 150L * 1024 * 1024,
            description = "영어·일본어·필리핀어·태국어 다국어 추천 밸런스",
            recommended = true,
        ),
        WhisperModelSpec(
            id = "medium-q5_0",
            displayName = "Medium (q5_0)",
            fileName = "ggml-medium-q5_0.bin",
            downloadUrl = "$HF_BASE/ggml-medium-q5_0.bin",
            approxSizeMb = 539,
            minValidBytes = 450L * 1024 * 1024,
            description = "높은 다국어 정확도 (여유 RAM/성능 기기 권장)",
        ),
    )

    fun findById(id: String): WhisperModelSpec =
        all.firstOrNull { it.id == id } ?: all.first { it.recommended }
}
