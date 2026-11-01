package me.djyx.modularime.data

import org.junit.Assert.*
import org.junit.Test

class AiModelPreferencesTest {
    @Test fun passiveTasksHaveIndependentLowLatencyDefaultsAndValidatedManualPreferences(){
        assertEquals(setOf("aiCompletionThinking","aiSpellingThinking","aiAssociationThinking"),AiPreferences.passiveThinkingDefaults.keys)
        AiPreferences.passiveThinkingDefaults.forEach {(key,value)->
            assertEquals("disabled",value)
            for(level in listOf("disabled","minimal","low","medium","high"))assertEquals(level,AiPreferences.validatePassiveThinking(key,level))
            assertThrows(IllegalArgumentException::class.java){AiPreferences.validatePassiveThinking(key,"unlimited")}
        }
    }
    @Test fun onlyThreeExplicitCompletionModesCanBeSaved(){
        assertEquals("chat",AiPreferences.DEFAULT_COMPLETION_MODE)
        for(mode in listOf("chat","fim","partial"))assertEquals(mode,AiPreferences.validateCompletionMode(mode))
        for(mode in listOf("","automatic","compatibility","CHAT"))assertThrows(IllegalArgumentException::class.java){AiPreferences.validateCompletionMode(mode)}
    }
    @Test fun serviceAddressesShareTheHttpsOnlyCredentialFreeBoundary(){
        assertEquals("https://provider.example/fim/v1",AiPreferences.validateBaseUrl("  https://provider.example/fim/v1///  "))
        assertEquals("",AiPreferences.validateBaseUrl("  ",allowEmpty=true))
        for(base in listOf("","http://provider.example/v1","https://user:key@provider.example/v1","https://@provider.example/v1","https://provider.example/v1?token=fixture","https://provider.example/v1?","https://provider.example/v1#fragment","https://provider.example/v1#","https://provider.example/a\nb","https://provider.example/a b","https://provider.example/"+"a".repeat(2048)))
            assertThrows("Invalid service address accepted",IllegalArgumentException::class.java){AiPreferences.validateBaseUrl(base)}
        assertTrue(AiPreferences.serviceConfigured("https://provider.example/v1","vendor/model",true))
        assertFalse(AiPreferences.serviceConfigured("https://provider.example/v1","vendor/model",false))
        assertFalse(AiPreferences.serviceConfigured("http://provider.example/v1","vendor/model",true))
        assertFalse(AiPreferences.serviceConfigured("https://provider.example/v1","",true))
    }
    @Test fun providerIdsAreCustomAndKeepTheirCaseAndPunctuation(){
        assertEquals("",AiPreferences.DEFAULT_MODEL)
        for(model in listOf("openai/gpt-4.1","Provider/Model-v2:free","org_name/model.name@2026","a".repeat(160)))
            assertEquals(model,AiPreferences.validateModel("  $model  "))
    }
    @Test fun emptyOversizedWhitespaceAndControlIdsAreRejected(){
        for(model in listOf("","   ","x".repeat(161),"custom model","custom\tmodel","custom\nmodel","custom\u0000model","custom\u007fmodel","custom\u0085model","custom\u00a0model","custom\u2003model","custom\uFEFFmodel"))
            assertThrows("Invalid model ID accepted",IllegalArgumentException::class.java){AiPreferences.validateModel(model)}
    }
    @Test fun configurationMayBeClearedButTheRequestBoundaryStillRequiresAName(){
        assertEquals("",AiPreferences.validateModel("",allowEmpty=true))
        assertEquals("",AiPreferences.validateModel("  ",allowEmpty=true))
        assertEquals("provider/model",AiPreferences.validateModel("  provider/model  ",allowEmpty=true))
        assertThrows(IllegalArgumentException::class.java){AiPreferences.validateModel(AiPreferences.DEFAULT_MODEL)}
        assertThrows(IllegalArgumentException::class.java){AiPreferences.validateModel("internal space",allowEmpty=true)}
    }
}
