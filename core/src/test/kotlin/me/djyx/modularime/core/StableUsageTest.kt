package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class StableUsageTest {
    private val day=86_400_000L
    @Test fun repeatedUseAcrossTwoWeeksCreatesANonDecayingFloor(){
        var time=0L;var usage=PaletteUsage(now={time})
        repeat(15){time=it*day;assertTrue(usage.record("habit",true));usage=PaletteUsage(usage.serialize(),now={time})}
        assertTrue(usage.isPermanent("habit"));val before=usage.weight("habit")
        time+=365*day;assertEquals(before,usage.weight("habit"),1e-6)
        assertTrue(PaletteUsage(usage.serialize(),now={time}).isPermanent("habit"))
    }
    @Test fun burstOrSparseReturnDoesNotPromote(){
        var time=0L;val usage=PaletteUsage(now={time});repeat(100){usage.record("burst",true)}
        time=30*day;assertFalse(usage.isPermanent("burst"));usage.record("burst",true);assertFalse(usage.isPermanent("burst"))
        repeat(8){time+=4*day;usage.record("sparse",true)};assertFalse(usage.isPermanent("sparse"))
    }
    @Test fun shortTermHeatStillDecaysAndRecentBurstCanOvertakeAPermanentHabit(){
        var time=0L;val usage=PaletteUsage(now={time});usage.record("short",true);val hot=usage.weight("short")
        time+=6*60*60*1000L;assertEquals(hot-1.0,usage.weight("short"),1e-6)
        repeat(15){time=(it+1)*day;usage.record("habit",true)}
        repeat(4){usage.record("temporary",true)};assertEquals("temporary",usage.ranked(emptyList()).first())
    }
    @Test fun legacyRowsRoundTripWithoutFabricatingStableHistory(){
        var time=0L;val legacy="99\t6.0\t0\tlegacy";val usage=PaletteUsage(legacy,now={time})
        assertEquals(legacy,usage.serialize());time=20*day;usage.record("legacy",true)
        assertFalse(usage.isPermanent("legacy"));assertEquals(usage.serialize(),PaletteUsage(usage.serialize(),now={time}).serialize())
    }
    @Test fun rollbackAndBlockedLearningCannotAdvanceStability(){
        var time=15*day;val usage=PaletteUsage(now={time});usage.record("x",true);val original=usage.serialize()
        time=30*day;usage.record("x",false);assertEquals(original,usage.serialize())
        time=0;repeat(50){usage.record("x",true)};assertFalse(usage.isPermanent("x"))
        usage.retainKeys(emptySet());assertEquals("",usage.serialize())
    }
    @Test fun capacityCannotSilentlyEvictPromotedHabits(){
        var time=0L;val usage=PaletteUsage(capacity=2,now={time})
        repeat(15){time=it*day;usage.record("permanent",true)}
        time+=365*day;repeat(100){usage.record("temporary",true)}
        assertTrue(usage.record("new",true));assertTrue(usage.isPermanent("permanent"));assertEquals(0.0,usage.weight("temporary"),0.0)
        repeat(15){time+=day;usage.record("new",true)};assertTrue(usage.isPermanent("new"))
        val before=usage.serialize();assertFalse(usage.record("over-capacity",true));assertEquals(before,usage.serialize())
        usage.retainKeys(setOf("new"));assertTrue(usage.record("now-allowed",true))
    }
}
