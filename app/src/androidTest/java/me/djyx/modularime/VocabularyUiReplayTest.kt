package me.djyx.modularime

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.VocabularyExpansionClient
import me.djyx.modularime.core.ThemeTokens
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.ExternalLexiconStore
import me.djyx.modularime.data.PersonalLexicon
import me.djyx.modularime.data.PhraseStore
import me.djyx.modularime.data.VocabularyReviewStore
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.VocabularyWorkspace
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Opt-in production Vue/WebMessageListener replay. Only fixed synthetic words/TSV are added.
 * Existing stores/preferences are restored; this test never requests a model response. */
@RunWith(AndroidJUnit4::class)
class VocabularyUiReplayTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val worker=Executors.newSingleThreadExecutor {action->Thread(action,"vocabulary-ui-fixtures")}
    private val guarded=Collections.newSetFromMap(IdentityHashMap<MainActivity,Boolean>())
    private val factories=AtomicInteger();private val requests=AtomicInteger()
    private val evidence=JSONObject().put("complete",false).put("syntheticWords",JSONArray(listOf("蓝心","工作流")))
    private val screenshots=mutableListOf<String>()
    private lateinit var directory:File
    private var visualId=0L
    private fun <T> disk(action:()->T):T=worker.submit(Callable(action)).get(30,TimeUnit.SECONDS)
    private fun descendants(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))}
    private fun web(activity:MainActivity)=descendants(activity.window.decorView).filterIsInstance<WebView>().single()
    private fun evaluate(scenario:ActivityScenario<MainActivity>,script:String):String {
        val result=AtomicReference<String>();val done=CountDownLatch(1)
        scenario.onActivity {activity->
            val view=web(activity)
            assertEquals("https://appassets.androidplatform.net/assets/settings/index.html",view.url?.substringBefore('#'))
            view.evaluateJavascript(script){result.set(it);done.countDown()}
        }
        assertTrue("Production WebView did not answer",done.await(10,TimeUnit.SECONDS));return result.get()?:"null"
    }
    private fun boolean(scenario:ActivityScenario<MainActivity>,expression:String)=evaluate(scenario,"Boolean(($expression))")=="true"
    private fun run(scenario:ActivityScenario<MainActivity>,body:String){assertEquals("Production DOM action failed","true",evaluate(scenario,"(()=>{$body;return true})()"))}
    private fun inspect(scenario:ActivityScenario<MainActivity>,expression:String):JSONObject {
        val result=JSONTokener(evaluate(scenario,"JSON.stringify(($expression))")).nextValue() as? String?:error("No bounded DOM inspection")
        return JSONObject(result)
    }
    private fun waitFor(label:String,timeout:Long=20_000,condition:()->Boolean){
        val end=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<end){if(condition())return;SystemClock.sleep(60)}
        fail("Timed out: $label")
    }
    private fun dom(scenario:ActivityScenario<MainActivity>,selector:String)=waitFor("real DOM $selector"){
        boolean(scenario,"!!document.querySelector(${JSONObject.quote(selector)})&&!document.querySelector('.page-forward-leave-active,.page-back-leave-active')")
    }
    private fun click(scenario:ActivityScenario<MainActivity>,selector:String){
        run(scenario,"const e=document.querySelector(${JSONObject.quote(selector)});if(!e||e.disabled)throw Error('Required control is unavailable');e.click()")
    }
    private fun route(scenario:ActivityScenario<MainActivity>,hash:String,selector:String){
        run(scenario,"location.hash=${JSONObject.quote(hash)}");dom(scenario,selector)
    }
    private fun bridge(scenario:ActivityScenario<MainActivity>,data:JSONObject){
        run(scenario,"window.Jiayu.postMessage(${JSONObject.quote(data.toString())})")
    }
    private fun ready(scenario:ActivityScenario<MainActivity>){
        waitFor("actual local settings document"){
            var local=false;scenario.onActivity {local=descendants(it.window.decorView).filterIsInstance<WebView>().singleOrNull()?.url?.substringBefore('#')=="https://appassets.androidplatform.net/assets/settings/index.html"};local
        }
        dom(scenario,".app-shell")
        assertTrue(boolean(scenario,"typeof window.Jiayu?.postMessage==='function'"))
        // Observe the real native snapshots; never synthesize or alter a published state.
        run(scenario,"if(!window.__vocabularyReplayReceive){const receive=window.onNativeState;window.__vocabularyReplayReceive=receive;window.onNativeState=next=>{window.__vocabularyReplayNative=next;receive(next)}}")
        bridge(scenario,JSONObject().put("action","ready"))
        waitFor("unmodified production snapshot"){boolean(scenario,"!!window.__vocabularyReplayNative?.prefs")}
        scenario.onActivity {activity->
            if(guarded.add(activity)){
                val workspace=MainActivity::class.java.getDeclaredField("vocabulary").apply {isAccessible=true}.get(activity) as VocabularyWorkspace
                val field=VocabularyWorkspace::class.java.getDeclaredField("expansion").apply {isAccessible=true}
                (field.get(workspace) as VocabularyExpansionClient).close()
                // A fail-closed transport counter, not a model fixture. No request is expected.
                field.set(workspace,VocabularyExpansionClient({
                    factories.incrementAndGet()
                    object:VocabularyExpansionClient.Transport {
                        override fun request(config:CompletionClient.Config,work:CompletionClient.Work,emit:(CompletionClient.Event)->Unit){requests.incrementAndGet();emit(CompletionClient.Event.Error("Offline UI replay blocked an unexpected model request"))}
                        override fun cancel(){}
                        override fun close(){}
                    }
                },System::currentTimeMillis))
            }
        }
    }
    private fun reportReplay(active:ActivityScenario<MainActivity>,personal:PersonalLexicon,review:VocabularyReviewStore) {
        disk {personal.addWords((1..120).map {"滚动词条$it"},"manual",true);review.recordAdded((1..160).map {"领域新增$it"},"manual",true);review.snapshot()}
        route(active,"#/settings/vocabulary",".vocabulary-studio");hideKeyboard(active)
        click(active,".vocab-tabs button:nth-child(1)")
        bridge(active,JSONObject().put("action","queryVocabulary").put("source","all").put("limit",100))
        waitFor("bounded personal component overflow"){boolean(active,"(()=>{const p=document.querySelector('.vocab-items');return p&&p.scrollHeight>p.clientHeight+40&&document.querySelectorAll('.vocab-word').length===100})()")}
        run(active,"document.querySelector('.vocab-items').scrollTop=180")
        click(active,".vocab-tabs button:nth-child(3)");click(active,".vocab-tabs button:nth-child(1)")
        assertTrue("Personal scroll position lost after category switch",boolean(active,"document.querySelector('.vocab-items').scrollTop>=170"))
        screenshot(active,"11-personal-component-scroll");horizontalFit(active,"personal-component-scroll")
        click(active,".vocab-tabs button:nth-child(3)");click(active,".review-tabs button:nth-child(1)")
        waitFor("real new-word aggregate overflow"){boolean(active,"(()=>{const p=[...document.querySelectorAll('.review-word-list')].find(e=>e.getClientRects().length);return p&&p.scrollHeight>p.clientHeight+40})()")}
        run(active,"[...document.querySelectorAll('.review-word-list')].find(e=>e.getClientRects().length).scrollTop=180")
        click(active,".review-tabs button:nth-child(2)");click(active,".review-tabs button:nth-child(1)")
        assertTrue("New-word scroll position lost",boolean(active,"[...document.querySelectorAll('.review-word-list')].find(e=>e.getClientRects().length).scrollTop>=170"))
        assertFalse("Readonly statistics exposed destructive word buttons",boolean(active,"!!document.querySelector('.review-word button')"))
        val reportId=disk {
            val cp=review.beginReview(review.snapshot().current.id)
            val titles=listOf("接口联调","自动化测试","服务部署","词库维护","界面排版","模型连接")
            val scenes=titles.mapIndexed {i,title->VocabularyReviewStore.Scene("replay_scene_$i",title,"固定测试词语对应的场景范围",listOf(cp.words.first {it.isNew}.word),System.currentTimeMillis())}
            val terms=(0 until 120).map {VocabularyReviewStore.Candidate("报告拓词$it","zh",scenes[it/20].id)}
            val complete=cp.copy(stage="expansion",scenes=scenes,completedSceneIds=scenes.map {it.id},candidates=terms,duplicateCount=73)
            review.saveCheckpoint(complete);personal.addWords(terms.map {it.word},"ai",true);review.finishReview(complete,terms.map {it.word});cp.runId
        }
        bridge(active,JSONObject().put("action","refreshVocabularyReview"))
        waitFor("saved report projection"){boolean(active,"window.__vocabularyReplayNative.vocabularyReview?.checkpoint?.runId===${JSONObject.quote(reportId)}&&window.__vocabularyReplayNative.vocabularyReview?.checkpoint?.stage==='complete'")}
        click(active,".review-job-actions .button.secondary");dom(active,".vocabulary-report")
        waitFor("standalone real report"){boolean(active,"location.hash.startsWith('#/settings/vocabulary-report')&&document.querySelectorAll('.report-scene-card').length===6&&document.querySelectorAll('.report-word').length===80")}
        run(active,"document.querySelector('.report-scenes').scrollIntoView({block:'start'})")
        screenshot(active,"12-report-six-scenes-landscape");horizontalFit(active,"report-landscape")
        click(active,".report-pagination button:last-child")
        waitFor("actual second report page"){boolean(active,"window.__vocabularyReplayNative.vocabularyReport?.offset===80&&document.querySelectorAll('.report-word').length===40")}
        click(active,".report-pagination button:first-child")
        waitFor("report first page restored"){boolean(active,"window.__vocabularyReplayNative.vocabularyReport?.offset===0")}
        run(active,"document.querySelector('.report-word').dispatchEvent(new PointerEvent('pointerdown',{button:0,clientX:20,clientY:20,bubbles:true}))")
        dom(active,"dialog[open] .delete-actions .button.danger")
        assertTrue("Long press must await explicit confirmation",disk {personal.contains("报告拓词0")})
        click(active,"dialog[open] .delete-actions .button.danger")
        waitFor("derived word deletion saved"){boolean(active,"!document.querySelector('dialog[open]')&&window.__vocabularyReplayNative.vocabularyReport?.totalCandidateCount===119")}
        assertFalse(disk {personal.contains("报告拓词0")})
        val aggregates=disk {review.snapshot().current}
        run(active,"document.querySelector('.report-scene-card').dispatchEvent(new PointerEvent('pointerdown',{button:0,clientX:20,clientY:20,bubbles:true}))")
        dom(active,"dialog[open] .delete-actions .button.danger");click(active,"dialog[open] .delete-actions .button.danger")
        waitFor("scene deletion saved in current report"){boolean(active,"!document.querySelector('dialog[open]')&&document.querySelectorAll('.report-scene-card').length===5&&window.__vocabularyReplayNative.vocabularyReport?.totalCandidateCount===100")}
        disk {assertEquals(aggregates,review.snapshot().current);assertFalse(personal.contains("报告拓词1"));assertTrue(personal.contains("报告拓词20"));assertTrue(personal.contains("滚动词条1"))}
        active.onActivity {it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        waitFor("report portrait recreation"){var ok=false;active.onActivity {ok=it.resources.configuration.orientation==Configuration.ORIENTATION_PORTRAIT};ok};ready(active)
        route(active,"#/settings/vocabulary-report",".vocabulary-report")
        waitFor("persisted report after Activity recreation"){boolean(active,"document.querySelectorAll('.report-scene-card').length===5&&window.__vocabularyReplayNative.vocabularyReport?.totalCandidateCount===100")}
        run(active,"document.querySelector('.report-scenes').scrollIntoView({block:'start'})")
        screenshot(active,"13-report-scenes-portrait");horizontalFit(active,"report-portrait")
        click(active,".report-return");dom(active,".vocabulary-studio")
        click(active,".vocab-tabs button:nth-child(3)");dom(active,".review-history-scroll>button")
        click(active,".review-history-scroll>button");dom(active,".vocabulary-report")
        waitFor("durable historical report reopened"){boolean(active,"window.__vocabularyReplayNative.vocabularyReport?.runId===${JSONObject.quote(reportId)}&&document.querySelectorAll('.report-scene-card').length===5")}
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);dom(active,".vocabulary-studio")
        click(active,".vocab-tabs button:nth-child(3)");click(active,".review-tabs button:nth-child(3)")
        click(active,".review-scene");dom(active,"dialog[open] .review-scene-words>button")
        run(active,"document.querySelector('dialog[open] .review-scene-words>button').dispatchEvent(new PointerEvent('pointerdown',{button:0,clientX:20,clientY:20,bubbles:true}))")
        dom(active,"dialog[open] .delete-actions .button.danger");click(active,"dialog[open] .delete-actions .button.danger")
        waitFor("index word deletion updated expanded history"){boolean(active,"document.querySelectorAll('dialog[open]').length===1&&window.__vocabularyReplayNative.vocabularyReview?.totalExpandedCount===99")}
        closeModal(active)
        run(active,"document.querySelector('.review-scene').dispatchEvent(new PointerEvent('pointerdown',{button:0,clientX:20,clientY:20,bubbles:true}))")
        dom(active,"dialog[open] .delete-actions .button.danger");click(active,"dialog[open] .delete-actions .button.danger")
        waitFor("index scene deletion updated report and lexicon"){boolean(active,"!document.querySelector('dialog[open]')&&document.querySelectorAll('.review-scene').length===4&&window.__vocabularyReplayNative.vocabularyReview?.totalExpandedCount===80")}
        disk {assertEquals(aggregates,review.snapshot().current);assertEquals(80,review.snapshot().reports.single().candidates.size)}
        evidence.put("reportComponentScroll",true).put("reportHistory",true).put("reportPagination",true).put("derivedDeletePreservesAggregates",true).put("sceneIndexLongPress",true).put("reportAndroidBack",true)
    }
    private fun ime(scenario:ActivityScenario<MainActivity>):Boolean {
        var shown=false;scenario.onActivity {shown=ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true};return shown
    }
    private fun hideKeyboard(scenario:ActivityScenario<MainActivity>){
        run(scenario,"document.activeElement?.blur?.()")
        scenario.onActivity {it.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(web(it).windowToken,0)}
        waitFor("real keyboard hidden"){!ime(scenario)}
    }
    private fun visual(scenario:ActivityScenario<MainActivity>){
        val done=CountDownLatch(1)
        scenario.onActivity {activity->
            val view=web(activity);assertTrue(view.isShown&&view.width>0&&view.height>0)
            view.postVisualStateCallback(++visualId,object:WebView.VisualStateCallback(){override fun onComplete(requestId:Long){view.invalidate();view.postOnAnimation {view.postOnAnimation {done.countDown()}}}});view.invalidate()
        }
        assertTrue("Compositor did not present the production WebView",done.await(10,TimeUnit.SECONDS));instrumentation.waitForIdleSync()
    }
    private fun screenshot(scenario:ActivityScenario<MainActivity>,name:String){
        visual(scenario)
        // A visual-state callback precedes SurfaceFlinger presenting that buffer.
        SystemClock.sleep(250)
        val bitmap=instrumentation.uiAutomation.takeScreenshot()?:error("Native screenshot is unavailable")
        File(directory,"$name.png").outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
        screenshots+="$name.png";writeEvidence()
    }
    private fun writeEvidence(){
        evidence.put("screenshots",JSONArray(screenshots)).put("expansionTransportCreations",factories.get()).put("expansionRequests",requests.get())
        File(directory,"summary.json").writeText(evidence.toString(2))
    }
    private fun horizontalFit(scenario:ActivityScenario<MainActivity>,label:String){
        val layout=inspect(scenario,"(()=>{const selectors=['.app-topbar','.vocabulary-studio','.vocab-tabs','.vocab-filters','.vocab-items','.vocab-pagination','.vocab-external-list','.vocabulary-review','.report-cover','.report-word-scroll','.report-scene-grid','dialog[open]','.vocab-quick-add'];return {width:innerWidth,scroll:document.documentElement.scrollWidth,items:selectors.flatMap(selector=>[...document.querySelectorAll(selector)].filter(e=>e.getClientRects().length&&!e.closest('[inert]')).map(e=>{const r=e.getBoundingClientRect();return {selector,left:r.left,right:r.right,client:e.clientWidth,scroll:e.scrollWidth}}))}})()")
        evidence.put("layout-$label",layout);writeEvidence()
        assertTrue("Horizontal document overflow: $label",layout.getInt("scroll")<=layout.getInt("width")+1)
        val items=layout.getJSONArray("items")
        for(i in 0 until items.length()){
            val item=items.getJSONObject(i)
            assertTrue("A control left the horizontal viewport: $label ${item.getString("selector")}",item.getDouble("left")>=-1&&item.getDouble("right")<=layout.getInt("width")+1)
            assertTrue("A control has hidden horizontal content: $label ${item.getString("selector")}",item.getInt("scroll")<=item.getInt("client")+2)
        }
    }
    private fun tab(scenario:ActivityScenario<MainActivity>,index:Int){
        click(scenario,".studio-tabs button:nth-child(${index+1})")
        waitFor("appearance tab $index"){boolean(scenario,"document.querySelectorAll('.studio-tabs button')[$index]?.getAttribute('aria-pressed')==='true'&&Math.abs(document.querySelector('.studio-snap').scrollLeft-document.querySelector('.studio-snap').clientWidth*$index)<3")}
    }
    private fun palettes(scenario:ActivityScenario<MainActivity>):JSONObject=inspect(scenario,"""
        (()=>{const native=window.__vocabularyReplayNative;const rgb=hex=>{const c=hex.replace('#','');return `rgb(${"$"}{parseInt(c.slice(0,2),16)}, ${"$"}{parseInt(c.slice(2,4),16)}, ${"$"}{parseInt(c.slice(4,6),16)})`};return {cards:[...document.querySelectorAll('.theme-choice')].map(button=>{const name=button.querySelector('.theme-name').textContent,theme=native.themes.find(t=>t.title===name),sample=button.querySelector('.palette-sample'),r=sample.getBoundingClientRect();return {name,width:r.width,height:r.height,background:getComputedStyle(sample).backgroundColor,expectedBackground:rgb(theme.colors.canvas),font:getComputedStyle(button.querySelector('.palette-letter')).fontFamily,accents:[...sample.querySelectorAll('[data-color-slot]')].map(e=>{const s=getComputedStyle(e),b=e.getBoundingClientRect();return {slot:e.dataset.colorSlot,color:s.backgroundColor,expected:rgb(theme.colors[e.dataset.colorSlot]),width:b.width,height:b.height,left:b.left-r.left,top:b.top-r.top,opacity:s.opacity,image:s.backgroundImage,filter:s.filter,transform:s.transform}})}})}})()
    """.trimIndent())
    private fun checkPalettes(actual:JSONObject,baseline:JSONObject?=null){
        val cards=actual.getJSONArray("cards");assertEquals(8,cards.length())
        for(i in 0 until cards.length()){
            val card=cards.getJSONObject(i);assertEquals(card.getString("expectedBackground"),card.getString("background"))
            val accents=card.getJSONArray("accents");assertEquals(2,accents.length())
            assertEquals(listOf("accent","accent2"),(0..1).map {accents.getJSONObject(it).getString("slot")})
            for(j in 0..1){val color=accents.getJSONObject(j)
                assertEquals(color.getString("expected"),color.getString("color"));assertEquals("1",color.getString("opacity"))
                for(key in listOf("image","filter","transform"))assertEquals("none",color.getString(key))
                assertTrue(color.getDouble("width")>=12&&color.getDouble("height")>=8)
            }
            assertEquals(accents.getJSONObject(0).getDouble("width"),accents.getJSONObject(1).getDouble("width"),1.1)
            if(baseline!=null){val old=baseline.getJSONArray("cards").getJSONObject(i)
                assertEquals(old.getString("name"),card.getString("name"));assertEquals(old.getString("font"),card.getString("font"))
                for(key in listOf("width","height"))assertEquals("Texture changed card $key",old.getDouble(key),card.getDouble(key),1.1)
                for(j in 0..1){val before=old.getJSONArray("accents").getJSONObject(j);val after=accents.getJSONObject(j)
                    assertEquals(before.getString("color"),after.getString("color"))
                    for(key in listOf("width","height","left","top"))assertEquals("Texture changed accent $key",before.getDouble(key),after.getDouble(key),1.1)
                }
            }
        }
    }
    private fun tap(scenario:ActivityScenario<MainActivity>,selector:String){
        run(scenario,"document.querySelector(${JSONObject.quote(selector)}).scrollIntoView({block:'nearest'})")
        val point=inspect(scenario,"(()=>{const r=document.querySelector(${JSONObject.quote(selector)}).getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,width:innerWidth,height:innerHeight}})()")
        assertTrue("Input tap is outside the WebView",point.getDouble("x") in 0.0..point.getDouble("width")&&point.getDouble("y") in 0.0..point.getDouble("height"))
        var x=0f;var y=0f
        scenario.onActivity {val view=web(it);val location=IntArray(2);view.getLocationOnScreen(location);val scale=view.width/point.getDouble("width");x=(location[0]+point.getDouble("x")*scale).toFloat();y=(location[1]+point.getDouble("y")*scale).toFloat()}
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
            try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
        }
    }
    private fun openAdding(scenario:ActivityScenario<MainActivity>){
        click(scenario,".vocab-heading>.button");dom(scenario,"dialog[open] .vocab-quick-add input")
        // The dialog has entered the DOM before Android has necessarily presented its new bounds.
        visual(scenario);tap(scenario,".vocab-quick-add input")
        waitFor("quick-add input is focused"){boolean(scenario,"document.activeElement===document.querySelector('.vocab-quick-add input')")}
        waitFor("actual native keyboard at add-word dialog"){ime(scenario)}
    }
    private fun modalFit(scenario:ActivityScenario<MainActivity>,label:String){
        val fit=inspect(scenario,"""
          (()=>{const dialog=document.querySelector('dialog[open]'),input=dialog?.querySelector('.vocab-quick-add input'),close=dialog?.querySelector('.modal-header>button'),v=visualViewport;const rect=e=>{const r=e.getBoundingClientRect();return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,width:r.width,height:r.height}};const r=input.getBoundingClientRect();return {viewport:{left:v?.offsetLeft??0,top:v?.offsetTop??0,width:v?.width??innerWidth,height:v?.height??innerHeight},dialog:rect(dialog),input:rect(input),close:rect(close),focused:document.activeElement===input,hit:document.elementFromPoint(r.left+r.width/2,r.top+r.height/2)===input,dialogs:document.querySelectorAll('dialog[open]').length}})()
        """.trimIndent())
        evidence.put("modal-$label",fit);writeEvidence()
        assertEquals(1,fit.getInt("dialogs"));assertTrue(fit.getBoolean("focused"));assertTrue("Input is covered: $label",fit.getBoolean("hit"))
        val viewport=fit.getJSONObject("viewport")
        for(key in listOf("dialog","input","close")){
            val rect=fit.getJSONObject(key)
            assertTrue("Modal control left visible viewport: $label $key",rect.getDouble("left")>=viewport.getDouble("left")-1&&rect.getDouble("right")<=viewport.getDouble("left")+viewport.getDouble("width")+1&&rect.getDouble("top")>=viewport.getDouble("top")-1&&rect.getDouble("bottom")<=viewport.getDouble("top")+viewport.getDouble("height")+1)
        }
        assertTrue(fit.getJSONObject("input").getDouble("width")>=100&&fit.getJSONObject("input").getDouble("height")>=30)
        assertTrue("First saved-word chip is clipped: $label",boolean(scenario,"(()=>{const chip=document.querySelector('.vocab-added>.saved'),body=chip?.closest('.modal-body');if(!chip)return true;const r=chip.getBoundingClientRect(),b=body.getBoundingClientRect();return r.top>=b.top-1&&r.bottom<=b.bottom+1})()"))
        horizontalFit(scenario,label)
    }
    private fun closeModal(scenario:ActivityScenario<MainActivity>){click(scenario,"dialog[open] .modal-header>button");waitFor("dialog closed"){boolean(scenario,"!document.querySelector('dialog[open]')")}}
    private fun put(editor:SharedPreferences.Editor,key:String,value:Any?){when(value){
        null->editor.remove(key);is String->editor.putString(key,value);is Boolean->editor.putBoolean(key,value);is Int->editor.putInt(key,value);is Long->editor.putLong(key,value);is Float->editor.putFloat(key,value)
        is Set<*>->editor.putStringSet(key,value.filterIsInstance<String>().toSet());else->error("Unsupported preference type")
    }}
    private fun canonical(value:Any?):String=when(value){
        null,JSONObject.NULL->"null"
        is JSONObject->value.keys().asSequence().toList().sorted().joinToString(",","{","}"){JSONObject.quote(it)+":"+canonical(value.get(it))}
        is JSONArray->(0 until value.length()).joinToString(",","[","]"){canonical(value.get(it))}
        is String->JSONObject.quote(value);else->value.toString()
    }

    @Test fun realVueVocabularyPaletteAndOfflineReviewOnPhonePortraitAndShortLandscape(){
        assumeTrue("Run explicitly with vocabularyReplay=true",InstrumentationRegistry.getArguments().getString("vocabularyReplay")=="true")
        val context=instrumentation.targetContext
        assumeTrue("Phone viewport replay",context.resources.configuration.smallestScreenWidthDp<600)
        assertTrue("Select this package's actual IME before the replay",Settings.Secure.getString(context.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/")==true)
        val raw=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        val beforePrefs=raw.all.mapValues {(_,value)->if(value is Set<*>)value.toSet()else value}
        val prefs=AppPrefs(context);val personal=PersonalLexicon(prefs);val phrases=PhraseStore(context);val review=VocabularyReviewStore(context);val external=ExternalLexiconStore(context)
        var personalBefore:JSONObject?=null;var phrasesBefore:JSONObject?=null;var reviewBefore:JSONObject?=null;var externalBefore:JSONArray?=null
        var source:ExternalLexiconStore.Source?=null;var scenario:ActivityScenario<MainActivity>?=null;var originalOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;var dataChanged=false
        val fixtureCode="replay"+UUID.randomUUID().toString().replace("-","")
        directory=File(context.filesDir,"vocabulary-ui-replay").apply {check(isDirectory||mkdirs())};writeEvidence()
        try {
            disk {personalBefore=personal.snapshot();phrasesBefore=phrases.snapshot();reviewBefore=review.exportBackup();external.warmUp();externalBefore=external.sourcesJson()}
            assumeTrue("Keep existing external sources; the fixture needs one free slot",externalBefore!!.length()<ExternalLexiconStore.MAX_SOURCES)
            assumeTrue("Do not interrupt an existing active review",reviewBefore!!.optJSONObject("checkpoint")?.optString("stage") !in setOf("analysis","expansion","saving"))
            dataChanged=true
            disk {
                val edit=raw.edit()
                mapOf<String,Any>("onboardingVersion" to 2,"animations" to false,"aiConsent" to false,"private" to false,"learning" to true,"excludedApps" to "",
                    "aiInline" to false,"aiInputMode" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,"clipboardHistory" to false,"haptic" to false,"sound" to false,
                    "vocabularyReviewReminder" to false,"apiBase" to "","model" to "","speechBackend" to "local","speechLively" to false,
                    "appTheme" to "system","theme" to "porcelain","themeLight" to "porcelain","themeDark" to "ink","colorMode" to "custom","customThemes" to "[]","texture" to "jelly",
                    "layout" to "full","mode" to "ZH26","rowHeight" to 62,"keyboardWidth" to 100,"keyboardOffset" to 50,"fontScale" to 100,"keyWidthPercent" to 100,"keyHeightPercent" to 100,
                    "backgroundEnabled" to false,"backgroundPaletteEnabled" to false).forEach {(key,value)->put(edit,key,value)}
                edit.remove("aiApps").remove("selfAiDefaultInitialized")
                ThemeTokens.presets.forEach {theme->ThemeTokens.colorSlots.forEach {slot->edit.remove("color.${theme.id}.$slot")}}
                check(edit.commit());personal.clear();review.clear()
                val temporary=File(context.cacheDir,"vocabulary-ui-${UUID.randomUUID()}.tsv")
                try {
                    temporary.writeText("word\tcode\tfrequency\n"+(0 until 125).joinToString("\n"){index->val suffix=index.toString().padStart(3,'0');"回放词库$suffix\t$fixtureCode$suffix\t1"})
                    source=external.importText("回放临时词库-${UUID.randomUUID().toString().take(8)}.tsv",temporary.readText())
                }finally{check(temporary.delete())}
                val fixed=external.suggest("${fixtureCode}000")
                assertTrue("Fixed TSV unavailable: ready=${source!!.ready}, count=${source!!.count}, learning=${prefs.flag("learning")}, private=${prefs.flag("private")}, returned=${fixed.size}, sourceMatch=${fixed.any {it.sourceId==source!!.id}}, fixtureText=${external.preview(source!!.id).getJSONArray("items").getJSONObject(0).getString("word")=="回放词库000"}",fixed.any {it.sourceId==source!!.id&&it.word=="回放词库000"})
            }
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","authorization").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            active.onActivity {originalOrientation=it.requestedOrientation;it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
            waitFor("phone portrait"){var ok=false;active.onActivity {ok=it.resources.configuration.orientation==Configuration.ORIENTATION_PORTRAIT};ok};ready(active)
            route(active,"#/settings/authorization","[data-settings-page=authorization]")
            waitFor("own app checkbox from real installed-app list"){boolean(active,"[...document.querySelectorAll('[data-app-preference=aiApps] .app-picker-row')].some(e=>e.querySelector('small')?.textContent===${JSONObject.quote(context.packageName)}&&e.querySelector('input[type=checkbox]')?.checked)")}
            assertTrue(prefs.allowed(context.packageName));assertFalse(prefs.flag("aiConsent"));evidence.put("defaultOwnGrant",true).put("globalNetworkConsent",false)
            screenshot(active,"01-own-authorization-portrait");horizontalFit(active,"authorization-portrait")

            route(active,"#/appearance",".native-appearance");waitFor("actual appearance keyboard"){ime(active)}
            var baseline:JSONObject?=null
            for(texture in listOf("jelly","material","glass","lan")){
                tab(active,0);click(active,".texture-choice-$texture")
                waitFor("native texture acknowledgement $texture"){prefs.text("texture")==texture&&boolean(active,"window.__vocabularyReplayNative.prefs.texture===${JSONObject.quote(texture)}")}
                tab(active,1);visual(active)
                val sample=palettes(active);checkPalettes(sample,baseline);if(baseline==null)baseline=sample
                evidence.put("palettes-$texture",sample);screenshot(active,"02-palette-$texture-portrait");horizontalFit(active,"palette-$texture")
            }
            route(active,"#/settings/vocabulary",".vocabulary-studio");hideKeyboard(active)
            dom(active,".vocab-filters [data-inline-select]");click(active,".vocab-filters [data-inline-select]");dom(active,"dialog[open] [data-option=manual]");click(active,"dialog[open] [data-option=manual]")
            waitFor("manual-only personal page"){boolean(active,"document.querySelector('.vocab-filters [data-inline-select]')?.textContent.includes('手动添加')")}
            openAdding(active)
            for(word in listOf("蓝心","工作流")){
                run(active,"const input=document.querySelector('.vocab-quick-add input');Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(input,${JSONObject.quote(word)});input.dispatchEvent(new Event('input',{bubbles:true}));input.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,bubbles:true,cancelable:true}))")
            }
            waitFor("two native save acknowledgements in continuous-add chips"){boolean(active,"document.querySelectorAll('.vocab-added>.saved').length===2&&['蓝心','工作流'].every(word=>[...document.querySelectorAll('.vocab-added>.saved>span')].some(e=>e.textContent===word))")}
            val saved=disk {
                personal.warmUp();val entries=personal.items();assertEquals(2,entries.size)
                for(word in listOf("蓝心","工作流")){val entry=entries.single {it.word==word};assertEquals("manual",personal.source(entry.id));assertEquals(personal.readingFor(word).code.orEmpty(),entry.code)}
                assertEquals("lan xin",entries.single {it.word=="蓝心"}.code);entries.size
            }
            evidence.put("manualEntriesPersisted",saved);screenshot(active,"03-continuous-add-portrait-ime");modalFit(active,"add-portrait-ime")
            closeModal(active);hideKeyboard(active)
            waitFor("saved personal list from native page"){boolean(active,"['蓝心','工作流'].every(word=>[...document.querySelectorAll('.vocab-word-copy>strong')].some(e=>e.textContent===word))")}
            screenshot(active,"04-personal-words-portrait");horizontalFit(active,"personal-portrait")

            click(active,".vocab-tabs button:nth-child(2)")
            val name=JSONObject.quote(source!!.name)
            waitFor("real imported source card"){boolean(active,"[...document.querySelectorAll('.vocab-external')].some(e=>e.querySelector('strong')?.textContent===$name)")}
            run(active,"const row=[...document.querySelectorAll('.vocab-external')].find(e=>e.querySelector('strong')?.textContent===$name);row.querySelector('.vocab-source-open').click()")
            waitFor("first 100 source rows"){boolean(active,"window.__vocabularyReplayNative.externalDictionaryPreview?.offset===0&&document.querySelectorAll('dialog[open] .vocab-preview-rows>div').length===100")}
            screenshot(active,"05-external-preview-page-one");horizontalFit(active,"external-preview-one")
            click(active,"dialog[open] .vocab-dialog-actions button:last-child")
            waitFor("remaining 25 source rows"){boolean(active,"window.__vocabularyReplayNative.externalDictionaryPreview?.offset===100&&document.querySelectorAll('dialog[open] .vocab-preview-rows>div').length===25&&document.querySelector('dialog[open] .vocab-preview-rows')?.textContent.includes('回放词库124')")}
            screenshot(active,"06-external-preview-page-two");closeModal(active)
            run(active,"[...document.querySelectorAll('.vocab-external')].find(e=>e.querySelector('strong')?.textContent===$name).querySelector('.icon-button').click()")
            dom(active,"dialog[open] .button.danger");click(active,"dialog[open] .button.danger")
            waitFor("source deletion acknowledged"){boolean(active,"!document.querySelector('dialog[open]')&&![...document.querySelectorAll('.vocab-external strong')].some(e=>e.textContent===$name)")}
            disk {
                val id=source!!.id;assertFalse(external.listSources().any {it.id==id});assertTrue(external.suggest("${fixtureCode}000").none {it.sourceId==id})
                assertFalse(File(context.filesDir,"external-lexicons-v1").listFiles().orEmpty().any {it.name.startsWith("$id.")})
                assertEquals(canonical(externalBefore),canonical(external.sourcesJson()))
            }
            evidence.put("externalRows",125).put("externalPages",2).put("externalSourceAndFilesDeleted",true)
            click(active,".vocab-tabs button:nth-child(3)");dom(active,".vocabulary-review")
            waitFor("real local review preview"){boolean(active,"!!window.__vocabularyReplayNative.vocabularyReview&&!window.__vocabularyReplayNative.vocabularyReview.busy")}
            click(active,".review-tabs button:nth-child(1)")
            waitFor("two locally aggregated new words"){boolean(active,"document.querySelectorAll('.review-tabs button')[0]?.getAttribute('aria-selected')==='true'&&['蓝心','工作流'].every(word=>[...document.querySelectorAll('.review-word strong')].some(e=>e.textContent===word))")}
            run(active,"document.querySelector('.review-tabs').scrollIntoView({block:'start'})")
            screenshot(active,"07-review-new-words-portrait");horizontalFit(active,"review-portrait")
            click(active,".review-tabs button:nth-child(3)");dom(active,".review-scenes");click(active,".review-period-select .icon-button")
            waitFor("local refresh remains idle"){boolean(active,"window.__vocabularyReplayNative.vocabularyReview?.status==='idle'&&window.__vocabularyReplayNative.vocabularyReview?.checkpoint===null")}
            assertFalse(prefs.flag("aiConsent"));assertEquals(0,factories.get());assertEquals(0,requests.get());assertTrue(disk {review.exportBackup().isNull("checkpoint")})
            evidence.put("reviewLocalPreviewOnly",true)

            active.onActivity {it.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
            waitFor("phone landscape recreation"){var ok=false;active.onActivity {ok=it.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE};ok};ready(active)
            route(active,"#/appearance",".native-appearance");waitFor("short-landscape native appearance keyboard"){ime(active)}
            tab(active,0);click(active,".texture-choice-material");waitFor("landscape texture acknowledged"){prefs.text("texture")=="material"};tab(active,1);visual(active);checkPalettes(palettes(active))
            screenshot(active,"08-palette-short-landscape-ime");horizontalFit(active,"palette-short-landscape")
            route(active,"#/settings/vocabulary",".vocabulary-studio");hideKeyboard(active);openAdding(active)
            run(active,"const input=document.querySelector('.vocab-quick-add input');Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(input,'蓝心');input.dispatchEvent(new Event('input',{bubbles:true}));input.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,bubbles:true,cancelable:true}))")
            waitFor("landscape continuous-add acknowledgement"){boolean(active,"document.querySelectorAll('.vocab-added>.saved').length===1")}
            screenshot(active,"09-continuous-add-short-landscape-ime");modalFit(active,"add-short-landscape-ime")
            closeModal(active);hideKeyboard(active);click(active,".vocab-tabs button:nth-child(3)");dom(active,".vocabulary-review");click(active,".review-tabs button:nth-child(1)")
            screenshot(active,"10-review-short-landscape");horizontalFit(active,"review-short-landscape")
            assertFalse(prefs.flag("aiConsent"));assertEquals(0,factories.get());assertEquals(0,requests.get());assertTrue(disk {review.exportBackup().isNull("checkpoint")})
            reportReplay(active,personal,review)
            assertEquals(0,factories.get());assertEquals(0,requests.get())
            evidence.put("complete",true);writeEvidence()
        }catch(failure:Throwable){
            evidence.put("failureType",failure.javaClass.simpleName)
            scenario?.let {runCatching {screenshot(it,"99-failure")}}
            writeEvidence();throw failure
        }finally{
            var cleanupFailure:Throwable?=null
            fun cleanup(action:()->Unit){runCatching(action).exceptionOrNull()?.let {if(cleanupFailure==null)cleanupFailure=it else cleanupFailure!!.addSuppressed(it)}}
            cleanup {scenario?.onActivity {it.requestedOrientation=originalOrientation;it.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.window.decorView.windowToken,0)};scenario?.close()}
            cleanup {disk {
                source?.let {external.remove(it.id)}
                if(dataChanged)reviewBefore?.let(review::restoreBackup)
                fun restorePrefs(){val edit=raw.edit().clear();beforePrefs.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
                if(dataChanged&&personalBefore!=null&&phrasesBefore!=null)personal.replaceForRestore(personalBefore!!){phrases.replaceForRestore(PhraseStore.fromSnapshot(phrasesBefore!!)){restorePrefs()}}else restorePrefs()
                if(dataChanged)personalBefore?.let {assertEquals(canonical(it),canonical(personal.snapshot()))}
                if(dataChanged)phrasesBefore?.let {assertEquals(canonical(it),canonical(phrases.snapshot()))}
                if(dataChanged)reviewBefore?.let {assertEquals(canonical(it),canonical(review.exportBackup()))}
                externalBefore?.let {assertEquals(canonical(it),canonical(external.sourcesJson()))}
                assertEquals(beforePrefs,raw.all.mapValues {(_,value)->if(value is Set<*>)value.toSet()else value})
            }}
            evidence.put("restored",cleanupFailure==null);writeEvidence();worker.shutdown()
            cleanupFailure?.let {throw AssertionError("Replay data restoration failed",it)}
        }
    }
}
