package tw.airgesture.transferbeta.core

import org.junit.Assert.*
import org.junit.Test

class GlobalGrabCoreTest {
    @Test fun ecoBoostThenSleep() {
        val p = AdaptivePowerPolicy()
        assertEquals(AdaptivePowerPolicy.Mode.STOPPED, p.mode(0))
        p.start()
        assertTrue(p.shouldInfer(1000))
        assertFalse(p.shouldInfer(1600))
        assertTrue(p.shouldInfer(2550))
        p.observeHand(true, 2550)
        assertEquals(AdaptivePowerPolicy.Mode.ACTIVE, p.mode(2650))
        assertFalse(p.shouldInfer(2660))
        assertTrue(p.shouldInfer(2665)) // first-hand recognition burst: 115ms
        assertEquals(AdaptivePowerPolicy.Mode.ECO, p.mode(6501))
        p.screenChanged(false)
        assertEquals(AdaptivePowerPolicy.Mode.STOPPED, p.mode(7000))
        assertFalse(p.shouldInfer(7000))
        p.screenChanged(true)
        assertEquals(AdaptivePowerPolicy.Mode.ECO, p.mode(8000))
    }
}
