package com.whisperplay.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.settings.AppSettings
import com.whisperplay.core.worker.SubtitleJobRequest
import com.whisperplay.core.worker.SubtitleJobState
import com.whisperplay.feature.library.LibraryScreen
import com.whisperplay.feature.library.LibraryVideoItem
import com.whisperplay.feature.library.LinkedFolder
import com.whisperplay.feature.library.VideoMetadataResolver
import com.whisperplay.feature.player.PlayableVideo
import com.whisperplay.feature.player.PlayerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class IncomingExternalRequest(
    val uri: Uri,
    val token: Long = System.nanoTime(),
)

class MainActivity : ComponentActivity() {
    private var incomingExternalRequest by mutableStateOf<IncomingExternalRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            ExternalVideoIntentParser.extractVideoUri(intent)?.let { uri ->
                incomingExternalRequest = IncomingExternalRequest(uri)
            }
        }
        val container = (application as WhisperPlayApplication).container

        setContent {
            WhisperPlayTheme {
                WhisperPlayRoot(
                    container = container,
                    incomingExternalRequest = incomingExternalRequest,
                    onConsumeIncomingRequest = { incomingExternalRequest = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ExternalVideoIntentParser.extractVideoUri(intent)?.let { uri ->
            incomingExternalRequest = IncomingExternalRequest(uri)
        }
    }
}

@Composable
private fun WhisperPlayTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun WhisperPlayRoot(
    container: AppContainer,
    incomingExternalRequest: IncomingExternalRequest?,
    onConsumeIncomingRequest: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val savedUriStringsState by container.settingsRepository.savedVideoUrisFlow.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val savedFolderTreeStringsState by container.settingsRepository.savedFolderTreeUrisFlow.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val savedUriStrings = savedUriStringsState.orEmpty()
    val savedFolderTreeStrings = savedFolderTreeStringsState.orEmpty()
    val subtitleJobState by container.subtitleOrchestrator.state.collectAsStateWithLifecycle()
    val queuedVideoKeys by container.subtitleOrchestrator.queuedVideoKeys.collectAsStateWithLifecycle()

    var videos by remember { mutableStateOf<List<LibraryVideoItem>>(emptyList()) }
    var linkedFolders by remember { mutableStateOf<List<LinkedFolder>>(emptyList()) }
    var initialLibraryLoaded by remember { mutableStateOf(false) }

    var playingIndex by remember { mutableStateOf<Int?>(null) }
    var standaloneExternalVideo by remember { mutableStateOf<LibraryVideoItem?>(null) }

    var installedModelIds by remember { mutableStateOf(container.modelManager.installedModelIds()) }
    var downloadState by remember { mutableStateOf<ModelDownloadState>(ModelDownloadState.Idle) }
    var activeDownloadJob by remember { mutableStateOf<Job?>(null) }
    var pendingSubtitleRequest by remember { mutableStateOf<SubtitleJobRequest?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        pendingSubtitleRequest?.let { req ->
            SubtitleForegroundService.enqueue(context, req)
            pendingSubtitleRequest = null
        }
    }

    fun startSubtitleGeneration(request: SubtitleJobRequest) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSubtitleRequest = request
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            SubtitleForegroundService.enqueue(context, request)
        }
    }

    // Wait until DataStore emits real saved folders & files before marking initialLibraryLoaded
    LaunchedEffect(savedFolderTreeStringsState, savedUriStringsState, subtitleJobState) {
        val foldersData = savedFolderTreeStringsState ?: return@LaunchedEffect
        val filesData = savedUriStringsState ?: return@LaunchedEffect

        val (folders, mergedVideos) = withContext(Dispatchers.IO) {
            val resolvedFolders = foldersData.map { treeStr ->
                VideoMetadataResolver.resolveFolder(context, Uri.parse(treeStr))
            }
            val folderVideos = foldersData.flatMap { treeStr ->
                VideoMetadataResolver.scanFolder(context, Uri.parse(treeStr), container.subtitleCache)
            }
            val singleVideos = filesData.map { uriStr ->
                VideoMetadataResolver.fromUri(context, Uri.parse(uriStr), container.subtitleCache)
            }
            val seen = HashSet<String>()
            val combined = buildList {
                for (item in folderVideos + singleVideos) {
                    if (seen.add(item.key)) add(item)
                }
            }
            resolvedFolders to combined
        }
        linkedFolders = folders
        videos = mergedVideos
        initialLibraryLoaded = true

        // Refresh standalone external video subtitle flag if generation completed for it
        val ext = standaloneExternalVideo
        if (ext != null) {
            standaloneExternalVideo = ext.copy(
                hasSubtitle = container.subtitleCache.hasSubtitle(ext.key) || ext.siblingSrtUri != null,
            )
        }
    }

    // Handle videos opened from external file managers (Samsung My Files, Google Files, etc.)
    LaunchedEffect(incomingExternalRequest?.token, initialLibraryLoaded) {
        val request = incomingExternalRequest ?: return@LaunchedEffect
        if (!initialLibraryLoaded) return@LaunchedEffect

        val resolved = withContext(Dispatchers.IO) {
            VideoMetadataResolver.fromUri(context, request.uri, container.subtitleCache)
        }
        val matchedIndex = ExternalVideoIntentParser.findMatchingPlaylistIndex(
            incoming = ExternalVideoMatchCandidate(
                uriString = resolved.uri.toString(),
                displayName = resolved.displayName,
                fileSizeBytes = resolved.fileSizeBytes,
            ),
            playlist = videos.map {
                ExternalVideoMatchCandidate(
                    uriString = it.uri.toString(),
                    displayName = it.displayName,
                    fileSizeBytes = it.fileSizeBytes,
                )
            },
        )

        if (matchedIndex != null) {
            standaloneExternalVideo = null
            playingIndex = matchedIndex
        } else {
            playingIndex = null
            standaloneExternalVideo = resolved
        }
        onConsumeIncomingRequest()
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val merged = (savedFolderTreeStrings + treeUri.toString()).distinct()
        scope.launch { container.settingsRepository.setSavedFolderTreeUris(merged) }
    }

    val openVideosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult

        val persistedStrings = uris.map { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            uri.toString()
        }

        val merged = (savedUriStrings + persistedStrings).distinct()
        scope.launch { container.settingsRepository.setSavedVideoUris(merged) }
    }

    val activeExternal = standaloneExternalVideo
    val activePlayingIndex = playingIndex

    if (activeExternal != null) {
        BackHandler { standaloneExternalVideo = null }
        val playable = PlayableVideo(
            key = activeExternal.key,
            uri = activeExternal.uri,
            title = activeExternal.displayName,
            srtFile = container.subtitleCache.getCachedSrt(activeExternal.key),
            srtUri = activeExternal.siblingSrtUri,
        )
        PlayerScreen(
            playlist = listOf(playable),
            currentIndex = 0,
            settings = settings,
            onSelectIndex = {},
            onBack = { standaloneExternalVideo = null },
            onRequestGenerateSubtitle = { target ->
                startSubtitleGeneration(
                    SubtitleJobRequest(
                        videoUriString = target.uri.toString(),
                        videoKey = target.key,
                        videoTitle = target.title,
                        modelId = settings.selectedModelId,
                        languageCode = settings.defaultLanguageCode,
                        parentTreeUriString = activeExternal.parentTreeUri?.toString(),
                    ),
                )
            },
        )
    } else if (activePlayingIndex != null && videos.isNotEmpty()) {
        BackHandler { playingIndex = null }
        val playlist = videos.map { item ->
            PlayableVideo(
                key = item.key,
                uri = item.uri,
                title = item.displayName,
                srtFile = container.subtitleCache.getCachedSrt(item.key),
                srtUri = item.siblingSrtUri,
            )
        }
        val safeIndex = activePlayingIndex.coerceIn(0, playlist.lastIndex)
        PlayerScreen(
            playlist = playlist,
            currentIndex = safeIndex,
            settings = settings,
            onSelectIndex = { newIdx -> playingIndex = newIdx },
            onBack = { playingIndex = null },
            onRequestGenerateSubtitle = { target ->
                val matchingItem = videos.firstOrNull { it.key == target.key }
                startSubtitleGeneration(
                    SubtitleJobRequest(
                        videoUriString = target.uri.toString(),
                        videoKey = target.key,
                        videoTitle = target.title,
                        modelId = settings.selectedModelId,
                        languageCode = settings.defaultLanguageCode,
                        parentTreeUriString = matchingItem?.parentTreeUri?.toString(),
                    ),
                )
            },
        )
    } else {
        LibraryScreen(
            videos = videos,
            linkedFolders = linkedFolders,
            settings = settings,
            installedModelIds = installedModelIds,
            modelDownloadState = downloadState,
            subtitleJobState = subtitleJobState,
            queuedVideoKeys = queuedVideoKeys,
            onReadSubtitleText = { video ->
                val cached = container.subtitleCache.getCachedSrt(video.key)
                    ?.let { file -> runCatching { file.readText(Charsets.UTF_8) }.getOrNull() }
                cached ?: video.siblingSrtUri?.let { srtUri ->
                    runCatching {
                        context.contentResolver.openInputStream(srtUri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        }
                    }.getOrNull()
                }
            },
            onPickFolder = {
                openFolderLauncher.launch(null)
            },
            onRemoveFolder = { folder ->
                val remaining = savedFolderTreeStrings.filterNot { it == folder.treeUri.toString() }
                scope.launch { container.settingsRepository.setSavedFolderTreeUris(remaining) }
            },
            onPickVideos = {
                openVideosLauncher.launch(arrayOf("video/mp4", "video/*"))
            },
            onPlayVideo = { index -> playingIndex = index },
            onGenerateSubtitle = { video ->
                startSubtitleGeneration(
                    SubtitleJobRequest(
                        videoUriString = video.uri.toString(),
                        videoKey = video.key,
                        videoTitle = video.displayName,
                        modelId = settings.selectedModelId,
                        languageCode = settings.defaultLanguageCode,
                        parentTreeUriString = video.parentTreeUri?.toString(),
                    ),
                )
            },
            onCancelSubtitleJob = { SubtitleForegroundService.cancelAll(context) },
            onDismissJobStatus = { container.subtitleOrchestrator.resetIfFinished() },
            onRemoveVideo = { target ->
                val remaining = savedUriStrings.filterNot { it == target.uri.toString() }
                scope.launch { container.settingsRepository.setSavedVideoUris(remaining) }
            },
            onDoubleTapSeekChange = { sec ->
                scope.launch { container.settingsRepository.setDoubleTapSeekSeconds(sec) }
            },
            onLanguageChange = { code ->
                scope.launch { container.settingsRepository.setDefaultLanguageCode(code) }
            },
            onSubtitleFontSizeChange = { sizeSp ->
                scope.launch { container.settingsRepository.setSubtitleFontSizeSp(sizeSp) }
            },
            onSubtitlesDefaultChange = { enabled ->
                scope.launch { container.settingsRepository.setSubtitlesEnabledByDefault(enabled) }
            },
            onSelectModel = { modelId ->
                scope.launch { container.settingsRepository.setSelectedModelId(modelId) }
            },
            onDownloadModel = { spec ->
                activeDownloadJob?.cancel()
                activeDownloadJob = scope.launch {
                    container.modelManager.downloadModel(spec).collect { state ->
                        downloadState = state
                        if (state is ModelDownloadState.Completed) {
                            installedModelIds = container.modelManager.installedModelIds()
                        }
                    }
                }
            },
            onDeleteModel = { modelId ->
                container.modelManager.deleteModel(modelId)
                installedModelIds = container.modelManager.installedModelIds()
            },
        )
    }
}
