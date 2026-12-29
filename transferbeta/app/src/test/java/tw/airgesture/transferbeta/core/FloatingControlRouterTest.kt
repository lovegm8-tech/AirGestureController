package tw.airgesture.transferbeta.core

import org.junit.Assert.*
import org.junit.Test

class FloatingControlRouterTest {
    private fun step(
        r: FloatingControlRouter,
        pose: String, time: Long,
        youtube: Boolean = false, foreground: String? = null,
        px: Float? = .5f, py: Float? = .5f,
        ix: Float? = null, iy: Float? = null
    ) = r.accept(pose, .90f, px, py, ix, iy, time, youtube, foreground)

    @Test fun directFistNeverClicks() {
        val r = FloatingControlRouter()
        assertTrue((0..36).all { step(r,"Closed_Fist",1000L+100L*it).command==null })
    }

    @Test fun palmFistSingleAndRepeatStopsOnRelease() {
        val r = FloatingControlRouter()
        step(r,"Open_Palm",1000)
        step(r,"Open_Palm",1100)
        assertNull(step(r,"Closed_Fist",1200).command)
        assertEquals(FloatingControlRouter.Command.TAP,step(r,"Closed_Fist",1300).command)
        assertNull(step(r,"Closed_Fist",1500).command)
        assertEquals(FloatingControlRouter.Command.REPEAT_TAP,step(r,"Closed_Fist",1800).command)
        assertNull(step(r,"Closed_Fist",1900).command)
        assertEquals(FloatingControlRouter.Command.REPEAT_TAP,step(r,"Closed_Fist",2000).command)
        assertNull(step(r,"Open_Palm",2100).command)
        assertNull(step(r,"Closed_Fist",2200).command)
        assertNull(step(r,"Closed_Fist",2800).command)
    }

    @Test fun youtubeSingleMediaWithoutRepeat() {
        val r=FloatingControlRouter()
        step(r,"Open_Palm",1000,youtube=true)
        step(r,"Open_Palm",1100,youtube=true)
        step(r,"Closed_Fist",1200,youtube=true)
        assertEquals(FloatingControlRouter.Command.MEDIA_PLAY_PAUSE,step(r,"Closed_Fist",1300,youtube=true).command)
        assertTrue((14..30).all { step(r,"Closed_Fist",it*100L,youtube=true).command==null })
    }

    @Test fun lostHandRequiresFreshPalm() {
        val r=FloatingControlRouter()
        step(r,"Open_Palm",1000);step(r,"Open_Palm",1100)
        step(r,"Closed_Fist",1200);step(r,"Closed_Fist",1300)
        step(r,"None",1400,px=null,py=null)
        assertTrue((15..40).all { step(r,"Closed_Fist",it*100L).command==null })
    }

    @Test fun noClickAfterSwipeAndFist() {
        val r=FloatingControlRouter()
        step(r,"Open_Palm",1000,py=.80f)
        step(r,"Open_Palm",1100,py=.80f)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,step(r,"Open_Palm",1300,py=.40f).command)
        step(r,"Closed_Fist",1400)
        assertNull(step(r,"Closed_Fist",1500).command)
        assertNull(step(r,"Closed_Fist",2000).command)
    }

    private fun facingStep(
        r: FloatingControlRouter,
        pose: String,
        time: Long,
        facing: Boolean,
        py: Float = .5f
    ): FloatingControlRouter.Decision = r.accept(
        pose, .90f, .50f, py, null, null,
        time, youtubeForeground = false,
        rawCategory = pose, palmFacingForSwipe = facing
    )

    @Test fun backOfHandCanNeverArmSwipeEvenWithLargeMovement() {
        val r = FloatingControlRouter()
        assertNull(facingStep(r, "Open_Palm", 1000L, false, .85f).command)
        assertNull(facingStep(r, "Open_Palm", 1150L, false, .57f).command)
        assertNull(facingStep(r, "Open_Palm", 1300L, false, .25f).command)
        // Turning the palm toward the camera starts a NEW origin here,
        // so previous back-of-hand motion is not counted.
        assertNull(facingStep(r, "Open_Palm", 1450L, true, .25f).command)
        assertNull(facingStep(r, "Open_Palm", 1570L, true, .20f).command)
    }

    @Test fun validatedPalmStartsMotionButLaterWristRotationCanFinishSwipe() {
        val r = FloatingControlRouter()
        assertNull(facingStep(r, "Open_Palm", 1000L, true, .84f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            facingStep(r, "Open_Palm", 1150L, false, .52f).command)
        assertNull(facingStep(r, "Open_Palm", 1290L, false, .16f).command)
    }

    @Test fun backOfHandCannotRearmAfterPreviousSwipe() {
        val r = FloatingControlRouter()
        facingStep(r, "Open_Palm", 1000L, true, .8f)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            facingStep(r, "Open_Palm", 1140L, true, .57f).command)
        for (i in 0..13) {
            assertNull(facingStep(r, "Open_Palm", 2000L + i * 100L,
                false, .57f).command)
        }
        // Only a fresh palm-facing-camera hold may rearm.
        assertNull(facingStep(r, "Open_Palm", 3500L, true, .50f).command)
        assertNull(facingStep(r, "Open_Palm", 4000L, true, .50f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_DOWN,
            facingStep(r, "Open_Palm", 4140L, true, .68f).command)
    }

    @Test fun openPalmSwipeUpRoutesWithoutTriggeringFileGrab() {
        val r = FloatingControlRouter()
        val events = listOf(
            step(r, "Open_Palm", 1000L, py = .82f),
            step(r, "Open_Palm", 1100L, py = .82f),
            step(r, "Open_Palm", 1250L, py = .50f)
        )
        assertEquals(1, events.count { it.command == FloatingControlRouter.Command.SWIPE_UP })
    }

    @Test fun lowStartUpSwipeRestoresVersionOnePointZeroTenDistance() {
        val r = FloatingControlRouter()
        assertNull(step(r, "Open_Palm", 1000L, py = .87f).command)
        // v1.0.11 shortened upward travel; v1.0.12 restores v1.0.10.
        assertNull(step(r, "Open_Palm", 1120L, py = .77f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            step(r, "Open_Palm", 1240L, py = .70f).command)
        // Holding one continuous swipe must not double fire.
        assertNull(step(r, "Open_Palm", 1350L, py = .60f).command)
    }

    @Test fun lowStartSmallJitterOrDiagonalIsNotAnUpSwipe() {
        val jitter = FloatingControlRouter()
        assertNull(step(jitter, "Open_Palm", 1000L, py = .86f).command)
        assertNull(step(jitter, "Open_Palm", 1130L, py = .82f).command)
        assertNull(step(jitter, "Open_Palm", 1260L, py = .79f).command)

        val diagonal = FloatingControlRouter()
        assertNull(step(diagonal, "Open_Palm", 1000L,
            px = .40f, py = .86f).command)
        assertNull(step(diagonal, "Open_Palm", 1140L,
            px = .53f, py = .74f).command)
    }

    @Test fun middleHeightUpAndLowStartDownKeepNormalDistance() {
        val middle = FloatingControlRouter()
        assertNull(step(middle, "Open_Palm", 1000L, py = .60f).command)
        assertNull(step(middle, "Open_Palm", 1130L, py = .51f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            step(middle, "Open_Palm", 1250L, py = .44f).command)

        val downward = FloatingControlRouter()
        assertNull(step(downward, "Open_Palm", 1000L, py = .73f).command)
        assertNull(step(downward, "Open_Palm", 1130L, py = .84f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_DOWN,
            step(downward, "Open_Palm", 1250L, py = .91f).command)
    }

    @Test fun lowStartCannotSwipeBeforeMinimumDurationOrWithoutPalm() {
        val r = FloatingControlRouter()
        assertNull(step(r, "Open_Palm", 1000L, py = .90f).command)
        assertNull(step(r, "None", 1050L, py = .70f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            step(r, "None", 1120L, py = .70f).command)

        val noPalm = FloatingControlRouter()
        assertNull(step(noPalm, "None", 1000L, py = .90f).command)
        assertNull(step(noPalm, "None", 1120L, py = .70f).command)
    }

    @Test fun openPalmLeftSwipeMovesFromRightEdgeWithoutGrabbing() {
        val router = FloatingControlRouter()
        val events = listOf(
            step(router, "Open_Palm", 1000L, px = .88f, py = .5f),
            step(router, "Open_Palm", 1100L, px = .83f, py = .5f),
            step(router, "Open_Palm", 1250L, px = .38f, py = .5f),
            step(router, "Open_Palm", 1350L, px = .18f, py = .5f)
        )
        assertEquals(1, events.count {
            it.command == FloatingControlRouter.Command.SWIPE_LEFT
        })
        assertFalse(events.any {
            it.command == FloatingControlRouter.Command.TAP ||
                it.command == FloatingControlRouter.Command.REPEAT_TAP
        })
        assertNull(step(router, "Closed_Fist", 1600L).command)
    }

    @Test fun palmVerticalMovementDoesNotTriggerLeftSwipe() {
        val router = FloatingControlRouter()
        val events = listOf(
            step(router, "Open_Palm", 1000L, px = .80f, py = .90f),
            step(router, "Open_Palm", 1100L, px = .78f, py = .80f),
            step(router, "Open_Palm", 1250L, px = .63f, py = .31f)
        )
        assertTrue(events.none {
            it.command == FloatingControlRouter.Command.SWIPE_LEFT
        })
    }

    @Test fun openPalmRightSwipeRoutesBack() {
        val r = FloatingControlRouter()
        val events = listOf(
            step(r, "Open_Palm", 1000L, px = .15f, py = .50f),
            step(r, "Open_Palm", 1100L, px = .15f, py = .50f),
            step(r, "Open_Palm", 1250L, px = .58f, py = .50f)
        )
        assertEquals(1, events.count { it.command == FloatingControlRouter.Command.SWIPE_BACK })
    }

    @Test fun indexFingerDwellClickRequiresTwoSeconds() {
        val r = FloatingControlRouter()
        assertFalse(step(r, "Pointing_Up", 1000L, ix = .4f, iy = .5f).pointer?.click ?: true)
        assertFalse(step(r, "Pointing_Up", 2999L, ix = .4f, iy = .5f).pointer?.click ?: true)
        assertTrue(step(r, "Pointing_Up", 3000L, ix = .4f, iy = .5f).pointer?.click == true)
        assertFalse(step(r, "Pointing_Up", 3200L, ix = .4f, iy = .5f).pointer?.click ?: true)
    }

    @Test fun weakRecognitionDoesNotTriggerActions() {
        val r = FloatingControlRouter()
        val events = (0..34).map {
            r.accept("Closed_Fist", .40f, null, null, null, null,
                1000L + it * 100L, false)
        }
        assertTrue(events.all { it.command == null })
    }

    @Test fun quickUpwardMotionUsesLandmarkEndpointAfterOneConfirmedPalm() {
        val r = FloatingControlRouter()
        assertNull(step(r, "Open_Palm", 1000L, px = .50f, py = .85f).command)
        // Classifier says None, but the same tracked hand has moved up.
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            step(r, "None", 1130L, px = .51f, py = .48f).command)
        assertNull(step(r, "None", 1240L, px = .52f, py = .25f).command)
    }

    @Test fun blurredUnknownHandCanContinueMotionWithoutNewPalmLabel() {
        val r = FloatingControlRouter()
        step(r, "Open_Palm", 1000L, px = .5f, py = .8f)
        assertNull(step(r, "None", 1120L, px = .5f, py = .77f).command)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            step(r, "None", 1240L, px = .5f, py = .49f).command)
    }

    @Test fun missingLandmarksCannotFakeSwipeOrReconnectAfterLongGap() {
        val r = FloatingControlRouter()
        step(r, "Open_Palm", 1000L, py = .85f)
        assertNull(step(r, "None", 1130L, px = null, py = null).command)
        assertNull(step(r, "None", 1400L, py = .32f).command)
        assertNull(step(r, "None", 1500L, py = .20f).command)
    }

    @Test fun fistAndPointingPoseNeverCountAsSwipeEndpoint() {
        val fist = FloatingControlRouter()
        step(fist, "Open_Palm", 1000L, py = .85f)
        assertNull(step(fist, "Closed_Fist", 1140L, py = .25f).command)
        assertNull(step(fist, "None", 1260L, py = .15f).command)
        val pointer = FloatingControlRouter()
        step(pointer, "Open_Palm", 1000L, py = .84f)
        assertNull(step(pointer, "Pointing_Up", 1140L, py = .25f, ix = .5f, iy = .2f).command)
        assertNull(step(pointer, "None", 1270L, py = .10f).command)
    }

    @Test fun weakFistClassifierIsNotMisreadAsHandMotion() {
        val r = FloatingControlRouter()
        step(r, "Open_Palm", 1000L, py = .8f)
        val weakFist = r.accept("", .45f, .5f, .3f, null, null,
            1120L, false, rawCategory = "Closed_Fist")
        assertNull(weakFist.command)
        assertNull(step(r, "None", 1250L, py = .1f).command)
    }

    @Test fun unknownTrackedHandCannotInitiateSwipeWithoutPalm() {
        val r = FloatingControlRouter()
        assertNull(step(r, "None", 1000L, py = .85f).command)
        assertNull(step(r, "None", 1150L, py = .25f).command)
    }

    @Test fun horizontalMotionAfterPalmTriggersCorrectDirection() {
        val left = FloatingControlRouter()
        step(left, "Open_Palm", 1000L, px = .80f)
        assertEquals(FloatingControlRouter.Command.SWIPE_LEFT,
            step(left, "None", 1130L, px = .42f).command)
        val right = FloatingControlRouter()
        step(right, "Open_Palm", 1000L, px = .2f)
        assertEquals(FloatingControlRouter.Command.SWIPE_BACK,
            step(right, "None", 1130L, px = .60f).command)
    }

    @Test fun lowConfidenceOpenPalmCanBeTrackedOnlyWhenLandmarksRemain() {
        val r = FloatingControlRouter()
        step(r, "Open_Palm", 1000L, py = .80f)
        assertEquals(FloatingControlRouter.Command.SWIPE_UP,
            r.accept("", .4f, .5f, .42f, null, null,
                1150L, false, rawCategory = "Open_Palm").command)
    }
}
