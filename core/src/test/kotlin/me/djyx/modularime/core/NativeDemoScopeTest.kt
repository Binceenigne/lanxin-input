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
}
