package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class ReferenceGeometryTest {
    @Test fun referenceRowDefaultTracksWidthWithinTheSupportedHeightRange(){
        assertEquals(62,Layouts.referenceRowHeight(400f));assertEquals(68,Layouts.referenceRowHeight(440f))
        assertEquals(40,Layouts.referenceRowHeight(100f));assertEquals(76,Layouts.referenceRowHeight(1000f))
    }
    @Test fun letterRowsHaveEqualTenPitchWidthAndSpaceUsesTheReferenceRatio(){
        for(mode in listOf(InputMode.ZH26,InputMode.EN26)){
            val rows=Layouts.rows(mode,false,"↵")
            rows.forEach {assertEquals(10f,it.sumOf {key->key.weight.toDouble()}.toFloat(),.001f)}
            assertEquals(.5f,rows[1].first().weight,0f);assertEquals(.5f,rows[1].last().weight,0f)
            assertEquals(8f/3,rows.last().single {it.action=="space"}.weight,0f)
        }
    }
}
