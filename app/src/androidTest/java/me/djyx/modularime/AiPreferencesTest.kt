package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AiPreferences
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AiPreferencesTest {
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val name="ai-preferences-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){
            override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)
        }
        try{block(context)}finally{base.deleteSharedPreferences(name)}
    }
    private fun reject(action:()->Unit){assertTrue(runCatching(action).isFailure)}
    @Test fun completionModeDefaultsToChatWithoutPersistingAnUntestedChoice()=isolated {context->
        val raw=context.getSharedPreferences("preferences",0)
        assertEquals("chat",AppPrefs(context).completionMode());assertFalse(raw.contains("aiCompletionMode"))
        raw.edit().putString("apiBase","https://fixture.invalid/v1").putString("model","fixture-model")
            .putString("apiKey","synthetic-presence-metadata").putBoolean("aiCompatibility",false).putBoolean("aiPartialMode",true).commit()
        val prefs=AppPrefs(context);assertEquals("chat",prefs.completionMode());assertFalse(raw.contains("aiCompletionMode"))
        prefs.put("aiCompletionMode","fim");assertEquals("fim",AppPrefs(context).completionMode())
        reject {prefs.put("aiCompletionMode","automatic")};assertEquals("fim",prefs.completionMode())
    }
    @Test fun compatibilityRoundTripsButServiceEndpointsCannotBeImported()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("aiCompatibility",true);prefs.put("fimBaseUrl","https://fim.fixture.invalid/v1");prefs.put("aiPartialMode",true)
        val snapshot=PreferenceBundle.snapshot(context,setOf("settings"))
        val settings=snapshot.sections.getValue("settings")
        assertTrue(settings.getBoolean("aiCompatibility"));assertFalse(settings.has("fimBaseUrl"));assertFalse(settings.has("apiBase"))
        assertFalse(settings.has("aiPartialMode"))
        for(key in listOf("aiCompletionMode","speechBackend","cloudSpeechModel","cloudSpeechBinding"))assertFalse(settings.has(key))
        val encoded=ByteArrayOutputStream().also {PreferenceBundle.write(snapshot,it)}.toByteArray()
        prefs.put("aiCompatibility",false);prefs.put("aiConsent",true)
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded.inputStream()),setOf("settings"))
        assertTrue(prefs.flag("aiCompatibility"));assertFalse(prefs.flag("aiConsent"))
        assertFalse(prefs.flag("aiPartialMode"))
        assertEquals("https://fim.fixture.invalid/v1",prefs.text("fimBaseUrl"))
        for(value in listOf(JSONObject().put("fimBaseUrl","https://imported.invalid/v1"),JSONObject().put("aiCompatibility","true"),JSONObject().put("aiPartialMode",true),JSONObject().put("aiCompletionMode","partial"),JSONObject().put("speechBackend","bailian")))
            reject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to value)),setOf("settings"))}
        reject {prefs.put("fimBaseUrl","http://fim.fixture.invalid/v1")}
        assertEquals("https://fim.fixture.invalid/v1",prefs.text("fimBaseUrl"))
    }
    @Test fun wakeRulesPreservePanelAliasesAndIndependentActions(){
        val defaults=AiPreferences.wakeRules(AiPreferences.DEFAULT_WAKE_RULES)
        assertEquals(listOf("小蓝","小兰","写作","回复"),defaults.map {it.word})
        assertEquals(listOf("panel","panel","write","reply"),defaults.map {it.action})
        assertTrue(defaults.all {it.enabled})
        val rules=listOf(AiPreferences.WakeRule("助手","panel",false),AiPreferences.WakeRule("润色","proofread",true))
        assertEquals(rules,AiPreferences.wakeRules(AiPreferences.serializeWakeRules(rules)))
        assertTrue(AiPreferences.wakeRules("[]").isEmpty())
    }
    @Test fun malformedWakeRulesCannotConfigureAnAction(){
        val invalid=listOf("{}","[{\"word\":\"助手\",\"action\":\"execute\",\"enabled\":true}]",
            "[{\"word\":\"助手\",\"action\":\"panel\",\"enabled\":\"true\"}]",
            "[{\"word\":\"助手\",\"action\":\"panel\",\"enabled\":true,\"extra\":1}]")
        invalid.forEach {reject {AiPreferences.validateWakeRules(it)}}
        reject {AiPreferences.serializeWakeRules(List(17){AiPreferences.WakeRule("助手$it","panel",true)})}
        reject {AiPreferences.serializeWakeRules(listOf(AiPreferences.WakeRule("助手","panel",true),AiPreferences.WakeRule("助手","write",true)))}
        reject {AiPreferences.serializeWakeRules(listOf(AiPreferences.WakeRule("助\n手","panel",true)))}
        assertEquals("临床医学\n产品术语",AiPreferences.validateKeywords("临床医学\n产品术语"))
        reject {AiPreferences.validateKeywords("x".repeat(513))}
        reject {AiPreferences.validateKeywords("x\u0000y")}
    }
    @Test fun customizedLegacyWakeAliasMigratesOnceWithoutReplacingDefaults()=isolated {context->
        context.getSharedPreferences("preferences",0).edit().putString("aiWakeWord","我的助手").commit()
        val prefs=AppPrefs(context)
        assertEquals(5,prefs.aiWakeRules().size)
        assertEquals(AiPreferences.WakeRule("我的助手","panel",true),prefs.aiWakeRules().last())
        prefs.put("aiWakeRules","[]")
        assertTrue(AppPrefs(context).aiWakeRules().isEmpty())
    }
    @Test fun newSettingsRoundTripWithoutReviewTimesOrNetworkConsent()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        prefs.edit().putInt("aiSpellDelay",1400).putInt("aiInlineDelay",600).putInt("aiWriteVariants",2)
            .putString("aiKeywords","临床医学").putString("aiWakeRules","[]").putBoolean("aiKeywordReview",true)
            .putLong("aiKeywordReviewAt",12345L).putBoolean("aiConsent",true).commit()
        val source=PreferenceBundle.snapshot(context,setOf("settings"))
        val bytes=ByteArrayOutputStream().also {PreferenceBundle.write(source,it)}.toByteArray()
        val restored=PreferenceBundle.read(bytes.inputStream())
        val settings=restored.sections.getValue("settings")
        assertFalse(settings.has("aiKeywordReviewAt"));assertFalse(settings.has("aiConsent"))
        assertEquals("临床医学",settings.getString("aiKeywords"));assertEquals("[]",settings.getString("aiWakeRules"))
        PreferenceBundle.restore(context,restored,setOf("settings"))
        assertEquals(1400,prefs.getInt("aiSpellDelay",0));assertEquals(2,prefs.getInt("aiWriteVariants",0))
        assertFalse(prefs.getBoolean("aiConsent",true))
        for(value in listOf(JSONObject().put("aiSpellDelay",50),JSONObject().put("aiWriteVariants",4),JSONObject().put("aiKeywords","x".repeat(513))))
            reject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to value)),setOf("settings"))}
    }
    @Test fun customModelPreferenceIsNormalizedAndSurvivesSettingsBackupWithoutGrantingNetwork()=isolated {context->
        val prefs=AppPrefs(context)
        prefs.put("model","  Provider/custom-model.v2:free  ")
        assertEquals("Provider/custom-model.v2:free",prefs.text("model"))
        prefs.raw.edit().putBoolean("aiConsent",true).putString("aiApps","com.example.editor").commit()
        val snapshot=PreferenceBundle.snapshot(context,setOf("settings"))
        assertEquals("Provider/custom-model.v2:free",snapshot.sections.getValue("settings").getString("model"))
        val encoded=ByteArrayOutputStream().also {PreferenceBundle.write(snapshot,it)}.toByteArray()
        prefs.put("model",AiPreferences.DEFAULT_MODEL)
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded.inputStream()),setOf("settings"))
        assertEquals("Provider/custom-model.v2:free",prefs.text("model"))
        assertFalse(prefs.flag("aiConsent"));assertEquals("",prefs.text("aiApps"))
        for(value in listOf("invalid model","x".repeat(161)))reject {prefs.put("model",value)}
        assertEquals("Provider/custom-model.v2:free",prefs.text("model"))
        prefs.put("model","  ")
        assertEquals("",prefs.text("model"))
        assertEquals("",PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings").getString("model"))
    }
    @Test fun invalidImportedModelCannotPartiallyChangeOtherPreferences()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("model","provider/original");prefs.put("rowHeight",54)
        for(value in listOf<Any>("provider/model name","provider/model\u0085id","x".repeat(161),42)){
            val settings=JSONObject().put("rowHeight",70).put("model",value)
            reject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to settings)),setOf("settings"))}
            assertEquals("provider/original",prefs.text("model"));assertEquals(54,prefs.number("rowHeight",0))
        }
    }
}
