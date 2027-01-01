# WhisperPlay

오프라인 온디바이스 AI(`whisper.cpp`) 기반 자동 자막 생성 기능을 갖춘 안드로이드 로컬 MP4 동영상 플레이어입니다.

## 주요 기능

- **로컬 MP4 재생**: AndroidX Media3 (ExoPlayer) 기반 재생, 탐색, 배속(`0.75x ~ 2.0x`), 자막 켜기/끄기 및 글자 크기 조절
- **플레이어 제스처**:
  - **좌/우 더블탭 탐색**: 화면 왼쪽 두 번 터치 시 되감기, 오른쪽 두 번 터치 시 앞으로 건너뛰기 (설정에서 `5초 / 10초 / 15초 / 30초` 지정 가능, 연속 더블탭 누적 지원)
  - **좌/우 롱 스와이프 영상 전환**: 화면을 오른쪽 방향으로 길게 밀면 이전 동영상, 왼쪽 방향으로 길게 밀면 다음 동영상 재생
- **듀얼 오프라인 AI 엔진 (초고속 SenseVoice + 다국어 Whisper + Silero VAD)**:
  - **영어 · 일본어 · 한국어 · 중국어:** `k2-fsa/sherpa-onnx` 기반 **SenseVoice (int8) + Silero VAD** 초고속 엔진 자동 적용 (Whisper 대비 5~10배 빠름)
  - **필리핀어 · 태국어 등 99개 언어:** `whisper.cpp` (`-O3`, ARMv8.2 `fp16+dotprod+i8mm`, Arm KleidiAI, 내장 **Silero VAD**) 자동 적용
  - **60초 청크 스트리밍 & 백그라운드 `ForegroundService` + 대기열:** 2~4시간 대용량 영상도 OOM 없이 처리하며 화면을 꺼도 백그라운드에서 계속 생성
- **다국어 지원**: 자동 감지(`auto`), 영어(`en`), 일본어(`ja`), 필리핀어(`tl`), 태국어(`th`), 한국어(`ko`) 등 다국어 지원
- **내장 파일 탐색기 & 동일 폴더 `.srt` 자동 저장**: 별도 파일/폴더 추가 없이 앱을 열면 스마트폰 저장소(`내장 메모리`, `Movies`, `Download`, `DCIM` 등)를 직접 탐색하며, 폴더 내 MP4와 기존 `.srt`가 자동 인식됩니다. 자막 생성 시 **동영상과 정확히 같은 폴더**에 `<동영상이름>.srt`로 직접 저장됩니다.
- **외부 파일 관리자에서 바로 열기 (`ACTION_VIEW` / `ACTION_SEND`)**: 삼성 '내 파일', 구글 'Files', 갤러리 등에서 동영상 파일을 눌러 WhisperPlay로 즉시 재생 가능하며, 같은 폴더의 `.srt` 자막과 좌/우 스와이프 이전·다음 영상 전환까지 자동 연동됩니다.
- **온디바이스 모델 관리**: 앱 내 설정에서 `tiny / base / small(추천) / medium` 양자화 Whisper 모델 다운로드 및 삭제

## 블럭 기반 모듈 구조

자세한 설계와 입출력 경계는 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)를 참고하세요.

- `:app` — 진입점, DI 컨테이너, 화면 연결
- `:core:settings` — DataStore 기반 설정(더블탭 간격, 언어, 모델, 자막 크기) 및 재생목록 영속화
- `:core:subtitle` — `.srt` 인코딩/디코딩 및 영상별 자막 캐시
- `:core:audio` — `MediaExtractor` + `MediaCodec` 기반 16kHz 모노 WAV 추출 및 리샘플러
- `:core:model` — HuggingFace Whisper 양자화 모델 카탈로그 및 HTTP 다운로더
- `:core:whisper` — `whisper.cpp` (`v1.9.6`) CMake/NDK 네이티브 빌드 및 Kotlin JNI 브릿지
- `:core:worker` — 오디오 추출 → Whisper 인식 → `.srt` 저장 파이프라인 오케스트레이터
- `:feature:library` — MP4 파일 추가, 목록, 자막 생성 상태 배너, 설정/모델 관리 시트
- `:feature:player` — Media3 ExoPlayer UI 및 더블탭/롱 스와이프 제스처 엔진

## 빌드 방법

```bash
git clone --recursive https://github.com/jscho68-Rainbow/whisperplay.git
cd whisperplay
```

1. Android SDK (`compileSdk 35`), NDK (`27.3.13750724`), CMake (`3.22.1`)가 설치되어 있어야 합니다.
2. `local.properties`에 `sdk.dir` 경로를 지정합니다. (Windows에서는 한글 경로 문제를 피하기 위해 `C:\Android\Sdk` 같은 영문 경로를 권장합니다.)
3. 테스트 및 디버그 APK 빌드:

```bash
./gradlew testDebugUnitTest
./gradlew :app:assembleDebug
```

빌드된 APK는 `app/build/outputs/apk/debug/WhisperPlay.apk`에 생성됩니다. (수정 버전 업데이트 시 `WhisperPlay-v1.1.apk` 형태로 버전이 자동 반영됩니다.)
