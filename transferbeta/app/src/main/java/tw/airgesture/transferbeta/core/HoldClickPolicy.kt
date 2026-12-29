package tw.airgesture.transferbeta.core

/** Requires a fresh, stable open palm, then a stable fist. No timer queues taps:
 * only fresh recognition frames can authorize an operation. */
class HoldClickPolicy(
    private val stableMs: Long = 100,
    private val repeatDelayMs: Long = 500,
    private val repeatIntervalMs: Long = 200,
    private val singleEnabled: Boolean = true,
    private val repeatEnabled: Boolean = true
) {
    enum class Action { SINGLE, REPEAT }
    private var palmAt = -1L
    private var palmSince = -1L
    private var armed = false
    private var fistSince = -1L
    private var fistAt = -1L
    private var firstClickAt = -1L
    private var lastClickAt = -1L
    private var blocked = false
    private var target: String? = null
    private var targetInitialized = false
    fun reset() {
        palmAt = -1L; palmSince = -1L; armed = false; fistSince = -1L
        fistAt = -1L; firstClickAt = -1L; lastClickAt = -1L
        blocked = false; target = null; targetInitialized = false
    }
    fun observe(shape: String?, now: Long, foreground: String?, allowRepeat: Boolean): Action? {
        if (targetInitialized && foreground != target) reset()
        target = foreground; targetInitialized = true
        if (shape == "Open_Palm") {
            if (fistSince >= 0 || blocked || palmAt < 0 || now < palmAt || now - palmAt > 650) {
                reset(); target = foreground; targetInitialized = true; palmSince = now
            }
            if (palmSince < 0) palmSince = now
            if (palmAt >= 0 && now - palmSince >= stableMs) armed = true
            palmAt = now
            return null
        }
        if (shape == "Tracked_Transition" && armed && fistSince < 0 &&
            palmAt >= 0 && now >= palmAt && now - palmAt <= 260L) {
            // A brief uncertain frame while closing the palm can retain arming.
            // Once a fist starts, any loss cancels it immediately.
            return null
        }
        if (shape != "Closed_Fist") {
            reset()
            return null
        }
        if (blocked || (!singleEnabled && !repeatEnabled)) return null
        if (fistSince < 0) {
            if (!armed || palmAt < 0 || now < palmAt || now - palmAt > 950) {
                reset(); blocked = true; return null
            }
            fistSince = now; fistAt = now; armed = false
            return null
        }
        if (now < fistAt || now - fistAt > 650) {
            reset(); blocked = true; return null
        }
        fistAt = now
        if (firstClickAt < 0 && now - fistSince >= stableMs) {
            firstClickAt = now; lastClickAt = now
            if (singleEnabled) return Action.SINGLE
        }
        if (firstClickAt >= 0 && repeatEnabled && allowRepeat &&
            now - firstClickAt >= repeatDelayMs && now - lastClickAt >= repeatIntervalMs) {
            lastClickAt = now
            return Action.REPEAT
        }
        return null
    }
}
