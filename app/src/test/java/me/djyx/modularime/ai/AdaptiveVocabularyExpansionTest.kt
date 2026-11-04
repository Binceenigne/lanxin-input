package me.djyx.modularime.ai

import me.djyx.modularime.data.VocabularyReviewStore.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class AdaptiveVocabularyExpansionTest {
    private data class Call(val emit:(CompletionClient.Event)->Unit) {
        fun words(vararg words:String)=emit(CompletionClient.Event.Text(JSONObject().put("words",JSONArray(words.map {JSONObject().put("word",it).put("language","zh")})).toString(),true))
        fun limited(wait:Long=160)=emit(CompletionClient.Event.Error("TPM/RPM限流",429,wait,true,true))
    }
    private class Fixture {
        val calls=LinkedBlockingQueue<Call>();val events=LinkedBlockingQueue<VocabularyExpansionClient.Event>()
        val client=VocabularyExpansionClient({object:VocabularyExpansionClient.Transport {
            override fun request(config:CompletionClient.Config,work:CompletionClient.Work,emit:(CompletionClient.Event)->Unit){calls.add(Call(emit))}
            override fun cancel()=Unit
            override fun close()=Unit
        }},System::currentTimeMillis,20)
        val seed=WordCount("联调线索",count=3,isNew=true)
        val evidence=listOf(seed,WordCount("接口契约",count=3,isNew=true),WordCount("联调观测",count=3,isNew=true))
        val scenes=(1..6).map {Scene("scene_$it","场景$it","专用场景",evidence.map {it.word})}
        val cp=Checkpoint("run_adaptive","period", "expansion",evidence,scenes=scenes,startedAt=System.currentTimeMillis(),updatedAt=System.currentTimeMillis())
        val request=VocabularyExpansionClient.Request("period",evidence)
        fun start(checkpoint:Checkpoint=cp,request:VocabularyExpansionClient.Request=this.request){client.start(CompletionClient.Config("https://fixture.invalid/v1","synthetic-fixture","unknown"),request,checkpoint){events.add(it)}}
        fun call():Call=calls.poll(4,TimeUnit.SECONDS)?:error("missing request")
        inline fun <reified T:VocabularyExpansionClient.Event> event(predicate:(T)->Boolean={true}):T {
            val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(4)
            while(System.nanoTime()<end){val e=events.poll(20,TimeUnit.MILLISECONDS);if(e is T&&predicate(e))return e};error("missing event ${T::class.java.simpleName}")
        }
    }
    @Test fun defaultTenCapDispatchesActualSixScenesAndSameWindowLimitOnlyHalvesOnce() {
        val f=Fixture()
        try {
            assertEquals(10,f.request.parallelism);f.start();val running=(1..6).map {f.call()}
            assertNull(f.calls.poll(40,TimeUnit.MILLISECONDS))
            running[0].limited(240);running[1].limited(240)
            val waiting=f.event<VocabularyExpansionClient.Event.Progress>{it.stage=="waiting"&&it.retryAttempt==2}
            assertEquals(5,waiting.parallelism);assertEquals(4,waiting.activeRequests)
            assertTrue(waiting.retryAt>System.currentTimeMillis());assertNull(f.calls.poll(70,TimeUnit.MILLISECONDS))
            for(i in 2..5)running[i].words("保留术语$i")
            val retryOne=f.call();val retryTwo=f.call()
            retryOne.words("恢复词一");retryTwo.words("恢复词二")
            val done=f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(6,done.completedSceneIds.size);assertEquals(6,done.candidates.size);assertEquals(2,done.retryAttempt)
            assertTrue(done.parallelism>5);assertEquals(0L,done.retryAt)
            running[0].words("旧尝试迟到");assertNull(f.calls.poll(80,TimeUnit.MILLISECONDS))
        }finally {f.client.close()}
    }
    @Test fun pausingDuringCooldownPersistsRetryStateAndNeverDispatchesDelayedWork() {
        val f=Fixture()
        try {
            val cp=f.cp.copy(scenes=f.scenes.take(1));f.start(cp);f.call().limited(180)
            f.event<VocabularyExpansionClient.Event.Progress>{it.stage=="waiting"};f.client.pause()
            val paused=f.event<VocabularyExpansionClient.Event.Paused>().checkpoint
            assertEquals(5,paused.parallelism);assertEquals(1,paused.retryAttempt);assertTrue(paused.retryAt>0)
            assertNull(f.calls.poll(300,TimeUnit.MILLISECONDS))
            f.start(paused);f.call().words("等待后完成")
            assertEquals("等待后完成",f.event<VocabularyExpansionClient.Event.Completed>().checkpoint.candidates.single().word)
        }finally {f.client.close()}
    }
    @Test fun inventoryFilterRunsBeforeSceneCheckpointAndCrossSceneNormalizationDedupes() {
        val f=Fixture()
        try {
            f.start(f.cp.copy(scenes=f.scenes.take(2)),f.request.copy(keepNovel={list->list.filterNot {it.word=="基础词"}}))
            val first=f.call();val next=f.call();first.words("基础词","新专用词");next.words("新专用词","第二专用词")
            val done=f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertEquals(setOf("新专用词","第二专用词"),done.candidates.map {it.word}.toSet());assertEquals(2,done.duplicateCount)
        }finally {f.client.close()}
    }
    @Test fun onlyFrequencyChangesProduceNoNetworkAndNoInventedScenes() {
        val f=Fixture()
        try {
            val known=f.seed.copy(isNew=false)
            f.start(f.cp.copy(stage="analysis",words=listOf(known),scenes=emptyList()),f.request.copy(words=listOf(known)))
            val done=f.event<VocabularyExpansionClient.Event.Completed>().checkpoint
            assertTrue(done.scenes.isEmpty());assertTrue(done.candidates.isEmpty());assertNull(f.calls.poll(80,TimeUnit.MILLISECONDS))
        }finally {f.client.close()}
    }
    @Test fun sceneParserRejectsHighFrequencyOnlyEvidenceAndAllowsEmptyReport() {
        val terms=listOf(WordCount("日常问候",count=100),WordCount("前后端联调",count=1,isNew=true))
        assertThrows(IllegalArgumentException::class.java){VocabularyExpansionClient.parseScenes("""{"scenes":[{"title":"日常聊天","description":"普通问候","seeds":["日常问候"]}]}""",terms,emptyList(),6,1)}
        assertTrue(VocabularyExpansionClient.parseScenes("{\"scenes\":[]}",terms,emptyList(),6,1).isEmpty())
    }
}
