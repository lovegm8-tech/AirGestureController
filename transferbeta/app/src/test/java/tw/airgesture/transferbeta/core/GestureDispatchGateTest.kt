package tw.airgesture.transferbeta.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureDispatchGateTest {
    private val app = GestureDispatchGate.Target("test.app",4)
    private val next = GestureDispatchGate.Target("other.app",5)
    private fun verdict(connected: Boolean = true, expected: GestureDispatchGate.Target = app,
                        actual: GestureDispatchGate.Target = app, live: String? = "test.app",
                        at: Long = 1000, now: Long = 1200, fist: Boolean = false, fresh: Boolean = true) =
        GestureDispatchGate.decide(connected, expected, actual, live, at, now, fist, fresh)

    @Test fun successiveCommandsOnSameStableAppAreAllowed() {
        assertEquals(GestureDispatchGate.Result.ALLOW, verdict())
        assertEquals(GestureDispatchGate.Result.ALLOW, verdict(at=2000, now=2100))
        assertEquals(GestureDispatchGate.Result.ALLOW, verdict(at=3000, now=3400))
    }
    @Test fun differentForegroundOrReenteredAppMustRearm() {
        assertEquals(GestureDispatchGate.Result.TARGET_CHANGED,verdict(actual=next,live="other.app"))
        assertEquals(GestureDispatchGate.Result.TARGET_CHANGED,verdict(actual=app.copy(revision=6)))
    }
    @Test fun actualWindowAndSnapshotMismatchIsNotDisconnect() {
        assertEquals(GestureDispatchGate.Result.TARGET_CHANGED,verdict(live="unexpected.app"))
    }
    @Test fun queueAgeIsDistinctFromDisconnectedService() {
        assertEquals(GestureDispatchGate.Result.EXPIRED,verdict(now=1501))
        assertEquals(GestureDispatchGate.Result.SERVICE_DISCONNECTED,verdict(connected=false))
    }
    @Test fun unconfirmedAppAndLostFistStopDispatch() {
        assertEquals(GestureDispatchGate.Result.TARGET_UNKNOWN,verdict(live=null))
        assertEquals(GestureDispatchGate.Result.FIST_LOST,verdict(fist=true,fresh=false))
    }
}
