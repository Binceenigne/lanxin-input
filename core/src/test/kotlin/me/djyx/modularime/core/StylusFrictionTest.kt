package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class StylusFrictionTest {
    @Test fun onlyMovingContactProducesBoundedPulses(){
        val f=StylusFriction();assertEquals(0,f.move(10f,0f,1f,1000,100))
        f.begin(0f,0f,0);assertEquals(0,f.move(0f,0f,1f,1000,100))
        assertTrue(f.move(8f,0f,.7f,1030,100) in 1..128)
        assertEquals(0,f.move(9f,0f,1f,1031,100))
        assertEquals(0,f.move(9f,0f,1f,2000,100))
        f.stop();assertEquals(0,f.move(30f,0f,1f,2100,100))
    }
    @Test fun pressureAndStrengthAreBoundedAndInvalidSamplesAreIgnored(){
        fun pulse(p:Float,s:Int):Int=StylusFriction().run {begin(0f,0f,0);move(8f,0f,p,40,s)}
        assertTrue(pulse(.9f,80)>pulse(.1f,80));assertTrue(pulse(.9f,80)>pulse(.9f,20))
        assertEquals(0,pulse(1f,0));assertEquals(pulse(1f,100),pulse(10f,200))
        val f=StylusFriction();f.begin(0f,0f,100)
        assertEquals(0,f.move(Float.NaN,1f,1f,200,50));assertEquals(0,f.move(5f,1f,1f,99,50))
        assertTrue(f.move(5f,1f,Float.NaN,200,50)>0)
    }
}
