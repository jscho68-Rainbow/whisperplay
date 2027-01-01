package com.whisperplay.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.whisperplay.core.worker.SubtitleJobRequest
import com.whisperplay.core.worker.SubtitleJobState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SubtitleForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var hasStartedForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
        acquireWakeLock()
        observeOrchestratorState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as WhisperPlayApplication).container

        when (intent?.action) {
            ACTION_CANCEL -> {
                container.subtitleOrchestrator.cancel()
                stopSelfSafely()
                return START_NOT_STICKY
            }

            ACTION_ENQUEUE -> {
                val uriStr = intent.getStringExtra(EXTRA_VIDEO_URI)
                val key = intent.getStringExtra(EXTRA_VIDEO_KEY)
                val title = intent.getStringExtra(EXTRA_VIDEO_TITLE)
                val modelId = intent.getStringExtra(EXTRA_MODEL_ID)
                val languageCode = intent.getStringExtra(EXTRA_LANGUAGE_CODE)
                val targetDirectoryPath = intent.getStringExtra(EXTRA_TARGET_DIR_PATH)

                if (!uriStr.isNullOrBlank() && !key.isNullOrBlank() && !title.isNullOrBlank() && !modelId.isNullOrBlank()) {
                    startAsForeground(
                        buildProgressNotification(
                            title = "자막 생성 준비 중",
                            text = title,
                            progress = 0,
                            indeterminate = true,
                        ),
                    )
                    container.subtitleOrchestrator.enqueue(
                        SubtitleJobRequest(
                            videoUriString = uriStr,
                            videoKey = key,
                            videoTitle = title,
                            modelId = modelId,
                            languageCode = languageCode ?: "auto",
                            targetDirectoryPath = targetDirectoryPath,
                        ),
                    )
                } else if (!container.subtitleOrchestrator.isBusy()) {
                    stopSelfSafely()
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun observeOrchestratorState() {
        val container = (application as WhisperPlayApplication).container
        val nm = getSystemService(NotificationManager::class.java)

        observerJob?.cancel()
        observerJob = serviceScope.launch {
            container.subtitleOrchestrator.state.collect { state ->
                when (state) {
                    is SubtitleJobState.ExtractingAudio -> {
                        val pct = (state.progress * 100).toInt().coerceIn(0, 100)
                        val queueSuffix = if (state.queuedCount > 0) " · 대기 ${state.queuedCount}개" else ""
                        val notification = buildProgressNotification(
                            title = "오디오 추출 중 ($pct%)$queueSuffix",
                            text = state.videoTitle,
                            progress = pct,
                            indeterminate = false,
                        )
                        startOrUpdateForeground(nm, notification)
                    }

                    is SubtitleJobState.Transcribing -> {
                        val pct = state.progressPercent.coerceIn(0, 100)
                        val queueSuffix = if (state.queuedCount > 0) " · 대기 ${state.queuedCount}개" else ""
                        val notification = buildProgressNotification(
                            title = "Whisper 자막 생성 중 ($pct%)$queueSuffix",
                            text = state.videoTitle,
                            progress = pct,
                            indeterminate = pct == 0,
                        )
                        startOrUpdateForeground(nm, notification)
                    }

                    is SubtitleJobState.Completed -> {
                        postCompletionNotification(
                            nm = nm,
                            title = "자막 생성 완료 (${state.segmentCount}개 구간)",
                            text = buildString {
                                append(state.videoTitle)
                                if (!state.exportedPath.isNullOrBlank()) {
                                    append(" · ")
                                    append(state.exportedPath)
                                }
                            },
                        )
                        if (state.queuedCount == 0 && !container.subtitleOrchestrator.isBusy()) {
                            stopSelfSafely()
                        }
                    }

                    is SubtitleJobState.Error -> {
                        postCompletionNotification(
                            nm = nm,
                            title = "자막 생성 오류",
                            text = "${state.videoTitle}: ${state.message}",
                        )
                        if (state.queuedCount == 0 && !container.subtitleOrchestrator.isBusy()) {
                            stopSelfSafely()
                        }
                    }

                    SubtitleJobState.Idle -> {
                        if (hasStartedForeground && !container.subtitleOrchestrator.isBusy()) {
                            stopSelfSafely()
                        }
                    }
                }
            }
        }
    }

    private fun startOrUpdateForeground(nm: NotificationManager, notification: Notification) {
        if (!hasStartedForeground) {
            startAsForeground(notification)
        } else {
            nm.notify(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun startAsForeground(notification: Notification) {
        hasStartedForeground = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, SubtitleForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .addAction(0, "취소", cancelPending)
            .build()
    }

    private fun postCompletionNotification(
        nm: NotificationManager,
        title: String,
        text: String,
    ) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            2,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_DONE_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()
        nm.notify(DONE_NOTIFICATION_ID, notification)
    }

    private fun ensureNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS_ID,
            "자막 생성 진행률",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "백그라운드 오프라인 Whisper 자막 생성 진행 상태를 표시합니다."
        }
        val doneChannel = NotificationChannel(
            CHANNEL_DONE_ID,
            "자막 생성 완료 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "백그라운드 자막 생성 완료 및 오류 알림을 표시합니다."
        }
        nm.createNotificationChannel(progressChannel)
        nm.createNotificationChannel(doneChannel)
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WhisperPlay:SubtitleGen").apply {
                setReferenceCounted(false)
                // Safety timeout: 2 hours max per session
                acquire(2L * 60 * 60 * 1000)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun stopSelfSafely() {
        releaseWakeLock()
        if (hasStartedForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            hasStartedForeground = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_PROGRESS_ID = "whisperplay_subtitle_progress"
        private const val CHANNEL_DONE_ID = "whisperplay_subtitle_done"
        private const val PROGRESS_NOTIFICATION_ID = 1001
        private const val DONE_NOTIFICATION_ID = 1002

        private const val ACTION_ENQUEUE = "com.whisperplay.app.action.ENQUEUE_SUBTITLE"
        private const val ACTION_CANCEL = "com.whisperplay.app.action.CANCEL_SUBTITLE"

        private const val EXTRA_VIDEO_URI = "video_uri"
        private const val EXTRA_VIDEO_KEY = "video_key"
        private const val EXTRA_VIDEO_TITLE = "video_title"
        private const val EXTRA_MODEL_ID = "model_id"
        private const val EXTRA_LANGUAGE_CODE = "language_code"
        private const val EXTRA_TARGET_DIR_PATH = "target_dir_path"

        fun enqueue(context: Context, request: SubtitleJobRequest) {
            val intent = Intent(context, SubtitleForegroundService::class.java).apply {
                action = ACTION_ENQUEUE
                putExtra(EXTRA_VIDEO_URI, request.videoUriString)
                putExtra(EXTRA_VIDEO_KEY, request.videoKey)
                putExtra(EXTRA_VIDEO_TITLE, request.videoTitle)
                putExtra(EXTRA_MODEL_ID, request.modelId)
                putExtra(EXTRA_LANGUAGE_CODE, request.languageCode)
                if (!request.targetDirectoryPath.isNullOrBlank()) {
                    putExtra(EXTRA_TARGET_DIR_PATH, request.targetDirectoryPath)
                }
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelAll(context: Context) {
            val intent = Intent(context, SubtitleForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
