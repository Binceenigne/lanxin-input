package me.djyx.modularime

import android.os.Bundle
import android.os.SystemClock
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.Candidate
import me.djyx.modularime.core.PreeditMapping
import me.djyx.modularime.core.CorrectionMetadata
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.RimeNative
import me.djyx.modularime.resources.ResourceCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Actual JNI/dictionaries; isolated private schema. Does not type into or capture any host. */
@RunWith(AndroidJUnit4::class)
class PinyinDecoderAuditTest {
    @Test fun measureSyntheticDecoderCorpus(){
        val inst=InstrumentationRegistry.getInstrumentation();val args=InstrumentationRegistry.getArguments()
        assumeTrue("Explicit synthetic decoder audit only",args.getString("correctionAudit")=="true")
        val corpusName=args.getString("corpus","cases");require(corpusName in setOf("cases","heldout"))
        val corpus=inst.context.assets.open("correction-audit/$corpusName.json").bufferedReader().use {JSONObject(it.readText())}
        require(corpus.getBoolean("syntheticOnly"));val cases=corpus.getJSONArray("cases")
        val profile=args.getString("profile","native-private");require(profile.matches(Regex("[a-z0-9_-]{1,40}")))
        val feed=args.getString("feed","per-key");require(feed in setOf("per-key","append"))
        val verifyAcceptance=args.getString("verifyAcceptance")=="true"
        val output=File(inst.targetContext.filesDir,"pinyin-correction-audit/$profile.jsonl")
        require(!output.exists()){ "Refusing to overwrite an earlier decoder audit" }
        val context=ResourceTestFixtures.isolatedContext("pinyin-audit")
        try {
            val source=ResourceCatalog(inst.targetContext);val dest=ResourceCatalog(context)
            source.specs.filter {it.group in setOf("dictionary","grammar")}.forEach {spec->
                val from=source.installed(spec)?:error("Verified public dictionary/grammar fixture missing")
                val to=dest.destination(spec);to.parentFile?.mkdirs()
                runCatching {Os.link(from.absolutePath,to.absolutePath)}.getOrElse {from.copyTo(to)}
                check(dest.installed(spec)!=null)
            }
            val done=CountDownLatch(1);val outcome=AtomicReference<Result<Int>>()
            RimeEngine.withIsolatedRuntimeForTest(context,{
                val handle=RimeNative.createSession("modular_zh_private");check(handle!=0L)
                try {
                    for(index in 0 until cases.length()){
                        val case=cases.getJSONObject(index);val raw=case.getString("raw")
                        require(raw.all {it in 'a'..'z'||it=='\''})
                        RimeNative.command(handle,4,0);val began=SystemClock.elapsedRealtimeNanos()
                        val automatic=JSONArray()
                        val appended=if(feed=="append")RimeNative.appendSpelling(handle,raw)else null
                        if(appended==null)raw.forEach {val step=RimeNative.command(handle,1,it.code);if(step[3].isNotEmpty())automatic.put(step[3])}
                        else if(appended[3].isNotEmpty())automatic.put(appended[3])
                        val frame=RimeNative.command(handle,0,0)
                        val elapsed=SystemClock.elapsedRealtimeNanos()-began
                        val count=frame[7].toInt();val offset=8+count*2
                        val preview=EngineFrame(raw=frame[0],preedit=frame[1],preview=frame[2],
                            candidates=(0 until count).map {Candidate(frame[8+it*2],frame[9+it*2],it)},
                            selectionStart=frame.getOrNull(offset)?.toIntOrNull()?:0,
                            selectionEnd=frame.getOrNull(offset+1)?.toIntOrNull()?:0,
                            caret=frame.getOrNull(offset+2)?.toIntOrNull()?:0,
                            rawCaret=frame.getOrNull(offset+3)?.toIntOrNull()?:0)
                        val candidates=JSONArray();repeat(count){i->candidates.put(JSONObject().put("text",frame[8+i*2]).put("comment",frame[9+i*2]))}
                        val known=frame.getOrNull(offset+4)=="ce1"
                        val decoded=(0 until count).map {i->
                            val metadata=CorrectionMetadata.decode(if(known)frame.getOrNull(offset+5+i).orEmpty()else"",frame[0])
                            Candidate(frame[8+i*2],frame[9+i*2],i,corrections=metadata.edits,fullSpelling=metadata.fullSpelling)
                        }
                        val actual=preview.copy(candidates=decoded,nativeCorrectionMetadata=known)
                        val waves=JSONArray();PreeditMapping.correctedRanges(actual).forEach {waves.put(JSONArray(listOf(it.first,it.last)))}
                        val edits=JSONArray();PreeditMapping.decorations(actual).forEach {edits.put(JSONObject().put("kind",it.kind.name).put("start",it.start).put("end",it.end))}
                        val literal=RimeNative.command(handle,7,0)[3]
                        val row=JSONObject().put("case",case).put("method","native-jni-private-without-host-context")
                            .put("feed",feed).put("usedAppend",appended!=null)
                            .put("raw",frame[0]).put("preedit",frame[1]).put("preview",frame[2]).put("candidates",candidates)
                            .put("waves",waves).put("edits",edits).put("nativeMetadata",known).put("rawCommit",literal).put("committedDuringTyping",automatic).put("decodeTotalNs",elapsed)
                        if(verifyAcceptance&&count>0){
                            // A fresh private session prevents confirmed choices from influencing
                            // later measurements through session history, even with learning off.
                            val chosen=RimeNative.createSession("modular_zh_private");check(chosen!=0L)
                            try {
                                if(RimeNative.appendSpelling(chosen,raw)==null)raw.forEach {RimeNative.command(chosen,1,it.code)}
                                val before=RimeNative.command(chosen,0,0)
                                val selected=RimeNative.command(chosen,2,0)
                                row.put("acceptance",JSONObject().put("selected",if(before[7].toInt()>0)before[8]else"")
                                    .put("commit",selected[3]).put("remainingRaw",selected[0]).put("remainingPreedit",selected[1]))
                            }finally{RimeNative.destroySession(chosen)}
                        }
                        output.appendText(row.toString()+"\n")
                        if((index+1)%50==0)inst.sendStatus(2,Bundle().apply {putString("stream","DECODER AUDIT completed=${index+1}\n")})
                    }
                }finally{RimeNative.destroySession(handle)}
                cases.length()
            },{outcome.set(it);done.countDown()})
            assertTrue("Native corpus audit timed out",done.await(30,TimeUnit.MINUTES))
            assertEquals(cases.length(),outcome.get().getOrThrow())
        }finally{ResourceTestFixtures.cleanup(context)}
    }
}
