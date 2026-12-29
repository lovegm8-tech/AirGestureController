package tw.airgesture.transferbeta.core

/**
 * Adaptive inference scheduling only; the physical camera sensor stays active
 * while the screen is unlocked. This must not block the first recognized hand
 * after standby.
 */
class AdaptivePowerPolicy(
    private val idleIntervalMs: Long = 1550L,
    private val deepIdleIntervalMs: Long = 2100L,
    private val deepIdleAfterMs: Long = 60_000L,
    private val activeIntervalMs: Long = 165L,
    private val activeKeepAliveMs: Long = 2200L,
    private val firstHandBurstMs: Long = 900L,
    private val returningHandGapMs: Long = 650L
) {
    enum class Mode { STOPPED, ECO, ACTIVE }
    data class Tuning(val activeMs: Long, val idleMs: Long,
                      val keepAliveMs: Long, val deepIdleMs: Long)
    @Volatile private var tuning: Tuning? = null
    fun setTuning(value: Tuning?) {
        tuning = value?.let { Tuning(it.activeMs.coerceIn(115,250),
            it.idleMs.coerceIn(800,3000), it.keepAliveMs.coerceIn(500,5000),
            it.deepIdleMs.coerceIn(1000,4000)) }
    }
    @Volatile private var policy=1
    fun setPowerMode(mode:Int){policy=mode.coerceIn(0,2)}
    @Volatile private var enabled = false
    @Volatile private var screenOn = true
    private var lastInference = Long.MIN_VALUE
    @Volatile private var activeUntil = Long.MIN_VALUE
    @Volatile private var idleSince = Long.MIN_VALUE
    // Briefly accelerate only when a hand enters/re-enters the camera.
    // Continuous hand tracking returns to normal ACTIVE cadence.
    private var lastHandSeenAt = Long.MIN_VALUE
    private var recognitionBurstUntil = Long.MIN_VALUE
    // Brief extra frames after scene motion let a partially visible, rising
    // hand finish entering the camera without another full 1.55s ECO delay.
    private var motionProbeUntil = Long.MIN_VALUE

    fun start() {
        enabled = true
        lastInference = Long.MIN_VALUE
        idleSince = Long.MIN_VALUE
        lastHandSeenAt = Long.MIN_VALUE
        recognitionBurstUntil = Long.MIN_VALUE
        motionProbeUntil = Long.MIN_VALUE
    }
    fun stop() {
        enabled = false
        idleSince = Long.MIN_VALUE
        activeUntil = Long.MIN_VALUE
        lastHandSeenAt = Long.MIN_VALUE
        recognitionBurstUntil = Long.MIN_VALUE
        motionProbeUntil = Long.MIN_VALUE
    }


    fun screenChanged(on: Boolean) {
        screenOn = on
        lastInference = Long.MIN_VALUE
        idleSince = Long.MIN_VALUE
        if (!on) {
            activeUntil = Long.MIN_VALUE
            lastHandSeenAt = Long.MIN_VALUE
            recognitionBurstUntil = Long.MIN_VALUE
        motionProbeUntil = Long.MIN_VALUE
        }
    }

    fun mode(nowMs: Long): Mode = when {
        !enabled || !screenOn -> Mode.STOPPED
        activeUntil != Long.MIN_VALUE && nowMs <= activeUntil -> Mode.ACTIVE
        motionProbeUntil != Long.MIN_VALUE && nowMs <= motionProbeUntil -> Mode.ACTIVE
        else -> Mode.ECO
    }

    /**
     * Cheap pixel motion is sampled during ECO (no MediaPipe run). Balanced
     * and responsive profiles can wake from the first arriving hand; battery-
     * first continues sampling only during deep idle.
     */
    fun shouldSampleIdleMotion(nowMs: Long): Boolean =
        mode(nowMs) == Mode.ECO && (policy != 0 || isDeepIdle(nowMs))

    /** Original AirGestureController-style motion wake-up. Only runs MediaPipe
     * after cheap pixel motion was confirmed, and never fires an action itself. */
    fun isDeepIdle(nowMs: Long): Boolean =
        mode(nowMs) == Mode.ECO && idleSince != Long.MIN_VALUE &&
        nowMs >= idleSince && nowMs - idleSince >= 20_000L

    fun shouldInfer(nowMs: Long, significantMotion: Boolean = false): Boolean {
        // A low-cost, bounded camera-motion hint can schedule ONE early
        // classification in standby. The motion detector enforces its own
        // cooldown and never directly issues actions.
        if (significantMotion && shouldSampleIdleMotion(nowMs) &&
            (lastInference == Long.MIN_VALUE || nowMs < lastInference ||
                nowMs - lastInference >= 240L)) {
            lastInference = nowMs
            // No landmarks at the exact wake frame is common for a hand
            // emerging from the bottom. Grant only a 750 ms probe window.
            if (policy != 0) motionProbeUntil = nowMs + 750L
            return true
        }
        val interval = when (mode(nowMs)) {
            Mode.STOPPED -> return false
            Mode.ACTIVE -> tuning?.activeMs ?: when(policy){
                0 -> 220L
                2 -> 115L
                else -> if (recognitionBurstUntil != Long.MIN_VALUE &&
                    nowMs <= recognitionBurstUntil) 115L else activeIntervalMs
            }
            Mode.ECO -> {
                if (idleSince == Long.MIN_VALUE || nowMs < idleSince)
                    idleSince = nowMs
                if(nowMs-idleSince>=deepIdleAfterMs)
                    tuning?.deepIdleMs ?: when(policy){0->2600L;2->1250L;else->deepIdleIntervalMs}
                else tuning?.idleMs ?: when(policy){0->1950L;2->950L;else->idleIntervalMs}
            }
        }
        if (lastInference != Long.MIN_VALUE && nowMs >= lastInference &&
            nowMs - lastInference < interval) return false
        lastInference = nowMs
        return true
    }

    fun observeHand(found: Boolean, nowMs: Long) {
        if (found && enabled && screenOn) {
            // The first hand can be detected before Open_Palm / Closed_Fist
            // confidence settles. A short burst reduces the NEXT sample wait.
            val returning = lastHandSeenAt == Long.MIN_VALUE ||
                nowMs < lastHandSeenAt ||
                nowMs - lastHandSeenAt >= returningHandGapMs
            if (returning) recognitionBurstUntil = nowMs + firstHandBurstMs
            lastHandSeenAt = nowMs
            idleSince = nowMs
            activeUntil = nowMs + (tuning?.keepAliveMs ?: activeKeepAliveMs)
        }
    }
}
