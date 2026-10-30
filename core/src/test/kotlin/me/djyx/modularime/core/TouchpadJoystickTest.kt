package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class TouchpadJoystickTest {
    @Test fun smallAndMediumDragsFollowMotionWithoutStationaryRepeat(){
        val joystick=TouchpadJoystick()
        assertEquals(1 to 1,joystick.update(10f,18f))
        assertEquals(2 to 1,joystick.update(30f,36f))
        repeat(4){assertEquals(0 to 0,joystick.tick())}
        assertEquals(0 to 0,joystick.update(30f,36f));assertFalse(joystick.displaced)
    }
    @Test fun centerResetAndInvalidPointerStopAllMovement(){
        val joystick=TouchpadJoystick()
        joystick.update(90f,0f);joystick.update(2f,3f)
        repeat(4){assertEquals(0 to 0,joystick.tick())}
        assertFalse(joystick.displaced)
        joystick.update(-90f,70f);joystick.reset();assertEquals(0 to 0,joystick.tick())
        joystick.update(90f,70f);joystick.update(Float.NaN,0f);assertFalse(joystick.displaced)
    }
    @Test fun onlyOuterDisplacementRepeatsAndHysteresisAvoidsBoundaryJitter(){
        val joystick=TouchpadJoystick()
        joystick.update(90f,-70f);val close=joystick.repeatDelayMillis
        repeat(4){assertEquals(1 to -1,joystick.tick())}
        joystick.update(70f,-50f);assertTrue(joystick.displaced)
        joystick.update(72f,-50f);assertTrue(joystick.displaced)
        joystick.update(50f,-30f);assertFalse(joystick.displaced)
        joystick.update(-200f,0f);assertTrue(joystick.repeatDelayMillis<close);assertEquals(-1 to 0,joystick.tick())
    }
    @Test fun compactOuterZoneIsReachableWithinThePadInEveryDirection(){
        val joystick=TouchpadJoystick(64f,40f);joystick.geometry(180f,48f,90f,24f)
        joystick.update(0f,12f);assertFalse(joystick.displaced)
        joystick.update(0f,18f);assertEquals(0 to 1,joystick.tick())
        joystick.reset();joystick.update(0f,-18f);assertEquals(0 to -1,joystick.tick())
        joystick.reset();joystick.geometry(180f,48f,150f,24f)
        joystick.update(20f,0f);assertFalse(joystick.displaced)
        joystick.update(22f,0f);assertEquals(1 to 0,joystick.tick())
    }
}
