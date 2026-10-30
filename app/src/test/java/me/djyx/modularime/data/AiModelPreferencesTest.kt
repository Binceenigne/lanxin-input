package me.djyx.modularime.data

import org.junit.Assert.*
import org.junit.Test

class AiModelPreferencesTest {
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
