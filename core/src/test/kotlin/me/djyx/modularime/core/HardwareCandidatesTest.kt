package me.djyx.modularime.core

import org.junit.Test
import org.junit.Assert.*

class HardwareCandidatesTest {
    @Test fun profilesAreIndependentAndHaveReferenceDefaults(){
        val strings=mutableMapOf<String,String>();val nums=mutableMapOf("hardwareStripCandidates" to 9,"hardwareStripRadius" to 22)
        fun profile()=HardwareCandidates.profile({k,d->strings[k]?:d},{k,d->nums[k]?:d})
        assertEquals(9,profile().count);assertTrue(profile().hostPreedit)
        strings["hardwareLayout"]="card";assertEquals(5,profile().count);assertEquals(12,profile().radius);assertFalse(profile().hostPreedit)
        nums["hardwareCardCandidates"]=100;assertEquals(9,profile().count)
        assertEquals("menu",HardwareCandidates.strings["screenPreeditLocation"])
    }
    @Test fun placementAvoidsBottomAndRightWithoutCoveringTheCaret(){
        val bottom=HardwareCandidates.place(1000,700,400,100,980f,640f,660f,8,6)
        assertEquals(592,bottom.x);assertEquals(534,bottom.y)
        val left=HardwareCandidates.place(1000,700,400,100,2f,20f,40f,8,6)
        assertEquals(8,left.x);assertEquals(46,left.y)
    }
    @Test fun invalidAnchorsFallBackAndTinyWindowsStayBounded(){
        assertEquals(HardwareCandidates.Placement(8,592),HardwareCandidates.place(1000,700,400,100,Float.NaN,1f,2f,8,6))
        assertEquals(HardwareCandidates.Placement(0,0),HardwareCandidates.place(100,80,100,80,50f,60f,75f,8,6))
        assertEquals(HardwareCandidates.Placement(8,592),HardwareCandidates.place(1000,700,400,100,20f,710f,720f,8,6))
    }
    @Test fun truncationNeverSplitsUnicodeOrChangesSource(){
        val raw="abcd😊xyz";assertEquals("…😊xyz",HardwareCandidates.displayPreedit(raw,4));assertEquals("abcd😊xyz",raw)
        assertEquals("ni'hao",HardwareCandidates.displayPreedit("ni'hao",20))
    }
}
