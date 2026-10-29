package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class MotionProgressTest {
    @Test fun normalSixtyAndOneTwentyHertzUseTheSameElapsedDuration(){
        for(interval in listOf(16_000_000L,8_000_000L)){
            val clock=MotionProgress();clock.advance(0)
            var value=0f;var time=0L;var frames=0
            while(value<1){time+=interval;value=clock.advance(time);frames++}
            assertEquals(240_000_000L,time);assertEquals(if(interval==8_000_000L)30 else 15,frames)
        }
    }
    @Test fun longStallDoesNotJumpStraightToTheEndOrReverseProgress(){
        val clock=MotionProgress();assertEquals(0f,clock.advance(5_000_000_000),0f)
        val afterStall=clock.advance(6_000_000_000);assertTrue(afterStall in .15f.. .18f)
        assertEquals(afterStall,clock.advance(6_000_000_000),0f)
        assertEquals(afterStall,clock.advance(5_999_000_000),0f)
        assertTrue(clock.advance(6_010_000_000)>afterStall)
    }
}
