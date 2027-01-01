package com.whisperplay.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.whisperplay.core.settings.AppSettings
import com.whisperplay.core.subtitle.SrtCodec
import com.whisperplay.core.subtitle.SubtitleSegment
import com.whisperplay.core.subtitle.SubtitleTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

data class PlayableVideo(
    val key: String,
    val uri: Uri,
    val title: String,
    val srtFile: File?,
    val srtUri: Uri? = null,
)

private data class DoubleTapFeedback(
    val zone: DoubleTapZone,
    val accumulatedSeconds: Int,
    val token: Long,
)

private val PLAYBACK_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    playlist: List<PlayableVideo>,
    currentIndex: Int,
    settings: AppSettings,
    onSelectIndex: (Int) -> Unit,
    onBack: () -> Unit,
    onRequestGenerateSubtitle: ((PlayableVideo) -> Unit)? = null,
    onChangeSubtitleFontSize: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val minSwipeThresholdPx = with(density) { 120.dp.toPx() }

    // Enter immersive fullscreen so subtitles sit cleanly at the very bottom edge
    DisposableEffect(context) {
        val activity = context.findActivity()
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val currentVideo = playlist.getOrNull(currentIndex)
    if (currentVideo == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Text("재생할 동영상이 없습니다.", color = Color.White)
        }
        return
    }

    var isPlaying by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }

    var showControls by remember { mutableStateOf(true) }
    var controlsHideToken by remember { mutableLongStateOf(0L) }
    var subtitlesEnabled by remember(settings.subtitlesEnabledByDefault) {
        mutableStateOf(settings.subtitlesEnabledByDefault)
    }
    var parsedSubtitles by remember { mutableStateOf<List<SubtitleSegment>>(emptyList()) }
    var speedIndex by remember { mutableIntStateOf(1) } // 1.0x

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var doubleTapFeedback by remember { mutableStateOf<DoubleTapFeedback?>(null) }

    // Drag gesture state for long horizontal swipe (Right -> Previous, Left -> Next)
    var dragDeltaX by remember { mutableFloatStateOf(0f) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryToastMessage by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                durationMs = exoPlayer.duration.coerceAtLeast(0L)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Load current video and parse local or sibling-folder SRT subtitles directly for guaranteed Compose rendering
    LaunchedEffect(
        currentVideo.uri,
        currentVideo.srtFile?.absolutePath,
        currentVideo.srtFile?.lastModified(),
        currentVideo.srtUri?.toString(),
    ) {
        val srt = currentVideo.srtFile
        val srtUri = currentVideo.srtUri
        parsedSubtitles = withContext(Dispatchers.IO) {
            val rawText = when {
                srt != null && srt.exists() && srt.length() > 0L ->
                    runCatching { srt.readText(Charsets.UTF_8) }.getOrNull()

                srtUri != null ->
                    runCatching {
                        context.contentResolver.openInputStream(srtUri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        }
                    }.getOrNull()

                else -> null
            }
            if (!rawText.isNullOrBlank()) SrtCodec.decode(rawText) else emptyList()
        }

        exoPlayer.setMediaItem(MediaItem.fromUri(currentVideo.uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        currentPositionMs = 0L
        durationMs = 0L
        controlsHideToken++
    }

    // Apply playback speed
    LaunchedEffect(speedIndex) {
        exoPlayer.playbackParameters = PlaybackParameters(PLAYBACK_SPEEDS[speedIndex])
    }

    // Poll playback position at 100ms for crisp subtitle sync
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isScrubbing) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0L) durationMs = d
            }
            delay(100L)
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(showControls, isPlaying, controlsHideToken) {
        if (showControls && isPlaying) {
            delay(3_500L)
            showControls = false
        }
    }

    // Auto-clear double-tap seek indicator
    LaunchedEffect(doubleTapFeedback?.token) {
        if (doubleTapFeedback != null) {
            delay(850L)
            doubleTapFeedback = null
        }
    }

    // Auto-clear boundary message
    LaunchedEffect(boundaryToastMessage) {
        if (boundaryToastMessage != null) {
            delay(1_400L)
            boundaryToastMessage = null
        }
    }

    val swipePreviewAction = if (isHorizontalSwiping) {
        PlayerGestureLogic.classifyLongHorizontalSwipe(
            totalDragX = dragDeltaX,
            totalDragY = dragDeltaY,
            containerWidthPx = containerSize.width.toFloat(),
            minThresholdPx = minSwipeThresholdPx,
        )
    } else {
        HorizontalSwipeAction.NONE
    }

    val prevIndex = PlaylistNavigator.previousIndex(currentIndex, playlist.size)
    val nextIndex = PlaylistNavigator.nextIndex(currentIndex, playlist.size)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(currentIndex, playlist.size, settings.doubleTapSeekSeconds) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        controlsHideToken++
                    },
                    onDoubleTap = { offset ->
                        val zone = PlayerGestureLogic.classifyDoubleTapZone(
                            tapX = offset.x,
                            containerWidth = containerSize.width.toFloat(),
                        )
                        if (zone == DoubleTapZone.CENTER) {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            showControls = true
                            controlsHideToken++
                        } else {
                            val stepSec = settings.doubleTapSeekSeconds
                            val targetMs = PlayerGestureLogic.computeSeekTargetMs(
                                currentPositionMs = exoPlayer.currentPosition,
                                durationMs = exoPlayer.duration,
                                zone = zone,
                                intervalSeconds = stepSec,
                            )
                            exoPlayer.seekTo(targetMs)
                            currentPositionMs = targetMs

                            val prev = doubleTapFeedback
                            val accumulated = if (prev != null && prev.zone == zone) {
                                prev.accumulatedSeconds + stepSec
                            } else {
                                stepSec
                            }
                            doubleTapFeedback = DoubleTapFeedback(
                                zone = zone,
                                accumulatedSeconds = accumulated,
                                token = System.nanoTime(),
                            )
                        }
                    },
                )
            }
            .pointerInput(currentIndex, playlist.size, containerSize.width) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragDeltaX = 0f
                        dragDeltaY = 0f
                        isHorizontalSwiping = true
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragDeltaX += dragAmount
                    },
                    onDragCancel = {
                        dragDeltaX = 0f
                        dragDeltaY = 0f
                        isHorizontalSwiping = false
                    },
                    onDragEnd = {
                        val action = PlayerGestureLogic.classifyLongHorizontalSwipe(
                            totalDragX = dragDeltaX,
                            totalDragY = dragDeltaY,
                            containerWidthPx = containerSize.width.toFloat(),
                            minThresholdPx = minSwipeThresholdPx,
                        )
                        when (action) {
                            HorizontalSwipeAction.PREVIOUS_VIDEO -> {
                                if (prevIndex != null) {
                                    onSelectIndex(prevIndex)
                                } else {
                                    boundaryToastMessage = "첫 번째 동영상입니다"
                                }
                            }

                            HorizontalSwipeAction.NEXT_VIDEO -> {
                                if (nextIndex != null) {
                                    onSelectIndex(nextIndex)
                                } else {
                                    boundaryToastMessage = "마지막 동영상입니다"
                                }
                            }

                            HorizontalSwipeAction.NONE -> Unit
                        }
                        dragDeltaX = 0f
                        dragDeltaY = 0f
                        isHorizontalSwiping = false
                    },
                )
            },
    ) {
        // Native Media3 Video Surface (subtitles rendered by guaranteed Compose overlay below)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    subtitleView?.visibility = View.GONE
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.keepScreenOn = isPlaying
                view.subtitleView?.visibility = View.GONE
            },
        )

        // Guaranteed Compose Subtitle Overlay pinned cleanly at the bottom edge with translucent styling
        val activeSubtitleText = if (subtitlesEnabled) {
            SubtitleTimeline.findActiveText(parsedSubtitles, currentPositionMs)
        } else {
            null
        }
        if (!activeSubtitleText.isNullOrBlank()) {
            val bgAlpha = (settings.subtitleBgAlphaPercent / 100f).coerceIn(0f, 0.8f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = if (showControls) 64.dp else 6.dp,
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    color = if (bgAlpha > 0f) Color.Black.copy(alpha = bgAlpha) else Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = activeSubtitleText,
                        color = Color.White,
                        style = TextStyle(
                            fontSize = settings.subtitleFontSizeSp.sp,
                            lineHeight = (settings.subtitleFontSizeSp * 1.22f).sp,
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

        // Left / Right Double-Tap Seek Visual Feedback
        DoubleTapOverlay(
            feedback = doubleTapFeedback,
            modifier = Modifier.fillMaxSize(),
        )

        // Horizontal Long-Swipe Video Switch Preview Pill
        AnimatedVisibility(
            visible = isHorizontalSwiping && abs(dragDeltaX) > 36f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val isDraggingRight = dragDeltaX > 0f
            val ready = swipePreviewAction != HorizontalSwipeAction.NONE
            val targetTitle = if (isDraggingRight) {
                prevIndex?.let { playlist[it].title } ?: "이전 동영상 없음"
            } else {
                nextIndex?.let { playlist[it].title } ?: "다음 동영상 없음"
            }
            val label = if (isDraggingRight) {
                if (ready) "놓으면 이전 동영상 재생" else "오른쪽으로 더 밀면 이전 동영상"
            } else {
                if (ready) "놓으면 다음 동영상 재생" else "왼쪽으로 더 밀면 다음 동영상"
            }
            Surface(
                color = Color.Black.copy(alpha = if (ready) 0.85f else 0.65f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = label,
                        color = if (ready) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = targetTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Boundary feedback pill (e.g., first/last video)
        AnimatedVisibility(
            visible = boundaryToastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(20.dp),
            ) {
                Text(
                    text = boundaryToastMessage.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        // Playback Controls Overlay
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
                            ),
                        )
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "뒤로가기",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentVideo.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${currentIndex + 1} / ${playlist.size} · 더블탭 ${settings.doubleTapSeekSeconds}초 이동 · 좌/우 밀어 영상 전환",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (parsedSubtitles.isEmpty()) {
                                if (onRequestGenerateSubtitle != null) {
                                    onRequestGenerateSubtitle(currentVideo)
                                    boundaryToastMessage = "백그라운드에서 자막 생성을 시작했습니다. 완료 시 자동 표시됩니다."
                                } else {
                                    boundaryToastMessage = "생성된 자막이 없습니다. 목록에서 자막 생성을 실행해 주세요."
                                }
                            } else {
                                subtitlesEnabled = !subtitlesEnabled
                            }
                            controlsHideToken++
                        },
                    ) {
                        Icon(
                            imageVector = if (subtitlesEnabled && parsedSubtitles.isNotEmpty()) {
                                Icons.Default.ClosedCaption
                            } else {
                                Icons.Default.ClosedCaptionDisabled
                            },
                            contentDescription = "자막 토글",
                            tint = if (parsedSubtitles.isNotEmpty() && subtitlesEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.7f)
                            },
                        )
                    }
                    if (onChangeSubtitleFontSize != null) {
                        TextButton(
                            onClick = {
                                val smaller = (settings.subtitleFontSizeSp - 2)
                                    .coerceAtLeast(AppSettings.MIN_SUBTITLE_FONT_SIZE_SP)
                                onChangeSubtitleFontSize(smaller)
                                boundaryToastMessage = "자막 크기: ${smaller}sp"
                                controlsHideToken++
                            },
                        ) {
                            Text("A-", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = {
                                val larger = (settings.subtitleFontSizeSp + 2)
                                    .coerceAtMost(AppSettings.MAX_SUBTITLE_FONT_SIZE_SP)
                                onChangeSubtitleFontSize(larger)
                                boundaryToastMessage = "자막 크기: ${larger}sp"
                                controlsHideToken++
                            },
                        ) {
                            Text("A+", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(
                        onClick = {
                            speedIndex = (speedIndex + 1) % PLAYBACK_SPEEDS.size
                            controlsHideToken++
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = "재생 속도",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${PLAYBACK_SPEEDS[speedIndex]}x",
                            color = Color.White,
                        )
                    }
                }

                // Center Play / Prev / Next buttons
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        enabled = prevIndex != null,
                        onClick = {
                            prevIndex?.let(onSelectIndex)
                            controlsHideToken++
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "이전 동영상",
                            tint = if (prevIndex != null) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(40.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            controlsHideToken++
                        },
                        modifier = Modifier
                            .size(64.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(32.dp)),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "일시정지" else "재생",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }

                    IconButton(
                        enabled = nextIndex != null,
                        onClick = {
                            nextIndex?.let(onSelectIndex)
                            controlsHideToken++
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "다음 동영상",
                            tint = if (nextIndex != null) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }

                // Bottom seekbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    val displayedPos = if (isScrubbing) scrubPositionMs else currentPositionMs
                    val maxSlider = durationMs.coerceAtLeast(1L).toFloat()

                    Slider(
                        value = displayedPos.coerceIn(0L, durationMs.coerceAtLeast(1L)).toFloat(),
                        onValueChange = { value ->
                            isScrubbing = true
                            scrubPositionMs = value.toLong()
                            controlsHideToken++
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(scrubPositionMs)
                            currentPositionMs = scrubPositionMs
                            isScrubbing = false
                            controlsHideToken++
                        },
                        valueRange = 0f..maxSlider,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDurationMs(displayedPos),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            text = formatDurationMs(durationMs),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DoubleTapOverlay(
    feedback: DoubleTapFeedback?,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = feedback?.zone == DoubleTapZone.LEFT,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastRewind,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = "-${feedback?.accumulatedSeconds ?: 0}초",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = feedback?.zone == DoubleTapZone.RIGHT,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = "+${feedback?.accumulatedSeconds ?: 0}초",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1_000L).coerceAtLeast(0L)
    val hours = totalSec / 3_600L
    val minutes = (totalSec % 3_600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
