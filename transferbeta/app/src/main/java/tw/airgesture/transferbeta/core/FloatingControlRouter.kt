package tw.airgesture.transferbeta.core

/**
 * One MediaPipe stream controls swipes, pointing, and palm-to-fist clicks.
 * Repeat is driven by fresh confirmed fist observations only.
 * The gesture controller does not raise AI/camera FPS.
 */
class FloatingControlRouter(
    pointerDwellMs: Long = 2000L,
    sensitivity: Int = 1,
    swipeDistance: Float? = null,
    private val swipeEnabled: Boolean = true,
    private val pointerEnabled: Boolean = true,
    pointerSpeed: Float = .45f,
    stableMs: Long = 100,
    repeatDelayMs: Long = 500,
    repeatIntervalMs: Long = 200,
    singleEnabled: Boolean = true,
    repeatEnabled: Boolean = true
) {
    enum class Command { SWIPE_UP, SWIPE_DOWN, SWIPE_BACK, SWIPE_LEFT, TAP, REPEAT_TAP, MEDIA_PLAY_PAUSE }
    data class Decision(
        val command: Command? = null,
        val pointer: PointerDwellEngine.Result? = null
    )

    private val swipes = GestureDecisionEngine(
        GestureDecisionEngine.Options(fastSwipeAssistEnabled = true,
            minimumConfidence = .58f,
            swipeDistance = swipeDistance ?: when (sensitivity) { 0 -> .18f; 2 -> .09f; else -> .13f },
            backSwipeDistance = (swipeDistance ?: .13f) * 1.30f,
            leftSwipeDistance = (swipeDistance ?: .13f) * 1.30f)
    )
    private val pointer = PointerDwellEngine(dwellMs = pointerDwellMs, smoothing = pointerSpeed)
    private val click = HoldClickPolicy(stableMs, repeatDelayMs, repeatIntervalMs, singleEnabled, repeatEnabled)
    private var lastTarget: String? = null
    private var swipeSuppressed = false
    private var settleX: Float? = null
    private var settleY: Float? = null
    private var settleAt = 0L

    fun reset() {
        swipes.reset()
        pointer.reset()
        click.reset()
        lastTarget = null
        swipeSuppressed = false
        settleX = null; settleY = null; settleAt = 0L
    }

    fun accept(
        category: String?,
        confidence: Float,
        palmX: Float?,
        palmY: Float?,
        indexX: Float?,
        indexY: Float?,
        nowMs: Long,
        youtubeForeground: Boolean,
        foreground: String? = null,
        rawCategory: String? = category,
        palmFacingForSwipe: Boolean = true
    ): Decision {
        if (foreground != lastTarget) {
            reset()
            lastTarget = foreground
        }
        val shape = if (confidence >= .58f) category else null
        // Preserve unclassified-but-localized motion AFTER a genuine open palm.
        // Never reinterpret an identified fist, pointer, or other pose as motion.
        val validHandPosition = palmX != null && palmY != null &&
            palmX.isFinite() && palmY.isFinite() &&
            palmX in 0f..1f && palmY in 0f..1f
        val mayTrackUncertainHand = validHandPosition &&
            (rawCategory == null || rawCategory.isBlank() ||
                rawCategory == "None" || rawCategory == "Open_Palm")
        val gestureShape = when (shape) {
            "Open_Palm" -> GestureDecisionEngine.Shape.OPEN_PALM
            "Closed_Fist" -> GestureDecisionEngine.Shape.CLOSED_FIST
            null, "None" -> when {
                mayTrackUncertainHand -> GestureDecisionEngine.Shape.TRACKED_HAND
                // Even a weakly predicted fist or pointing gesture ends swipe
                // tracking; otherwise a later None frame could reuse its origin.
                validHandPosition && rawCategory != null &&
                    rawCategory.isNotBlank() && rawCategory != "None" &&
                    rawCategory != "Open_Palm" -> GestureDecisionEngine.Shape.OTHER
                else -> GestureDecisionEngine.Shape.NO_HAND
            }
            else -> GestureDecisionEngine.Shape.OTHER
        }
        val pointerResult = if (pointerEnabled && shape == "Pointing_Up" && confidence >= .65f &&
            indexX != null && indexY != null) {
            pointer.accept(indexX, indexY, nowMs)
        } else {
            pointer.reset()
            null
        }

        // A swipe must not arm a click as its palm continues moving.
        // Rearm only after a stationary new palm or a genuine tracked-hand break.
        if (swipeSuppressed) {
            if (shape == "Open_Palm" && validHandPosition && palmFacingForSwipe) {
                val x = palmX!!; val y = palmY!!
                val sx = settleX; val sy = settleY
                if (sx == null || sy == null || kotlin.math.abs(x-sx) > .035f ||
                    kotlin.math.abs(y-sy) > .035f) {
                    settleX=x; settleY=y; settleAt=nowMs
                } else if (nowMs-settleAt >= 500L) {
                    swipeSuppressed=false
                }
            } else if (shape != "Closed_Fist" && !validHandPosition) {
                swipeSuppressed=false
            } else {
                settleX=null; settleY=null
            }
        }
        var action: Command? = when (click.observe(
            when {
                swipeSuppressed || !validHandPosition -> null
                shape == "Open_Palm" && !palmFacingForSwipe -> null
                mayTrackUncertainHand && (shape == null || shape == "None") -> "Tracked_Transition"
                else -> shape
            },
            nowMs, foreground, !youtubeForeground
        )) {
            HoldClickPolicy.Action.SINGLE -> if (youtubeForeground) Command.MEDIA_PLAY_PAUSE else Command.TAP
            HoldClickPolicy.Action.REPEAT -> Command.REPEAT_TAP
            null -> null
        }

        val swipeAction = if (swipeEnabled && action == null && shape != "Closed_Fist") swipes.accept(GestureDecisionEngine.Frame(
            gestureShape, palmY, when (gestureShape) {
                // Raw hand category has been rejected as a swipe endpoint.
                // Keep OTHER authoritative even if the classifier score is
                // below the engine's generic confidence threshold.
                GestureDecisionEngine.Shape.TRACKED_HAND,
                GestureDecisionEngine.Shape.OTHER -> 1f
                GestureDecisionEngine.Shape.NO_HAND -> 0f
                else -> confidence
            }, palmX, palmFacingForSwipe
        ), nowMs) else {
            swipes.reset()
            null
        }
        if (action == null) action = when (swipeAction) {
            GestureDecisionEngine.Action.SWIPE_UP -> Command.SWIPE_UP
            GestureDecisionEngine.Action.SWIPE_DOWN -> Command.SWIPE_DOWN
            GestureDecisionEngine.Action.SWIPE_BACK -> Command.SWIPE_BACK
            GestureDecisionEngine.Action.SWIPE_LEFT -> Command.SWIPE_LEFT
            else -> null
        }
        if (action == Command.SWIPE_UP || action == Command.SWIPE_DOWN ||
            action == Command.SWIPE_BACK || action == Command.SWIPE_LEFT) {
            // Swiping an open palm must not arm a subsequent accidental grab.
            click.reset()
            swipeSuppressed=true
            settleX=null; settleY=null
        }
        return Decision(command = action, pointer = pointerResult)
    }
}
