package me.djyx.modularime

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.Candidate
import me.djyx.modularime.core.EmojiLexicon
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.EnglishEngine
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.SessionStamp
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/** Explicit diagnostic only. No editor, network, audio, user dictionary or input log is used. */
@RunWith(AndroidJUnit4::class)
class TypingPerformanceDiagnosticTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val arguments get()=InstrumentationRegistry.getArguments()

    private class Samples(val unit:String) {
        private val values=mutableListOf<Double>()
        fun add(value:Double){values.add(value)}
        fun json():JSONObject {
            val sorted=values.sorted()
            fun percentile(fraction:Double)=sorted[(ceil(sorted.size*fraction).toInt()-1).coerceAtLeast(0)]
            return JSONObject().put("unit",unit).put("count",sorted.size)
                .put("p50",percentile(.50)).put("p95",percentile(.95))
                .put("max",sorted.last()).put("mean",sorted.average()).put("total",sorted.sum())
        }
    }

    private class Metrics {
        private val samples=linkedMapOf<String,Samples>()
        fun duration(name:String,nanos:Long){samples.getOrPut(name){Samples("ms")}.add(nanos/1_000_000.0)}
        fun count(name:String,count:Int){samples.getOrPut(name){Samples("count")}.add(count.toDouble())}
        fun gauge(name:String,value:Long,unit:String){samples.getOrPut(name){Samples(unit)}.add(value.toDouble())}
        fun json()=JSONObject().apply {samples.forEach {(name,values)->put(name,values.json())}}
    }

    private fun runtimeStats():Map<String,Long> = listOf("art.gc.gc-count","art.gc.gc-time","art.gc.bytes-allocated","art.gc.bytes-freed","art.gc.blocking-gc-count","art.gc.blocking-gc-time")
        .mapNotNull {name->Debug.getRuntimeStat(name)?.toLongOrNull()?.let {name to it}}.toMap()
    private fun phaseStats(metrics:Metrics,name:String,before:Map<String,Long>){
        val after=runtimeStats()
        before.forEach {(key,value)->after[key]?.let {current->
            val unit=if("bytes" in key)"bytes"else if(key.endsWith("time"))"ms"else"count"
            metrics.gauge(name+"_"+key.removePrefix("art.gc.").replace('-','_'),(current-value).coerceAtLeast(0),unit)
        }}
        val runtime=Runtime.getRuntime();metrics.gauge(name+"_heap_used_end",runtime.totalMemory()-runtime.freeMemory(),"bytes")
        metrics.gauge(name+"_heap_committed_end",runtime.totalMemory(),"bytes")
    }

    @Test fun fixedSyntheticComponentBenchmarks(){
        // Ordinary connected/all-class regressions skip this before loading a dictionary or model.
        assumeTrue("Enable with -e benchmarkTyping true",arguments.getString("benchmarkTyping")=="true")
        val stage=arguments.getString("typingPerfStage","all")
        require(stage in setOf("all","lexical","rime","render")){"Unknown diagnostic stage"}
        val rounds=(arguments.getString("typingPerfRounds")?.toIntOrNull()?:2).coerceIn(1,5)
        val learnedCount=(arguments.getString("typingPerfLearnedWords")?.toIntOrNull()?:512).coerceIn(0,5000)
        val metrics=Metrics();val started=SystemClock.elapsedRealtimeNanos()
        val frames=mutableListOf<EngineFrame>()
        if(stage!="rime"){val before=runtimeStats();frames.addAll(lexical(metrics,rounds,learnedCount,stage!="render"));phaseStats(metrics,"lexical",before)}
        if(stage!="lexical"){val before=runtimeStats();frames.addAll(rime(metrics,if(stage=="render")1 else rounds,stage!="render"));phaseStats(metrics,"rime",before)}
        if(stage=="all"||stage=="render"){val before=runtimeStats();render(metrics,frames,rounds);phaseStats(metrics,"render",before)}
        metrics.duration("diagnostic_total",SystemClock.elapsedRealtimeNanos()-started)
        val report=JSONObject().put("schema",1).put("stage",stage).put("rounds",rounds)
            .put("warmup_passes",1).put("debuggable",BuildConfig.DEBUG)
            .put("english_pair",arguments.getString("typingPerfEnglishPair")=="true")
            .put("sdk",android.os.Build.VERSION.SDK_INT).put("process_64_bit",android.os.Process.is64Bit())
            .put("abi",android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()).put("metrics",metrics.json())
        instrumentation.sendStatus(2,Bundle().apply {putString("stream","TYPING_PERF_JSON $report\n")})
    }

    private fun lexical(metrics:Metrics,rounds:Int,learnedCount:Int,measureQueries:Boolean):List<EngineFrame> {
        val context=instrumentation.targetContext
        var started=SystemClock.elapsedRealtimeNanos()
        val words=context.assets.open("english.txt").bufferedReader().use {it.readLines()}
        val english=EnglishEngine(words)
        metrics.duration("english_asset_load_and_index",SystemClock.elapsedRealtimeNanos()-started)
        started=SystemClock.elapsedRealtimeNanos()
        val emojiLines=context.assets.open("emoji.tsv").bufferedReader().use {it.readLines()}
        val emojis=EmojiLexicon(emojiLines)
        metrics.duration("emoji_asset_load_and_index",SystemClock.elapsedRealtimeNanos()-started)
        metrics.count("english_asset_lines",words.size);metrics.count("emoji_asset_lines",emojiLines.size)
        // Deterministic personal-count fixture derived from real bundled words, never personal data.
        val learned=words.asSequence().map {it.trim().lowercase(java.util.Locale.ROOT)}
            .filter {it.length in 1..32&&it.all {c->c in 'a'..'z'||c=='\''}}.distinct().take(learnedCount)
            .mapIndexed {index,word->word to index%31+1}.toMap()
        metrics.count("learned_fixture_words",learned.size)
        val queries=listOf("he","hel","hello","helo","teh","smile","xiaolian","thumbsup","zhongguo","qwerty","can't","work")
        if(measureQueries){
            // Separate first cache misses from the original, comparable warm-query fixture.
            val firstQueries=listOf("abacus","antelope","balloon","bicycle","calendar","dolphin","elephant","flower","giraffe","hamburger","island","jacket","kangaroo","lemon","mountain","notebook","octopus","penguin","rainbow","snowman","telephone","umbrella","笑脸","太阳")
            for(query in firstQueries){
                started=SystemClock.elapsedRealtimeNanos();val suggestions=english.suggest(query,learned)
                metrics.duration("english_first_query",SystemClock.elapsedRealtimeNanos()-started);metrics.count("english_first_result_count",suggestions.size)
                started=SystemClock.elapsedRealtimeNanos();val icons=emojis.search(query,4)
                metrics.duration("emoji_first_query",SystemClock.elapsedRealtimeNanos()-started);metrics.count("emoji_first_result_count",icons.size)
            }
            metrics.count("first_query_fixture_count",firstQueries.size)
        }
        queries.forEach {english.suggest(it,learned);emojis.search(it,4)}
        val frames=mutableListOf<EngineFrame>()
        repeat(if(measureQueries)rounds*4 else 1){pass->queries.forEach {query->
            started=SystemClock.elapsedRealtimeNanos();val suggestions=english.suggest(query,learned)
            if(measureQueries){metrics.duration("english_suggest",SystemClock.elapsedRealtimeNanos()-started);metrics.count("english_result_count",suggestions.size)}
            started=SystemClock.elapsedRealtimeNanos();val icons=emojis.search(query,4)
            if(measureQueries){metrics.duration("emoji_search",SystemClock.elapsedRealtimeNanos()-started);metrics.count("emoji_result_count",icons.size)}
            if(pass==0)frames.add(EngineFrame(raw=query,preview=query,candidates=(suggestions.take(6)+icons).distinct().mapIndexed {index,text->Candidate(text,index=index)}))
        }}
        if(measureQueries&&arguments.getString("typingPerfEnglishPair")=="true"){
            val byInitial=words.map {it.trim().lowercase(java.util.Locale.ROOT)}.filter {it.length in 1..32&&it.all {c->c in 'a'..'z'||c=='\''}}.distinct().groupBy {it.first()}
            // The exact old implementation runs in the same process, against the same
            // words/counts. Alternate order so neither implementation always runs first.
            fun reference(raw:String):List<String> {
                val q=raw.lowercase(java.util.Locale.ROOT);val dictionary=(byInitial[q.first()].orEmpty()+learned.keys).distinct()
                val exact=dictionary.filter {it.startsWith(q)}.sortedWith(compareByDescending<String>{learned[it]?:0}.thenBy {it.length})
                val corrected=if(q.length>=3)dictionary.filter {kotlin.math.abs(it.length-q.length)<=1&&EnglishEngine.distance(q,it)<=1}.sortedByDescending {learned[it]?:0}else emptyList()
                return (listOf(raw)+exact+corrected).distinctBy {it.lowercase(java.util.Locale.ROOT)}.take(12).map {if(raw.first().isUpperCase())it.replaceFirstChar(Char::uppercaseChar)else it}
            }
            queries.forEach {assertTrue("Paired English warmup results differ",reference(it)==english.suggest(it,learned))}
            val before=runtimeStats()
            repeat(rounds*4){pass->queries.forEachIndexed {index,query->
                lateinit var indexed:List<String>;lateinit var previous:List<String>
                fun current(){val begin=SystemClock.elapsedRealtimeNanos();indexed=english.suggest(query,learned);metrics.duration("english_pair_indexed",SystemClock.elapsedRealtimeNanos()-begin)}
                fun old(){val begin=SystemClock.elapsedRealtimeNanos();previous=reference(query);metrics.duration("english_pair_reference",SystemClock.elapsedRealtimeNanos()-begin)}
                if((pass+index)%2==0){current();old()}else{old();current()}
                assertTrue("Paired English recall/order differs",indexed==previous)
            }}
            phaseStats(metrics,"english_pair",before)
        }
        return frames
    }

    private fun rime(metrics:Metrics,rounds:Int,includeBurst:Boolean):List<EngineFrame> {
        val engine=RimeEngine(instrumentation.targetContext)
        val epoch=8_800_000L;var revision=0L
        val frames=mutableListOf<EngineFrame>()
        val fixtures=listOf("nihao","hedianreshui","qianhouduanliantiao","shebgqi")
        fun command(op:Int,value:Int=0,metric:String?=null):EngineFrame {
            val started=SystemClock.elapsedRealtimeNanos()
            val answer=awaitFrame {engine.command(SessionStamp(epoch,++revision),op,value,it)}
            if(metric!=null)metrics.duration(metric,SystemClock.elapsedRealtimeNanos()-started)
            return answer
        }
        fun serial(measure:Boolean){fixtures.forEach {raw->
            command(4,metric=if(measure)"rime_serial_clear_roundtrip"else null)
            raw.forEach {char->
                val frame=command(1,char.code,if(measure)"rime_serial_key_roundtrip"else null)
                if(measure){metrics.count("rime_native_candidate_count",frame.candidates.size)
                    if(frames.size<48&&frame.raw.isNotEmpty()&&frame.candidates.isNotEmpty())frames.add(frame.copy(commit=""))}
            }
            val committed=command(7,metric=if(measure)"rime_serial_commit_roundtrip"else null)
            assertTrue("Synthetic raw commit validation failed",committed.commit==raw&&committed.raw.isEmpty())
        }}
        try {
            val started=SystemClock.elapsedRealtimeNanos()
            awaitFrame {engine.start(SessionStamp(epoch,0),InputMode.ZH26,false,result=it)}
            // This is start latency in this process, not proof of cold installation or cold CPU caches.
            metrics.duration("rime_start_roundtrip",SystemClock.elapsedRealtimeNanos()-started)
            serial(false)
            repeat(rounds){serial(true)}
            if(includeBurst)repeat(rounds){
                data class Operation(val op:Int,val value:Int=0,val expectedCommit:String?=null)
                val operations=fixtures.flatMap {raw->listOf(Operation(4))+raw.map {Operation(1,it.code)}+Operation(7,expectedCommit=raw)}
                val done=CountDownLatch(operations.size);val failure=AtomicReference<String?>(null)
                var delivered=0;var commits=0
                val batchStarted=SystemClock.elapsedRealtimeNanos()
                operations.forEachIndexed {index,operation->
                    val submitted=SystemClock.elapsedRealtimeNanos()
                    engine.command(SessionStamp(epoch,++revision),operation.op,operation.value){outcome->
                        try {
                            if(delivered++!=index)failure.compareAndSet(null,"Native callbacks changed order")
                            outcome.onSuccess {value->
                                metrics.duration("rime_burst_request_roundtrip",SystemClock.elapsedRealtimeNanos()-submitted)
                                if(value.commit.isNotEmpty())commits++
                                val valid=if(operation.expectedCommit==null)value.commit.isEmpty()else value.commit==operation.expectedCommit&&value.raw.isEmpty()
                                if(!valid)failure.compareAndSet(null,"Synthetic burst commit validation failed")
                            }.onFailure {failure.compareAndSet(null,"Native burst command failed")}
                        }finally {done.countDown()}
                    }
                }
                assertTrue("Native burst callback timeout",done.await(180,TimeUnit.SECONDS))
                assertTrue(failure.get()?:"Native burst validation failed",failure.get()==null)
                metrics.duration("rime_burst_batch_elapsed",SystemClock.elapsedRealtimeNanos()-batchStarted)
                metrics.count("rime_burst_submitted",operations.size);metrics.count("rime_burst_delivered",delivered)
                metrics.count("rime_burst_commit_count",commits)
                assertTrue("Native burst commit count mismatch",commits==fixtures.size)
            }
        }finally {engine.close()}
        return frames
    }

    private fun awaitFrame(action:((Result<EngineFrame>)->Unit)->Unit):EngineFrame {
        val done=CountDownLatch(1);val answer=AtomicReference<Result<EngineFrame>>()
        action {answer.set(it);done.countDown()}
        assertTrue("Native start/command callback timeout",done.await(180,TimeUnit.SECONDS))
        return answer.get().getOrElse {throw AssertionError("Native start/command failed")}
    }

    /** Separate preference namespace and no user's background image, without changing their settings. */
    private class RenderContext(base:Context):ContextThemeWrapper(base,R.style.ImeTheme) {
        private val names=mutableSetOf<String>()
        override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
            val scoped="typing_performance_diagnostic_$name";names.add(scoped)
            return super.getSharedPreferences(scoped,mode)
        }
        override fun getFilesDir()=File(super.getCacheDir(),"typing-performance-empty-render-fixture")
        fun clear(){names.forEach {super.deleteSharedPreferences(it)}}
    }

    private fun render(metrics:Metrics,frames:List<EngineFrame>,rounds:Int){
        assertTrue("Real engine render fixtures are missing",frames.isNotEmpty())
        instrumentation.runOnMainSync {
            val context=RenderContext(instrumentation.targetContext)
            context.getSharedPreferences("preferences",Context.MODE_PRIVATE).edit().clear()
                .putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).commit()
            val prefs=AppPrefs(context);val feedback=Feedback(context,prefs)
            val root=KeyboardRoot(context,prefs,feedback){}
            val width=context.resources.displayMetrics.widthPixels.coerceIn(320,1920)
            val height=root.dp(400).coerceIn(360,1600)
            val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
            fun layout(){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST));root.layout(0,0,width,root.measuredHeight)}
            fun views(view:View):Set<View> = Collections.newSetFromMap(IdentityHashMap<View,Boolean>()).apply {
                fun visit(value:View){add(value);if(value is ViewGroup)repeat(value.childCount){visit(value.getChildAt(it))}}
                visit(view)
            }
            try {
                root.keyboard(InputMode.ZH26,false)
                frames.forEach {root.frame(it);layout();root.draw(canvas)}
                val slot=root.getChildAt(1);val overlay=root.getChildAt(0)
                assertTrue("Candidate slot height changed",slot.layoutParams.height==root.dp(42))
                metrics.count("render_width_pixels",width);metrics.count("render_height_limit_pixels",height)
                metrics.count("render_fixture_frame_count",frames.size)
                var previous=views(slot)
                repeat(rounds*3){frames.forEach {frame->
                    var started=SystemClock.elapsedRealtimeNanos();root.frame(frame)
                    metrics.duration("root_frame_bind_cpu",SystemClock.elapsedRealtimeNanos()-started)
                    val current=views(slot);metrics.count("candidate_new_views",current.count {it !in previous});metrics.count("candidate_view_count",current.size);previous=current
                    started=SystemClock.elapsedRealtimeNanos();layout()
                    metrics.duration("root_measure_layout_cpu",SystemClock.elapsedRealtimeNanos()-started)
                    started=SystemClock.elapsedRealtimeNanos();slot.draw(canvas)
                    metrics.duration("candidate_software_draw_cpu",SystemClock.elapsedRealtimeNanos()-started)
                    started=SystemClock.elapsedRealtimeNanos();overlay.draw(canvas)
                    metrics.duration("overlay_software_draw_cpu",SystemClock.elapsedRealtimeNanos()-started)
                }}
                // Component CPU cost only. The unattached software Canvas has no presentation time.
                fun keys(view:View):List<KeyView> = if(view is KeyView)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {keys(view.getChildAt(it))}else emptyList()
                val key=keys(root).first {it.spec.action=="a"}
                repeat(rounds*12+1){sample->
                    val eventTime=SystemClock.uptimeMillis()
                    val down=MotionEvent.obtain(eventTime,eventTime,MotionEvent.ACTION_DOWN,key.width/2f,key.height/2f,0)
                    val cancel=MotionEvent.obtain(eventTime,eventTime,MotionEvent.ACTION_CANCEL,key.width/2f,key.height/2f,0)
                    try {
                        var started=SystemClock.elapsedRealtimeNanos();key.dispatchTouchEvent(down)
                        if(sample>0)metrics.duration("key_down_handler_cpu",SystemClock.elapsedRealtimeNanos()-started)
                        started=SystemClock.elapsedRealtimeNanos();key.draw(canvas)
                        if(sample>0)metrics.duration("key_software_draw_cpu",SystemClock.elapsedRealtimeNanos()-started)
                        key.dispatchTouchEvent(cancel)
                    }finally {down.recycle();cancel.recycle()}
                }
            }finally {root.dispose();feedback.close();bitmap.recycle();context.clear()}
        }
    }
}
