# WhisperPlay

오프라인 온디바이스 AI(Whisper) 기반 자동 자막 생성 기능을 갖춘 안드로이드 로컬 MP4 동영상 플레이어입니다.

## 핵심 기능 (목표)

- **로컬 MP4 재생**: AndroidX Media3 (ExoPlayer) 기반의 부드러운 재생, 탐색, 배속, 자막 오버레이
- **재생 전 사전 자막 생성 (오프라인)**: 외부 API 없이 스마트폰 기기 내에서 MP4 오디오를 추출하고 `whisper.cpp`로 타임스탬프 자막(`.srt`) 생성
- **다국어 지원**: 영어, 일본어, 필리핀어(타갈로그어), 태국어, 한국어 등 Whisper 지원 다국어 인식 및 자동 언어 감지
- **자막 캐싱**: 한 번 생성한 `.srt` 자막을 로컬에 캐싱해 재재생 시 즉시 로드
- **온디바이스 모델 관리**: 앱 최초 실행 또는 설정 화면에서 원하는 크기의 Whisper 모델(`tiny` / `base` / `small`)을 선택 다운로드

## 기술 스택

- **Language / UI**: Kotlin, Jetpack Compose (Material 3)
- **Media Playback**: AndroidX Media3 (ExoPlayer)
- **Audio Extraction**: Android `MediaExtractor` + `MediaCodec` (16kHz Mono PCM)
- **On-Device STT**: `whisper.cpp` (Android NDK / CMake / JNI)
- **Background Processing**: Coroutines + Foreground Service / WorkManager

## 아키텍처

블럭 기반(Modular Block-Based) 설계 원칙을 따릅니다. 자세한 블럭 구조와 인터페이스는 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)를 참고하세요.
