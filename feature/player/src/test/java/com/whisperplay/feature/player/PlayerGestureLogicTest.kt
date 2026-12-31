package com.whisperplay.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerGestureLogicTest {

    @Test
    fun doubleTapZoneClassifiesLeftCenterRight() {
        assertEquals(DoubleTapZone.LEFT, PlayerGestureLogic.classifyDoubleTapZone(100f, 1000f))
        assertEquals(DoubleTapZone.CENTER, PlayerGestureLogic.classifyDoubleTapZone(500f, 1000f))
        assertEquals(DoubleTapZone.RIGHT, PlayerGestureLogic.classifyDoubleTapZone(850f, 1000f))
    }

    @Test
    fun computeSeekTargetClampsToVideoBounds() {
        assertEquals(
            0L,
            PlayerGestureLogic.computeSeekTargetMs(3_000L, 60_000L, DoubleTapZone.LEFT, 10),
        )
        assertEquals(
            20_000L,
            PlayerGestureLogic.computeSeekTargetMs(15_000L, 60_000L, DoubleTapZone.RIGHT, 5),
        )
        assertEquals(
            60_000L,
            PlayerGestureLogic.computeSeekTargetMs(55_000L, 60_000L, DoubleTapZone.RIGHT, 10),
        )
    }

    @Test
    fun longHorizontalSwipeMapsRightToPreviousAndLeftToNext() {
        assertEquals(
            HorizontalSwipeAction.PREVIOUS_VIDEO,
            PlayerGestureLogic.classifyLongHorizontalSwipe(
                totalDragX = 300f,
                totalDragY = 20f,
                containerWidthPx = 1000f,
                minThresholdPx = 180f,
            ),
        )
        assertEquals(
            HorizontalSwipeAction.NEXT_VIDEO,
            PlayerGestureLogic.classifyLongHorizontalSwipe(
                totalDragX = -300f,
                totalDragY = -15f,
                containerWidthPx = 1000f,
                minThresholdPx = 180f,
            ),
        )
    }

    @Test
    fun shortOrMostlyVerticalDragDoesNotSwitchVideo() {
        assertEquals(
            HorizontalSwipeAction.NONE,
            PlayerGestureLogic.classifyLongHorizontalSwipe(120f, 0f, 1000f, 180f),
        )
        assertEquals(
            HorizontalSwipeAction.NONE,
            PlayerGestureLogic.classifyLongHorizontalSwipe(280f, 250f, 1000f, 180f),
        )
    }

    @Test
    fun playlistNavigatorHandlesBounds() {
        assertNull(PlaylistNavigator.previousIndex(0, 3))
        assertEquals(0, PlaylistNavigator.previousIndex(1, 3))
        assertEquals(2, PlaylistNavigator.nextIndex(1, 3))
        assertNull(PlaylistNavigator.nextIndex(2, 3))
    }
}
