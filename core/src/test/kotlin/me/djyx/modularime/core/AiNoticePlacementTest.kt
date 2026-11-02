package me.djyx.modularime.core

import org.junit.Test
import org.junit.Assert.*

class AiNoticePlacementTest {
    private val viewport=AiNoticePlacement.Bounds(0,24,400,800)
    private val lane=AiNoticePlacement.Bounds(10,550,390,590)
    private fun place(caret:AiNoticePlacement.Bounds?)=AiNoticePlacement.place(viewport,lane,590,caret,36,20,4,3)
    @Test fun absentOrOffscreenCaretFallsBackToTheLeftWithoutMovingTheLane(){
        assertEquals(AiNoticePlacement.Position(14,570,false),place(null))
        assertEquals(place(null),place(AiNoticePlacement.Bounds(-50,250,-50,270)))
    }
    @Test fun validCaretPlacesTheBadgeBelowTheLineAndClampsTheRightEdge(){
        assertEquals(AiNoticePlacement.Position(183,323,true),place(AiNoticePlacement.Bounds(180,300,180,320)))
        assertEquals(364,place(AiNoticePlacement.Bounds(395,300,395,320)).x)
    }
    @Test fun caretNearTheKeyboardUsesTheSpaceAboveAndNeverCoversTheLine(){
        val result=place(AiNoticePlacement.Bounds(180,560,180,580))
        assertTrue(result.atCaret);assertEquals(537,result.y);assertTrue(result.y+20<560)
        assertFalse(place(AiNoticePlacement.Bounds(180,600,180,620)).atCaret)
    }
    @Test fun fixedCornersIgnoreAvailableCaretAndRespectTheActualKeyboardWidth(){
        val caret=AiNoticePlacement.Bounds(180,300,180,320)
        assertEquals(AiNoticePlacement.Position(14,570,false),AiNoticePlacement.place(viewport,lane,590,caret,36,20,4,3,AiNoticePreferences.Position.LEFT))
        assertEquals(AiNoticePlacement.Position(350,570,false),AiNoticePlacement.place(viewport,lane,590,caret,36,20,4,3,AiNoticePreferences.Position.RIGHT))
        val floating=AiNoticePlacement.Bounds(90,550,310,590)
        assertEquals(270,AiNoticePlacement.place(viewport,floating,590,null,36,20,4,3,AiNoticePreferences.Position.RIGHT).x)
    }
    @Test fun oldOrInvalidPreferencesHaveBoundedCompatibleDefaults(){
        assertEquals(AiNoticePreferences.Position.CARET,AiNoticePreferences.position(""))
        assertEquals(AiNoticePreferences.Position.CARET,AiNoticePreferences.position("unknown"))
        assertEquals(500,AiNoticePreferences.duration(-1));assertEquals(10000,AiNoticePreferences.duration(Int.MAX_VALUE))
        assertEquals(1500,AiNoticePreferences.duration(AiNoticePreferences.DEFAULT_DURATION))
    }
}
