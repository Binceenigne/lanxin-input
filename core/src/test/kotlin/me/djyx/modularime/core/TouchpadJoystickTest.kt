package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class TouchpadJoystickTest {
    @Test fun explicitJoystickHasASmallDeadZoneAndRepeatsWithoutAnOuterFlag(){
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK;geometry(200f,60f,100f,30f)}
        assertFalse(joystick.repeatEnabled);assertEquals(0 to 0,joystick.update(5f,4f));assertEquals(0 to 0,joystick.tick())
        assertEquals(1 to 0,joystick.update(18f,0f));repeat(3){assertEquals(1 to 0,joystick.tick())}
        assertEquals(0 to 0,joystick.update(18f,0f));assertTrue(joystick.displaced)
        joystick.update(0f,0f);repeat(3){assertEquals(0 to 0,joystick.tick())}
    }
    @Test fun joystickSpeedUsesAvailableDirectionalSpaceAndResetRevokesIt(){
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK;geometry(180f,48f,90f,24f)}
        joystick.update(10f,0f);val slow=joystick.repeatDelayMillis
        joystick.update(70f,0f);assertTrue(joystick.repeatDelayMillis<slow)
        joystick.update(0f,-22f);assertEquals(0 to -1,joystick.tick());assertTrue(joystick.repeatDelayMillis<=80)
        joystick.reset();assertEquals(0 to 0,joystick.tick());joystick.update(20f,0f);joystick.update(Float.POSITIVE_INFINITY,0f);assertFalse(joystick.displaced)
    }
    @Test fun switchingModesStopsOldRepeatsAndUnknownPreferencesKeepFollowDefault(){
        assertEquals(TouchpadJoystick.Mode.FOLLOW,TouchpadJoystick.Mode.fromPreference("unexpected"))
        assertEquals(TouchpadJoystick.Mode.FOLLOW,TouchpadJoystick().mode)
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK};joystick.update(18f,0f)
        joystick.mode=TouchpadJoystick.Mode.FOLLOW;assertEquals(0 to 0,joystick.tick())
        joystick.update(18f,0f);assertEquals(0 to 0,joystick.tick());assertEquals(0 to 0,joystick.update(18f,0f))
    }
    @Test fun smallAndMediumDragsFollowMotionWithoutStationaryRepeat(){
        val joystick=TouchpadJoystick()
        assertEquals(1 to 1,joystick.update(10f,18f))
        assertEquals(2 to 1,joystick.update(30f,36f))
        repeat(4){assertEquals(0 to 0,joystick.tick())}
        assertEquals(0 to 0,joystick.update(30f,36f));assertFalse(joystick.displaced)
    }
    @Test fun centerResetAndInvalidPointerStopAllMovement(){
        val joystick=TouchpadJoystick().apply {repeatEnabled=true}
        joystick.update(150f,0f);joystick.update(2f,3f)
        repeat(4){assertEquals(0 to 0,joystick.tick())}
        assertFalse(joystick.displaced)
        joystick.update(-150f,100f);joystick.reset();assertEquals(0 to 0,joystick.tick())
        joystick.update(150f,100f);joystick.update(Float.NaN,0f);assertFalse(joystick.displaced)
    }
    @Test fun onlyOuterDisplacementRepeatsAndHysteresisAvoidsBoundaryJitter(){
        val joystick=TouchpadJoystick().apply {repeatEnabled=true}
        joystick.update(150f,-100f);val close=joystick.repeatDelayMillis
        repeat(4){assertEquals(1 to -1,joystick.tick())}
        joystick.update(130f,-70f);assertTrue(joystick.displaced)
        joystick.update(120f,-70f);assertTrue(joystick.displaced)
        joystick.update(85f,-45f);assertFalse(joystick.displaced)
        joystick.update(-300f,0f);assertTrue(joystick.repeatDelayMillis<close);assertEquals(-1 to 0,joystick.tick())
    }
    @Test fun compactOuterZoneIsReachableWithinThePadInEveryDirection(){
        val joystick=TouchpadJoystick(100f,56f).apply {repeatEnabled=true};joystick.geometry(180f,48f,90f,24f)
        joystick.update(0f,18f);assertFalse(joystick.displaced)
        joystick.update(0f,22f);assertEquals(0 to 1,joystick.tick())
        joystick.reset();joystick.update(0f,-22f);assertEquals(0 to -1,joystick.tick())
        joystick.reset();joystick.geometry(180f,48f,150f,24f)
        joystick.update(22f,0f);assertFalse(joystick.displaced)
        joystick.update(28f,0f);assertEquals(1 to 0,joystick.tick())
    }
    @Test fun repeatIsOffByDefaultEvenAtTheEdgeAndCanBeDisabledDuringMovement(){
        val joystick=TouchpadJoystick();joystick.geometry(180f,48f,90f,24f)
        joystick.update(85f,23f);repeat(4){assertEquals(0 to 0,joystick.tick())};assertFalse(joystick.displaced)
        joystick.repeatEnabled=true;joystick.update(85f,23f);assertEquals(1 to 1,joystick.tick())
        joystick.repeatEnabled=false;repeat(4){assertEquals(0 to 0,joystick.tick())};assertFalse(joystick.displaced)
    }
    @Test fun expandedOuterZonePreservesAnOrdinaryRangeBeforeRepeatBegins(){
        val joystick=TouchpadJoystick().apply {repeatEnabled=true};joystick.geometry(300f,180f,150f,90f)
        joystick.update(100f,60f);assertFalse(joystick.displaced);assertEquals(0 to 0,joystick.tick())
        joystick.update(125f,0f);assertEquals(1 to 0,joystick.tick())
    }
}
