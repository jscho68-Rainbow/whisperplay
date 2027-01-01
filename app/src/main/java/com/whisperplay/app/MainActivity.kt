package com.whisperplay.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.whisperplay.core.model.ModelDownloadState
import com.whisperplay.core.settings.AppSettings
import com.whisperplay.core.worker.SubtitleJobRequest
import com.whisperplay.feature.library.ExplorerDirectoryListing
import com.whisperplay.feature.library.ExplorerSortOrder
import com.whisperplay.feature.library.ExplorerVideoItem
import com.whisperplay.feature.library.ExternalVideoFallback
import com.whisperplay.feature.library.FileExplorerEngine
import com.whisperplay.feature.library.LibraryScreen
import com.whisperplay.feature.library.VideoMetadataResolver
import com.whisperplay.feature.player.PlayableVideo
import com.whisperplay.feature.player.PlayerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val rootDir = remember { Environment.getExternalStorageDirectory() }
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val lastSavedPath by container.settingsRepository.lastExplorerPathFlow.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val subtitleJobState by container.subtitleOrchestrator.state.collectAsStateWithLifecycle()
    val queuedVideoKeys by container.subtitleOrchestrator.queuedVideoKeys.collectAsStateWithLifecycle()

    var hasStoragePermission by remember {
        mutableStateOf(StoragePermissionHelper.hasFullStorageAccess(context))
    }
    var currentPath by remember { mutableStateOf(rootDir.absolutePath) }
    var initializedFromSavedPath by remember { mutableStateOf(false) }
    var sortOrder by remember { mutableStateOf(ExplorerSortOrder.NAME_ASC) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var listing by remember { mutableStateOf<ExplorerDirectoryListing?>(null) }

    var playingIndex by remember { mutableStateOf<Int?>(null) }
    var standaloneExternalVideo by remember { mutableStateOf<ExternalVideoFallback?>(null) }

    var installedModelIds by remember { mutableStateOf(container.modelManager.installedModelIds()) }
    var downloadState by remember { mutableStateOf<ModelDownloadState>(ModelDownloadState.Idle) }
    var activeDownloadJob by remember { mutableStateOf<Job?>(null) }
    var pendingSubtitleRequest by remember { mutableStateOf<SubtitleJobRequest?>(null) }

    // Re-check storage permission automatically when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = StoragePermissionHelper.hasFullStorageAccess(context)
                if (granted != hasStoragePermission) {
                    hasStoragePermission = granted
                }
                if (granted) refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Restore last visited folder once after startup
    LaunchedEffect(lastSavedPath) {
        if (!initializedFromSavedPath && !lastSavedPath.isNullOrBlank()) {
            val savedDir = File(lastSavedPath!!)
            if (savedDir.exists() && savedDir.isDirectory) {
                currentPath = savedDir.absolutePath
            }
            initializedFromSavedPath = true
        }
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasStoragePermission = StoragePermissionHelper.hasFullStorageAccess(context)
        if (hasStoragePermission) refreshTick++
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        pendingSubtitleRequest?.let { req ->
            SubtitleForegroundService.enqueue(context, req)
            pendingSubtitleRequest = null
        }
    }

    fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                context.startActivity(StoragePermissionHelper.createManageAllFilesIntent(context))
            }.onFailure {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            legacyStorageLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ),
            )
        }
    }

    fun navigateToPath(path: String) {
        currentPath = path
        scope.launch { container.settingsRepository.setLastExplorerPath(path) }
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

    val shortcuts = remember(hasStoragePermission, rootDir) {
        if (hasStoragePermission) FileExplorerEngine.buildShortcuts(rootDir) else emptyList()
    }

    // Scan current directory whenever path, sort order, permission, or subtitle job updates
    LaunchedEffect(hasStoragePermission, currentPath, sortOrder, refreshTick, subtitleJobState) {
        if (!hasStoragePermission) {
            listing = null
            return@LaunchedEffect
        }
        listing = withContext(Dispatchers.IO) {
            FileExplorerEngine.listDirectory(
                rootDir = rootDir,
                currentDir = File(currentPath),
                subtitleCache = container.subtitleCache,
                sortOrder = sortOrder,
            )
        }
        val ext = standaloneExternalVideo
        if (ext != null) {
            standaloneExternalVideo = ext.copy(
                hasSubtitle = container.subtitleCache.hasSubtitle(ext.key),
            )
        }
    }

    // Handle videos opened from external file managers (Samsung My Files, Google Files, etc.)
    LaunchedEffect(incomingExternalRequest?.token, hasStoragePermission) {
        val request = incomingExternalRequest ?: return@LaunchedEffect

        val localFile = if (hasStoragePermission) {
            withContext(Dispatchers.IO) { StoragePermissionHelper.resolveLocalFile(context, request.uri) }
        } else {
            null
        }

        if (localFile != null && localFile.parentFile != null) {
            val parentDir = localFile.parentFile!!
            val scanned = withContext(Dispatchers.IO) {
                FileExplorerEngine.listDirectory(
                    rootDir = rootDir,
                    currentDir = parentDir,
                    subtitleCache = container.subtitleCache,
                    sortOrder = sortOrder,
                )
            }
            val matchedIdx = scanned.videos.indexOfFirst {
                it.filePath.equals(localFile.absolutePath, ignoreCase = true) ||
                    it.displayName.equals(localFile.name, ignoreCase = true)
            }
            if (matchedIdx >= 0) {
                currentPath = parentDir.absolutePath
                listing = scanned
                standaloneExternalVideo = null
                playingIndex = matchedIdx
                onConsumeIncomingRequest()
                return@LaunchedEffect
            }
        }

        // Fallback for opaque external URIs or before storage permission is granted
        val fallback = withContext(Dispatchers.IO) {
            VideoMetadataResolver.fromUri(context, request.uri, container.subtitleCache)
        }
        playingIndex = null
        standaloneExternalVideo = fallback
        onConsumeIncomingRequest()
    }

    val activeExternal = standaloneExternalVideo
    val activePlayingIndex = playingIndex
    val activeVideos = listing?.videos.orEmpty()

    if (activeExternal != null) {
        BackHandler { standaloneExternalVideo = null }
        val playable = PlayableVideo(
            key = activeExternal.key,
            uri = activeExternal.uri,
            title = activeExternal.displayName,
            srtFile = container.subtitleCache.getCachedSrt(activeExternal.key),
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
                        engineMode = settings.sttEngineMode,
                        translateToKorean = settings.translateToKorean,
                    ),
                )
            },
            onChangeSubtitleFontSize = { newSize ->
                scope.launch { container.settingsRepository.setSubtitleFontSizeSp(newSize) }
            },
        )
    } else if (activePlayingIndex != null && activeVideos.isNotEmpty()) {
        BackHandler { playingIndex = null }
        val playlist = activeVideos.map { item ->
            val srtFile = item.siblingSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                ?: container.subtitleCache.getCachedSrt(item.key)
            PlayableVideo(
                key = item.key,
                uri = Uri.fromFile(File(item.filePath)),
                title = item.displayName,
                srtFile = srtFile,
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
                val matched = activeVideos.firstOrNull { it.key == target.key }
                startSubtitleGeneration(
                    SubtitleJobRequest(
                        videoUriString = target.uri.toString(),
                        videoKey = target.key,
                        videoTitle = target.title,
                        modelId = settings.selectedModelId,
                        languageCode = settings.defaultLanguageCode,
                        engineMode = settings.sttEngineMode,
                        translateToKorean = settings.translateToKorean,
                        targetDirectoryPath = matched?.parentDirectoryPath,
                    ),
                )
            },
            onChangeSubtitleFontSize = { newSize ->
                scope.launch { container.settingsRepository.setSubtitleFontSizeSp(newSize) }
            },
        )
    } else {
        // Hardware Back navigates up to parent directory inside the built-in explorer
        val parentPath = listing?.parentPath
        if (hasStoragePermission && parentPath != null) {
            BackHandler { navigateToPath(parentPath) }
        }

        LibraryScreen(
            hasStoragePermission = hasStoragePermission,
            listing = listing,
            shortcuts = shortcuts,
            sortOrder = sortOrder,
            settings = settings,
            installedModelIds = installedModelIds,
            modelDownloadState = downloadState,
            subtitleJobState = subtitleJobState,
            queuedVideoKeys = queuedVideoKeys,
            onRequestStoragePermission = { requestStoragePermission() },
            onNavigateToPath = { path -> navigateToPath(path) },
            onNavigateUp = { parentPath?.let(::navigateToPath) },
            onRefresh = { refreshTick++ },
            onCycleSortOrder = {
                val values = ExplorerSortOrder.entries
                sortOrder = values[(sortOrder.ordinal + 1) % values.size]
            },
            onPlayVideo = { index -> playingIndex = index },
            onGenerateSubtitle = { video: ExplorerVideoItem ->
                startSubtitleGeneration(
                    SubtitleJobRequest(
                        videoUriString = Uri.fromFile(File(video.filePath)).toString(),
                        videoKey = video.key,
                        videoTitle = video.displayName,
                        modelId = settings.selectedModelId,
                        languageCode = settings.defaultLanguageCode,
                        engineMode = settings.sttEngineMode,
                        translateToKorean = settings.translateToKorean,
                        targetDirectoryPath = video.parentDirectoryPath,
                    ),
                )
            },
            onCancelQueuedSubtitle = { video: ExplorerVideoItem ->
                SubtitleForegroundService.cancelQueued(context, video.key)
            },
            onReadSubtitleText = { video ->
                val sibling = video.siblingSrtPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                val targetFile = sibling ?: container.subtitleCache.getCachedSrt(video.key)
                targetFile?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            },
            onCancelSubtitleJob = { SubtitleForegroundService.cancelAll(context) },
            onDismissJobStatus = { container.subtitleOrchestrator.resetIfFinished() },
            onDoubleTapSeekChange = { sec ->
                scope.launch { container.settingsRepository.setDoubleTapSeekSeconds(sec) }
            },
            onLanguageChange = { code ->
                scope.launch { container.settingsRepository.setDefaultLanguageCode(code) }
            },
            onEngineModeChange = { mode ->
                scope.launch { container.settingsRepository.setSttEngineMode(mode) }
            },
            onTranslateToKoreanChange = { enabled ->
                scope.launch { container.settingsRepository.setTranslateToKorean(enabled) }
            },
            onSubtitleFontSizeChange = { sizeSp ->
                scope.launch { container.settingsRepository.setSubtitleFontSizeSp(sizeSp) }
            },
            onSubtitleBgAlphaChange = { alpha ->
                scope.launch { container.settingsRepository.setSubtitleBgAlphaPercent(alpha) }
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
