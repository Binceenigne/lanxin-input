package me.djyx.modularime.data

import org.junit.Assert.*
import org.junit.Test

class KeyCapPreferencesTest {
    private fun gap(key:String,values:Map<String,Int>)=AppearancePreferences.keyGapDp(key){name,fallback->values[name]?:fallback}
    @Test fun absentAxesRetainTheInstalledCommonGapIndependently(){
        val x="keyGapHorizontalDp";val y="keyGapVerticalDp"
        assertEquals(2,gap(x,emptyMap()));assertEquals(2,gap(y,emptyMap()))
        assertEquals(6,gap(x,mapOf("gapDp" to 6)));assertEquals(6,gap(y,mapOf("gapDp" to 6)))
        val horizontal=mapOf("gapDp" to 6,x to 0)
        assertEquals(0,gap(x,horizontal));assertEquals(6,gap(y,horizontal))
        val vertical=mapOf("gapDp" to 6,y to 8)
        assertEquals(6,gap(x,vertical));assertEquals(8,gap(y,vertical))
    }
    @Test fun oldAndNewGapValuesAreBoundedWithoutCouplingTheAxes(){
        assertEquals(8,gap("keyGapHorizontalDp",mapOf("gapDp" to 900)))
        assertEquals(0,gap("keyGapVerticalDp",mapOf("gapDp" to -20)))
        assertEquals(8,gap("keyGapHorizontalDp",mapOf("keyGapHorizontalDp" to 900,"keyGapVerticalDp" to 0)))
        assertEquals(0,gap("keyGapVerticalDp",mapOf("keyGapHorizontalDp" to 8,"keyGapVerticalDp" to -1)))
        assertTrue(runCatching {gap("gapDp",emptyMap())}.isFailure)
    }
}
