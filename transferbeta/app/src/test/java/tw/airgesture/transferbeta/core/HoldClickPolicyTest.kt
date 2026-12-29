package tw.airgesture.transferbeta.core

import org.junit.Assert.*
import org.junit.Test

class HoldClickPolicyTest {
    private fun arm(p: HoldClickPolicy, target: String = "a") {
        p.observe("Open_Palm", 0, target, true)
        p.observe("Open_Palm", 100, target, true)
        p.observe("Closed_Fist", 200, target, true)
    }
    @Test fun targetChangeStopsHeldRepeat() {
        val p = HoldClickPolicy()
        arm(p)
        assertEquals(HoldClickPolicy.Action.SINGLE,p.observe("Closed_Fist",300,"a",true))
        assertNull(p.observe("Closed_Fist",800,"b",true))
        assertNull(p.observe("Closed_Fist",1000,"b",true))
    }
    @Test fun gapStopsRepeatUntilFreshPalm() {
        val p = HoldClickPolicy()
        arm(p)
        assertEquals(HoldClickPolicy.Action.SINGLE,p.observe("Closed_Fist",300,"a",true))
        assertNull(p.observe("Closed_Fist",1000,"a",true))
        assertNull(p.observe("Closed_Fist",1200,"a",true))
    }
    @Test fun repeatDisabledAllowsOnlyInitialSingle() {
        val p = HoldClickPolicy(repeatEnabled=false)
        arm(p)
        assertEquals(HoldClickPolicy.Action.SINGLE,p.observe("Closed_Fist",300,"a",true))
        for (i in 4..20) assertNull(p.observe("Closed_Fist",100L*i,"a",true))
    }
    @Test fun repeatOnlyHonorsCustomDelayAndInterval() {
        val p = HoldClickPolicy(repeatDelayMs=700, repeatIntervalMs=350,singleEnabled=false)
        arm(p)
        assertNull(p.observe("Closed_Fist",300,"a",true))
        assertNull(p.observe("Closed_Fist",600,"a",true))
        assertEquals(HoldClickPolicy.Action.REPEAT,p.observe("Closed_Fist",1000,"a",true))
        assertNull(p.observe("Closed_Fist",1200,"a",true))
        assertEquals(HoldClickPolicy.Action.REPEAT,p.observe("Closed_Fist",1350,"a",true))
    }
    @Test fun briefTrackedTransitionBeforeFistCanStillClickButNotDuringRepeat() {
        val p = HoldClickPolicy()
        p.observe("Open_Palm",0,"a",true)
        p.observe("Open_Palm",100,"a",true)
        p.observe("Tracked_Transition",200,"a",true)
        p.observe("Closed_Fist",300,"a",true)
        assertEquals(HoldClickPolicy.Action.SINGLE,p.observe("Closed_Fist",400,"a",true))
        assertNull(p.observe("Tracked_Transition",500,"a",true))
        assertNull(p.observe("Closed_Fist",600,"a",true))
        assertNull(p.observe("Closed_Fist",1200,"a",true))
    }
}
