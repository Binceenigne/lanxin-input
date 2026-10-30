package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class NativeDemoScopeTest {
    @Test fun onlyTheMarkedOwnedTextEditorCanBeUsed(){
        assertTrue(NativeDemoScope.allows("app.own","app.own",NativeDemoScope.EDITOR_OPTIONS,1,0))
        assertFalse(NativeDemoScope.allows("app.own","other.app",NativeDemoScope.EDITOR_OPTIONS,1,0))
        assertFalse(NativeDemoScope.allows("app.own","app.own","lanxin.settings.preview",1,0))
        assertFalse(NativeDemoScope.allows("","",NativeDemoScope.EDITOR_OPTIONS,1,0))
    }
    @Test fun SensitiveOrRestrictedFieldsCannotBecomeDemoTargets(){
        for(type in listOf(0,2,3,4,1 or 0x80,1 or 0x90,1 or 0xe0))
            assertFalse(NativeDemoScope.allows("app.own","app.own",NativeDemoScope.EDITOR_OPTIONS,type,0))
        assertFalse(NativeDemoScope.allows("app.own","app.own",NativeDemoScope.EDITOR_OPTIONS,1,0x1000000))
    }
    @Test fun catalogueContainsEveryScopedAiAndTouchWorkflowWithoutHardwareClaims(){
        assertEquals(23,NativeDemoScope.features.size)
        assertTrue(NativeDemoScope.features.containsAll(listOf("completion","spell","inline","panel","reply","write","proofread","translate","default_action","ai_stop","ai_input","text_keyword","voice_wake")))
        assertTrue(NativeDemoScope.features.containsAll(listOf("gestures","space_voice","space_select","bottom_select","edge_repeat","flick","delete_preedit","delete_all","handwriting","all")))
        assertFalse("hardware_shortcuts" in NativeDemoScope.features)
    }
}
