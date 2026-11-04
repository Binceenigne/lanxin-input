package me.djyx.modularime

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.system.Os
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.graphics.Rect
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.resources.ResourceCatalog
import me.djyx.modularime.resources.RimeResources
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/** Explicit fixed-fixture diagnostic: no user text, keys or audio are recorded.
 * Widget acknowledgement is not a physical screen-presentation/FPS measurement. */
@RunWith(AndroidJUnit4::class)
class BurstInputPerformanceTest {
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();inst.runOnMainSync {result.set(block())};return result.get()}
    private fun field(target:Any,name:String):Any? {
        var type:Class<*>?=target.javaClass
        while(type!=null){val found=runCatching {type!!.getDeclaredField(name)}.getOrNull();if(found!=null)return found.apply {isAccessible=true}.get(target);type=type.superclass}
        error("Missing diagnostic field")
    }
    private fun call(target:Any,name:String,vararg values:Any?):Any? = target.javaClass.declaredMethods.single {it.name==name}.apply {isAccessible=true}.invoke(target,*values)
    private fun startRimeFixture(outer:MeetingInteractionTest,fixture:Any){
        // Kotlin default parameters do not retain the old one-argument JVM method.
        // The benchmark already installed verified grammar above; explicitly keep
        // that fixture choice on newer tests while accepting the older test API.
        val method=outer.javaClass.declaredMethods.filter {candidate->
            candidate.name=="startRime"&&candidate.parameterTypes.firstOrNull()?.isInstance(fixture)==true&&
                (candidate.parameterTypes.size==1||candidate.parameterTypes.size==2&&candidate.parameterTypes[1]==Boolean::class.javaPrimitiveType)
        }.minByOrNull {it.parameterTypes.size}?:error("Unsupported startRime diagnostic fixture signature")
        method.isAccessible=true
        if(method.parameterTypes.size==1)method.invoke(outer,fixture)else method.invoke(outer,fixture,false)
    }
    private fun waitFor(label:String,condition:()->Boolean){val until=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<until){if(main(condition))return;SystemClock.sleep(5)};fail(label)}
    private fun stats(values:List<Double>):JSONObject {val data=values.sorted();return JSONObject().put("count",data.size).apply {if(data.isNotEmpty()){put("p50",data[(ceil(data.size*.5).toInt()-1).coerceAtLeast(0)]);put("p95",data[(ceil(data.size*.95).toInt()-1).coerceAtLeast(0)]);put("max",data.last());put("mean",data.average())}}}
    @Test fun fixedBurstAndMarkerAcknowledgement(){
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("benchmarkBurst")=="true")
        val length=(args.getString("burstLength")?.toIntOrNull()?:96).coerceIn(32,192)
        val pace=(args.getString("burstPace")?.toLongOrNull()?:10L).coerceIn(0,50)
        val route=args.getString("burstRoute","screen");require(route in setOf("screen","physical"))
        val touch=args.getString("burstTouch")=="true";require(!touch||route=="screen")
        val rounds=(args.getString("burstRounds")?.toIntOrNull()?:1).coerceIn(1,3)
        val cadence=(args.getString("burstCadence")?.toLongOrNull()?:0L);require(cadence in setOf(0L,16L,32L))
        val learnedWords=(args.getString("burstLearnedWords")?.toIntOrNull()?:0).coerceIn(0,512)
        val spellingChoices=(args.getString("burstSpellingChoices")?.toIntOrNull()?:0).coerceIn(0,512)
        val memoryPattern=args.getString("burstMemoryPattern")=="true"
        val bundledLookups=args.getString("burstBundledLookups")=="true"
        val outer=MeetingInteractionTest()
        val reports=org.json.JSONArray()
        val body:(Any)->Unit={fixture->
            val context=field(fixture,"context") as ResourceTestFixtures.IsolatedContext
            // Reuse only immutable, checksum-verified model bytes, never the live user dictionary.
            val live=ResourceCatalog(inst.targetContext)
            val grammar=live.specs.single {it.group=="grammar"}
            val source=checkNotNull(live.installed(grammar)){"Install the verified grammar model on this isolated emulator first"}
            val destination=ResourceCatalog(context).destination(grammar);destination.parentFile!!.mkdirs()
            runCatching {Os.link(source.absolutePath,destination.absolutePath)}.getOrElse {source.copyTo(destination)}
            startRimeFixture(outer,fixture)
            assertTrue("Benchmark silently omitted grammar",RimeResources.grammarReady)
            val service=field(fixture,"service") as ModularImeService
            val root=field(fixture,"root") as KeyboardRoot
            val editor=field(fixture,"editor") as EditText
            val prefs=field(fixture,"prefs") as me.djyx.modularime.data.AppPrefs
            if(bundledLookups){
                val words=EnglishEngine(context.assets.open("english.txt").bufferedReader().use {it.readLines()})
                val icons=EmojiLexicon(context.assets.open("emoji.tsv").bufferedReader().use {it.readLines()})
                main {
                    ModularImeService::class.java.getDeclaredField("english").apply {isAccessible=true}.set(service,words)
                    ModularImeService::class.java.getDeclaredField("emojis").apply {isAccessible=true}.set(service,icons)
                }
            }
            if(learnedWords>0){
                val chars="时是事世式师诗史石识市势"
                val words=(0 until learnedWords).map {i->"时".repeat(13)+chars[i/chars.length/chars.length%chars.length]+chars[i/chars.length%chars.length]+chars[i%chars.length]}
                val serialized=words.joinToString("\n"){"1\t1.0\t0\t$it"}
                context.getSharedPreferences("personal",0).edit().putString(me.djyx.modularime.data.AiWordMemory.PREF_KEY,JSONObject().put("version",1).put("words",serialized).put("spell",JSONObject().put("shown",0).put("accepted",0)).put("inline",JSONObject().put("shown",0).put("accepted",0)).toString()).commit()
                val readings=context.assets.open("rime/han_readings.tsv").bufferedReader().useLines {lines->PinyinReadingValidator(lines.mapNotNull {line->val fields=line.split('\t');if(fields.size==2&&fields[0] in chars.map {it.toString()})fields[0] to fields[1].split(',')else null}.toMap())}
                main {prefs.put("learning",true);ModularImeService::class.java.getDeclaredField("readings").apply {isAccessible=true}.set(service,readings)}
            }
            if(spellingChoices>0){
                val memory=field(service,"aiWords") as me.djyx.modularime.data.AiWordMemory
                val wordsBefore=memory.snapshot().getString("words")
                // Only the explicitly requested diagnostic needs the new API. Default
                // runs keep compatibility with baseline APKs lacking scoped learning.
                val learn=memory.javaClass.getMethod("learnSpellingChoice",String::class.java,String::class.java,
                    Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)
                repeat(spellingChoices){index->
                    var value=index
                    val suffix=CharArray(4){val letter=('a'.code+value%26).toChar();value/=26;letter}.concatToString()
                    // Distinct fixed keys deliberately miss all benchmark spellings.
                    // Full-cache queries therefore measure lookup, not preseeded winners.
                    val raw="scopefixture"+suffix
                    assertEquals(true,learn.invoke(memory,raw,"时事",true,true))
                }
                assertEquals("Scoped fixtures must not populate ordinary word usage",wordsBefore,memory.snapshot().getString("words"))
                main {prefs.put("learning",true)}
            }
            val engine=field(fixture,"engine")!!
            val handle=field(engine,"handle") as Long
            val configure=engine.javaClass.declaredMethods.firstOrNull {it.name.startsWith("typingCadenceForTest")}
            configure?.apply {isAccessible=true}?.invoke(engine,cadence)
            if(configure!=null){
                for(raw in listOf("nihao","woaini","shebgqi","znemele","nvlv","sjsjksjsjsjsjsj",
                    "sj".repeat(16)+"k","jintiantianqihenhaowoxiangqugongyuan")){
                    RimeNative.command(handle,4,0);raw.forEach {RimeNative.command(handle,1,it.code)}
                    val expected=RimeNative.command(handle,0,0)
                    RimeNative.command(handle,4,0);RimeNative.command(handle,1,raw.first().code)
                    val batched=checkNotNull(RimeNative.appendSpelling(handle,raw.drop(1))){"Pinned plain speller unexpectedly declined batching"}
                    assertArrayEquals("Batch changed actual preedit/candidates",expected,batched.dropLast(1).toTypedArray())
                    assertEquals(raw,RimeNative.command(handle,7,0)[3])
                }
                RimeNative.command(handle,1,'n'.code);RimeNative.command(handle,1,'i'.code);RimeNative.command(handle,8,1)
                assertNull("Mid-composition edits must use the real per-key path",RimeNative.appendSpelling(handle,"ha"))
                assertNull(RimeNative.appendSpelling(handle,"A!"));RimeNative.command(handle,4,0)
            }
            val nativeDispatch=mutableListOf<Double>()
            // Direct native phase is serial, outside the UI thread, before service commands.
            val probe="sj".repeat(length/2)
            RimeNative.command(handle,4,0)
            probe.forEach {key->val t=SystemClock.elapsedRealtimeNanos();RimeNative.command(handle,1,key.code);nativeDispatch.add((SystemClock.elapsedRealtimeNanos()-t)/1e6)}
            assertEquals(probe,RimeNative.command(handle,7,0)[3])
            for(pattern in if(memoryPattern)listOf("initials","natural","memory")else listOf("initials","natural"))repeat(rounds){round->
                main {call(fixture,"action","clear")}
                waitFor("Clear did not drain"){field(service,"nativePending")==0&&(field(service,"frame") as EngineFrame).raw.isEmpty()}
                main {prefs.put("hardwareLayout","strip");prefs.put("hardwareStripPreeditLocation","host");prefs.put("screenPreeditLocation","menu");editor.setText("");editor.setSelection(0)}
                val base=when(pattern){"initials"->"sj".repeat((length+1)/2).take(length);"memory"->"shi".repeat(length/3+1).take(length);else->"jintiantianqihenhaowoxiangqugongyuansanburanhouhuijiagongzuo".repeat(4).take(length)}
                val keyPoints=if(touch)main {views(root).filterIsInstance<KeyView>().filter {it.typingKey&&it.spec.action.length==1&&it.spec.action[0] in 'a'..'z'}.associate {key->
                    val rect=Rect(0,0,key.width,key.height);root.offsetDescendantRectToMyCoords(key,rect)
                    key.spec.action[0] to (rect.exactCenterX() to rect.exactCenterY())
                }}else emptyMap()
                val marker=length/2
                val raw=base.take(marker)+"k"+base.drop(marker)
                val requested=LongArray(raw.length);val sent=LongArray(raw.length);val acknowledged=LongArray(raw.length);val nativeAcknowledged=LongArray(raw.length)
                val dispatch=mutableListOf<Double>();val handler=Handler(Looper.getMainLooper());var stopped=false;var lastCandidateAt=0L
                val batchSizes=mutableListOf<Int>();val batchTimes=mutableListOf<Double>();val batchCpuTimes=mutableListOf<Double>();var nativePasses=0;var fastBatches=0
                val observe=engine.javaClass.declaredMethods.firstOrNull {it.name.startsWith("observeTypingForTest")}
                val observer:(Int,Boolean,Long,Long)->Unit={count,fast,nanos,cpu->batchSizes.add(count);batchTimes.add(nanos/1e6);batchCpuTimes.add(cpu/1e6);nativePasses+=if(fast)1 else count;if(fast)fastBatches++}
                observe?.apply {isAccessible=true}?.invoke(engine,observer)
                val sampled=CountDownLatch(1)
                val poll=object:Runnable {override fun run(){
                    if(stopped)return
                    val now=SystemClock.elapsedRealtimeNanos()
                    val shown=field(field(root,"ghosts")!!,"frame") as EngineFrame
                    val rendered=if(route=="physical")editor.text.toString()else root.preedit.text.toString()
                    // An abbreviation may expand to full syllables. Use the source attached
                    // to the rendered widget, never its character count as the input count.
                    val displayed=if(rendered==shown.preedit)shown.raw else ""
                    val frame=field(service,"frame") as EngineFrame
                    for(i in raw.indices)if(sent[i]>0){
                        if(acknowledged[i]==0L&&displayed.length>i&&raw.startsWith(displayed))acknowledged[i]=now
                        if(nativeAcknowledged[i]==0L&&frame.raw.length>i&&raw.startsWith(frame.raw))nativeAcknowledged[i]=now
                    }
                    if(lastCandidateAt==0L&&root.lastFrame.raw==raw&&field(service,"candidateSnapshot")!=null)lastCandidateAt=now
                    if(acknowledged.last()>0&&nativeAcknowledged.last()>0&&lastCandidateAt>0&&field(service,"nativePending")==0)sampled.countDown()
                    else handler.postDelayed(this,4)
                }}
                main {handler.post(poll)}
                try {
                    raw.forEachIndexed {index,key->
                        if(pace>0)SystemClock.sleep(pace)
                        requested[index]=SystemClock.elapsedRealtimeNanos()
                        main {
                            val t=SystemClock.elapsedRealtimeNanos();sent[index]=t
                            if(route=="physical")call(fixture,"press",KeyEvent.KEYCODE_A+(key-'a'),0,0)
                            else if(touch){
                                val(x,y)=keyPoints.getValue(key);val now=SystemClock.uptimeMillis()
                                for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                                    val event=MotionEvent.obtain(now,now,action,x,y,0).apply {this.source=android.view.InputDevice.SOURCE_TOUCHSCREEN}
                                    try {assertTrue(root.dispatchTouchEvent(event))}finally{event.recycle()}
                                }
                            }else call(fixture,"action",key.toString())
                            dispatch.add((SystemClock.elapsedRealtimeNanos()-t)/1e6)
                        }
                    }
                    assertTrue("Burst did not acknowledge its fixed fixture",sampled.await(120,TimeUnit.SECONDS))
                    main {assertEquals(raw,(field(service,"frame") as EngineFrame).raw)}
                    val widget=raw.indices.map {(acknowledged[it]-sent[it])/1e6}
                    val native=raw.indices.map {(nativeAcknowledged[it]-sent[it])/1e6}
                    val queued=raw.indices.map {(sent[it]-requested[it])/1e6}
                    val widgetFromRequest=raw.indices.map {(acknowledged[it]-requested[it])/1e6}
                    reports.put(JSONObject().put("fixture",pattern).put("round",round).put("count",raw.length).put("pace_ms",pace)
                        .put("dispatch_ms",stats(dispatch)).put("widget_ack_ms",stats(widget)).put("native_ack_ms",stats(native))
                        .put("main_queue_ms",stats(queued)).put("widget_from_request_ms",stats(widgetFromRequest))
                        .put("marker_widget_ms",widget[marker]).put("marker_native_ms",native[marker])
                        .put("marker_widget_from_request_ms",widgetFromRequest[marker])
                        .put("last_widget_ms",widget.last()).put("last_native_ms",native.last())
                        .put("last_candidate_ms",(lastCandidateAt-sent.last())/1e6)
                        .put("last_candidate_from_request_ms",(lastCandidateAt-requested.last())/1e6)
                        .put("native_passes",nativePasses).put("fast_batches",fastBatches).put("batch_sizes",stats(batchSizes.map {it.toDouble()})).put("native_batch_ms",stats(batchTimes))
                        .put("native_work_total_ms",batchTimes.sum()).put("native_cpu_ms",stats(batchCpuTimes)).put("native_cpu_total_ms",batchCpuTimes.sum()))
                }finally{main {stopped=true;handler.removeCallbacks(poll)}}
            }
            val report=JSONObject().put("schema",1).put("route",route).put("touch_events",touch).put("length",length).put("cadence_ms",cadence).put("grammar_verified",true)
                .put("learned_words",learnedWords).put("memory_pattern",memoryPattern).put("bundled_lookups",bundledLookups)
                .put("spelling_choices",spellingChoices)
                .put("abi",android.os.Build.SUPPORTED_ABIS[0]).put("jni_initials_ms",stats(nativeDispatch)).put("runs",reports)
            inst.sendStatus(2,Bundle().apply {putString("stream","BURST_INPUT_PERF_JSON $report\n")})
        }
        outer.javaClass.declaredMethods.single {it.name=="fixture"}.apply {isAccessible=true}.invoke(outer,InputMode.ZH26,body)
    }
}
