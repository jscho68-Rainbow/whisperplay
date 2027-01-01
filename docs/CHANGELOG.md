# WhisperPlay 개발 히스토리 (Changelog)

오프라인 온디바이스 AI 음성 인식·한국어 번역 기반 안드로이드 로컬 동영상 플레이어 **WhisperPlay**의 전체 개발 및 고도화 기록입니다.

---

## 버전 요약

| 버전 | 날짜 | 커밋 | 핵심 변경 요약 |
| :---: | :---: | :---: | :--- |
| **v1.7** | 2027-01-01 | `e14c385` | 오프라인 한국어 자동 번역(ML Kit), 자막 배경 투명화, 화면 최하단 배치, 글자 크기 슬라이더(`10~36sp`) 및 플레이어 `A-/A+` 조절 |
| **v1.6** | 2027-01-01 | `9498a0c` | **SenseVoice + Silero VAD** 초고속 듀얼 엔진(`sherpa-onnx`, 5~10배 고속), `whisper.cpp` 내장 Silero VAD·KleidiAI·`i8mm` 가속, 언어별 자동 엔진 라우팅 |
| **v1.5** | 2027-01-01 | `501b0a6` | 2시간+ 영상 OOM 해결(60초 청크 스트리밍), 오디오 추출/알림바 병목 제거, 대기 개별 취소 버튼, 3단계 스테퍼 진행현황 UI |
| **v1.4** | 2027-01-01 | `9f8ae2f` | 기존 파일/폴더 추가 UI 제거 → **내장 파일 탐색기** 전면 통합 및 모든 폴더 동일 위치 `.srt` 직접 저장 |
| **v1.3** | 2027-01-01 | `696b6d0` | 외부 파일 관리자('내 파일', 'Files' 등)에서 동영상 바로 열기(`ACTION_VIEW`/`ACTION_SEND`) 및 폴더 자동 매칭 |
| **v1.2** | 2027-01-01 | `9ea5adb` | SAF 폴더 선택(`OpenDocumentTree`) 기반 동영상과 같은 폴더 `.srt` 저장 및 기존 `.srt` 자동 인식 |
| **v1.1** | 2027-01-01 | `64dcb20` | `whisper.cpp` C/C++ `-O3`·ARMv8.2 `fp16+dotprod` 가속, 백그라운드 `ForegroundService`·대기열, 전용 Compose 자막 오버레이 |
| **v1.0** | 2026-12-31 | `aa9b320` | `WhisperPlay.apk` 네이밍 및 수정 시 자동 버전 표기(`WhisperPlay vX.Y`) 빌드 구성 |
| **E2E 검증** | 2026-12-31 | `07009a6` | 에뮬레이터 온디바이스 MP4→Whisper JNI→`.srt` E2E 테스트 통과 및 `enableEdgeToEdge()` 적용 |
| **초기 구현** | 2026-12-31 | `484d6b1` | 9개 모듈 블럭 아키텍처, Media3 플레이어(더블탭 탐색/롱 스와이프 영상 전환), `whisper.cpp v1.9.6` JNI 구현 |
| **초기화** | 2026-12-31 | `08c2c7c` | `D:\Github\whisperplay` 및 GitHub Public 저장소 생성, 블럭 아키텍처 문서 수립 |

---

## 상세 작업 기록

### 1. 프로젝트 초기화 및 초기 구현 (`08c2c7c` ~ `aa9b320`, 2026-12-31)
- **설계 원칙:** 단일 책임·명확한 입출력 경계를 갖는 **블럭 코딩(Block-Based Modular Architecture)**으로 Gradle 멀티 모듈 구성
- **안드로이드 빌드 환경 구축:** Android 35 SDK, Build-Tools 35.0.0, NDK `27.3.13750724`, CMake `3.22.1`, Gradle `8.10.2` Wrapper, `whisper.cpp v1.9.6` Git 서브모듈 구성
- **핵심 플레이어 제스처 (`:feature:player`):**
  - 화면 왼쪽/오른쪽 40% 더블탭 시 설정 간격(`5 / 10 / 15 / 30초`)만큼 되감기·건너뛰기(연속 탭 누적 표시)
  - 화면 오른쪽으로 길게 밀면 이전 동영상, 왼쪽으로 길게 밀면 다음 동영상 전환(드래그 안내 오버레이 포함)
- **온디바이스 E2E 검증 (`07009a6`):**
  - Android 에뮬레이터(`Medium_Phone_API_37.0`)에서 실제 음성(`jfk.wav`)을 AAC MP4로 인코딩 → `MediaCodecAudioExtractor` → `libwhisper_jni.so` (`ggml-tiny-q5_1.bin`) → `.srt` 생성 전체 파이프라인 테스트(`WhisperPlayEndToEndTest`) 통과
- **자동 버전 네이밍 (`aa9b320`):**
  - `app/build.gradle.kts`에서 버전 업 시 설치 앱 이름(`WhisperPlay vX.Y`)과 APK 파일명(`WhisperPlay-vX.Y.apk`)이 자동 반영되도록 구성

### 2. v1.1 — 속도 1차 최적화, 백그라운드 처리, 자막 표시 수정 (`64dcb20`, 2027-01-01)
- **자막 미표시 원인 해결:** Media3 `DefaultTrackSelector`가 `language="und"` 외부 `.srt` 트랙을 기본 비활성화하는 문제를 제거하고, `.srt`를 직접 파싱해 재생 위치(100ms 주기)와 동기화하는 **전용 Compose 자막 오버레이(`SubtitleTimeline`)** 도입
- **파일관리앱 가시성 개선:** 앱 내부 비공개 폴더 외 공용 폴더(`Documents/WhisperPlay`) 내보내기 및 앱 내 **자막 미리보기** 다이얼로그 추가
- **1차 속도 최적화:** 디버그 빌드에서 `ggml` C 커널이 `-O0`로 컴파일되던 병목을 `CMAKE_BUILD_TYPE=Release` + C/C++ `-O3 -DNDEBUG` + `-march=armv8.2-a+fp16+dotprod` + `flash_attn` + 4스레드(big.LITTLE 고성능 코어 집중)로 개선
- **백그라운드 실행:** `SubtitleForegroundService` (`dataSync` + `PARTIAL_WAKE_LOCK` + 알림바 진행률 + 다중 영상 대기열) 추가

### 3. v1.2 — 동영상과 같은 폴더에 `.srt` 저장 (`9ea5adb`, 2027-01-01)
- SAF `OpenDocumentTree` 폴더 권한으로 선택한 폴더 안의 MP4와 기존 `.srt`를 자동 인식하고, 생성된 `.srt`를 동영상과 같은 폴더에 `<동영상이름>.srt`로 저장

### 4. v1.3 — 외부 파일 관리자에서 바로 열기 (`696b6d0`, 2027-01-01)
- `MainActivity`에 `ACTION_VIEW` / `ACTION_SEND` (`video/*`) 인텐트 필터 및 `singleTop` + `onNewIntent` 적용
- 삼성 '내 파일', 구글 'Files' 등에서 동영상을 열어 즉시 재생하고, 플레이어 상단 자막 아이콘에서 바로 백그라운드 자막 생성을 시작할 수 있도록 확장

### 5. v1.4 — 내장 파일 탐색기 전면 통합 (`9f8ae2f`, 2027-01-01)
- 기존 개별 파일/폴더 추가 UI를 제거하고 **`FileExplorerEngine` 기반 내장 파일 탐색기**로 통합
- `MANAGE_EXTERNAL_STORAGE` 1회 허용 후 `내장 메모리`, `Movies`, `Download`, `DCIM`, `Documents` 빠른 이동 칩, 경로 표시, 정렬(`이름순`/`최신순`/`크기순`), 마지막 방문 폴더 기억, 뒤로가기 상위 이동 지원
- 어느 폴더에서 재생하든 같은 폴더 전체가 자동 플레이리스트로 연결되며, 자막 생성 시 **동영상과 정확히 같은 폴더**에 `.srt`를 직접 기록

### 6. v1.5 — 2시간+ 대용량 영상 OOM 해결, 추출 고속화, UI 개선 (`501b0a6`, 2027-01-01)
- **OOM 완전 해결:** 2시간 영상(432MB `FloatArray`) 할당 시 256MB 힙 한계를 초과하던 오류를 **60초 단위 스트리밍 청크 처리(약 3.6MB 고정 사용)**로 근본 해결 (`android:largeHeap="true"` 병행)
- **2단계·3단계 병목 제거:**
  - 오디오 프레임마다 호출되던 알림 갱신을 1% / 0.5초 쓰로틀링으로 제한해 One UI 알림 IPC 폭주 제거
  - `PcmDownmixResampler`의 `ArrayList<Short>` 박싱 제거(원시 `ShortArray` + 48kHz→16kHz 정수비 고속 경로) 및 `MediaCodec` 논블로킹 드레인 루프 적용
  - `whisper_jni.cpp` 1-pass 고속 디코딩(`temperature_inc = 0.0f`) + `AudioEnergyAnalyzer` 보수적 무음 청크 스킵
- **UX 개선:** 대기 중인 영상 카드 개별 **`대기 취소`** 버튼 추가, 진행현황 창을 **3단계 스테퍼 + 절대 잘리지 않는 굵은 `%` 배지 + 파일명 별도 줄**로 개편

### 7. v1.6 — SenseVoice 초고속 듀얼 엔진 & Silero VAD + KleidiAI (`9498a0c`, 2027-01-01)
- **초고속 엔진 추가 (`:core:sensevoice`):** `k2-fsa/sherpa-onnx 1.13.8` 기반 **SenseVoice (int8) + Silero VAD** 엔진을 추가해 영어·일본어·한국어·중국어 자막 생성 속도를 Whisper 대비 **5~10배** 향상
- **Whisper 가속 강화 (`:core:whisper`):** `whisper.cpp v1.9.6` 내장 **Silero VAD (`ggml-silero-v6.2.0.bin`)** 활성화 + **`GGML_CPU_KLEIDIAI=ON`** + **`armv8.2-a+fp16+dotprod+i8mm`** 적용
- **언어별 추천 엔진 표기 및 자동 전환 (`SttEngineRouter`):**
  - 설정 언어 칩에 `⚡`(SenseVoice 고속) / `🌐`(Whisper 다국어) 추천 엔진을 명시하고, `언어별 자동 (추천)` 모드에서 선택한 언어에 맞는 최적 엔진을 자동 실행

### 8. v1.7 — 오프라인 한국어 자동 번역 & 자막 UI 정교화 (`e14c385`, 2027-01-01)
- **오프라인 한국어 자동 번역 (`:core:translator`):** Google ML Kit Translate (`17.0.3`) + Language ID (`17.0.6`)를 3단계 파이프라인에 연결해 모든 외국어 자막을 기기 내에서 한국어로 자동 번역해 `.srt` 저장 (설정 ON/OFF 가능, 기본 ON)
- **자막 시인성 및 위치 개선 (`:feature:player`):**
  - 몰입형 전체화면 적용 및 자막 하단 여백을 `6.dp`(컨트롤 표시 시 `64.dp`)로 낮춰 화면 최하단 배치
  - 어두운 배경 박스(`74%`)를 **아주 옅은 반투명(`20%`) + 선명한 글자 그림자**로 개선하고, 설정에서 투명도(`0% / 20% / 45%`) 선택 지원
- **자막 글자 크기 조절 강화:** 설정 화면 **`10sp ~ 36sp` 슬라이더 + 실시간 자막 미리보기 박스**, 플레이어 상단 **`A-` / `A+`** 즉시 조절 버튼 추가

---

## 현재 모듈 구성 (총 11개 Gradle 모듈)

- `:app` — 앱 진입점, DI 컨테이너, `SubtitleForegroundService`, 외부 파일 인텐트/권한 헬퍼
- `:core:settings` — DataStore 설정(더블탭 간격, 언어, 엔진 모드, 한국어 번역, 글자 크기, 배경 투명도, 마지막 탐색 경로) 및 `SttEngineRouter`
- `:core:subtitle` — `.srt` 코덱, 로컬 캐시, 동일 폴더 직접 저장(`MediaStoreSubtitleExporter`), 재생 시간 동기화(`SubtitleTimeline`)
- `:core:audio` — `MediaCodec` 논블로킹 16kHz 모노 WAV 추출, 제로-박싱 리샘플러, 60초 청크 WAV 리더, 무음 분석기
- `:core:model` — SenseVoice + Whisper 다중 파일 모델 카탈로그 및 HTTP 다운로더
- `:core:whisper` — `whisper.cpp v1.9.6` (Release `-O3`, `KleidiAI`, `i8mm`, 내장 Silero VAD) C++/JNI 엔진
- `:core:sensevoice` — `sherpa-onnx 1.13.8` 기반 SenseVoice + Silero VAD 초고속 엔진
- `:core:translator` — Google ML Kit 온디바이스 한국어 번역 및 언어 감지
- `:core:worker` — 60초 청크 파이프라인(추출 → 듀얼 STT → 한국어 번역 → 저장) 및 대기열 오케스트레이터
- `:feature:library` — 내장 파일 탐색기, 3단계 진행현황 배너, 설정/모델 관리 시트, 자막 미리보기
- `:feature:player` — Media3 ExoPlayer, 좌/우 더블탭 탐색 & 롱 스와이프 전환, 몰입형 최하단 반투명 자막 오버레이
