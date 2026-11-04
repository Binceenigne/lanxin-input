package me.djyx.modularime.core

import org.junit.Test
import org.junit.Assert.*

class HardwareCandidatesTest {
    @Test fun rawTerminalsAndRemoteTargetsHaveExplicitIndependentRouting(){
        val terminals="com.termux\ncom.termux.x11"
        assertFalse(HardwareCandidates.handlesEditor(false,1,"com.termux",terminals,""))
        assertFalse(HardwareCandidates.handlesEditor(true,0,"",terminals,""))
        assertFalse(HardwareCandidates.handlesEditor(true,0,"remote.desktop",terminals,""))
        assertTrue(HardwareCandidates.handlesEditor(true,0,"com.termux",terminals,""))
        assertTrue(HardwareCandidates.handlesEditor(true,1,"browser.example",terminals,""))
        assertFalse(HardwareCandidates.handlesEditor(true,1,"remote.desktop",terminals,"remote.desktop"))
        assertFalse(HardwareCandidates.handlesEditor(true,0,"com.termux",terminals,"com.termux"))
        assertFalse(HardwareCandidates.handlesEditor(true,0,"com.termux.fake",terminals,""))
    }
    @Test fun idleIndicatorNeverDependsOnKeyboardLanguage(){
        assertTrue(HardwareCandidates.showIdle("always"))
        assertTrue(HardwareCandidates.showIdle(""))
        assertFalse(HardwareCandidates.showIdle("hidden"))
    }
    @Test fun splitKeypadsRetainEveryThreeColumnGroupOnBothSides(){
        for(mode in listOf(InputMode.ZH9,InputMode.NUMBERS)){
            Layouts.rows(mode,false,"↵").take(3).forEachIndexed {index,keys->
                val split=SplitKeyboard.row(mode,index,keys)
                if(mode==InputMode.ZH9)assertEquals((1..3).map {"literal:${index*3+it}"},split.left.takeLast(3).map {it.action})
                else assertEquals(keys.subList(1,4),split.left.takeLast(3))
                assertEquals(keys.subList(1,4),split.right.take(3))
                assertEquals(keys.first(),split.left.first())
                assertEquals(keys.last(),split.right.last())
            }
        }
    }
    @Test fun profilesAreIndependentAndHaveReferenceDefaults(){
        val strings=mutableMapOf<String,String>();val nums=mutableMapOf("hardwareStripCandidates" to 9,"hardwareStripRadius" to 22)
        fun profile()=HardwareCandidates.profile({k,d->strings[k]?:d},{k,d->nums[k]?:d})
        assertEquals(9,profile().count);assertTrue(profile().hostPreedit)
        strings["hardwareLayout"]="card";assertEquals(5,profile().count);assertEquals(12,profile().radius);assertFalse(profile().hostPreedit)
        nums["hardwareCardCandidates"]=100;assertEquals(9,profile().count)
        assertEquals("menu",HardwareCandidates.strings["screenPreeditLocation"])
    }
    @Test fun screenSyllablePreferenceCannotChangeEitherPeripheralProfile(){
        val strings=mutableMapOf("screenPreeditLocation" to "host")
        fun profile()=HardwareCandidates.profile({k,d->strings[k]?:d},{_,d->d})
        assertTrue(profile().hostPreedit)
        strings["hardwareLayout"]="card";assertFalse(profile().hostPreedit)
        strings["hardwareCardPreeditLocation"]="host";assertTrue(profile().hostPreedit)
        strings["hardwareLayout"]="strip";strings["hardwareStripPreeditLocation"]="menu"
        assertFalse(profile().hostPreedit);assertEquals("host",strings["screenPreeditLocation"])
        strings["hardwareLayout"]="card";assertTrue(profile().hostPreedit)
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
    @Test fun horizontalClippingNeverTurnsAVisibleCaretIntoABottomFallback(){
        assertEquals(HardwareCandidates.Placement(8,46),HardwareCandidates.place(1000,700,400,100,-2f,20f,40f,8,6))
        assertEquals(HardwareCandidates.Placement(592,534),HardwareCandidates.place(1000,700,400,100,1002f,640f,660f,8,6))
    }
    @Test fun bothProfilesAvoidTheCaretWhenEitherSideHasRoom(){
        for(w in listOf(320,600,1000))for(h in listOf(400,700))for(mh in listOf(40,89))for(top in 8..h-24 step 9){
            val p=HardwareCandidates.place(w,h,minOf(w-16,480),mh,(w-3).toFloat(),top.toFloat(),(top+24).toFloat(),8,6)
            assertTrue(p.x>=8&&p.x+minOf(w-16,480)<=w-8)
            assertTrue(p.y>=8&&p.y+mh<=h-8)
            if(top-mh-6>=8||top+24+6+mh<=h-8)assertTrue(p.y+mh<=top-6||p.y>=top+30)
        }
    }
}
