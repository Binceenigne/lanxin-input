package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AiWordMemory
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.engine.AuxiliaryLookup
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.ime.ModularImeService
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicReference

/** Production personal-code merge and immutable selection bindings, with isolated stores.
 * Synthetic native spans are confined to this test; no decoder/model output is fabricated. */
@RunWith(AndroidJUnit4::class)
class PersonalCandidateIdentityTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {
        val result=AtomicReference<T>()
        instrumentation.runOnMainSync {result.set(block())}
        return result.get()
    }
    private fun put(service:ModularImeService,name:String,value:Any)=
        ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.set(service,value)
    @Suppress("UNCHECKED_CAST")
    private fun <T> field(service:ModularImeService,name:String):T =
        ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T

    private inner class Fixture {
        val context=ResourceTestFixtures.isolatedContext("candidate-identity")
        val prefs=AppPrefs(context)
        val lexicon=PersonalLexicon(prefs)
        var type=InputType.TYPE_CLASS_TEXT
        var options=0
        val service=object:ModularImeService(){
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {
                inputType=type;imeOptions=options;packageName="me.djyx.modularime.identityfixture"
            }
        }
        init {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            prefs.put("private",false);prefs.put("learning",true)
            put(service,"prefs",prefs);put(service,"aiWords",AiWordMemory(context))
            put(service,"personalLexicon\$delegate",lazy {lexicon})
        }
        fun save(word:String,code:String,source:String="manual",frequency:Int=10){
            lexicon.upsertBatch(listOf(JSONObject().put("id","identity_word").put("word",word).put("code",code)
                .put("language","zh").put("frequency",frequency)),source)
        }
        @Suppress("UNCHECKED_CAST")
        fun rank(items:List<Candidate>,raw:String,recall:Boolean=true):List<Candidate> =
            ModularImeService::class.java.getDeclaredMethod("rankLearnedChoices",List::class.java,String::class.java,Boolean::class.javaPrimitiveType!!)
                .apply {isAccessible=true}.invoke(service,items,raw,recall) as List<Candidate>
        fun close(){
            field<Handler>(service,"main").removeCallbacksAndMessages(null)
            field<AuxiliaryLookup>(service,"auxiliary").close()
            field<ExecutorService>(service,"localWorker").shutdown()
            field<ExecutorService>(service,"clipboardWorker").shutdown()
            field<InkProvider>(service,"ink").close()
            field<CompletionClient>(service,"completion").close()
            field<CompletionClient>(service,"inlineCompletion").close()
            field<List<CompletionClient>>(service,"workClients").forEach {it.close()}
        }
    }
    private fun fixture(body:(Fixture)->Unit){
        val fixture=main {Fixture()}
        try {body(fixture)} finally {main {fixture.close()};ResourceTestFixtures.cleanup(fixture.context)}
    }

    @Test fun explicitCustomCodeKeepsAWholeCommitChoiceBesideItsSameTextNativePrefix()=fixture {f->
        f.save("额","ee")
        val literal=Candidate("呃呃",index=0,consumedRaw=2)
        for(consumed in listOf(1,-1)){
            val prefix=Candidate("额","e",7,nativeAbsolute=true,consumedRaw=consumed)
            main {
                val ranked=f.rank(listOf(literal,prefix),"ee")
                val chosen=ranked.first()
                assertEquals("额",chosen.text);assertEquals(CandidateSource.MEMORY,chosen.source)
                assertEquals(true,chosen.exactMatch)
                assertSame(prefix,ranked.single {it.source==CandidateSource.NATIVE&&it.text==prefix.text})
                assertEquals(ranked,f.rank(ranked,"ee"))
                val stamp=SessionStamp(1,2)
                val snapshot=CandidateSnapshot(3,stamp,InputMode.ZH26,"ee",ranked)
                assertSame(chosen,snapshot.select("candidate:3:${chosen.index}",stamp,InputMode.ZH26,"ee"))
                assertSame(prefix,snapshot.select("candidate:3:7",stamp,InputMode.ZH26,"ee"))
            }
        }
    }

    @Test fun manualFullAndInitialCodesCanOverrideARepairWithoutChangingItsNativeAddress()=fixture {f->
        f.save("写一点","xie yi duan")
        for(raw in listOf("xieyiduan","xie'yi'duan","xyd")){
            val literal=Candidate("写一段",index=0,consumedRaw=raw.length)
            val repair=Candidate("写一点",index=17,nativeAbsolute=true,consumedRaw=raw.length,
                corrections=listOf(SpellingCorrection(CorrectionKind.REPLACE,0,1,"a",raw)))
            main {
                val ranked=f.rank(listOf(literal,repair),raw)
                assertEquals("写一点",ranked.first().text)
                assertEquals(CandidateSource.MEMORY,ranked.first().source)
                assertTrue(ranked.first().corrections.isEmpty())
                assertSame(repair,ranked.single {it.source==CandidateSource.NATIVE&&it.index==17})
            }
        }
        assertTrue(main {f.rank(emptyList(),"xieyi")}.isEmpty())
    }

    @Test fun aVerifiedWholeNativeLiteralRetainsItsOriginalCommitAndSelectionAddress()=fixture {f->
        f.save("倪好","ni hao")
        val literal=Candidate("你好",index=0,consumedRaw=5)
        val target=Candidate("倪好","ni'hao",17,nativeAbsolute=true,consumedRaw=5)
        main {
            val ranked=f.rank(listOf(literal,target),"nihao")
            assertSame(target,ranked.first());assertEquals(1,ranked.count {it.text==target.text})
            assertEquals(17,ranked.first().index);assertTrue(ranked.first().nativeAbsolute)
            assertEquals(ranked,f.rank(ranked,"nihao"))
        }
    }

    @Test fun automaticSourcesAndDerivedBlankCodesCannotMasqueradeAsManualCustomMappings()=fixture {f->
        val literal=Candidate("呃呃",index=0,consumedRaw=2)
        val prefix=Candidate("额","e",7,nativeAbsolute=true,consumedRaw=1)
        for(source in listOf("learned","ai","phrase")){
            f.save("额","ee",source)
            main {
                val ranked=f.rank(listOf(literal,prefix),"ee")
                assertSame(literal,ranked.first())
                assertEquals(listOf(prefix),ranked.filter {it.text==prefix.text})
            }
        }
        f.save("你好","")
        assertTrue("The fixture must exercise real derived reading recall",f.lexicon.suggest("nihao","zh").isNotEmpty())
        val full=literal.copy(text="字面",consumedRaw=5)
        val derivedPrefix=prefix.copy(text="你好",consumedRaw=2)
        main {
            val ranked=f.rank(listOf(full,derivedPrefix),"nihao")
            assertSame(full,ranked.first())
            assertEquals(listOf(derivedPrefix),ranked.filter {it.text==derivedPrefix.text})
        }
    }

    @Test fun explicitCodesStillHonorPrivacyAndNativeOnlyPages()=fixture {f->
        f.save("额","ee")
        val items=listOf(Candidate("呃呃",index=0,consumedRaw=2),Candidate("额",index=7,consumedRaw=1))
        main {
            assertTrue(f.rank(items,"ee",recall=false).none {it.source==CandidateSource.MEMORY})
            f.prefs.put("learning",false);assertSame(items,f.rank(items,"ee"))
            f.prefs.put("learning",true);f.prefs.put("private",true);assertSame(items,f.rank(items,"ee"))
            f.prefs.put("private",false);f.type=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            assertSame(items,f.rank(items,"ee"))
            f.type=InputType.TYPE_CLASS_NUMBER;assertSame(items,f.rank(items,"ee"))
            f.type=InputType.TYPE_CLASS_TEXT;f.options=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            assertSame(items,f.rank(items,"ee"))
        }
    }
}
