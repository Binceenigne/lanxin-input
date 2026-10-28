package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PreferenceBundleTest {
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val prefix="bundle-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){
            override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}
        }
        try{block(context)}finally{names.forEach {base.deleteSharedPreferences(it)}}
    }
    private fun zipped(entries:Map<String,ByteArray>)=ByteArrayOutputStream().also {out->ZipOutputStream(out).use {zip->entries.forEach {(name,bytes)->zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry()}}}.toByteArray()
    private fun entries(bytes:ByteArray):MutableMap<String,ByteArray> {
        val result=linkedMapOf<String,ByteArray>();ZipInputStream(bytes.inputStream()).use {zip->while(true){val e=zip.nextEntry?:break;result[e.name]=zip.readBytes();zip.closeEntry()}};return result
    }
    private fun encoded(contents:PreferenceBundle.Contents)=ByteArrayOutputStream().also {PreferenceBundle.write(contents,it)}.toByteArray()
    private fun mustReject(action:()->Unit){
        try{action();fail("Invalid bundle was accepted")}
        catch(expected:RuntimeException){/* Bundle validation rejected it. */}
        catch(expected:java.util.zip.ZipException){/* Android 15 may reject unsafe paths before our allowlist runs. */}
    }
    @Test fun safeGroupsRoundTripWithoutSecretsOrNetworkAuthorization()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        prefs.edit().putBoolean("aiConsent",true).putString("aiApps","com.example.allowed").putString("excludedApps","com.example.private").putBoolean("private",true)
            .putString("apiBase","https://private.example/v1").putString("model","private-model").putString("phrases","我的常用语").putInt("rowHeight",63).commit()
        val encrypted=context.getSharedPreferences("encrypted",0);encrypted.edit().putString("apiKey","test-only-encrypted-placeholder").commit()
        context.getSharedPreferences("personal",0).edit().putInt("en.hello",12).commit()
        val data=PreferenceBundle.read(encoded(PreferenceBundle.snapshot(context,PreferenceBundle.groups)).inputStream())
        val settings=data.sections.getValue("settings")
        assertEquals("low",settings.getString("aiThinking"))
        for(key in listOf("apiKey","apiBase","model","aiConsent","aiApps","excludedApps","private","learning","clipboardHistory"))assertFalse(key,settings.has(key))
        assertEquals(12,data.sections.getValue("dictionaries").getJSONObject("englishCounts").getInt("hello"))
        PreferenceBundle.restore(context,data,PreferenceBundle.groups)
        assertEquals(63,prefs.getInt("rowHeight",0));assertEquals("我的常用语",prefs.getString("phrases",""))
        assertEquals("low",prefs.getString("aiThinking",""))
        assertFalse(prefs.getBoolean("aiConsent",true));assertEquals("",prefs.getString("aiApps","x"))
        assertEquals("com.example.private",prefs.getString("excludedApps",""));assertTrue(prefs.getBoolean("private",false))
        assertEquals("test-only-encrypted-placeholder",encrypted.getString("apiKey",""))
    }
    @Test fun selectedRestoreDoesNotChangeUncheckedGroups()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",70).putBoolean("aiConsent",true).putString("phrases","before").commit()
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",42),"phrases" to JSONObject().put("phrases","after")))
        assertEquals(setOf("phrases"),PreferenceBundle.restore(context,contents,setOf("phrases")))
        assertEquals(70,prefs.getInt("rowHeight",0));assertTrue(prefs.getBoolean("aiConsent",false));assertEquals("after",prefs.getString("phrases",""))
    }
    @Test fun rejectsChangedPayloadChecksum(){
        val archive=entries(encoded(PreferenceBundle.Contents(mapOf("phrases" to JSONObject().put("phrases","before")))))
        archive["phrases.json"]="{\"phrases\":\"tampered\"}".toByteArray()
        mustReject {PreferenceBundle.read(zipped(archive).inputStream())}
    }
    @Test fun rimeTextUsesTheSameValidatedPortableDictionarySection(){
        val text="# Rime user dictionary export\n你好\tni hao\t4\n"
        val dictionary=JSONObject().put("englishCounts",JSONObject().put("hello",3)).put("rimeUserDictionary",text)
        val roundtrip=PreferenceBundle.read(encoded(PreferenceBundle.Contents(mapOf("dictionaries" to dictionary))).inputStream())
        assertEquals(text,roundtrip.sections.getValue("dictionaries").getString("rimeUserDictionary"))
    }
    @Test fun rejectsTraversalAndUnexpectedEntryNames(){
        for(name in listOf("../preferences.xml","/settings.json","folder/settings.json","encrypted.json","C:\\settings.json")){
            mustReject {PreferenceBundle.read(zipped(mapOf(name to byteArrayOf(1))).inputStream())}
        }
    }
    @Test fun rejectsExcessiveExpandedOrCompressedData(){
        mustReject {PreferenceBundle.read(zipped(mapOf("phrases.json" to ByteArray(1024*1024+1){65})).inputStream())}
        mustReject {PreferenceBundle.read(ByteArray(PreferenceBundle.MAX_ARCHIVE_BYTES+1).inputStream())}
    }
    @Test fun invalidOrSecretSettingsAreRejectedBeforeAnyRestore()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putString("phrases","unchanged").commit()
        for(settings in listOf(JSONObject().put("apiKey","fixture"),JSONObject().put("aiConsent",true),JSONObject().put("rowHeight",1000),JSONObject().put("aiThinking","extreme"))){
            val data=PreferenceBundle.Contents(mapOf("phrases" to JSONObject().put("phrases","wrong"),"settings" to settings))
            mustReject {PreferenceBundle.restore(context,data,setOf("phrases"))};assertEquals("unchanged",prefs.getString("phrases",""))
        }
    }
    @Test fun malformedRimeInAnySectionPreventsAllPreferenceWrites()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putString("phrases","unchanged").commit()
        val dictionary=JSONObject().put("englishCounts",JSONObject()).put("rimeUserDictionary","你好\tni hao\tnot-a-count\n")
        val data=PreferenceBundle.Contents(mapOf("phrases" to JSONObject().put("phrases","wrong"),"dictionaries" to dictionary))
        mustReject {PreferenceBundle.restore(context,data,setOf("phrases"))};assertEquals("unchanged",prefs.getString("phrases",""))
    }
}
