package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class ToolbarConfigTest {
    private fun rejects(value:String){assertTrue(runCatching {ToolbarConfig.validateCanonical(value)}.isFailure)}
    @Test fun defaultAndEmptyMiddleAlwaysHaveFixedEnds(){
        assertEquals(listOf("menu","clipboard","emoji","edit","voice","hide"),ToolbarConfig.normalize(null))
        assertEquals(ToolbarConfig.defaultItems,Layouts.defaultToolbar)
        assertEquals(listOf("menu","hide"),ToolbarConfig.normalize(""))
        assertEquals(listOf("menu","hide"),ToolbarConfig.normalize("hide,menu"))
    }
    @Test fun onlyExactLegacyDefaultRemovesTheFormerDefaultAiButton(){
        assertEquals(ToolbarConfig.defaultItems,ToolbarConfig.normalize("menu,clipboard,emoji,edit,voice,ai_mode"))
        assertEquals(listOf("menu","ai_mode","voice","clipboard","hide"),ToolbarConfig.normalize("ai_mode,menu,voice,clipboard"))
        assertEquals(listOf("menu","clipboard","emoji","edit","voice","ai_mode","hide"),ToolbarConfig.normalize("menu,clipboard,emoji,edit,voice,ai_mode,hide"))
    }
    @Test fun legacyNormalizationDropsUnknownDuplicatesAndExcessMiddleActions(){
        assertEquals(listOf("menu","voice","ai","edit","emoji","clipboard","hide"),ToolbarConfig.normalize("hide,voice,menu,voice,unknown,ai,edit,emoji,clipboard,ink,hide"))
    }
    @Test fun writesRequireFixedEndsAndAtMostFiveUniqueMiddleActions(){
        assertEquals("menu,hide",ToolbarConfig.validateCanonical("menu,hide"))
        assertEquals("menu,clipboard,emoji,edit,voice,ai_mode,hide",ToolbarConfig.validateCanonical("menu,clipboard,emoji,edit,voice,ai_mode,hide"))
        for(value in listOf("","menu","clipboard,menu,hide","menu,hide,voice","menu,menu,hide","menu,nope,hide","menu,clipboard,emoji,edit,voice,ai_mode,ink,hide"))rejects(value)
    }
    @Test fun importAcceptsLegacyOrderButRejectsUnknownDuplicateOrOversizedNewLayouts(){
        assertEquals("menu,ai_mode,voice,hide",ToolbarConfig.normalizeForImport("ai_mode,menu,voice"))
        assertEquals(ToolbarConfig.defaultItems.joinToString(","),ToolbarConfig.normalizeForImport("menu,clipboard,emoji,edit,voice,ai_mode"))
        for(value in listOf("menu,menu","menu,unknown","clipboard,emoji,edit,voice,ai,ai_mode,ink","menu,clipboard,emoji,edit,voice,ai,ai_mode,hide"))
            assertTrue(value,runCatching {ToolbarConfig.normalizeForImport(value)}.isFailure)
    }
}
