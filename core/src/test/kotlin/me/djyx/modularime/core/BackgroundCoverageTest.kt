package me.djyx.modularime.core

import org.junit.Test
import org.junit.Assert.*

class BackgroundCoverageTest {
    private fun flag(values:Map<String,Boolean>)={key:String,default:Boolean->values[key]?:default}
    private fun area(values:Map<String,Boolean>)=BackgroundCoverage.stacked(360f,248f,360f,42f,360f,54f,flag(values))
    @Test fun defaultCoversOnlyTheKeyboardAndAllAreasShareTheirTotalAspect(){
        assertEquals(BackgroundCoverage.Box(0f,42f,360f,290f),area(emptyMap()))
        val all=BackgroundCoverage.defaults.mapValues {true}
        assertEquals(BackgroundCoverage.Box(0f,0f,360f,344f),area(all))
        assertTrue(BackgroundCoverage.any(flag(emptyMap())))
        assertFalse(BackgroundCoverage.any(flag(all.mapValues {false})))
    }
    @Test fun DisjointToolbarsRetainTheKeyboardGapInsteadOfRepeatingThePhoto(){
        val result=area(mapOf("backgroundKeyboard" to false,"backgroundToolbar" to true,"backgroundBottomBar" to true))
        assertEquals(344f,result.height,0f)
        assertEquals(42f,area(mapOf("backgroundKeyboard" to false,"backgroundToolbar" to true)).height,0f)
    }
    @Test fun centerFillCoversPortraitLandscapeAndWideKeyboardWithoutStretching(){
        for((w,h) in listOf(1080 to 1920,1920 to 1080,1200 to 150)){
            val target=area(BackgroundCoverage.defaults.mapValues {true})
            val fill=BackgroundCoverage.fill(w,h,target)
            assertTrue(fill.left<=target.left&&fill.top<=target.top&&fill.right>=target.right&&fill.bottom>=target.bottom)
            assertEquals(w.toFloat()/h,fill.width/fill.height,.0001f)
            assertEquals((target.left+target.right)/2,(fill.left+fill.right)/2,.0001f)
        }
    }
    @Test fun shiftingTheSharedViewportProducesContinuousSlicesForEachNativeView(){
        val target=area(BackgroundCoverage.defaults.mapValues {true})
        val entire=BackgroundCoverage.fill(1200,800,target,125)
        for(offset in listOf(0f,42f,290f)){
            val local=BackgroundCoverage.fill(1200,800,target.copy(top=target.top-offset,bottom=target.bottom-offset),125)
            assertEquals(entire.top-offset,local.top,.0001f);assertEquals(entire.bottom-offset,local.bottom,.0001f)
            assertEquals(entire.left,local.left,.0001f)
        }
    }
}
