# WhisperPlay Block Architecture

WhisperPlay는 **블럭 코딩(Block-Based Modular Architecture)** 원칙에 따라 각 기능을 단일 책임과 명확한 입출력 인터페이스를 가진 독립 블럭으로 분리해 설계합니다.

---

## 전체 파이프라인

```text
[MP4 File Uri]
   │
   ▼
[Block 1: Media Picker & Library]  ──▶  [Block 5: Subtitle Cache (.srt)]
   │                                          │ (캐시 히트 시 즉시 재생)
   ▼ (캐시 미스 시)                            ▼
[Block 2: Audio Extractor]             [Block 6: Video Player (Media3)]
   │ 16kHz Mono PCM (FloatArray / WAV)
   ▼
[Block 3: Whisper STT Engine (JNI)]  ◀──  [Block 4: Model Manager]
   │ List<SubtitleSegment>
   ▼
[Block 5: SRT Serializer & Cache]  ──▶  [Block 6: Video Player (Media3)]
```

---

## 블럭별 책임 및 입출력 경계

### Block 1: `feature:library` — 파일 선택 및 영상 목록
- **책임**: SAF(`OpenDocument`)로 로컬 MP4 선택, 최근 재생 목록 및 자막 생성 상태 표시
- **입력**: 사용자 파일 선택 이벤트, 캐시 상태 조회 결과
- **출력**: `VideoItem(uri, displayName, durationMs, subtitleStatus)`

### Block 2: `core:audio` — MP4 오디오 추출 및 16kHz 모노 변환
- **책임**: MP4 컨테이너에서 오디오 트랙을 디코딩(`MediaExtractor` + `MediaCodec`)하고, 채널 다운믹싱(Stereo → Mono) 및 리샘플링(44.1/48kHz → 16kHz PCM) 수행
- **입력**: `videoUri: Uri`, `onProgress: (Float) -> Unit`
- **출력**: `AudioExtractResult(pcmFile: File, sampleRate = 16000, durationMs: Long)`

### Block 3: `core:whisper` — 온디바이스 Whisper STT 엔진 (`whisper.cpp` JNI)
- **책임**: CMake/NDK로 빌드한 `whisper.cpp` 네이티브 라이브러리와 Kotlin JNI 브릿지 제공. 오디오 PCM을 입력받아 언어 감지(또는 지정 언어: `auto`, `en`, `ja`, `tl`, `th`, `ko` 등) 후 타임스탬프 세그먼트 생성
- **입력**: `modelFile: File`, `pcmFile: File`, `languageCode: String` (`"auto"` 포함), `onProgress: (Int) -> Unit`
- **출력**: `List<SubtitleSegment(index, startMs, endMs, text)>`

### Block 4: `core:model` — Whisper 모델 다운로드 및 관리
- **책임**: 앱 내부 저장소(`filesDir/models/`)의 모델 유무 확인, 권장 모델(`ggml-base-q5_1`, `ggml-small-q5_1` 등) 다운로드·진행률·무결성(크기/체크섬) 검증 및 삭제
- **입력**: `WhisperModelSpec` (ID, URL, 예상 크기)
- **출력**: `Flow<ModelDownloadState>` 및 사용 가능한 `modelFile: File`

### Block 5: `core:subtitle` — SRT 생성·파싱 및 캐시 저장소
- **책임**: `List<SubtitleSegment>` ↔ `.srt` 직렬화/역직렬화, 영상 식별 키(URI/파일크기 기반 해시)별 자막 캐시 저장·조회·외부 내보내기
- **입력**: `videoKey: String`, `List<SubtitleSegment>`
- **출력**: `File` (`.srt` 경로) 또는 `List<SubtitleSegment>`

### Block 6: `feature:player` — MP4 동영상 플레이어 (Media3 ExoPlayer)
- **책임**: MP4 재생, 생성된 `.srt` 자막 연결(`MediaItem.SubtitleConfiguration`), 자막 켜기/끄기·글자 크기 조절·재생 속도 및 탐색 컨트롤 제공
- **입력**: `videoUri: Uri`, `subtitleFile: File?`
- **출력**: 재생 UI 및 플레이어 상태

### Block 7: `core:worker` — 백그라운드 자막 생성 오케스트레이터
- **책임**: `Block 2(추출) → Block 3(STT) → Block 5(SRT 저장)` 파이프라인을 `ForegroundService` 또는 `WorkManager`에서 안정적으로 실행하고 취소/진행률 알림 관리
- **입력**: `SubtitleJobRequest(videoUri, modelId, languageCode)`
- **출력**: `StateFlow<SubtitleJobState>` (`Idle`, `Extracting`, `Transcribing`, `Completed`, `Error`)

---

## 단계별 구현 마일스톤

1. **Milestone 1 (프로젝트 골격 & 기본 플레이어)**: Gradle/Compose/Media3 프로젝트 초기화, `Block 1` + `Block 6` (로컬 MP4 재생 + 수동/샘플 `.srt` 표시)
2. **Milestone 2 (오디오 추출 & SRT 캐시)**: `Block 2` (`core:audio`) + `Block 5` (`core:subtitle`) 구현 및 단위 테스트
3. **Milestone 3 (온디바이스 Whisper 연동)**: Android NDK/CMake 설정, `Block 3` (`core:whisper` JNI) + `Block 4` (`core:model`) 구현
4. **Milestone 4 (파이프라인 통합 & UI 완성)**: `Block 7` (`core:worker`) 연결, 언어 선택(자동/영어/일본어/필리핀어/태국어 등), 진행률 UI, 최종 검증
