package com.snapsweep.app.ui.swipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeDecisionTest {

    private val cardWidth = 1000f

    @Test
    fun horizontalDragPastThreshold_keepsOrTrashes() {
        assertEquals(
            SwipeDirection.KEEP,
            resolveSwipeDecision(offsetX = 230f, offsetY = 0f, velocityX = 0f, velocityY = 0f, cardWidthPx = cardWidth),
        )
        assertEquals(
            SwipeDirection.TRASH,
            resolveSwipeDecision(offsetX = -230f, offsetY = 0f, velocityX = 0f, velocityY = 0f, cardWidthPx = cardWidth),
        )
    }

    @Test
    fun quickHorizontalThumbFlick_keepsOrTrashesWithShortReach() {
        assertEquals(
            SwipeDirection.KEEP,
            resolveSwipeDecision(offsetX = 95f, offsetY = 0f, velocityX = 720f, velocityY = 0f, cardWidthPx = cardWidth),
        )
        assertEquals(
            SwipeDirection.TRASH,
            resolveSwipeDecision(offsetX = -95f, offsetY = 0f, velocityX = -720f, velocityY = 0f, cardWidthPx = cardWidth),
        )
    }

    @Test
    fun upwardDiagonalThumbFlick_keepsTopRightAndTrashesTopLeft() {
        assertEquals(
            SwipeDirection.KEEP,
            resolveSwipeDecision(offsetX = 110f, offsetY = -120f, velocityX = 300f, velocityY = -800f, cardWidthPx = cardWidth),
        )
        assertEquals(
            SwipeDirection.TRASH,
            resolveSwipeDecision(offsetX = -110f, offsetY = -120f, velocityX = -300f, velocityY = -800f, cardWidthPx = cardWidth),
        )
    }

    @Test
    fun straightVerticalFlickOrSmallJitter_snapsBackWithoutAction() {
        assertNull(
            resolveSwipeDecision(offsetX = 20f, offsetY = -200f, velocityX = 50f, velocityY = -900f, cardWidthPx = cardWidth),
        )
        assertNull(
            resolveSwipeDecision(offsetX = 60f, offsetY = -30f, velocityX = 200f, velocityY = -100f, cardWidthPx = cardWidth),
        )
        assertNull(
            resolveSwipeDecision(offsetX = 0f, offsetY = 0f, velocityX = 1000f, velocityY = -1000f, cardWidthPx = 0f),
        )
    }
}
