package com.messages.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class DockScrubPolicyTest {

    @Test fun singleRowLtrHitsAllTabsAndSkipsMultiple() {
        // 400x60 dock, 4 columns => 100px per tab
        assertEquals(0, dockSlotForPoint(50f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0))
        assertEquals(1, dockSlotForPoint(150f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0))
        // Direct jump across multiple tabs in one slide
        assertEquals(3, dockSlotForPoint(350f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0))
        assertEquals(0, dockSlotForPoint(30f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 3))
    }

    @Test fun singleRowRtlMirrorsHorizontally() {
        // In RTL, logical slot 0 sits on the right (300..400) and slot 3 on the left (0..100).
        assertEquals(0, dockSlotForPoint(350f, 30f, 400f, 60f, 4, 4, isRtl = true, currentIndex = 0))
        assertEquals(1, dockSlotForPoint(250f, 30f, 400f, 60f, 4, 4, isRtl = true, currentIndex = 0))
        assertEquals(3, dockSlotForPoint(50f, 30f, 400f, 60f, 4, 4, isRtl = true, currentIndex = 0))
    }

    @Test fun hysteresisPreventsSeamFlickerAndAllowsIntentionalSwitch() {
        // Cell width 100px, hysteresis 0.12 => 12px deadzone past edge.
        // Staying inside deadzone past x=100 keeps slot 0.
        assertEquals(0, dockSlotForPoint(108f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0))
        // Moving past 112px switches cleanly to slot 1.
        assertEquals(1, dockSlotForPoint(115f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0))
        // Going back into deadzone below x=100 keeps slot 1 until < 88px.
        assertEquals(1, dockSlotForPoint(92f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 1))
        assertEquals(0, dockSlotForPoint(84f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 1))
    }

    @Test fun finalLiftWithZeroHysteresisLandsInExactCellNearSeam() {
        // BUG-26b: mid-drag keeps prior slot inside 12% deadzone, while final ACTION_UP
        // uses hysteresisFraction = 0f so a fast flick crossing into slot 0 lands on slot 0.
        assertEquals(
            1,
            dockSlotForPoint(92f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 1, hysteresisFraction = 0.12f),
        )
        assertEquals(
            0,
            dockSlotForPoint(92f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 1, hysteresisFraction = 0f),
        )
        assertEquals(
            1,
            dockSlotForPoint(108f, 30f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 0, hysteresisFraction = 0f),
        )
    }

    @Test fun clampsSafelyOutsideDockBounds() {
        assertEquals(0, dockSlotForPoint(-120f, -40f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 1))
        assertEquals(3, dockSlotForPoint(900f, 200f, 400f, 60f, 4, 4, isRtl = false, currentIndex = 2))
        assertEquals(3, dockSlotForPoint(-120f, 30f, 400f, 60f, 4, 4, isRtl = true, currentIndex = 1))
        assertEquals(0, dockSlotForPoint(900f, 30f, 400f, 60f, 4, 4, isRtl = true, currentIndex = 2))
    }

    @Test fun twoByTwoGridTracksBothXAndYInLtrAndRtl() {
        // 300x120 dock, 2x2 => 150x60 cells
        assertEquals(0, dockSlotForPoint(75f, 30f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))
        assertEquals(1, dockSlotForPoint(225f, 30f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))
        assertEquals(2, dockSlotForPoint(75f, 90f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))
        assertEquals(3, dockSlotForPoint(225f, 90f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))

        // Vertical hysteresis: 60 * 0.12 = 7.2px past seam y=60
        assertEquals(0, dockSlotForPoint(75f, 65f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))
        assertEquals(2, dockSlotForPoint(75f, 70f, 300f, 120f, 4, 2, isRtl = false, currentIndex = 0))

        // RTL 2x2 mirrors columns on both rows
        assertEquals(0, dockSlotForPoint(225f, 30f, 300f, 120f, 4, 2, isRtl = true, currentIndex = 0))
        assertEquals(1, dockSlotForPoint(75f, 30f, 300f, 120f, 4, 2, isRtl = true, currentIndex = 0))
        assertEquals(2, dockSlotForPoint(225f, 90f, 300f, 120f, 4, 2, isRtl = true, currentIndex = 0))
        assertEquals(3, dockSlotForPoint(75f, 90f, 300f, 120f, 4, 2, isRtl = true, currentIndex = 0))
    }

    @Test fun raggedGridAndEmptyInputsClampSafely() {
        // 3 items in a 2-column grid: bottom-right cell clamps to item 2.
        assertEquals(2, dockSlotForPoint(225f, 90f, 300f, 120f, 3, 2, isRtl = false, currentIndex = 0))
        assertEquals(0, dockSlotForPoint(10f, 10f, 0f, 0f, 0, 2, isRtl = false, currentIndex = 0))
        assertEquals(0, dockSlotForPoint(50f, 30f, 100f, 60f, 1, 1, isRtl = false, currentIndex = 0))
    }

    @Test fun slotOriginsMatchLtrRtlAndGrid() {
        assertEquals(0f to 0f, dockSlotOrigin(0, 4, 100f, 60f, 400f, isRtl = false))
        assertEquals(200f to 0f, dockSlotOrigin(2, 4, 100f, 60f, 400f, isRtl = false))
        assertEquals(300f to 0f, dockSlotOrigin(0, 4, 100f, 60f, 400f, isRtl = true))
        assertEquals(0f to 0f, dockSlotOrigin(3, 4, 100f, 60f, 400f, isRtl = true))
        assertEquals(150f to 60f, dockSlotOrigin(3, 2, 150f, 60f, 300f, isRtl = false))
        assertEquals(0f to 60f, dockSlotOrigin(3, 2, 150f, 60f, 300f, isRtl = true))
    }

    @Test fun grabOffsetPreservesOriginOnActiveSlotAndCentersOnInactiveSlot() {
        // Grabbing near the right edge of active slot 0 preserves offset (zero sideways jump).
        assertEquals(
            82f to 24f,
            dockGrabOffset(
                downSlot = 0,
                activeSlot = 0,
                downX = 82f,
                downY = 24f,
                pillOriginX = 0f,
                pillOriginY = 0f,
                cellWidthPx = 100f,
                cellHeightPx = 60f,
            ),
        )
        // Grabbing an inactive slot centers the pill under the finger.
        assertEquals(
            50f to 30f,
            dockGrabOffset(
                downSlot = 3,
                activeSlot = 0,
                downX = 340f,
                downY = 20f,
                pillOriginX = 0f,
                pillOriginY = 0f,
                cellWidthPx = 100f,
                cellHeightPx = 60f,
            ),
        )
    }

    @Test fun slotDistanceMeasuresNormalizedSingleRowAndDiagonalHops() {
        assertEquals(1f, dockSlotDistance(0f, 0f, 100f, 0f, 100f, 60f), 0.001f)
        assertEquals(2f, dockSlotDistance(0f, 0f, 200f, 0f, 100f, 60f), 0.001f)
        assertEquals(3f, dockSlotDistance(300f, 0f, 0f, 0f, 100f, 60f), 0.001f)
        assertEquals(1.414f, dockSlotDistance(0f, 0f, 150f, 60f, 150f, 60f), 0.01f)
    }
}
