package tw.airgesture.transferbeta.core

/** Stable foreground token + recognition-completion timing, independent of Android window APIs. */
object GestureDispatchGate {
    data class Target(val packageName: String?, val revision: Long)
    enum class Result { ALLOW, SERVICE_DISCONNECTED, TARGET_UNKNOWN, TARGET_CHANGED, EXPIRED, FIST_LOST }
    fun decide(connected: Boolean, expected: Target, actual: Target, observedPackage: String?,
               recognizedAt: Long, now: Long, requiresFist: Boolean, fistFresh: Boolean): Result = when {
        !connected -> Result.SERVICE_DISCONNECTED
        expected.packageName.isNullOrBlank() || observedPackage.isNullOrBlank() -> Result.TARGET_UNKNOWN
        expected != actual || expected.packageName != observedPackage -> Result.TARGET_CHANGED
        now < recognizedAt || now - recognizedAt > 500L -> Result.EXPIRED
        requiresFist && !fistFresh -> Result.FIST_LOST
        else -> Result.ALLOW
    }
}
