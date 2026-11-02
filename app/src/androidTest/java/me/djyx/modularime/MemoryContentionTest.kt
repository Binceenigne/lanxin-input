package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.PinyinReadingValidator
import me.djyx.modularime.data.AiWordMemory
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Isolated, fixed fixtures only: no editor/user input is captured or logged. */
@RunWith(AndroidJUnit4::class)
class MemoryContentionTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun isolated(block:(Context)->Unit){
        val base=inst.targetContext;val prefix="memory-contention-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        try{block(context)}finally{names.forEach {base.deleteSharedPreferences(it)}}
    }
    private fun save(name:String,result:JSONObject){val folder=File(inst.targetContext.filesDir,"memory-contention").apply {mkdirs()};File(folder,"$name.json").writeText(result.toString(2))}

    @Test fun slowBackgroundSpellingDoesNotBlockForegroundCandidateWeights()=isolated {context->
        val memory=AiWordMemory(context,now={0L});assertTrue(memory.learn("时事",true,true));val expected=memory.weights(true)
        val validator=PinyinReadingValidator(mapOf("时" to listOf("shi"),"事" to listOf("shi")))
        // Pause the actual reading iteration, rather than introducing sleeps or a production hook.
        val entered=CountDownLatch(1);val release=CountDownLatch(1);val foregroundDone=CountDownLatch(1)
        @Suppress("UNCHECKED_CAST")
        val forms=PinyinReadingValidator::class.java.getDeclaredField("forms").apply {isAccessible=true}.get(validator) as MutableMap<Int,Set<String>>
        val original=forms.getValue('时'.code)
        forms['时'.code]=object:Set<String> by original {override fun iterator():Iterator<String>{entered.countDown();check(release.await(10,TimeUnit.SECONDS));return original.iterator()}}
        val failure=AtomicReference<Throwable?>();val actual=AtomicReference<Map<String,Double>>()
        val lookup=Thread({try{assertEquals(listOf("时事"),memory.pinyin("shishi",validator,true))}catch(t:Throwable){failure.set(t)}},"fixture-spelling")
        val foreground=Thread({try{actual.set(memory.weights(true))}catch(t:Throwable){failure.set(t)}finally{foregroundDone.countDown()}},"fixture-ranking")
        lookup.start()
        var unblocked=false
        try {
            assertTrue("Actual spelling lookup never reached the reading iterator",entered.await(5,TimeUnit.SECONDS))
            foreground.start();unblocked=foregroundDone.await(1,TimeUnit.SECONDS)
        }finally{release.countDown();lookup.join(10000);foreground.join(10000)}
        assertFalse(lookup.isAlive);assertFalse(foreground.isAlive);failure.get()?.let {throw it};assertEquals(expected,actual.get())
        save("lock-boundary",JSONObject().put("rankingCompletedBeforeSpellingReleased",unblocked).put("controlledSpellingPauseMs",1000))
        if(InstrumentationRegistry.getArguments().getString("contentionBaseline")!="true")assertTrue("Candidate ranking waited for the background spelling matcher",unblocked)
    }

    @Test fun fixedLearnedVocabularyContentionProfile(){
        assumeTrue("Explicit fixed-fixture performance probe",InstrumentationRegistry.getArguments().getString("benchmarkMemory")=="true")
        val reports=JSONArray();val chars="时是事世式师诗史石识市势"
        for(count in listOf(0,128,512))isolated {context->
            val words=(0 until count).map {i->"时".repeat(13)+chars[i/chars.length/chars.length%chars.length]+chars[i/chars.length%chars.length]+chars[i%chars.length]}
            val encoded=words.joinToString("\n"){"1\t1.0\t0\t$it"}
            context.getSharedPreferences("personal",0).edit().putString(AiWordMemory.PREF_KEY,JSONObject().put("version",1).put("words",encoded).put("spell",JSONObject().put("shown",0).put("accepted",0)).put("inline",JSONObject().put("shown",0).put("accepted",0)).toString()).commit()
            val memory=AiWordMemory(context,now={0L});memory.weights(true)
            val validator=PinyinReadingValidator(chars.map {it.toString() to listOf("shi")}.toMap());val raw="shi".repeat(15)+"shx"
            val waits=mutableListOf<Double>();val queries=mutableListOf<Double>();var overlaps=0
            repeat(8){
                val done=CountDownLatch(1);val failure=AtomicReference<Throwable?>()
                val thread=Thread({val start=SystemClock.elapsedRealtimeNanos();try{memory.pinyin(raw,validator,true)}catch(t:Throwable){failure.set(t)}finally{queries+=(SystemClock.elapsedRealtimeNanos()-start)/1e6;done.countDown()}},"fixture-query")
                thread.start();val until=SystemClock.uptimeMillis()+2000
                while(done.count>0&&SystemClock.uptimeMillis()<until&&!thread.stackTrace.any {it.className.endsWith("PinyinReadingValidator")})SystemClock.sleep(1)
                val overlap=done.count>0;if(overlap)overlaps++
                inst.runOnMainSync {val start=SystemClock.elapsedRealtimeNanos();memory.weights(true);waits+=(SystemClock.elapsedRealtimeNanos()-start)/1e6}
                assertTrue(done.await(20,TimeUnit.SECONDS));thread.join();failure.get()?.let {throw it}
            }
            fun stats(values:List<Double>):JSONObject {val sorted=values.sorted();return JSONObject().put("p50Ms",sorted[3]).put("p95Ms",sorted[7]).put("maxMs",sorted.last())}
            reports.put(JSONObject().put("learnedWords",count).put("samples",8).put("overlappingQueries",overlaps).put("foregroundWeights",stats(waits)).put("backgroundSpelling",stats(queries)))
        }
        val label=if(InstrumentationRegistry.getArguments().getString("contentionBaseline")=="true")"before"else"after"
        save("profile-$label",JSONObject().put("runs",reports).put("scope","Fixed synthetic learned words; real background matcher and foreground weight reader. Excludes native decoding and physical presentation."))
    }

    @Test fun fixedReadyPersonalIndexScaleProfile(){
        assumeTrue("Explicit fixed-fixture performance probe",InstrumentationRegistry.getArguments().getString("benchmarkMemory")=="true")
        val rows=JSONArray()
        for(count in listOf(0,1000,10000)){
            val context=ResourceTestFixtures.isolatedContext("memory-index")
            try {
                val prefs=AppPrefs(context);prefs.put("learning",true);prefs.put("private",false)
                val lexicon=PersonalLexicon(prefs);lexicon.warmUp(false)
                if(count>0)lexicon.upsertBatch((0 until count).map {i->JSONObject().put("id","fixture_$i").put("word","词条$i").put("code","ci ${i/16}").put("language","zh").put("frequency",i%9999+1)})
                val query="ci${count/32}";val expected=lexicon.suggest(query,"zh");assertEquals(if(count==0)0 else 16,expected.size)
                val times=mutableListOf<Double>()
                inst.runOnMainSync {
                    repeat(96){val started=SystemClock.elapsedRealtimeNanos();assertEquals(expected,lexicon.suggest(query,"zh"));times+=(SystemClock.elapsedRealtimeNanos()-started)/1e6}
                }
                val sorted=times.sorted();rows.put(JSONObject().put("storedEntries",count).put("returnedEntries",expected.size).put("samples",96).put("p50Ms",sorted[47]).put("p95Ms",sorted[91]).put("maxMs",sorted.last()))
            }finally{ResourceTestFixtures.cleanup(context)}
        }
        save("ready-index",JSONObject().put("runs",rows).put("scope","Warmed production PersonalLexicon.suggest on main; file/index construction is outside the timed lookup, never the live user store."))
    }
}
