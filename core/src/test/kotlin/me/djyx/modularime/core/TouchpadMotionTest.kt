package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class TouchpadMotionTest {
    @Test fun relativeMotionAccumulatesAndBoundsOneFrame(){
        val motion=TouchpadMotion()
        assertEquals(0 to 0,motion.move(7f,10f));assertEquals(1 to 1,motion.move(7f,13f))
        assertEquals(-1 to -1,motion.move(-15f,-25f));assertEquals(8 to 5,motion.move(10000f,10000f))
        motion.reset();assertEquals(0 to 0,motion.move(Float.NaN,1f))
    }
    @Test fun upwardSymbolDoesNotBecomeHandwriting(){
        assertFalse(TouchpadMotion.startsInk(3f,50f,53f,140,36f))
        assertFalse(TouchpadMotion.startsInk(60f,20f,70f,1200,36f))
        assertTrue(TouchpadMotion.startsInk(45f,6f,48f,160,36f))
        assertFalse(TouchpadMotion.deleteSwipe(-30f,0f));assertTrue(TouchpadMotion.deleteSwipe(-48f,8f))
        assertEquals(-1,TouchpadMotion.edge(3f,300f));assertEquals(1,TouchpadMotion.edge(297f,300f));assertEquals(0,TouchpadMotion.edge(150f,300f))
    }
}
