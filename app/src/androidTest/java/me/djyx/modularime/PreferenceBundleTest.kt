package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.PreferenceBundle
import me.djyx.modularime.data.PhraseStore
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.data.VocabularyReviewStore
import me.djyx.modularime.core.ToolbarConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PreferenceBundleTest {
    @Test fun stylusOptionsRoundTripAndOutOfRangeStrengthRejectsAllWrites()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val defaults=PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings")
        assertTrue(defaults.getBoolean("stylusQuickInk"));assertTrue(defaults.getBoolean("stylusHaptic"));assertEquals(45,defaults.getInt("stylusHapticStrength"))
        prefs.edit().putBoolean("stylusQuickInk",false).putBoolean("stylusHaptic",false).putInt("stylusHapticStrength",70).commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("settings")))
        prefs.edit().clear().commit();PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("settings"))
        assertFalse(prefs.getBoolean("stylusQuickInk",true));assertFalse(prefs.getBoolean("stylusHaptic",true));assertEquals(70,prefs.getInt("stylusHapticStrength",0))
        mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("stylusQuickInk",true).put("stylusHapticStrength",101))),setOf("settings"))}
        assertFalse(prefs.getBoolean("stylusQuickInk",true));assertEquals(70,prefs.getInt("stylusHapticStrength",0))
    }
    @Test fun undoPresentationOptionsRoundTripAndInvalidChangesAreAtomic()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val defaults=PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings")
        assertTrue(defaults.getBoolean("aiUndoBadge"));assertTrue(defaults.getBoolean("aiUndoFade"))
        assertEquals("caret",defaults.getString("aiUndoPosition"));assertEquals(1500,defaults.getInt("aiUndoDuration"))
        prefs.edit().putBoolean("aiUndoFade",false).putString("aiUndoPosition","right").putInt("aiUndoDuration",5000).commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("settings")))
        prefs.edit().clear().commit();PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("settings"))
        assertFalse(prefs.getBoolean("aiUndoFade",true));assertEquals("right",prefs.getString("aiUndoPosition",null));assertEquals(5000,prefs.getInt("aiUndoDuration",0))
        for(invalid in listOf(JSONObject().put("aiUndoDuration",10001),JSONObject().put("aiUndoPosition","invalid").put("aiUndoDuration",2000))){
            mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to invalid)),setOf("settings"))}
            assertEquals(5000,prefs.getInt("aiUndoDuration",0));assertEquals("right",prefs.getString("aiUndoPosition",null))
        }
        assertThrows(IllegalArgumentException::class.java){AppPrefs(context).put("aiUndoPosition","invalid")}
    }
    @Test fun passiveThinkingSettingsRoundTripIndependentlyAndRejectInvalidDepthAtomically()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val keys=me.djyx.modularime.data.AiPreferences.passiveThinkingDefaults.keys
        val defaults=PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings")
        assertTrue(defaults.getBoolean("aiUndoBadge"))
        keys.forEach {assertEquals("disabled",defaults.getString(it))}
        prefs.edit().putString("aiCompletionThinking","high").putString("aiSpellingThinking","medium").putString("aiAssociationThinking","low").putBoolean("aiUndoBadge",false).commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("settings")))
        prefs.edit().clear().commit();PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("settings"))
        assertEquals("high",prefs.getString("aiCompletionThinking",null));assertEquals("medium",prefs.getString("aiSpellingThinking",null));assertEquals("low",prefs.getString("aiAssociationThinking",null))
        assertFalse(prefs.getBoolean("aiUndoBadge",true))
        mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("aiCompletionThinking","disabled").put("aiSpellingThinking","invalid"))),setOf("settings"))}
        assertEquals("high",prefs.getString("aiCompletionThinking",null))
        assertThrows(IllegalArgumentException::class.java){me.djyx.modularime.data.AppPrefs(context).put("aiAssociationThinking","invalid")}
    }
    @Test fun assistantProfilesScenesAndExtendedKeySizesRoundTripAtomically()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val assistant=me.djyx.modularime.data.AssistantPreferences
        val scenes=assistant.encodeScenes(assistant.defaultScenes.reversed())
        val replies=assistant.encodeReplies(listOf(assistant.defaultReplies[0].copy(instruction="高情商、简洁有礼"),assistant.defaultReplies[1].copy(thinking="high")))
        prefs.edit().putString("aiReplyProfiles",replies).putString("aiPolishScenes",scenes)
            .putString("aiWriteOutput","preview").putString("aiWriteThinking","medium").putString("aiTranslateLanguage","lzh")
            .putString("aiPolishOutput","host").putInt("keyWidthPercent",200).putInt("keyHeightPercent",50).commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("settings")))
        prefs.edit().clear().commit();PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("settings"))
        assertEquals(replies,prefs.getString("aiReplyProfiles",null));assertEquals(scenes,prefs.getString("aiPolishScenes",null))
        assertEquals("preview",prefs.getString("aiWriteOutput",null));assertEquals("medium",prefs.getString("aiWriteThinking",null))
        assertEquals("lzh",prefs.getString("aiTranslateLanguage",null));assertEquals("host",prefs.getString("aiPolishOutput",null))
        assertEquals(200,prefs.getInt("keyWidthPercent",0));assertEquals(50,prefs.getInt("keyHeightPercent",0))
        mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("keyWidthPercent",100).put("aiPolishScenes","[]"))),setOf("settings"))}
        assertEquals(200,prefs.getInt("keyWidthPercent",0));assertEquals(scenes,prefs.getString("aiPolishScenes",null))
    }
    @Test fun touchpadModeDefaultsToFollowAndRoundTripsWithoutAcceptingUnknownModes()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        assertEquals("follow",PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings").getString("touchpadMode"))
        prefs.edit().putString("touchpadMode","joystick").commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("settings")))
        prefs.edit().putString("touchpadMode","follow").commit()
        PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("settings"))
        assertEquals("joystick",prefs.getString("touchpadMode",null))
        val invalid=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70).put("touchpadMode","unknown")))
        prefs.edit().putInt("rowHeight",54).commit();mustReject {PreferenceBundle.restore(context,invalid,setOf("settings"))}
        assertEquals("joystick",prefs.getString("touchpadMode",null));assertEquals(54,prefs.getInt("rowHeight",0))
    }
    @Test fun explicitPersonalVocabularyRoundTripsAndMalformedEntriesBlockAllWrites()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val entry=JSONObject().put("id","word_fixture").put("word","海边").put("code","hai bian").put("language","zh").put("frequency",12)
        val words=JSONArray().put(entry).toString();prefs.edit().putString("personalWords",words).commit()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("dictionaries")))
        prefs.edit().putString("personalWords","[]").commit()
        PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("dictionaries"))
        assertEquals(words,prefs.getString("personalWords",null))
        val invalid=JSONObject().put("englishCounts",JSONObject()).put("personalWords",JSONArray().put(JSONObject(entry.toString()).put("frequency",10000)).toString())
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),"dictionaries" to invalid))
        prefs.edit().putInt("rowHeight",54).commit();mustReject {PreferenceBundle.restore(context,contents,setOf("settings","dictionaries"))}
        assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(words,prefs.getString("personalWords",null))
    }
    @Test fun canonicalPersonalSourcesAndReviewHistoryRoundTripBeyondTheOldOneMiBGroupLimit()=isolated {context->
        val lexicon=PersonalLexicon(AppPrefs(context))
        val words=(0 until 5000).map {index->JSONObject().put("id","large_$index").put("word","完整词语$index").put("code","wanzheng ciyu $index").put("language","zh").put("frequency",index%9999+1)}
        lexicon.upsertBatch(words,source="ai")
        val review=VocabularyReviewStore(context);review.recordConfirmed("蓝心","learned",true,isNew=true)
        val snapshot=PreferenceBundle.snapshot(context,setOf("dictionaries"));val dictionary=snapshot.sections.getValue("dictionaries")
        assertTrue(dictionary.toString().toByteArray(Charsets.UTF_8).size>1024*1024)
        assertEquals(5000,JSONArray(dictionary.getString("personalWords")).length())
        assertEquals("ai",dictionary.getJSONObject("personalLexicon").getJSONObject("sources").getString("large_0"))
        val archive=encoded(snapshot);lexicon.clear();review.clear()
        PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("dictionaries"))
        assertEquals(5000,lexicon.items().size);assertEquals("ai",lexicon.source("large_0"))
        assertEquals(1L,review.snapshot().current.words.single().count)
        assertEquals("蓝心",review.snapshot().current.words.single().word)
        assertEquals(5000,JSONArray(context.getSharedPreferences("preferences",0).getString("personalWords","[]")).length())
    }
    @Test fun legacyPersonalOnlyArchivesReplaceCanonicalAndDefaultToManualWhileMissingFieldsPreserveIt()=isolated {context->
        val lexicon=PersonalLexicon(AppPrefs(context));lexicon.addWords(listOf("hello"),source="ai")
        val entry=JSONObject().put("id","legacy_word").put("word","旧词").put("code","jiu ci").put("language","zh").put("frequency",2)
        val legacy=JSONObject().put("englishCounts",JSONObject()).put("personalWords",JSONArray(listOf(entry)).toString())
        PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("dictionaries" to legacy)),setOf("dictionaries"))
        assertEquals("旧词",lexicon.items().single().word);assertEquals("manual",lexicon.source("legacy_word"))
        PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject()))),setOf("dictionaries"))
        assertEquals("旧词",lexicon.items().single().word)
    }
    @Test fun mismatchedOrOrphanedPersonalMetadataRejectsEvenWhenDictionariesAreNotSelected()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val lexicon=PersonalLexicon(AppPrefs(context));lexicon.addWords("hello")
        val original=lexicon.snapshot().toString()
        val data=PreferenceBundle.snapshot(context,setOf("dictionaries")).sections.getValue("dictionaries")
        val mismatched=JSONObject(data.toString()).put("personalWords","[]")
        val orphaned=JSONObject(data.toString());orphaned.getJSONObject("personalLexicon").put("sources",JSONObject().put("unknown","manual"))
        val secret=JSONObject(data.toString());secret.getJSONObject("vocabularyReview").put("apiKey","must-never-transfer")
        for(invalid in listOf(mismatched,orphaned,secret)){
            mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),"dictionaries" to invalid)),setOf("settings"))}
            assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(original,lexicon.snapshot().toString())
        }
    }
    @Test fun separateKeyGapsInheritLegacyPreferencesAndOldArchives()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("gapDp",5).commit()
        val settings=PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings")
        assertEquals(5,settings.getInt("keyGapHorizontalDp"));assertEquals(5,settings.getInt("keyGapVerticalDp"))
        prefs.edit().putInt("keyGapHorizontalDp",1).putInt("keyGapVerticalDp",7).commit()
        PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("gapDp",3))),setOf("settings"))
        assertEquals(3,prefs.getInt("keyGapHorizontalDp",-1));assertEquals(3,prefs.getInt("keyGapVerticalDp",-1))
    }
    @Test fun independentKeyGapsRoundTripAndBadAxisRejectsAllSelectedGroups()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        val settings=JSONObject().put("keyGapHorizontalDp",0).put("keyGapVerticalDp",7)
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded(PreferenceBundle.Contents(mapOf("settings" to settings))).inputStream()),setOf("settings"))
        assertEquals(0,prefs.getInt("keyGapHorizontalDp",-1));assertEquals(7,prefs.getInt("keyGapVerticalDp",-1))
        val store=PhraseStore(context);store.add("必须保留")
        for(invalid in listOf(settings.toString().let(::JSONObject).put("keyGapHorizontalDp",-1),settings.toString().let(::JSONObject).put("keyGapVerticalDp",9))){
            mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to invalid,"phrases" to JSONObject().put("items",JSONArray(listOf("不能写入"))))),setOf("settings","phrases"))}
            assertEquals(0,prefs.getInt("keyGapHorizontalDp",-1));assertEquals(7,prefs.getInt("keyGapVerticalDp",-1));assertEquals(listOf("必须保留"),store.all())
        }
    }
    @Test fun correctionHabitsAndPermanentWeightsRoundTripAndClearWithPersonalLearning()=isolated {context->
        var time=0L;val memory=me.djyx.modularime.data.CorrectionMemory(context,now={time})
        repeat(15){time=it*86_400_000L;memory.record(listOf("sbn","tne"),true)}
        val saved=memory.snapshot();assertTrue(saved.split('\n').all {it.split('\t')[6].toDouble()>0})
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("dictionaries")))
        val local=me.djyx.modularime.data.LocalStore(context)
        try {
            local.clearEnglish();assertEquals("",memory.snapshot())
            PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("dictionaries"))
            assertEquals(saved,memory.snapshot());assertEquals("",memory.nativeWeights(false))
            val before=memory.snapshot();assertFalse(memory.record(listOf("sbn"),false));assertEquals(before,memory.snapshot())
            // Restoring an old dictionary archive must clear habits absent from that archive.
            PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject()))),setOf("dictionaries"))
            assertEquals("",memory.snapshot())
        }finally{local.close()}
    }
    @Test fun forgedPermanentCorrectionEvidenceRejectsTheWholeArchiveBeforeWriting()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val dictionary=JSONObject().put("englishCounts",JSONObject()).put("correctionMemory","1\t1.0\t672\t0\t1\t14\t2.0\tsbn")
        val data=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",60),"dictionaries" to dictionary))
        mustReject {PreferenceBundle.restore(context,data,setOf("settings","dictionaries"))}
        assertEquals(54,prefs.getInt("rowHeight",0));assertFalse(context.getSharedPreferences("personal",0).contains("correctionMemory"))
    }
    @Test fun repeatedBottomActionsSurviveBackupRestore()=isolated {context->
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("bottomActions","clipboard,hide,clipboard")))
        val decoded=PreferenceBundle.read(encoded(contents).inputStream())
        PreferenceBundle.restore(context,decoded,setOf("settings"))
        assertEquals("clipboard,hide,clipboard",context.getSharedPreferences("preferences",0).getString("bottomActions",null))
    }
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val prefix="bundle-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val directory=File(base.cacheDir,prefix).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=directory
            override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}
            override fun getApplicationContext():Context=this
        }
        try{block(context)}finally{runCatching {VocabularyReviewStore(context).clear()};names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()}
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
        for(key in listOf("apiKey","apiBase","aiConsent","aiApps","excludedApps","private","learning"))assertFalse(key,settings.has(key))
        assertEquals("private-model",settings.getString("model"))
        assertTrue(settings.getBoolean("clipboardHistory")) // Policy only, never the clipboard contents.
        assertEquals(12,data.sections.getValue("dictionaries").getJSONObject("englishCounts").getInt("hello"))
        PreferenceBundle.restore(context,data,PreferenceBundle.groups)
        assertEquals(63,prefs.getInt("rowHeight",0));assertEquals(listOf("我的常用语"),PhraseStore(context).all());assertFalse(prefs.contains("phrases"))
        assertEquals("low",prefs.getString("aiThinking",""))
        assertFalse(prefs.getBoolean("aiConsent",true));assertEquals("",prefs.getString("aiApps","x"))
        assertEquals("com.example.private",prefs.getString("excludedApps",""));assertTrue(prefs.getBoolean("private",false))
        assertEquals("test-only-encrypted-placeholder",encrypted.getString("apiKey",""))
    }
    @Test fun selectedRestoreDoesNotChangeUncheckedGroups()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",70).putBoolean("aiConsent",true).putString("phrases","before").commit()
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",42),"phrases" to JSONObject().put("phrases","after")))
        assertEquals(setOf("phrases"),PreferenceBundle.restore(context,contents,setOf("phrases")))
        assertEquals(70,prefs.getInt("rowHeight",0));assertTrue(prefs.getBoolean("aiConsent",false));assertEquals(listOf("after"),PhraseStore(context).all())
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
        val expanded=ByteArrayOutputStream().also {out->ZipOutputStream(out).use {zip->
            zip.putNextEntry(ZipEntry("phrases.json"));val chunk=ByteArray(8192){65}
            repeat(PreferenceBundle.MAX_ENTRY_BYTES/chunk.size){zip.write(chunk)};zip.write(65);zip.closeEntry()
        }}.toByteArray()
        mustReject {PreferenceBundle.read(expanded.inputStream())}
        val compressed=object:InputStream(){
            var remaining=PreferenceBundle.MAX_ARCHIVE_BYTES.toLong()+1
            override fun read():Int=if(remaining-- > 0)0 else -1
            override fun read(bytes:ByteArray,offset:Int,length:Int):Int {if(remaining<=0)return -1;val count=minOf(remaining,length.toLong()).toInt();java.util.Arrays.fill(bytes,offset,offset+count,0.toByte());remaining-=count;return count}
        }
        mustReject {PreferenceBundle.read(compressed)}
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
    @Test fun multilineAndTenThousandCodePointPhrasesRoundTripWithoutSplitting()=isolated {context->
        val values=listOf("  第一行\n第二行\n🙂  ","😀".repeat(10000))
        PhraseStore(context).replaceAll(values)
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("phrases")))
        assertEquals(3,JSONObject(entries(archive).getValue("manifest.json").toString(Charsets.UTF_8)).getInt("version"))
        PhraseStore(context).replaceAll(listOf("temporary"))
        PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("phrases"))
        assertEquals(values,PhraseStore(context).all())
    }
    @Test fun versionOneNewlinePhraseBackupsStillRestore()=isolated {context->
        val archive=entries(encoded(PreferenceBundle.Contents(mapOf("phrases" to JSONObject().put("phrases","旧第一条\n旧第二条")))))
        archive["manifest.json"]=JSONObject(archive.getValue("manifest.json").toString(Charsets.UTF_8)).put("version",1).toString().toByteArray()
        PreferenceBundle.restore(context,PreferenceBundle.read(zipped(archive).inputStream()),setOf("phrases"))
        assertEquals(listOf("旧第一条","旧第二条"),PhraseStore(context).all())
    }
    @Test fun versionTwoPhraseArraysRestoreWithoutInventingRankingMetadata()=isolated {context->
        val values=listOf("第一行\n第二行","😀".repeat(10000))
        val archive=entries(encoded(PreferenceBundle.Contents(mapOf("phrases" to JSONObject().put("items",JSONArray(values))))))
        archive["manifest.json"]=JSONObject(archive.getValue("manifest.json").toString(Charsets.UTF_8)).put("version",2).toString().toByteArray()
        val store=PhraseStore(context);store.replaceAll(values);store.togglePin(values.last());store.recordUse(values.last(),true)
        PreferenceBundle.restore(context,PreferenceBundle.read(zipped(archive).inputStream()),setOf("phrases"))
        assertEquals(values,store.all());assertEquals(values,store.ranked());assertFalse(store.isPinned(values.last()))
    }
    @Test fun phrasePinAndAggregateUsageSurviveVersionThreeBackup()=isolated {context->
        var time=0L;val store=PhraseStore(context,now={time});val values=listOf("普通多行\n仍为一条","常用","手动置顶")
        store.replaceAll(values);repeat(3){store.recordUse("常用",true)};store.togglePin("手动置顶")
        val before=PreferenceBundle.snapshot(context,setOf("phrases"));val archive=encoded(before)
        store.replaceAll(listOf("临时"));PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("phrases"))
        assertEquals(values,store.all());assertEquals(listOf("手动置顶","常用",values.first()),store.ranked())
        assertEquals(before.sections.getValue("phrases").toString(),PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases").toString())
        time+=48*60*60*1000L;assertTrue(PhraseStore(context,now={time}).isPinned("手动置顶"))
    }
    @Test fun malformedPhraseMetadataRejectsAllGroupsBeforeWriting()=isolated {context->
        val store=PhraseStore(context);store.replaceAll(listOf("保留\n原文"));store.togglePin("保留\n原文")
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val before=PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases").toString()
        fun phrase()=JSONObject().put("items",JSONArray(listOf("新内容"))).put("pinned",JSONArray()).put("usage","")
        for(invalid in listOf(phrase().put("pinned",JSONArray(listOf("unknown"))),phrase().put("usage","1\tNaN\t0\tunknown"),phrase().put("usage","1\t1.0\t0\tunknown"),phrase().put("pinned",JSONArray(listOf("same","same"))))){
            val contents=PreferenceBundle.Contents(mapOf("phrases" to invalid,"settings" to JSONObject().put("rowHeight",70)))
            mustReject {PreferenceBundle.restore(context,contents,setOf("phrases","settings"))}
            assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(before,PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases").toString())
        }
    }
    @Test fun oversizedIndividualPhraseRejectsTheWholeRestoreBeforeWriting()=isolated {context->
        val store=PhraseStore(context);store.replaceAll(listOf("保留原文\n完整保留"))
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),"phrases" to JSONObject().put("items",JSONArray(listOf("好".repeat(10001))))))
        mustReject {PreferenceBundle.restore(context,contents,setOf("settings","phrases"))}
        assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(listOf("保留原文\n完整保留"),store.all())
    }
    @Test fun localWriteFailureRestoresPhraseFileSettingsAndEnglishCounts()=isolated {context->
        val store=PhraseStore(context);val original=listOf("原始第一行\n原始第二行","😀".repeat(10000));store.replaceAll(original)
        store.togglePin(original.first());store.recordUse(original.last(),true)
        val originalPhrases=PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases").toString()
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).putBoolean("aiConsent",true).putString("aiApps","com.example.allowed").commit()
        val revision=prefs.getInt("phrasesRevision",0)
        val personal=context.getSharedPreferences("personal",0);personal.edit().putInt("en.before",3).commit()
        val lexicon=PersonalLexicon(AppPrefs(context));lexicon.addWords(listOf("hello"),source="ai")
        val originalLexicon=lexicon.snapshot().toString()
        val review=VocabularyReviewStore(context);review.recordConfirmed("原词","learned",true,isNew=true)
        val originalReview=review.exportBackup().toString()
        val replacementReview=JSONObject(originalReview).also {document->
            val current=document.getJSONObject("current");val previous=current.getJSONArray("words").getJSONObject(0)
            current.put("words",JSONArray(listOf(JSONObject(previous.toString()).put("word","新词"))))
        }
        val replacementEntry=JSONObject().put("id","replacement").put("word","新词").put("code","xin ci").put("language","zh").put("frequency",1)
        val replacementLexicon=JSONObject().put("version",2).put("entries",JSONArray(listOf(replacementEntry))).put("sources",JSONObject().put("replacement","learned"))
        var failNext=true
        val failing=object:ContextWrapper(context){
            override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
                val target=context.getSharedPreferences(name,mode)
                if(name!="preferences")return target
                return object:SharedPreferences by target {
                    override fun edit():SharedPreferences.Editor {
                        val edit=target.edit();var changesHeight=false
                        return object:SharedPreferences.Editor by edit {
                            override fun putInt(key:String?,value:Int):SharedPreferences.Editor {if(key=="rowHeight"&&value==70)changesHeight=true;edit.putInt(key,value);return this}
                            override fun commit():Boolean {val saved=edit.commit();return if(changesHeight&&failNext){failNext=false;false}else saved}
                        }
                    }
                }
            }
        }
        val contents=PreferenceBundle.Contents(mapOf(
            "settings" to JSONObject().put("rowHeight",70),
            "phrases" to JSONObject().put("items",JSONArray(listOf("新内容\n应回滚"))),
            "dictionaries" to JSONObject().put("englishCounts",JSONObject().put("after",5)).put("personalLexicon",replacementLexicon)
                .put("personalWords",JSONArray(listOf(replacementEntry)).toString()).put("vocabularyReview",replacementReview)))
        mustReject {PreferenceBundle.restore(failing,contents,setOf("settings","phrases","dictionaries"))}
        assertEquals(original,store.all());assertEquals(revision,prefs.getInt("phrasesRevision",0))
        assertEquals(originalPhrases,PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases").toString())
        assertEquals(54,prefs.getInt("rowHeight",0));assertTrue(prefs.getBoolean("aiConsent",false));assertEquals("com.example.allowed",prefs.getString("aiApps",null))
        assertEquals(3,personal.getInt("en.before",0));assertFalse(personal.contains("en.after"))
        assertEquals(originalLexicon,lexicon.snapshot().toString());assertEquals("ai",lexicon.sourceOf(lexicon.items().single().id))
        assertEquals(originalReview,review.exportBackup().toString())
    }
    @Test fun ghostPreviewModeDefaultsToComposingAndRoundTripsOnlyKnownModes()=isolated {context->
        assertEquals("composing",PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings").getString("aiPreviewMode"))
        val prefs=context.getSharedPreferences("preferences",0)
        for(mode in listOf("composing","visual")){
            val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("aiPreviewMode",mode)))
            PreferenceBundle.restore(context,PreferenceBundle.read(encoded(contents).inputStream()),setOf("settings"))
            assertEquals(mode,prefs.getString("aiPreviewMode",null))
        }
        mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("aiPreviewMode","unsafe"))),setOf("settings"))}
        assertEquals("visual",prefs.getString("aiPreviewMode",null))
    }
    @Test fun toolbarBackupsNormalizeLegacyAndPreserveEmptyOrFiveMiddleButtons()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0)
        for((value,expected) in listOf(
            "menu,clipboard,emoji,edit,voice,ai_mode" to ToolbarConfig.defaultItems.joinToString(","),
            "ai_mode,menu,voice" to "menu,ai_mode,voice,hide",
            "menu,hide" to "menu,hide",
            "menu,clipboard,emoji,edit,voice,ai_mode,hide" to "menu,clipboard,emoji,edit,voice,ai_mode,hide")){
            val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("toolbar",value)))
            PreferenceBundle.restore(context,PreferenceBundle.read(encoded(contents).inputStream()),setOf("settings"))
            assertEquals(expected,prefs.getString("toolbar",null))
        }
        val before=prefs.getString("toolbar",null)
        for(value in listOf("menu,menu","menu,unknown,hide","menu,clipboard,emoji,edit,voice,ai,ai_mode,hide")){
            mustReject {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("toolbar",value))),setOf("settings"))}
            assertEquals(before,prefs.getString("toolbar",null))
        }
    }
}
