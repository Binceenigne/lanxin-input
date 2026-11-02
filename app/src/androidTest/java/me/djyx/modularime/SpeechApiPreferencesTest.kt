package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PreferenceBundle
import me.djyx.modularime.data.SpeechApiPreferences as Voice
import me.djyx.modularime.speech.CloudSpeechProbe
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeechApiPreferencesTest {
    @Test fun independentVoiceSurvivesChatChangesAndRequiresRecheckOnSourceSwitch(){
        val ctx=ResourceTestFixtures.isolatedContext("independent-speech");val prefs=AppPrefs(ctx)
        try{
            assertFalse(Voice.independent(prefs));assertEquals("",prefs.text(Voice.BASE));assertEquals("",prefs.text(Voice.MODEL))
            prefs.raw.edit().putString("apiBase","https://dashscope.aliyuncs.com/compatible-mode/v1").putString("cloudSpeechBinding","shared-binding")
                .putString(Voice.BASE,"https://voice.cn-beijing.maas.aliyuncs.com/compatible-mode/v1").putString(Voice.MODEL,CloudSpeechProbe.DEFAULT_MODEL).putString(Voice.BINDING,"voice-binding").apply()
            Voice.chooseIndependent(prefs,true);assertEquals("local",prefs.text("speechBackend"))
            prefs.put("speechBackend","bailian");assertTrue(Voice.configured(prefs))
            prefs.put("apiBase","https://other.invalid/v1");Voice.invalidateShared(prefs)
            assertEquals("bailian",prefs.text("speechBackend"));assertEquals("voice-binding",Voice.binding(prefs));assertEquals(Voice.KEY,Voice.key(prefs))
            assertFalse(Voice.affects(prefs,"apiBase"));assertTrue(Voice.affects(prefs,Voice.BINDING))
            Voice.chooseIndependent(prefs,false);assertEquals("local",prefs.text("speechBackend"));assertFalse(Voice.configured(prefs));assertEquals("apiKey",Voice.key(prefs))
            Voice.chooseIndependent(prefs,true);Voice.invalidateActive(prefs)
            assertEquals("",prefs.text(Voice.BINDING));assertFalse(Voice.configured(prefs))
        }finally{ctx.cleanup()}
    }
    @Test fun portableSettingsNeverContainVoiceSecretsOrVerifiedBindings(){
        val ctx=ResourceTestFixtures.isolatedContext("speech-backup");val prefs=AppPrefs(ctx)
        try{
            prefs.raw.edit().putBoolean(Voice.SWITCH,true).putString(Voice.BASE,"https://dashscope.aliyuncs.com/compatible-mode/v1")
                .putString(Voice.MODEL,CloudSpeechProbe.DEFAULT_MODEL).putString(Voice.BINDING,"not-portable")
                .putString(Voice.KEY,"not-a-real-key").putBoolean("backgroundToolbar",true).apply()
            val json=PreferenceBundle.snapshot(ctx,setOf("settings")).sections.getValue("settings")
            assertTrue(json.getBoolean(Voice.SWITCH));assertEquals(CloudSpeechProbe.DEFAULT_MODEL,json.getString(Voice.MODEL))
            assertFalse(json.has(Voice.KEY));assertFalse(json.has(Voice.BINDING));assertFalse(json.has("cloudSpeechBinding"))
            assertTrue(json.getBoolean("backgroundKeyboard"));assertTrue(json.getBoolean("backgroundToolbar"));assertFalse(json.getBoolean("backgroundBottomBar"))
        }finally{ctx.cleanup()}
    }
}
