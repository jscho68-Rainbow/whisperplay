# WhisperPlay

오프라인 온디바이스 AI(**SenseVoice** + **whisper.cpp** + **Silero VAD** + **ML Kit 한국어 번역**) 기반 자동 자막 생성 기능을 갖춘 안드로이드 로컬 동영상 플레이어입니다.

> 전체 버전별 개발 히스토리는 [docs/CHANGELOG.md](docs/CHANGELOG.md), 블럭 단위 설계는 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)에서 확인할 수 있습니다.

## 주요 기능 (v1.7)

- **내장 파일 탐색기 & 동일 폴더 `.srt` 자동 저장**: 별도 파일/폴더 추가 없이 앱을 열면 스마트폰 저장소(`내장 메모리`, `Movies`, `Download`, `DCIM` 등)를 직접 탐색하며, 폴더 내 동영상과 기존 `.srt`가 자동 인식됩니다. 자막 생성 시 **동영상과 정확히 같은 폴더**에 `<동영상이름>.srt`로 직접 저장됩니다.
- **외부 파일 관리자에서 바로 열기 (`ACTION_VIEW` / `ACTION_SEND`)**: 삼성 '내 파일', 구글 'Files', 갤러리 등에서 동영상 파일을 눌러 WhisperPlay로 즉시 재생 가능하며, 같은 폴더의 `.srt` 자막과 좌/우 스와이프 이전·다음 영상 전환까지 자동 연동됩니다.
- **듀얼 오프라인 AI 음성 인식 엔진 (언어별 자동 선택)**:
  - **⚡ 영어 · 일본어 · 한국어 · 중국어:** `k2-fsa/sherpa-onnx` 기반 **SenseVoice (int8) + Silero VAD** 초고속 엔진 자동 적용 (Whisper 대비 5~10배 빠름)
  - **🌐 필리핀어 · 태국어 등 99개 언어:** `whisper.cpp v1.9.6` (`-O3`, ARMv8.2 `fp16+dotprod+i8mm`, Arm KleidiAI, 내장 **Silero VAD**) 자동 적용
- **오프라인 한국어 자동 번역 (기본 ON)**: Google ML Kit 온디바이스 번역을 통해 외국어 자막을 기기 내에서 한국어로 자동 번역해 저장합니다. (설정에서 ON/OFF 가능)
- **60초 청크 스트리밍 & 백그라운드 대기열**: 2~4시간 대용량 영상도 메모리 오류(OOM) 없이 안정적으로 처리하며, `ForegroundService`로 화면을 꺼도 알림바에서 3단계 진행현황(`① 오디오 추출 → ② AI 자막 인식 → ③ 번역·저장`)을 보며 여러 영상을 순차 처리(개별 대기 취소 지원)합니다.
- **플레이어 제스처 & 몰입형 자막 오버레이**:
  - **좌/우 더블탭 탐색**: 화면 왼쪽 두 번 터치 시 되감기, 오른쪽 두 번 터치 시 앞으로 이동 (설정에서 `5 / 10 / 15 / 30초` 지정, 연속 탭 누적 지원)
  - **좌/우 롱 스와이프 영상 전환**: 화면을 오른쪽으로 길게 밀면 이전 동영상, 왼쪽으로 길게 밀면 다음 동영상 재생
  - **최하단 반투명 자막 & 실시간 크기 조절**: 몰입형 전체화면 최하단에 옅은 반투명 배경 + 글자 그림자로 표시, 설정 슬라이더(`10~36sp` + 미리보기) 및 플레이어 내 `A-`/`A+` 즉시 조절 지원

## 블럭 기반 모듈 구조 (11개 모듈)

- `:app` — 진입점, DI 컨테이너, `SubtitleForegroundService`, 권한/인텐트 헬퍼
- `:core:settings` — DataStore 설정(더블탭 간격, 언어, 엔진 모드, 한국어 번역, 글자 크기, 배경 투명도) 및 `SttEngineRouter`
- `:core:subtitle` — `.srt` 인코딩/디코딩, 캐시, 동일 폴더 저장(`MediaStoreSubtitleExporter`), 타임라인 동기화
- `:core:audio` — `MediaCodec` 논블로킹 16kHz 모노 WAV 추출, 제로-박싱 리샘플러, 60초 청크 리더, 무음 분석기
- `:core:model` — SenseVoice + Whisper 양자화 모델 카탈로그 및 HTTP 다운로더
- `:core:whisper` — `whisper.cpp` (`v1.9.6`) CMake/NDK 네이티브 빌드(KleidiAI·`i8mm`·Silero VAD) 및 JNI 브릿지
- `:core:sensevoice` — `sherpa-onnx` (`1.13.8`) 기반 SenseVoice + Silero VAD 초고속 엔진
- `:core:translator` — Google ML Kit 온디바이스 한국어 번역 및 언어 감지
- `:core:worker` — 60초 청크 파이프라인(추출 → 듀얼 STT → 한국어 번역 → 저장) 및 대기열 오케스트레이터
- `:feature:library` — 내장 파일 탐색기, 3단계 진행현황 배너, 설정/모델 관리 시트, 자막 미리보기
- `:feature:player` — Media3 ExoPlayer UI, 제스처 엔진, 최하단 반투명 자막 오버레이

## 빌드 방법

```bash
git clone --recursive https://github.com/jscho68-Rainbow/whisperplay.git
cd whisperplay
```

1. Android SDK (`compileSdk 35`), NDK (`27.3.13750724`), CMake (`3.22.1`)가 설치되어 있어야 합니다.
2. `sherpa-onnx-1.13.8.aar` 파일을 [k2-fsa/sherpa-onnx Releases](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8)에서 내려받아 `core/sensevoice/libs/sherpa-onnx-1.13.8.aar`에 배치합니다.
3. `local.properties`에 `sdk.dir` 경로를 지정합니다. (Windows에서는 한글 경로 문제를 피하기 위해 `C:\Android\Sdk` 같은 영문 경로를 권장합니다.)
4. 테스트 및 디버그 APK 빌드:

```bash
./gradlew testDebugUnitTest
./gradlew :app:assembleDebug
```

빌드된 APK는 `app/build/outputs/apk/debug/WhisperPlay-v1.7.apk`에 생성됩니다.
