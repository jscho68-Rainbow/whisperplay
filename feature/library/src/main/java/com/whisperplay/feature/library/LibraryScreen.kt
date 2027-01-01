package com.whisperplay.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whisperplay.core.model.ModelCatalog
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.model.SttModelFamily
import com.whisperplay.core.model.WhisperModelSpec
import com.whisperplay.core.settings.AppSettings
import com.whisperplay.core.settings.ResolvedSttEngine
import com.whisperplay.core.settings.SttEngineMode
import com.whisperplay.core.settings.SttEngineRouter
import com.whisperplay.core.settings.SupportedLanguages
import com.whisperplay.core.worker.SubtitleJobState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    hasStoragePermission: Boolean,
    listing: ExplorerDirectoryListing?,
    shortcuts: List<ExplorerShortcut>,
    sortOrder: ExplorerSortOrder,
    settings: AppSettings,
    installedModelIds: Set<String>,
    modelDownloadState: ModelDownloadState,
    subtitleJobState: SubtitleJobState,
    queuedVideoKeys: Set<String>,
    onRequestStoragePermission: () -> Unit,
    onNavigateToPath: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onCycleSortOrder: () -> Unit,
    onPlayVideo: (Int) -> Unit,
    onGenerateSubtitle: (ExplorerVideoItem) -> Unit,
    onCancelQueuedSubtitle: (ExplorerVideoItem) -> Unit = {},
    onReadSubtitleText: (ExplorerVideoItem) -> String?,
    onCancelSubtitleJob: () -> Unit,
    onDismissJobStatus: () -> Unit,
    onDoubleTapSeekChange: (Int) -> Unit,
    onLanguageChange: (String) -> Unit,
    onEngineModeChange: (SttEngineMode) -> Unit = {},
    onTranslateToKoreanChange: (Boolean) -> Unit = {},
    onSubtitleFontSizeChange: (Int) -> Unit,
    onSubtitleBgAlphaChange: (Int) -> Unit = {},
    onSubtitlesDefaultChange: (Boolean) -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (WhisperModelSpec) -> Unit,
    onDeleteModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSettingsSheet by remember { mutableStateOf(false) }
    var previewSubtitleDialog by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    val senseVoiceInstalled = installedModelIds.contains(ModelCatalog.SENSE_VOICE_ID)
    val whisperInstalled = installedModelIds.contains(settings.selectedModelId)
    val recommendedForLang = SttEngineRouter.recommendedEngineForLanguage(settings.defaultLanguageCode)
    val resolvedActiveEngine = SttEngineRouter.resolveEngine(
        mode = settings.sttEngineMode,
        languageCode = settings.defaultLanguageCode,
        senseVoiceInstalled = senseVoiceInstalled,
        whisperInstalled = whisperInstalled,
    )
    val needsModelBanner = when (recommendedForLang) {
        ResolvedSttEngine.SENSE_VOICE -> !senseVoiceInstalled && settings.sttEngineMode != SttEngineMode.WHISPER
        ResolvedSttEngine.WHISPER -> !whisperInstalled
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("WhisperPlay", fontWeight = FontWeight.Bold)
                        Text(
                            text = "${SupportedLanguages.labelFor(settings.defaultLanguageCode)} · ${resolvedActiveEngine.shortLabel} · 더블탭 ${settings.doubleTapSeekSeconds}초",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (hasStoragePermission) {
                        IconButton(onClick = onCycleSortOrder) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "정렬 기준 변경 (${sortOrder.label})",
                            )
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "새로고침",
                            )
                        }
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "설정 및 모델 관리")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (needsModelBanner) {
                val isFastPrompt = recommendedForLang == ResolvedSttEngine.SENSE_VOICE
                val spec = if (isFastPrompt) {
                    ModelCatalog.findById(ModelCatalog.SENSE_VOICE_ID)
                } else {
                    ModelCatalog.findById(settings.selectedModelId)
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isFastPrompt) {
                                    "⚡ SenseVoice 초고속 모델 추천"
                                } else {
                                    "🌐 오프라인 Whisper 다국어 모델 필요"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (isFastPrompt) {
                                    "${spec.displayName} (~${spec.approxSizeMb}MB)을 받으면 영/일/한/중 자막이 5~10배 빨라집니다."
                                } else {
                                    "${spec.displayName} (~${spec.approxSizeMb}MB) 다운로드 후 다국어 자막 생성 가능"
                                },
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

            SubtitleJobBanner(
                state = subtitleJobState,
                onCancel = onCancelSubtitleJob,
                onDismiss = onDismissJobStatus,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )

            if (!hasStoragePermission) {
                StoragePermissionOnboarding(
                    onRequestPermission = onRequestStoragePermission,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // Quick folder shortcuts bar
                if (shortcuts.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        shortcuts.forEach { shortcut ->
                            val isSelected = listing?.currentPath == shortcut.path
                            FilterChip(
                                selected = isSelected,
                                onClick = { onNavigateToPath(shortcut.path) },
                                label = { Text(shortcut.label) },
                            )
                        }
                    }
                }

                // Current directory breadcrumb bar + Up button
                if (listing != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (listing.parentPath != null) {
                                IconButton(
                                    onClick = onNavigateUp,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "상위 폴더로 이동",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = FileExplorerEngine.formatBreadcrumb(
                                    listing.rootPath,
                                    listing.currentPath,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "폴더 ${listing.folders.size} · 영상 ${listing.videos.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (listing.folders.isEmpty() && listing.videos.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "이 폴더에 동영상이나 하위 폴더가 없습니다",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 14.dp,
                                end = 14.dp,
                                top = 8.dp,
                                bottom = 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(listing.folders, key = { "dir:${it.path}" }) { folder ->
                                FolderRowCard(
                                    folder = folder,
                                    onClick = { onNavigateToPath(folder.path) },
                                )
                            }

                            itemsIndexed(listing.videos, key = { _, item -> "vid:${item.filePath}" }) { index, video ->
                                val isBusy = when (subtitleJobState) {
                                    is SubtitleJobState.ExtractingAudio -> subtitleJobState.videoKey == video.key
                                    is SubtitleJobState.Transcribing -> subtitleJobState.videoKey == video.key
                                    is SubtitleJobState.Translating -> subtitleJobState.videoKey == video.key
                                    is SubtitleJobState.SavingSrt -> subtitleJobState.videoKey == video.key
                                    else -> false
                                }
                                val isQueued = video.key in queuedVideoKeys
                                ExplorerVideoCard(
                                    video = video,
                                    isGenerating = isBusy,
                                    isQueued = isQueued,
                                    onPlay = { onPlayVideo(index) },
                                    onGenerateSubtitle = { onGenerateSubtitle(video) },
                                    onCancelQueued = { onCancelQueuedSubtitle(video) },
                                    onPreviewSubtitle = {
                                        val content = onReadSubtitleText(video) ?: "(자막 내용이 비어 있습니다)"
                                        val location = video.siblingSrtPath
                                            ?: "${video.parentDirectoryPath}/${video.displayName.substringBeforeLast('.')}.srt"
                                        previewSubtitleDialog = Triple(video.displayName, location, content)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (previewSubtitleDialog != null) {
        val (title, locationPath, srtContent) = previewSubtitleDialog!!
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
                        text = locationPath,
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
                onEngineModeChange = onEngineModeChange,
                onTranslateToKoreanChange = onTranslateToKoreanChange,
                onSubtitleFontSizeChange = onSubtitleFontSizeChange,
                onSubtitleBgAlphaChange = onSubtitleBgAlphaChange,
                onSubtitlesDefaultChange = onSubtitlesDefaultChange,
                onSelectModel = onSelectModel,
                onDownloadModel = onDownloadModel,
                onDeleteModel = onDeleteModel,
            )
        }
    }
}

@Composable
private fun StoragePermissionOnboarding(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "내장 파일 탐색기 권한이 필요합니다",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "스마트폰의 모든 동영상 폴더를 바로 탐색하고, 생성된 자막(.srt)을 동영상과 정확히 같은 폴더에 저장하기 위해 '모든 파일 접근 권한'을 1회 허용해 주세요.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(onClick = onRequestPermission) {
            Text("파일 접근 권한 허용하기")
        }
    }
}

@Composable
private fun FolderRowCard(
    folder: ExplorerFolderItem,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    if (folder.videoCount > 0) add("동영상 ${folder.videoCount}개")
                    if (folder.subFolderCount > 0) add("폴더 ${folder.subFolderCount}개")
                }.joinToString(" · ").ifEmpty { "비어 있음" }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (folder.videoCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun ExplorerVideoCard(
    video: ExplorerVideoItem,
    isGenerating: Boolean,
    isQueued: Boolean,
    onPlay: () -> Unit,
    onGenerateSubtitle: () -> Unit,
    onCancelQueued: () -> Unit,
    onPreviewSubtitle: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
    ) {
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
                    val sizeText = formatBytes(video.fileSizeBytes)
                    val subStatus = when {
                        isGenerating -> "백그라운드 자막 생성 중..."
                        isQueued -> "자막 생성 대기 중"
                        video.siblingSrtPath != null -> "자막 준비됨 (동일 폴더 .srt)"
                        video.hasSubtitle -> "자막 준비됨"
                        else -> "자막 없음"
                    }
                    Text(
                        text = "$sizeText · $subStatus",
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
                if (isQueued) {
                    OutlinedButton(
                        onClick = onCancelQueued,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("대기 취소")
                    }
                } else {
                    OutlinedButton(
                        onClick = onGenerateSubtitle,
                        enabled = !isGenerating,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            when {
                                isGenerating -> "생성 중..."
                                video.hasSubtitle -> "자막 재생성"
                                else -> "자막 생성"
                            },
                        )
                    }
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
                    val pct = (state.progress * 100).toInt().coerceIn(0, 100)
                    ActiveProgressContent(
                        activeStep = 1,
                        stageLabel = "① 오디오 추출",
                        percentText = "$pct%",
                        videoTitle = state.videoTitle,
                        queuedCount = state.queuedCount,
                        progressFraction = state.progress.coerceIn(0f, 1f),
                        indeterminate = false,
                        onCancel = onCancel,
                    )
                }

                is SubtitleJobState.Transcribing -> {
                    val pct = state.progressPercent.coerceIn(0, 100)
                    ActiveProgressContent(
                        activeStep = 2,
                        stageLabel = "② ${state.engineLabel}",
                        percentText = "$pct%",
                        videoTitle = state.videoTitle,
                        queuedCount = state.queuedCount,
                        progressFraction = (pct / 100f).coerceIn(0f, 1f),
                        indeterminate = pct == 0,
                        onCancel = onCancel,
                    )
                }

                is SubtitleJobState.Translating -> {
                    val pct = state.progressPercent.coerceIn(0, 100)
                    ActiveProgressContent(
                        activeStep = 3,
                        stageLabel = "③ ${state.statusDetail}",
                        percentText = if (pct == 0) "준비" else "$pct%",
                        videoTitle = state.videoTitle,
                        queuedCount = state.queuedCount,
                        progressFraction = (pct / 100f).coerceIn(0f, 1f),
                        indeterminate = pct == 0,
                        onCancel = onCancel,
                    )
                }

                is SubtitleJobState.SavingSrt -> {
                    ActiveProgressContent(
                        activeStep = 3,
                        stageLabel = "③ .srt 저장",
                        percentText = "마무리",
                        videoTitle = state.videoTitle,
                        queuedCount = state.queuedCount,
                        progressFraction = 1f,
                        indeterminate = true,
                        onCancel = onCancel,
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
                                text = "자막 생성 완료 (${state.segmentCount}개 구간)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = state.videoTitle,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!state.exportedPath.isNullOrBlank()) {
                                Text(
                                    text = "저장됨: ${state.exportedPath}",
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

@Composable
private fun ActiveProgressContent(
    activeStep: Int,
    stageLabel: String,
    percentText: String,
    videoTitle: String,
    queuedCount: Int,
    progressFraction: Float,
    indeterminate: Boolean,
    onCancel: () -> Unit,
) {
    // Compact 3-stage stepper: ① 오디오 추출 → ② AI 자막 인식 → ③ .srt 저장
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepPill(stepNumber = 1, label = "오디오 추출", activeStep = activeStep)
        Text("→", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StepPill(stepNumber = 2, label = "AI 자막 인식", activeStep = activeStep)
        Text("→", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StepPill(stepNumber = 3, label = "번역·저장", activeStep = activeStep)
    }

    Spacer(modifier = Modifier.height(8.dp))

    // Dedicated row for stage + bold non-truncatable percentage + Cancel button
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stageLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        ) {
            Text(
                text = percentText,
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (queuedCount > 0) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "대기 ${queuedCount}개",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        TextButton(onClick = onCancel) {
            Text(if (queuedCount > 0) "전체 취소" else "취소")
        }
    }

    // Separate dedicated row for long filenames so % is never squeezed
    Text(
        text = videoTitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

    Spacer(modifier = Modifier.height(6.dp))
    if (indeterminate) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(
            progress = { progressFraction },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StepPill(
    stepNumber: Int,
    label: String,
    activeStep: Int,
) {
    val done = stepNumber < activeStep
    val current = stepNumber == activeStep
    val prefix = when {
        done -> "✓ "
        current -> "● "
        else -> "○ "
    }
    Text(
        text = "$prefix$label",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (current || done) FontWeight.Bold else FontWeight.Normal,
        color = when {
            current -> MaterialTheme.colorScheme.primary
            done -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndModelsSheet(
    settings: AppSettings,
    installedModelIds: Set<String>,
    downloadState: ModelDownloadState,
    onDoubleTapSeekChange: (Int) -> Unit,
    onLanguageChange: (String) -> Unit,
    onEngineModeChange: (SttEngineMode) -> Unit,
    onTranslateToKoreanChange: (Boolean) -> Unit,
    onSubtitleFontSizeChange: (Int) -> Unit,
    onSubtitleBgAlphaChange: (Int) -> Unit,
    onSubtitlesDefaultChange: (Boolean) -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (WhisperModelSpec) -> Unit,
    onDeleteModel: (String) -> Unit,
) {
    val recommendedForLang = SttEngineRouter.recommendedEngineForLanguage(settings.defaultLanguageCode)
    val senseVoiceInstalled = installedModelIds.contains(ModelCatalog.SENSE_VOICE_ID)
    val whisperInstalled = installedModelIds.contains(settings.selectedModelId)
    val effectiveEngine = SttEngineRouter.resolveEngine(
        mode = settings.sttEngineMode,
        languageCode = settings.defaultLanguageCode,
        senseVoiceInstalled = senseVoiceInstalled,
        whisperInstalled = whisperInstalled,
    )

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
            text = "음성 인식(STT) 대상 언어 (⚡=SenseVoice 고속, 🌐=Whisper)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SupportedLanguages.all.forEach { option ->
                val iconPrefix = if (option.recommendedEngine == ResolvedSttEngine.SENSE_VOICE) "⚡ " else "🌐 "
                FilterChip(
                    selected = settings.defaultLanguageCode == option.code,
                    onClick = { onLanguageChange(option.code) },
                    label = { Text("$iconPrefix${option.label}") },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            ),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "현재 언어 추천 엔진: ${recommendedForLang.badgeLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "실제 실행 엔진: ${effectiveEngine.shortLabel} (${settings.sttEngineMode.label})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "음성 인식 엔진 모드",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SttEngineMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.sttEngineMode == mode,
                    onClick = { onEngineModeChange(mode) },
                    label = { Text(mode.label) },
                )
            }
        }
        Text(
            text = settings.sttEngineMode.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "자막 한국어 자동 번역 (오프라인)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "외국어 음성을 인식한 뒤 모든 자막을 한국어로 번역해 저장합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = settings.translateToKorean,
                onCheckedChange = onTranslateToKoreanChange,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "자막 글자 크기",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${settings.subtitleFontSizeSp}sp",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = settings.subtitleFontSizeSp.toFloat(),
            onValueChange = { onSubtitleFontSizeChange(it.toInt()) },
            valueRange = AppSettings.MIN_SUBTITLE_FONT_SIZE_SP.toFloat()..AppSettings.MAX_SUBTITLE_FONT_SIZE_SP.toFloat(),
            steps = AppSettings.MAX_SUBTITLE_FONT_SIZE_SP - AppSettings.MIN_SUBTITLE_FONT_SIZE_SP - 1,
            modifier = Modifier.fillMaxWidth(),
        )
        // Live subtitle style preview
        Surface(
            color = Color(0xFF2B3A4A),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            val previewAlpha = (settings.subtitleBgAlphaPercent / 100f).coerceIn(0f, 0.8f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    color = if (previewAlpha > 0f) Color.Black.copy(alpha = previewAlpha) else Color.Transparent,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "한국어 자막 미리보기입니다 (${settings.subtitleFontSizeSp}sp)",
                        color = Color.White,
                        style = TextStyle(
                            fontSize = settings.subtitleFontSizeSp.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.95f),
                                offset = Offset(1.5f, 1.5f),
                                blurRadius = 5f,
                            ),
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "자막 배경 투명도",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSettings.SUBTITLE_BG_ALPHA_OPTIONS.forEach { (alphaPercent, label) ->
                FilterChip(
                    selected = settings.subtitleBgAlphaPercent == alphaPercent,
                    onClick = { onSubtitleBgAlphaChange(alphaPercent) },
                    label = { Text(label) },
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
            text = "온디바이스 AI 모델 관리",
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

        Text(
            text = "⚡ 초고속 엔진 (영어 · 일본어 · 한국어 · 중국어)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        ModelCatalog.senseVoiceModels.forEach { spec ->
            ModelSpecCard(
                spec = spec,
                installed = installedModelIds.contains(spec.id),
                isSelected = installedModelIds.contains(spec.id),
                downloadState = downloadState,
                showSelectButton = false,
                onSelect = {},
                onDownload = { onDownloadModel(spec) },
                onDelete = { onDeleteModel(spec.id) },
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "🌐 다국어 엔진 (필리핀어 · 태국어 등 99개 언어 · Silero VAD 내장)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        ModelCatalog.whisperModels.forEach { spec ->
            ModelSpecCard(
                spec = spec,
                installed = installedModelIds.contains(spec.id),
                isSelected = settings.selectedModelId == spec.id,
                downloadState = downloadState,
                showSelectButton = true,
                onSelect = { onSelectModel(spec.id) },
                onDownload = {
                    if (spec.family == SttModelFamily.WHISPER) onSelectModel(spec.id)
                    onDownloadModel(spec)
                },
                onDelete = { onDeleteModel(spec.id) },
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ModelSpecCard(
    spec: WhisperModelSpec,
    installed: Boolean,
    isSelected: Boolean,
    downloadState: ModelDownloadState,
    showSelectButton: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDownloadingThis = downloadState is ModelDownloadState.Downloading &&
        downloadState.modelId == spec.id

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected && installed) {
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
                    if (isSelected || !showSelectButton) {
                        AssistChip(onClick = {}, label = { Text("준비됨") })
                    } else {
                        TextButton(onClick = onSelect) {
                            Text("선택")
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "모델 삭제")
                    }
                } else {
                    Button(
                        enabled = downloadState !is ModelDownloadState.Downloading,
                        onClick = onDownload,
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

private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format("%.2f GB", mb / 1024.0)
    } else {
        String.format("%.1f MB", mb)
    }
}
