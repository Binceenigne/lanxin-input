package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class KeySpacingGeometryTest {
    @Test fun adjacentKeyCentresMoveButTheirReferenceSizesDoNot(){
        val keys=Layouts.rows(InputMode.ZH26,false,"↵").first()
        val before=KeySpacingGeometry.row(863,keys,0,18,0,0)
        val after=KeySpacingGeometry.row(923,keys,0,18,6,60)
        before.zip(after).forEach {(a,b)->assertEquals(a.referenceWidth,b.referenceWidth,0f)}
        assertEquals(6f,(after[1].left+after[1].width/2-after[0].left-after[0].width/2)-
            (before[1].left+before[1].width/2-before[0].left-before[0].width/2),.001f)
        assertEquals(863f,after.last().referenceLeft+after.last().referenceWidth+5f,.001f)
    }
    @Test fun spacersAreNotKeysAndTheSplitTouchGapIsPreserved(){
        val all=Layouts.rows(InputMode.ZH26,false,"↵")
        assertEquals(9,KeySpacingGeometry.steps(all[1]))
        val split=SplitKeyboard.row(InputMode.ZH26,0,all.first())
        for(delta in listOf(-2,0,6)){
            val row=KeySpacingGeometry.row(1000+10*delta,split.keys,split.left.size,30,delta,10*delta)
            assertEquals((1000-2*1000*5f/863)*.3f,row[5].left-row[4].left-row[4].width,.001f)
            assertTrue(row.all {it.width>0})
        }
        assertEquals(0,KeySpacingGeometry.deltaPx(2,2.625f))
        assertEquals(16,KeySpacingGeometry.deltaPx(8,2.625f))
    }
}
