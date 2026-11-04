package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.AiWordHistory
import me.djyx.modularime.core.PinyinReadingValidator
import me.djyx.modularime.data.AiWordMemory
import me.djyx.modularime.data.LocalStore
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AiWordMemoryTest {
    private fun isolatedSpelling(block:(Context)->Unit){
        val context=ResourceTestFixtures.isolatedContext("spelling-choice")
        try {block(context)} finally {ResourceTestFixtures.cleanup(context)}
    }
    @Test fun scopedChoicesPersistWithoutChangingOrdinaryWordsOrAiAdoptionCounters()=isolatedSpelling {context->
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层")
        val ordinary=memory.snapshot().getString("words")
        val counter=memory.counter(AiWordHistory.Kind.SPELL)
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        assertTrue(memory.learnSpellingChoice("ni'ha","你哈",true,true))
        val snapshot=memory.snapshot()
        assertEquals(2,snapshot.getInt("version"));assertTrue(snapshot.getString("spellingChoices").isNotEmpty())
        assertFalse(snapshot.getString("spellingChoices").contains("niha"))
        assertFalse(snapshot.getString("spellingChoices").contains("ni'ha"))
        assertEquals(ordinary,snapshot.getString("words"));assertEquals(counter,memory.counter(AiWordHistory.Kind.SPELL))
        assertFalse(memory.contains("你好"));assertFalse(memory.contains("你哈"))
        val reloaded=AiWordMemory(context,now={0})
        assertEquals(memory.spellingChoiceWeights("niha",true),reloaded.spellingChoiceWeights("niha",true))
        assertEquals(setOf("你好"),reloaded.spellingChoiceWeights("niha",true).keys)
        assertEquals(setOf("你哈"),reloaded.spellingChoiceWeights("ni'ha",true).keys)
        assertTrue(reloaded.spellingChoiceWeights("nihao",true).isEmpty())
        AiWordMemory.validateSnapshot(snapshot)
    }
    @Test fun versionOneSnapshotsUpgradeOnlyAfterAConfirmedScopedChoice()=isolatedSpelling {context->
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层")
        val legacy=memory.snapshot().toString();assertEquals(1,JSONObject(legacy).getInt("version"))
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        assertEquals(2,memory.snapshot().getInt("version"))
        context.getSharedPreferences("personal",0).edit().putString(AiWordMemory.PREF_KEY,legacy).commit()
        assertTrue(memory.spellingChoiceWeights("niha",true).isEmpty())
        assertEquals(legacy,memory.snapshot().toString())
        assertEquals(listOf("金渐层"),memory.pinyin("jjc",readings,true))
        assertEquals(AiWordHistory.Counter(1,1),memory.counter(AiWordHistory.Kind.SPELL))
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        assertEquals(2,memory.snapshot().getInt("version"))
        assertEquals(JSONObject(legacy).getString("words"),memory.snapshot().getString("words"))
    }
    @Test fun scopedCacheObservesDecayOtherInstancesAndTheExistingClearLearningBoundary()=isolatedSpelling {context->
        var time=0L;val memory=AiWordMemory(context,now={time})
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        val warm=memory.spellingChoiceWeights("niha",true);val saved=memory.snapshot().toString()
        repeat(100){assertEquals(warm,memory.spellingChoiceWeights("niha",true))}
        assertEquals(saved,memory.snapshot().toString())
        time=6*60*60*1000L;val cold=memory.spellingChoiceWeights("niha",true).getValue("你好")
        assertTrue(cold<warm.getValue("你好"))
        assertTrue(AiWordMemory(context,now={time}).learnSpellingChoice("niha","你哈",true,true))
        assertEquals(setOf("你好","你哈"),memory.spellingChoiceWeights("niha",true).keys)
        val local=LocalStore(context);try {local.clearEnglish()} finally {local.close()}
        context.getSharedPreferences("preferences",0).edit().putInt("resetLearning",1).commit()
        assertTrue(memory.spellingChoiceWeights("niha",true).isEmpty())
        assertFalse(context.getSharedPreferences("personal",0).contains(AiWordMemory.PREF_KEY))
        assertTrue(memory.learnSpellingChoice("niha","你哈",true,true))
        assertEquals(setOf("你哈"),memory.spellingChoiceWeights("niha",true).keys)
    }
    @Test fun scopedPreferencesRoundTripWithDictionariesAndOldArchivesClearAbsentChoices()=isolatedSpelling {context->
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层")
        val legacy=memory.snapshot()
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        assertTrue(memory.learnSpellingChoice("ni'ha","你哈",true,true))
        val before=memory.snapshot().toString()
        val archive=encoded(PreferenceBundle.snapshot(context,setOf("dictionaries")))
        val local=LocalStore(context);try {local.clearEnglish()} finally {local.close()}
        assertTrue(memory.spellingChoiceWeights("niha",true).isEmpty())
        PreferenceBundle.restore(context,PreferenceBundle.read(archive.inputStream()),setOf("dictionaries"))
        assertEquals(before,memory.snapshot().toString())
        assertEquals(setOf("你好"),memory.spellingChoiceWeights("niha",true).keys)
        assertEquals(setOf("你哈"),memory.spellingChoiceWeights("ni'ha",true).keys)

        val old=PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject()).put("aiWordMemory",legacy)))
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded(old).inputStream()),setOf("dictionaries"))
        assertTrue(memory.spellingChoiceWeights("niha",true).isEmpty())
        assertTrue(memory.spellingChoiceWeights("ni'ha",true).isEmpty())
        assertEquals(listOf("金渐层"),memory.pinyin("jjc",readings,true))
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        val oldest=PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject())))
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded(oldest).inputStream()),setOf("dictionaries"))
        assertTrue(memory.spellingChoiceWeights("niha",true).isEmpty())
        assertFalse(context.getSharedPreferences("personal",0).contains(AiWordMemory.PREF_KEY))
    }
    @Test fun scopedPreferencePrivacyAndHostFailureDoNotWriteOrReadPersonalResults()=isolatedSpelling {context->
        val memory=AiWordMemory(context,now={0})
        assertFalse(memory.learnSpellingChoice("niha","你好",false,true))
        assertFalse(memory.learnSpellingChoice("niha","你好",true,false))
        assertFalse(memory.learnSpellingChoice("ni''ha","你好",true,true))
        assertFalse(memory.learnSpellingChoice("niha","验证码123456",true,true))
        assertFalse(context.getSharedPreferences("personal",0).contains(AiWordMemory.PREF_KEY))
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        val before=memory.snapshot().toString()
        val settings=context.getSharedPreferences("preferences",0)
        settings.edit().putBoolean("private",true).putBoolean("learning",false).commit()
        assertTrue(memory.spellingChoiceWeights("niha",false).isEmpty())
        assertFalse(memory.learnSpellingChoice("niha","你哈",true,false))
        assertEquals(before,memory.snapshot().toString())
    }
    @Test fun malformedScopedBackupsRejectAllSelectedGroupsBeforeWriting()=isolatedSpelling {context->
        val settings=context.getSharedPreferences("preferences",0);settings.edit().putInt("rowHeight",54).commit()
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层")
        assertTrue(memory.learnSpellingChoice("niha","你好",true,true))
        val before=memory.snapshot().toString()
        for(invalid in listOf(
            JSONObject(before).put("spellingChoices","1\t1.0\t0\tniha:你好"),
            JSONObject(before).put("spellingChoices",17),
            JSONObject(before).put("spellingChoices","x".repeat(196609)),
            JSONObject(before).put("version",1),
            JSONObject(before).apply {remove("spellingChoices")},
            JSONObject(before).put("editorContext","不允许保存")
        )){
            val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),
                "dictionaries" to JSONObject().put("englishCounts",JSONObject()).put("aiWordMemory",invalid)))
            assertThrows(IllegalArgumentException::class.java){PreferenceBundle.restore(context,contents,setOf("settings","dictionaries"))}
            assertEquals(54,settings.getInt("rowHeight",0));assertEquals(before,memory.snapshot().toString())
        }
    }
    @Test fun cachedQueryViewRefreshesAfterLearningExternalRestoreAndReset()=isolated {context->
        val memory=AiWordMemory(context,now={0});memory.learn("hello there",true,true)
        assertEquals(listOf("hello there"),memory.english("hel",true))
        memory.learn("hello world",true,true);assertEquals(listOf("hello there","hello world"),memory.english("hel",true))
        val other=AiWordMemory(context,now={0});other.learn("hello again",true,true)
        assertEquals(listOf("hello there","hello world","hello again"),memory.english("hel",true))
        assertTrue(memory.english("hel",false).isEmpty());assertTrue(memory.associations("hello",false).isEmpty())
        LocalStore(context).clearEnglish();assertTrue(memory.english("hel",true).isEmpty())
    }
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext;val prefix="ai-word-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        try{block(context)}finally{names.forEach {base.deleteSharedPreferences(it)}}
    }
    private val readings=PinyinReadingValidator(mapOf("金" to listOf("jin1"),"渐" to listOf("jian4"),"层" to listOf("ceng2")))
    private fun adopt(memory:AiWordMemory,text:String,kind:AiWordHistory.Kind=AiWordHistory.Kind.SPELL){
        val exposure=memory.exposure(kind);assertTrue(memory.shown(exposure,true));assertTrue(memory.accept(exposure,text,true,true))
    }
    private fun encoded(contents:PreferenceBundle.Contents)=ByteArrayOutputStream().also {PreferenceBundle.write(contents,it)}.toByteArray()
    @Test fun exposureCountersPersistWithoutSavingUnacceptedTextOrContext()=isolated {context->
        val memory=AiWordMemory(context,now={0});val exposure=memory.exposure(AiWordHistory.Kind.SPELL)
        repeat(10){memory.shown(exposure,true)}
        assertFalse(memory.accept(exposure,"未采用的私有内容",false,true))
        assertEquals(AiWordHistory.Counter(1,0),AiWordMemory(context).counter(AiWordHistory.Kind.SPELL))
        val serialized=context.getSharedPreferences("personal",0).getString(AiWordMemory.PREF_KEY,"")!!
        assertFalse(serialized.contains("未采用"));assertEquals("",memory.snapshot().getString("words"))
        assertTrue(memory.accept(exposure,"金渐层",true,true));assertFalse(memory.accept(exposure,"金渐层",true,true))
        assertEquals(listOf("金渐层"),AiWordMemory(context).pinyin("jjc",readings,true))
    }
    @Test fun privacyOrLearningOffDoesNotPersistOrContributePersonalResults()=isolated {context->
        val memory=AiWordMemory(context);val exposure=memory.exposure(AiWordHistory.Kind.INLINE)
        assertFalse(memory.shown(exposure,false));assertFalse(memory.accept(exposure,"hello there",true,false))
        assertFalse(context.getSharedPreferences("personal",0).contains(AiWordMemory.PREF_KEY))
        adopt(memory,"hello there");adopt(memory,"金渐层")
        val before=memory.snapshot().toString();assertTrue(memory.pinyin("jjc",readings,false).isEmpty());assertTrue(memory.english("hel",false).isEmpty());assertTrue(memory.associations("金",false).isEmpty())
        assertFalse(memory.reuse("金渐层",false));assertFalse(memory.reuseAssociation("金","渐层",false));assertEquals(before,memory.snapshot().toString())
    }
    @Test fun existingClearLearningErasesWordsCountersAndInvalidatesPendingExposure()=isolated {context->
        val memory=AiWordMemory(context);adopt(memory,"金渐层");val pending=memory.exposure(AiWordHistory.Kind.INLINE);memory.shown(pending,true)
        LocalStore(context).learnEnglish("hello");LocalStore(context).clearEnglish()
        assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL));assertTrue(memory.pinyin("jjc",readings,true).isEmpty())
        assertFalse(memory.accept(pending,"hello there",true,true));assertTrue(LocalStore(context).englishCounts().isEmpty())
        assertFalse(context.getSharedPreferences("personal",0).contains(AiWordMemory.PREF_KEY))
    }
    @Test fun dictionaryBackupRestoresAdoptedWordsAndAggregateCounts()=isolated {context->
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层");adopt(memory,"hello there",AiWordHistory.Kind.INLINE)
        val before=memory.snapshot().toString();val bytes=encoded(PreferenceBundle.snapshot(context,setOf("dictionaries")))
        LocalStore(context).clearEnglish();PreferenceBundle.restore(context,PreferenceBundle.read(bytes.inputStream()),setOf("dictionaries"))
        assertEquals(before,memory.snapshot().toString());assertEquals(listOf("金渐层"),memory.pinyin("jinjianceng",readings,true));assertEquals(listOf("hello there"),memory.english("hel",true))
    }
    @Test fun confirmedEmojiAndOrdinaryAssociationsSurviveDictionaryBackupWithoutAiCounterInflation()=isolated {context->
        val memory=AiWordMemory(context,now={0})
        assertFalse(memory.learn("😁",false,true));assertTrue(memory.learn("😁",true,true))
        assertTrue(memory.learnAssociation("今天","散步",true,true))
        val before=memory.snapshot().toString();assertFalse(before.contains("今天"))
        val bytes=encoded(PreferenceBundle.snapshot(context,setOf("dictionaries")))
        LocalStore(context).clearEnglish();PreferenceBundle.restore(context,PreferenceBundle.read(bytes.inputStream()),setOf("dictionaries"))
        assertEquals(before,memory.snapshot().toString());assertTrue(memory.weights(true).getValue("😁")>0)
        assertTrue(memory.contains("散步"));assertTrue(memory.weights(false).isEmpty())
        assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL));assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.INLINE))
    }
    @Test fun olderDictionaryBackupsRemainValidAndDoNotInventAdoptionHistory()=isolated {context->
        val memory=AiWordMemory(context);adopt(memory,"金渐层")
        val old=PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject().put("hello",4))))
        PreferenceBundle.restore(context,PreferenceBundle.read(encoded(old).inputStream()),setOf("dictionaries"))
        assertEquals(4,LocalStore(context).englishCounts()["hello"]);assertEquals(AiWordHistory.Counter(),memory.counter(AiWordHistory.Kind.SPELL));assertTrue(memory.pinyin("jjc",readings,true).isEmpty())
    }
    @Test fun invalidMemoryRejectsEverySelectedGroupBeforeAnyWrite()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层");val before=memory.snapshot().toString()
        for(invalid in listOf(
            JSONObject(before).put("spell",JSONObject().put("shown",0).put("accepted",1)),
            JSONObject(before).put("words","1\tNaN\t0\t金渐层"),
            JSONObject(before).put("words","1\t1.0\t0\t验证码123456"),
            JSONObject(before).put("editorContext","不允许保存"))) {
            val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),"dictionaries" to JSONObject().put("englishCounts",JSONObject()).put("aiWordMemory",invalid)))
            try{PreferenceBundle.restore(context,contents,setOf("settings","dictionaries"));fail("Invalid memory restored")}catch(expected:IllegalArgumentException){}
            assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(before,memory.snapshot().toString())
        }
    }
    @Test fun failedSettingsRestoreRollsBackAiMemoryWithTheOtherDictionaryCounts()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("rowHeight",54).commit()
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层");assertTrue(memory.learnSpellingChoice("niha","你好",true,true));val before=memory.snapshot().toString()
        val personal=context.getSharedPreferences("personal",0);personal.edit().putInt("en.before",4).commit()
        var failNext=true
        val failing=object:ContextWrapper(context){
            override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
                val target=context.getSharedPreferences(name,mode);if(name!="preferences")return target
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
        val replacement=JSONObject(before).put("words","1\t1.0\t0\thello there")
        val contents=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("rowHeight",70),
            "dictionaries" to JSONObject().put("englishCounts",JSONObject().put("after",5)).put("aiWordMemory",replacement)))
        try{PreferenceBundle.restore(failing,contents,setOf("settings","dictionaries"));fail("Failed local write restored")}catch(expected:IllegalStateException){}
        assertEquals(before,memory.snapshot().toString());assertEquals(54,prefs.getInt("rowHeight",0));assertEquals(4,personal.getInt("en.before",0));assertFalse(personal.contains("en.after"))
        assertEquals(setOf("你好"),memory.spellingChoiceWeights("niha",true).keys)
    }
    @Test fun resetRevisionInvalidatesLiveExposuresEvenAfterAnIdenticalBackupIsRestored()=isolated {context->
        val memory=AiWordMemory(context,now={0});adopt(memory,"金渐层")
        val pending=memory.exposure(AiWordHistory.Kind.INLINE);memory.shown(pending,true)
        val contents=PreferenceBundle.snapshot(context,setOf("dictionaries"));LocalStore(context).clearEnglish()
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putInt("resetLearning",1).commit()
        PreferenceBundle.restore(context,contents,setOf("dictionaries"))
        assertFalse(memory.accept(pending,"hello there",true,true));assertTrue(memory.english("hel",true).isEmpty())
    }
    @Test fun cachedRankingKeepsDecayExternalLearningAndResetVisibleWithoutMutatingOnRead()=isolated {context->
        var time=0L;val memory=AiWordMemory(context,now={time});memory.learn("金渐层",true,true)
        val warm=memory.weights(true);val snapshot=memory.snapshot().toString()
        repeat(100){assertEquals(warm,memory.weights(true))};assertEquals(snapshot,memory.snapshot().toString())
        assertTrue(memory.weights(false).isEmpty())
        time=6*60*60*1000L;val cold=memory.weights(true).getValue("金渐层");assertTrue(cold<warm.getValue("金渐层"))
        AiWordMemory(context,now={time}).learn("金渐层",true,true)
        assertTrue(memory.weights(true).getValue("金渐层")>cold)
        LocalStore(context).clearEnglish();assertTrue(memory.weights(true).isEmpty())
    }
}
