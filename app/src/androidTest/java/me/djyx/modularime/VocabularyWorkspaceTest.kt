package me.djyx.modularime

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.VocabularyExpansionClient
import me.djyx.modularime.data.*
import me.djyx.modularime.settings.VocabularyWorkspace
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Synthetic HTTP-model stand-in, real controller, encrypted stores, lifecycle and callbacks. */
@RunWith(AndroidJUnit4::class)
class VocabularyWorkspaceTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=inst.runOnMainSync(action)
    private fun waitFor(label:String,condition:()->Boolean){val until=SystemClock.uptimeMillis()+12000;while(SystemClock.uptimeMillis()<until){if(condition())return;SystemClock.sleep(20)};fail(label)}
    private data class Request(val work:CompletionClient.Work,val emit:(CompletionClient.Event)->Unit){fun reply(text:String)=emit(CompletionClient.Event.Text(text,true))}
    private fun fixture(action:(VocabularyWorkspace,PersonalLexicon,VocabularyReviewStore,LinkedBlockingQueue<Request>,AtomicBoolean,LinkedBlockingQueue<JSONObject>)->Unit){
        val context=ResourceTestFixtures.isolatedContext("vocabulary-workspace");val prefs=AppPrefs(context);val secret=SecretStore(context)
        prefs.put("apiBase","https://offline.fixture.invalid/v1");prefs.put("model","qwen3.7-flash");prefs.put("aiReasoningFormat","dashscope");prefs.put("learning",true)
        secret.put("apiKey","synthetic-controller-fixture")
        val permission=AtomicBoolean(true);val requests=LinkedBlockingQueue<Request>();val acknowledgements=LinkedBlockingQueue<JSONObject>()
        val client=VocabularyExpansionClient({object:VocabularyExpansionClient.Transport {
            override fun request(config:CompletionClient.Config,work:CompletionClient.Work,emit:(CompletionClient.Event)->Unit){requests.add(Request(work,emit))}
            override fun cancel()=Unit
            override fun close()=Unit
        }},System::currentTimeMillis)
        val review=VocabularyReviewStore(context);val words=PersonalLexicon(prefs);lateinit var controller:VocabularyWorkspace
        main {controller=VocabularyWorkspace(context,prefs,secret,{permission.get()},{},{},{acknowledgements.add(it)},client);controller.onResume();controller.handle(JSONObject().put("action","openVocabulary"))}
        try {action(controller,words,review,requests,permission,acknowledgements)}finally {main {controller.close()};review.flush();SystemClock.sleep(100);ResourceTestFixtures.cleanup(context)}
    }
    private fun start(controller:VocabularyWorkspace,review:VocabularyReviewStore){review.recordConfirmed("软件工程","local",true);val id=review.snapshot().current.id;main {controller.handle(JSONObject().put("action","startVocabularyExpansion").put("periodId",id))}}
    private fun scenes()=JSONObject().put("scenes",JSONArray().put(JSONObject().put("title","软件协作").put("description","软件工作中的协作词语").put("seeds",JSONArray(listOf("软件工程"))))).toString()
    private fun words()=JSONObject().put("words",JSONArray().put(JSONObject().put("word","前后端联调").put("language","zh"))).toString()
    @Test fun explicitReviewUsesHighestDepthAndAutomaticallySavesTheValidatedBatch()=fixture {controller,lexicon,review,requests,_,_->
        start(controller,review)
        val analysis=requests.poll(10,TimeUnit.SECONDS)?:error("No explicit analysis request")
        assertEquals("high",analysis.work.thinking);analysis.reply(scenes())
        val expansion=requests.poll(10,TimeUnit.SECONDS)?:error("No scene expansion request");expansion.reply(words())
        waitFor("Automatic vocabulary save did not finish"){review.snapshot().checkpoint?.stage=="complete"}
        assertTrue(lexicon.contains("前后端联调"));assertEquals("ai",lexicon.sourceOf(lexicon.items().single {it.word=="前后端联调"}.id))
        assertTrue(review.snapshot().checkpoint!!.candidates.single().accepted);assertNull(requests.poll(100,TimeUnit.MILLISECONDS))
    }
    @Test fun explicitWordAddAcknowledgesPersistenceAndNeverCallsTheModel()=fixture {controller,lexicon,_,requests,_,acks->
        main {controller.handle(JSONObject().put("action","addVocabularyWords").put("text","蓝心").put("requestId","quick_one"))}
        val first=acks.poll(10,TimeUnit.SECONDS)?:error("No persistence acknowledgement")
        assertTrue(first.getBoolean("success"));assertEquals("quick_one",first.getString("id"));assertTrue(lexicon.contains("蓝心"))
        main {controller.handle(JSONObject().put("action","addVocabularyWords").put("text","蓝心").put("requestId","quick_two"))}
        assertTrue(acks.poll(10,TimeUnit.SECONDS)!!.getBoolean("success"));assertEquals(1,lexicon.items().size);assertTrue(requests.isEmpty())
    }
    @Test fun leavingThePagePausesWithoutAcceptingLateOutputAndCanResume()=fixture {controller,lexicon,review,requests,permission,_->
        start(controller,review);requests.poll(10,TimeUnit.SECONDS)!!.reply(scenes());val old=requests.poll(10,TimeUnit.SECONDS)!!
        main {controller.onPause()}
        waitFor("Pause checkpoint missing"){review.snapshot().checkpoint?.stage=="paused"}
        old.reply(words());SystemClock.sleep(100);assertFalse(lexicon.contains("前后端联调"))
        main {controller.onResume();controller.handle(JSONObject().put("action","resumeVocabularyExpansion"))}
        val resumed=requests.poll(10,TimeUnit.SECONDS)?:error("No resumed scene request")
        permission.set(false);main {controller.settingsChanged()};resumed.reply(words())
        waitFor("Revoked run did not pause"){review.snapshot().checkpoint?.stage=="paused"}
        assertFalse(lexicon.contains("前后端联调"));assertTrue(review.snapshot().expanded.none {it.accepted})
    }
}
