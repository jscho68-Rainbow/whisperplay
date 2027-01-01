package com.whisperplay.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.whisperplay.core.model.ModelCatalog
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.model.WhisperModelSpec
import com.whisperplay.core.settings.AppSettings
import com.whisperplay.core.settings.SupportedLanguages
import com.whisperplay.core.worker.SubtitleJobState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    videos: List<LibraryVideoItem>,
    linkedFolders: List<LinkedFolder> = emptyList(),
    settings: AppSettings,
    installedModelIds: Set<String>,
    modelDownloadState: ModelDownloadState,
    subtitleJobState: SubtitleJobState,
    queuedVideoKeys: Set<String> = emptySet(),
    onReadSubtitleText: (LibraryVideoItem) -> String? = { null },
    onPickFolder: () -> Unit = {},
    onRemoveFolder: (LinkedFolder) -> Unit = {},
    onPickVideos: () -> Unit,
    onPlayVideo: (Int) -> Unit,
    onGenerateSubtitle: (LibraryVideoItem) -> Unit,
    onCancelSubtitleJob: () -> Unit,
    onDismissJobStatus: () -> Unit,
    onRemoveVideo: (LibraryVideoItem) -> Unit,
    onDoubleTapSeekChange: (Int) -> Unit,
    onLanguageChange: (String) -> Unit,
    onSubtitleFontSizeChange: (Int) -> Unit,
    onSubtitlesDefaultChange: (Boolean) -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (WhisperModelSpec) -> Unit,
    onDeleteModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSettingsSheet by remember { mutableStateOf(false) }
    var previewSubtitleDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    val activeModelInstalled = installedModelIds.contains(settings.selectedModelId)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("WhisperPlay", fontWeight = FontWeight.Bold)
                        Text(
                            text = "언어: ${SupportedLanguages.labelFor(settings.defaultLanguageCode)} · 더블탭 ${settings.doubleTapSeekSeconds}초",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onPickVideos) {
                        Icon(Icons.Default.Add, contentDescription = "개별 MP4 파일 추가")
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "설정 및 모델 관리")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPickFolder,
                icon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null) },
                text = { Text("폴더 추가") },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Prompt user to download the selected Whisper model if not yet installed
            if (!activeModelInstalled) {
                val spec = ModelCatalog.findById(settings.selectedModelId)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "오프라인 Whisper 모델 필요",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${spec.displayName} (약 ${spec.approxSizeMb}MB)을 다운로드하면 인터넷 없이 자동 자막 생성이 가능합니다.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = { showSettingsSheet = true }) {
                            Text("모델 받기")
                        }
                    }
                }
            }

            // Live Subtitle Generation Job Status Banner
            SubtitleJobBanner(
                state = subtitleJobState,
                onCancel = onCancelSubtitleJob,
                onDismiss = onDismissJobStatus,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            // Linked folders strip (SRT files are saved directly inside these folders)
            if (linkedFolders.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    linkedFolders.forEach { folder ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveFolder(folder) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "폴더 연결 해제",
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("${folder.displayName} (.srt 동일 폴더 저장)") },
                        )
                    }
                }
            }

            if (videos.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoFile,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "동영상 폴더를 추가해 주세요",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "하단 '폴더 추가'로 동영상 폴더를 선택하면 폴더 안의 MP4가 자동 등록되고, 생성된 자막(.srt)이 동영상과 정확히 같은 폴더에 저장됩니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(onClick = onPickVideos) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("개별 MP4 파일만 추가")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 88.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(videos, key = { _, item -> item.key }) { index, video ->
                        val isBusy = when (subtitleJobState) {
                            is SubtitleJobState.ExtractingAudio -> subtitleJobState.videoKey == video.key
                            is SubtitleJobState.Transcribing -> subtitleJobState.videoKey == video.key
                            else -> false
                        }
                        val isQueued = video.key in queuedVideoKeys
                        VideoCard(
                            video = video,
                            isGenerating = isBusy,
                            isQueued = isQueued,
                            onPlay = { onPlayVideo(index) },
                            onGenerateSubtitle = { onGenerateSubtitle(video) },
                            onPreviewSubtitle = {
                                val text = onReadSubtitleText(video) ?: "(자막 내용이 비어 있습니다)"
                                val location = video.folderDisplayName?.let { "$it 폴더" }
                                    ?: "Documents/WhisperPlay"
                                previewSubtitleDialog = "${video.displayName}\n[$location]" to text
                            },
                            onRemove = { onRemoveVideo(video) },
                        )
                    }
                }
            }
        }
    }

    if (previewSubtitleDialog != null) {
        val (titleWithLoc, srtContent) = previewSubtitleDialog!!
        val titleParts = titleWithLoc.split("\n", limit = 2)
        val title = titleParts.firstOrNull().orEmpty()
        val locLabel = titleParts.getOrNull(1)?.removeSurrounding("[", "]") ?: "Documents/WhisperPlay"
        AlertDialog(
            onDismissRequest = { previewSubtitleDialog = null },
            title = {
                Text(
                    text = "자막 미리보기 · $title",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = "저장 위치: $locLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = srtContent,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { previewSubtitleDialog = null }) {
                    Text("닫기")
                }
            },
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            SettingsAndModelsSheet(
                settings = settings,
                installedModelIds = installedModelIds,
                downloadState = modelDownloadState,
                onDoubleTapSeekChange = onDoubleTapSeekChange,
                onLanguageChange = onLanguageChange,
                onSubtitleFontSizeChange = onSubtitleFontSizeChange,
                onSubtitlesDefaultChange = onSubtitlesDefaultChange,
                onSelectModel = onSelectModel,
                onDownloadModel = onDownloadModel,
                onDeleteModel = onDeleteModel,
            )
        }
    }
}

@Composable
private fun VideoCard(
    video: LibraryVideoItem,
    isGenerating: Boolean,
    isQueued: Boolean,
    onPlay: () -> Unit,
    onGenerateSubtitle: () -> Unit,
    onPreviewSubtitle: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.VideoFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sizeText = video.fileSizeBytes?.let { formatBytes(it) } ?: "크기 확인 중"
                    val folderPrefix = video.folderDisplayName?.let { "$it · " } ?: ""
                    val subStatus = when {
                        isGenerating -> "백그라운드 자막 생성 중..."
                        isQueued -> "자막 생성 대기 중"
                        video.hasSubtitle && video.folderDisplayName != null -> "자막 준비됨 (동일 폴더 .srt)"
                        video.hasSubtitle -> "자막 준비됨 (Documents/WhisperPlay)"
                        else -> "자막 없음"
                    }
                    Text(
                        text = "$folderPrefix$sizeText · $subStatus",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (video.hasSubtitle || isGenerating) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (video.hasSubtitle) {
                    IconButton(onClick = onPreviewSubtitle) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = "자막 미리보기",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (video.parentTreeUri == null) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "목록에서 제거",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onPlay,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("재생")
                }
                OutlinedButton(
                    onClick = onGenerateSubtitle,
                    enabled = !isGenerating && !isQueued,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        when {
                            isGenerating -> "생성 중..."
                            isQueued -> "대기 중..."
                            video.hasSubtitle -> "자막 재생성"
                            else -> "자막 생성"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleJobBanner(
    state: SubtitleJobState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is SubtitleJobState.Idle) return

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = when (state) {
                is SubtitleJobState.Error -> MaterialTheme.colorScheme.errorContainer
                is SubtitleJobState.Completed -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            when (state) {
                is SubtitleJobState.ExtractingAudio -> {
                    val queueTag = if (state.queuedCount > 0) " (대기 ${state.queuedCount}개)" else ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "오디오 추출 중 (${(state.progress * 100).toInt()}%)$queueTag · ${state.videoTitle}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = onCancel) { Text("취소") }
                    }
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "백그라운드 실행 중 — 화면을 꺼도 작업이 계속됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is SubtitleJobState.Transcribing -> {
                    val queueTag = if (state.queuedCount > 0) " (대기 ${state.queuedCount}개)" else ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Whisper 자막 인식 중 (${state.progressPercent}%)$queueTag · ${state.videoTitle}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = onCancel) { Text("취소") }
                    }
                    LinearProgressIndicator(
                        progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "백그라운드 실행 중 — 다른 앱을 사용해도 알림바에서 진행률을 확인할 수 있습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is SubtitleJobState.Completed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "자막 생성 완료 (${state.segmentCount}개 구간) · ${state.videoTitle}",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!state.exportedPath.isNullOrBlank()) {
                                Text(
                                    text = "내 파일 저장됨: ${state.exportedPath}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "닫기")
                        }
                    }
                }

                is SubtitleJobState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "오류: ${state.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "닫기")
                        }
                    }
                }

                SubtitleJobState.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndModelsSheet(
    settings: AppSettings,
    installedModelIds: Set<String>,
    downloadState: ModelDownloadState,
    onDoubleTapSeekChange: (Int) -> Unit,
    onLanguageChange: (String) -> Unit,
    onSubtitleFontSizeChange: (Int) -> Unit,
    onSubtitlesDefaultChange: (Boolean) -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (WhisperModelSpec) -> Unit,
    onDeleteModel: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = "플레이어 & 자막 설정",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "좌/우 더블탭 이동 간격",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSettings.DOUBLE_TAP_SEEK_OPTIONS.forEach { seconds ->
                FilterChip(
                    selected = settings.doubleTapSeekSeconds == seconds,
                    onClick = { onDoubleTapSeekChange(seconds) },
                    label = { Text("${seconds}초") },
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "음성 인식(STT) 대상 언어",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SupportedLanguages.all.forEach { option ->
                FilterChip(
                    selected = settings.defaultLanguageCode == option.code,
                    onClick = { onLanguageChange(option.code) },
                    label = { Text(option.label) },
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "자막 글자 크기",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSettings.SUBTITLE_FONT_SIZE_OPTIONS.forEach { sizeSp ->
                FilterChip(
                    selected = settings.subtitleFontSizeSp == sizeSp,
                    onClick = { onSubtitleFontSizeChange(sizeSp) },
                    label = { Text("${sizeSp}sp") },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("재생 시 자막 기본 표시", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = settings.subtitlesEnabledByDefault,
                onCheckedChange = onSubtitlesDefaultChange,
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        Text(
            text = "온디바이스 Whisper 모델 관리",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (downloadState is ModelDownloadState.Error) {
            Text(
                text = "다운로드 오류: ${downloadState.message}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        ModelCatalog.all.forEach { spec ->
            val installed = installedModelIds.contains(spec.id)
            val isSelected = settings.selectedModelId == spec.id
            val isDownloadingThis = downloadState is ModelDownloadState.Downloading &&
                downloadState.modelId == spec.id

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                ),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${spec.displayName} (~${spec.approxSizeMb}MB)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = spec.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (installed) {
                            if (isSelected) {
                                AssistChip(onClick = {}, label = { Text("사용 중") })
                            } else {
                                TextButton(onClick = { onSelectModel(spec.id) }) {
                                    Text("선택")
                                }
                            }
                            IconButton(onClick = { onDeleteModel(spec.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "모델 삭제")
                            }
                        } else {
                            Button(
                                enabled = downloadState !is ModelDownloadState.Downloading,
                                onClick = {
                                    onSelectModel(spec.id)
                                    onDownloadModel(spec)
                                },
                            ) {
                                Icon(
                                    Icons.Default.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("받기")
                            }
                        }
                    }

                    if (isDownloadingThis) {
                        val dl = downloadState as ModelDownloadState.Downloading
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { dl.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${(dl.progress * 100).toInt()}% (${formatBytes(dl.downloadedBytes)})",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format("%.2f GB", mb / 1024.0)
    } else {
        String.format("%.1f MB", mb)
    }
}
