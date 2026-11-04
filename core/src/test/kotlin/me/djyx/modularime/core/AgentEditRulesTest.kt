package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AgentEditRulesTest {
    @Test fun onlyTheRequestedLiteralOccurrenceCanBeReplaced(){
        assertEquals(2 until 4,AgentEditRules.occurrence("前文原句后文","原句"))
        assertThrows(IllegalArgumentException::class.java){AgentEditRules.occurrence("原句和原句","原句")}
        assertEquals(3 until 5,AgentEditRules.occurrence("原句和原句","原句",2))
        assertThrows(IllegalArgumentException::class.java){AgentEditRules.occurrence("原句","不存在")}
        assertThrows(IllegalArgumentException::class.java){AgentEditRules.occurrence("原句","原句",0)}
    }
    @Test fun cursorAnchorsAndSurrogateBoundariesAreExact(){
        assertEquals(3,AgentEditRules.cursor("前😀后","😀","after"))
        assertEquals(0,AgentEditRules.cursor("前😀后","","start"))
        assertEquals(4,AgentEditRules.cursor("前😀后","","end"))
        assertFalse(AgentEditRules.boundary("前😀后",2));assertTrue(AgentEditRules.boundary("前😀后",3))
        assertThrows(IllegalArgumentException::class.java){AgentEditRules.occurrence("前😀后","\uD83D")}
    }
}
