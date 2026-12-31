package com.whisperplay.feature.player

import kotlin.math.abs

enum class DoubleTapZone {
    LEFT,
    CENTER,
    RIGHT,
}

enum class HorizontalSwipeAction {
    PREVIOUS_VIDEO,
    NEXT_VIDEO,
    NONE,
}

/**
 * Pure, testable gesture rules for the WhisperPlay video player:
 * - Left 40% double-tap -> seek backward
 * - Right 40% double-tap -> seek forward
 * - Long swipe right (drag left -> right) -> previous video
 * - Long swipe left (drag right -> left) -> next video
 */
object PlayerGestureLogic {

    private const val LEFT_ZONE_RATIO = 0.40f
    private const val RIGHT_ZONE_START_RATIO = 0.60f
    private const val MIN_HORIZONTAL_DOMINANCE_RATIO = 1.5f
    private const val SWIPE_WIDTH_FRACTION = 0.24f

    fun classifyDoubleTapZone(tapX: Float, containerWidth: Float): DoubleTapZone {
        if (containerWidth <= 0f) return DoubleTapZone.CENTER
        val normalizedX = tapX / containerWidth
        return when {
            normalizedX < LEFT_ZONE_RATIO -> DoubleTapZone.LEFT
            normalizedX > RIGHT_ZONE_START_RATIO -> DoubleTapZone.RIGHT
            else -> DoubleTapZone.CENTER
        }
    }

    fun computeSeekTargetMs(
        currentPositionMs: Long,
        durationMs: Long,
        zone: DoubleTapZone,
        intervalSeconds: Int,
    ): Long {
        val deltaMs = intervalSeconds.coerceAtLeast(1) * 1_000L
        val rawTarget = when (zone) {
            DoubleTapZone.LEFT -> currentPositionMs - deltaMs
            DoubleTapZone.RIGHT -> currentPositionMs + deltaMs
            DoubleTapZone.CENTER -> currentPositionMs
        }
        val upperBound = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        return rawTarget.coerceIn(0L, upperBound)
    }

    fun swipeThresholdPx(containerWidthPx: Float, minThresholdPx: Float): Float {
        return maxOf(minThresholdPx, containerWidthPx * SWIPE_WIDTH_FRACTION)
    }

    fun classifyLongHorizontalSwipe(
        totalDragX: Float,
        totalDragY: Float,
        containerWidthPx: Float,
        minThresholdPx: Float,
    ): HorizontalSwipeAction {
        val absX = abs(totalDragX)
        val absY = abs(totalDragY)
        val threshold = swipeThresholdPx(containerWidthPx, minThresholdPx)

        if (absX < threshold) return HorizontalSwipeAction.NONE
        if (absX < absY * MIN_HORIZONTAL_DOMINANCE_RATIO) return HorizontalSwipeAction.NONE

        return if (totalDragX > 0f) {
            // Dragged to the right -> previous video
            HorizontalSwipeAction.PREVIOUS_VIDEO
        } else {
            // Dragged to the left -> next video
            HorizontalSwipeAction.NEXT_VIDEO
        }
    }
}

object PlaylistNavigator {
    fun previousIndex(currentIndex: Int, totalCount: Int): Int? {
        if (totalCount <= 0 || currentIndex <= 0) return null
        return currentIndex - 1
    }

    fun nextIndex(currentIndex: Int, totalCount: Int): Int? {
        if (totalCount <= 0 || currentIndex < 0 || currentIndex >= totalCount - 1) return null
        return currentIndex + 1
    }
}
