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
        joystick.update(0f,-22f);assertEquals(0 to -1,joystick.tick());assertTrue(joystick.repeatDelayMillis>120)
        joystick.update(0f,-24f);assertEquals(120L,joystick.repeatDelayMillis)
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
    @Test fun defaultJoystickHalvesTheFormerMaximumAndTheSpeedRangeIncludesFineAndOriginalRates(){
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK;geometry(300f,60f,150f,30f)}
        assertEquals(100,joystick.speedPercent);joystick.update(150f,0f)
        assertEquals("Default maximum should be half the former 60ms repeat rate",120L,joystick.repeatDelayMillis)
        joystick.speedPercent=50;assertEquals("Minimum should retain about15% of the former rate",400L,joystick.repeatDelayMillis)
        joystick.speedPercent=200;assertEquals("Maximum should recover the former maximum",60L,joystick.repeatDelayMillis)
        assertEquals(.15f,TouchpadJoystick.speedMultiplier(50),.0001f)
        assertEquals(.5f,TouchpadJoystick.speedMultiplier(100),.0001f)
        assertEquals(1f,TouchpadJoystick.speedMultiplier(200),.0001f)
        joystick.speedPercent=0;assertEquals(50,joystick.speedPercent)
        joystick.speedPercent=300;assertEquals(200,joystick.speedPercent)
        assertEquals(0 to 0,joystick.update(150f,0f));assertEquals(1 to 0,joystick.tick())
    }
    @Test fun joystickAccelerationLeavesFineControlNearTheCenterAndUsesTheFullAvailableTravel(){
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK;geometry(212f,60f,106f,30f)}
        assertFalse(joystick.outsideDeadZone(6f,0f));assertEquals(0 to 0,joystick.update(6f,0f))
        val delays=listOf(7f,31f,56f,81f,105f,106f).map {joystick.update(it,0f);joystick.repeatDelayMillis}
        assertTrue("A near-center displacement lost its slow adjustment range",delays[1]>=450L)
        assertTrue(delays.zipWithNext().all {it.first>it.second});assertEquals(120L,delays.last())
        joystick.update(95f,0f);assertTrue("The old90% endpoint still saturates too soon",joystick.repeatDelayMillis>120L)
        joystick.geometry(600f,60f,300f,30f);joystick.update(120f,0f)
        assertTrue("A wide pad still caps its acceleration travel at120dp",joystick.repeatDelayMillis>300L)
        joystick.update(300f,0f);assertEquals(120L,joystick.repeatDelayMillis)
    }
    @Test fun aFewDpAtTheBottomRetainADeadZoneAndAProgressiveVerticalRange(){
        val joystick=TouchpadJoystick().apply {mode=TouchpadJoystick.Mode.JOYSTICK;geometry(180f,48f,90f,45f)}
        assertFalse(joystick.outsideDeadZone(0f,.5f));assertEquals(0 to 0,joystick.update(0f,.5f))
        assertTrue(joystick.outsideDeadZone(0f,1f));assertEquals(0 to 1,joystick.update(0f,1f))
        val fine=joystick.repeatDelayMillis;joystick.update(0f,2f);val middle=joystick.repeatDelayMillis
        joystick.update(0f,3f);assertTrue(fine>middle);assertTrue(middle>joystick.repeatDelayMillis);assertEquals(120L,joystick.repeatDelayMillis)
        joystick.update(0f,0f);assertEquals(0 to 0,joystick.tick())
        assertFalse(joystick.outsideDeadZone(0f,Float.NaN));assertFalse(joystick.outsideDeadZone(Float.POSITIVE_INFINITY,0f))
        joystick.update(0f,-5f);assertEquals("The roomy opposite direction lost its normal dead zone",0 to 0,joystick.tick())
        joystick.update(0f,-45f);assertEquals(0 to -1,joystick.tick());assertEquals(120L,joystick.repeatDelayMillis)
    }
    @Test fun joystickSpeedDoesNotChangeFollowDeltasOrOptionalOuterRepeat(){
        val slow=TouchpadJoystick().apply {speedPercent=50;repeatEnabled=true;geometry(180f,48f,90f,24f)}
        val fast=TouchpadJoystick().apply {speedPercent=200;repeatEnabled=true;geometry(180f,48f,90f,24f)}
        for((x,y) in listOf(10f to 18f,30f to 36f,85f to 23f,150f to -80f,0f to 0f)){
            assertEquals(slow.update(x,y),fast.update(x,y));assertEquals(slow.tick(),fast.tick())
            assertEquals(slow.repeatDelayMillis,fast.repeatDelayMillis)
        }
        slow.mode=TouchpadJoystick.Mode.JOYSTICK;slow.update(90f,0f);assertEquals(400L,slow.repeatDelayMillis)
        slow.reset();assertEquals(0 to 0,slow.tick());assertEquals(50,slow.speedPercent)
        slow.mode=TouchpadJoystick.Mode.FOLLOW;assertEquals(120L,slow.repeatDelayMillis)
    }
}
