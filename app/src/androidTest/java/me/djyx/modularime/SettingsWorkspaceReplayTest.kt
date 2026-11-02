package me.djyx.modularime

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.ai.CompletionClient
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import me.djyx.modularime.settings.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real Vue/bridge replay; resource metadata and offline binding HTTP fixtures are explicitly scoped. */
@RunWith(AndroidJUnit4::class)
class SettingsWorkspaceReplayTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val screenshots=mutableListOf<String>()
    private val evidence=JSONObject().put("complete",false)
    private lateinit var directory:File
    private var visualRequestId=0L

    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun evaluate(scenario:ActivityScenario<MainActivity>,script:String):String {
        val result=AtomicReference<String>();val completed=CountDownLatch(1)
        scenario.onActivity {activity->
            val web=descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()
                ?:throw AssertionError("The actual settings WebView is missing")
            assertEquals("Unexpected settings origin","https://appassets.androidplatform.net/assets/settings/index.html",web.url?.substringBefore('#'))
            web.evaluateJavascript(script){value->result.set(value);completed.countDown()}
        }
        assertTrue("Settings JavaScript callback timed out",completed.await(8,TimeUnit.SECONDS))
        return result.get()?:"null"
    }
    private fun boolean(scenario:ActivityScenario<MainActivity>,expression:String)=evaluate(scenario,"Boolean(($expression))")=="true"
    private fun inspect(scenario:ActivityScenario<MainActivity>,expression:String):JSONObject {
        val encoded=evaluate(scenario,"JSON.stringify(($expression))")
        val value=JSONTokener(encoded).nextValue() as? String?:throw AssertionError("Bounded layout inspection did not return JSON")
        return JSONObject(value)
    }
    private fun waitFor(label:String,timeout:Long=20000,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+timeout
        while(SystemClock.uptimeMillis()<deadline){if(condition())return;SystemClock.sleep(80)}
        throw AssertionError("Timed out: $label")
    }
    private fun waitDom(scenario:ActivityScenario<MainActivity>,selector:String){
        waitFor("DOM selector $selector"){boolean(scenario,"document.querySelector(${JSONObject.quote(selector)})!==null")}
    }
    private fun run(scenario:ActivityScenario<MainActivity>,body:String){
        assertEquals("DOM action was not completed","true",evaluate(scenario,"(()=>{$body;return true})()"))
    }
    private fun route(scenario:ActivityScenario<MainActivity>,hash:String,selector:String){
        run(scenario,"location.hash=${JSONObject.quote(hash)}")
        waitDom(scenario,selector)
    }
    private fun click(scenario:ActivityScenario<MainActivity>,selector:String){
        run(scenario,"const button=document.querySelector(${JSONObject.quote(selector)});if(!button||button.disabled)throw Error('control unavailable');button.click()")
    }
    private fun longPress(scenario:ActivityScenario<MainActivity>,selector:String){
        run(scenario,"document.querySelector(${JSONObject.quote(selector)}).scrollIntoView({block:'center'})")
        SystemClock.sleep(200)
        val bounds=inspect(scenario,"(()=>{const r=document.querySelector(${JSONObject.quote(selector)}).getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,width:innerWidth}})()")
        var x=0f;var y=0f
        scenario.onActivity {activity->val web=descendants(activity.window.decorView).filterIsInstance<WebView>().single();val at=IntArray(2);web.getLocationOnScreen(at);val scale=web.width/bounds.getDouble("width");x=(at[0]+bounds.getDouble("x")*scale).toFloat();y=(at[1]+bounds.getDouble("y")*scale).toFloat()}
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            if(action==MotionEvent.ACTION_UP)SystemClock.sleep(650)
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
            try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
        }
    }
    private fun tab(scenario:ActivityScenario<MainActivity>,index:Int){
        click(scenario,".studio-tabs button:nth-child(${index+1})")
        waitFor("appearance tab ${index+1}"){boolean(scenario,"document.querySelectorAll('.studio-tabs button')[$index]?.getAttribute('aria-pressed')==='true'")}
        assertTabsFit(scenario)
    }
    private fun bridge(scenario:ActivityScenario<MainActivity>,data:JSONObject){
        // This is the production WebMessageListener injected by the actual local origin.
        run(scenario,"if(typeof window.Jiayu?.postMessage!=='function')throw Error('native bridge missing');window.Jiayu.postMessage(${JSONObject.quote(data.toString())})")
    }
    private fun set(scenario:ActivityScenario<MainActivity>,key:String,value:Any){
        bridge(scenario,JSONObject().put("action","set").put("key",key).put("value",value))
    }
    private fun assertTabsFit(scenario:ActivityScenario<MainActivity>){
        val layout=inspect(scenario,"(()=>{const tabs=document.querySelector('.studio-tabs');const rect=tabs?.getBoundingClientRect();return {count:tabs?.children.length??0,width:tabs?.clientWidth??0,height:rect?.height??0,viewportHeight:innerHeight,scroll:tabs?.scrollWidth??0,viewport:innerWidth,left:rect?.left??-1,right:rect?.right??-1,buttons:[...document.querySelectorAll('.studio-tabs button')].map(b=>{const r=b.getBoundingClientRect();return {left:r.left,right:r.right}})}})()")
        assertEquals("Appearance must retain six tabs",6,layout.getInt("count"))
        assertTrue("Appearance tabs overflow horizontally",layout.getInt("scroll")<=layout.getInt("width")+1)
        assertTrue("Native IME left no visible space for the six appearance tabs",layout.getDouble("height")>=28&&layout.getInt("viewportHeight")>=100)
        assertTrue("Appearance tab bar is outside the viewport",layout.getDouble("left")>=-1&&layout.getDouble("right")<=layout.getInt("viewport")+1)
        val buttons=layout.getJSONArray("buttons")
        for(i in 0 until buttons.length())assertTrue("An appearance tab leaves the viewport",buttons.getJSONObject(i).getDouble("left")>=-1&&buttons.getJSONObject(i).getDouble("right")<=layout.getInt("viewport")+1)
    }
    private fun assertChromeVisible(scenario:ActivityScenario<MainActivity>){
        val chrome=inspect(scenario,"(()=>{const visible=['.app-topbar','.topbar-location','.topbar-actions','.studio-heading','.studio-heading h1','.studio-tabs'];for(const selector of ['.app-sidebar .brand','.app-sidebar .brand img']){const node=document.querySelector(selector);if(node?.getClientRects().length)visible.push(selector)}const shells=['html','body','#app','.app-root','.app-shell','.app-sidebar','.app-workspace','.main-content','.appearance-studio','.studio-editor'];return {viewportHeight:innerHeight,visible:visible.map(selector=>{const node=document.querySelector(selector),r=node?.getBoundingClientRect();return {selector,top:r?.top??-1,bottom:r?.bottom??-1,height:r?.height??0}}),shells:shells.map(selector=>{const node=document.querySelector(selector);return {selector,scrollTop:node?.scrollTop??-1}})}})()")
        val visible=chrome.getJSONArray("visible")
        for(i in 0 until visible.length()){
            val bounds=visible.getJSONObject(i)
            assertTrue("Fixed appearance chrome was clipped: ${bounds.getString("selector")}",bounds.getDouble("height")>0&&bounds.getDouble("top")>=-1&&bounds.getDouble("bottom")<=chrome.getInt("viewportHeight")+1)
        }
        val shells=chrome.getJSONArray("shells")
        for(i in 0 until shells.length()){
            val shell=shells.getJSONObject(i)
            assertEquals("A non-scrolling shell moved after focus or scrollIntoView: ${shell.getString("selector")}",0.0,shell.getDouble("scrollTop"),1.0)
        }
        assertTabsFit(scenario)
    }
    private fun awaitVisualState(scenario:ActivityScenario<MainActivity>){
        val drawn=CountDownLatch(1)
        scenario.onActivity {activity->
            assertFalse("Settings Activity finished before screenshot",activity.isFinishing)
            val web=descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()
                ?:throw AssertionError("The actual settings WebView is missing")
            assertTrue("Settings WebView is not visibly laid out",web.isShown&&web.width>0&&web.height>0)
            web.postVisualStateCallback(++visualRequestId,object:WebView.VisualStateCallback(){
                override fun onComplete(requestId:Long){
                    // The renderer is ready. Cross a real draw frame before sampling compositor pixels.
                    web.invalidate()
                    web.postOnAnimation {web.postOnAnimation {drawn.countDown()}}
                }
            })
            web.invalidate()
        }
        assertTrue("WebView visual state was not submitted for screenshot",drawn.await(10,TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
    }
    private fun screenshot(scenario:ActivityScenario<MainActivity>,name:String){
        waitFor("loading and launch overlays leave the visible workspace"){
            boolean(scenario,"[...document.querySelectorAll('.native-connect,.launch-veil')].every(node=>{const css=getComputedStyle(node);return !node.getClientRects().length||css.display==='none'||css.visibility==='hidden'||Number(css.opacity)===0})")
        }
        awaitVisualState(scenario)
        if(boolean(scenario,"document.querySelector('.native-appearance')!==null"))assertChromeVisible(scenario)
        val image=instrumentation.uiAutomation.takeScreenshot()?:throw AssertionError("UiAutomation screenshot unavailable")
        File(directory,"$name.png").outputStream().use {assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))};image.recycle()
        screenshots+="$name.png";writeEvidence()
    }
    private fun assertDraft(scenario:ActivityScenario<MainActivity>,colors:List<String>,name:String="回放八色草稿"){
        val draft=inspect(scenario,"({nameMatches:document.querySelector('.theme-editor-meta input')?.value===${JSONObject.quote(name)},colors:[...document.querySelectorAll('.color-slot input:not([type=color])')].map(input=>input.value.toUpperCase())})")
        assertTrue("The native acknowledgement discarded the editor name",draft.getBoolean("nameMatches"))
        val actual=draft.getJSONArray("colors");assertEquals(8,actual.length());assertEquals(colors,(0 until actual.length()).map {actual.getString(it)})
    }
    private fun writeEvidence(){evidence.put("screenshots",JSONArray(screenshots));File(directory,"summary.json").writeText(evidence.toString(2))}
    private fun put(edit:SharedPreferences.Editor,key:String,value:Any?){when(value){
        null->edit.remove(key);is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value);is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value)
        is Set<*>->edit.putStringSet(key,value.filterIsInstance<String>().toSet())
        else->throw AssertionError("Unsupported preference type in replay backup")
    }}

    @Test fun realWorkspacePreviewsAndNativeSaveAcknowledgements(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("meetingReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val selected=Settings.Secure.getString(context.contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)
        assertTrue("Select this package's actual IME before running meetingReplay",selected?.startsWith("${context.packageName}/")==true)
        assertTrue("This package's actual IME is not enabled",context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any {it.packageName==context.packageName})
        val texturesOnly=InstrumentationRegistry.getArguments().getString("textureReplayOnly")=="true"
        val palettesOnly=InstrumentationRegistry.getArguments().getString("paletteReplayOnly")=="true"
        val textureLabel=InstrumentationRegistry.getArguments().getString("textureReplayLabel")?:"portrait"
        require(textureLabel.matches(Regex("[A-Za-z0-9_-]{1,24}")))
        directory=File(context.filesDir,if(palettesOnly)"palette-replay-$textureLabel"else if(texturesOnly)"texture-replay-$textureLabel"else"meeting-replay").apply {check(isDirectory||mkdirs())};writeEvidence()
        val fixture=linkedMapOf<String,Any>(
            "onboardingVersion" to 2,"animations" to false,"appTheme" to "system","theme" to "porcelain","themeLight" to "porcelain","themeDark" to "ink","colorMode" to "custom","customThemes" to "[]",
            "texture" to "jelly","appearanceTab" to 0,"layout" to "full","mode" to "ZH26","rowHeight" to 62,"keyboardWidth" to 100,"keyboardOffset" to 50,"splitGap" to 24,"oneHandSide" to "right","oneHandWidth" to 75,"floatWidth" to 70,"floatHeight" to 100,"floatX" to 50,"floatY" to 0,
            "fontScale" to 100,"keyWidthPercent" to 100,"keyHeightPercent" to 100,"backgroundEnabled" to false,"backgroundPaletteEnabled" to false,"haptic" to false,"sound" to false,
            "aiConsent" to false,"aiInputMode" to false,"aiInline" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,"learning" to false,"private" to false,"clipboardHistory" to false,
        )
        val owned=fixture.keys+setOf("settingsAppearancePreview","settingsThemePreview","settingsPreviewWidthPx","settingsPreviewHeightPx")
        val before=owned.associateWith {prefs.raw.all[it]}
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();fixture.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitFor("actual local WebView navigation"){
                var local=false
                active.onActivity {activity->local=descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()?.url?.substringBefore('#')=="https://appassets.androidplatform.net/assets/settings/index.html"}
                local
            }
            waitDom(active,".home-dashboard")
            assertTrue("The production local bridge is unavailable",boolean(active,"typeof window.Jiayu?.postMessage==='function'"))
            val home=inspect(active,"({height:innerHeight,nav:[...document.querySelectorAll('.bottom-nav button')].map(b=>b.textContent.trim()),scripts:[...document.scripts].filter(s=>s.src.endsWith('/app.js')).length,styles:[...document.querySelectorAll('link[rel=stylesheet]')].filter(s=>s.href.endsWith('/app.css')).length})")
            assertEquals(3,home.getJSONArray("nav").length());assertEquals(listOf("首页","外观","设置"),(0 until 3).map {home.getJSONArray("nav").getString(it)});assertEquals(1,home.getInt("scripts"));assertEquals(1,home.getInt("styles"))
            screenshot(active,"01-home")

            route(active,"#/appearance",".native-appearance")
            waitFor("actual native IME preview layout"){prefs.flag("settingsAppearancePreview")&&prefs.number("settingsPreviewWidthPx",0)>0&&prefs.number("settingsPreviewHeightPx",0)>0}
            active.onActivity {activity->
                val editor=descendants(activity.window.decorView).filterIsInstance<EditText>().singleOrNull {it.visibility==View.VISIBLE}
                assertNotNull("The native preview editor is missing",editor);assertTrue("The actual IME inset is not visible",ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true)
                assertTrue("Native preview editor is not laid out",editor!!.width>0&&editor.height>0)
            }
            assertFalse("An HTML keyboard replaced the native IME",boolean(active,"document.querySelector('.keyboard-demo,.keyboard-preview,[data-html-keyboard]')!==null"))
            val preview=inspect(active,"({height:innerHeight,width:innerWidth})");assertTrue("IME did not compress the real settings viewport",preview.getInt("height")<home.getInt("height"))
            evidence.put("homeViewportHeight",home.getInt("height")).put("previewViewportHeight",preview.getInt("height")).put("nativeWidthPx",prefs.number("settingsPreviewWidthPx",0)).put("nativeHeightPx",prefs.number("settingsPreviewHeightPx",0));writeEvidence()
            if(palettesOnly){
                tab(active,1)
                waitDom(active,"#palette-live-preview")
                assertFalse("Real rendering must be opt-in on entry",boolean(active,"document.querySelector('#palette-live-preview').checked"))
                val samples=JSONArray();val schemes=JSONArray()
                for(texture in listOf("jelly","material","glass","lan","trigger","flat")){
                    set(active,"texture",texture)
                    waitFor("default palette schemes follow $texture"){prefs.text("texture")==texture&&boolean(active,"document.querySelectorAll('.palette-scheme[data-texture=$texture]').length===8&&document.querySelectorAll('.palette-keyboard').length===0")}
                    val schematic=inspect(active,"""(()=>{
                        const rgb=hex=>'rgb('+[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16)).join(', ')+')';
                        const toggle=document.querySelector('.palette-live-toggle').getBoundingClientRect();
                        return {texture:'$texture',width:innerWidth,toggleFits:toggle.left>=0&&toggle.right<=innerWidth&&toggle.top>=0&&toggle.bottom<=innerHeight,checked:document.querySelector('#palette-live-preview').checked,
                            cards:[...document.querySelectorAll('.theme-choice')].map(card=>{const r=card.getBoundingClientRect(),sample=card.querySelector('.palette-scheme'),s=sample.getBoundingClientRect();return {left:r.left,right:r.right,height:r.height,
                                keys:sample.querySelectorAll('[data-scheme-key]').length,columns:getComputedStyle(card.parentElement).gridTemplateColumns.split(' ').length,
                                sampleFits:s.left>=r.left-.5&&s.right<=r.right+.5&&s.top>=r.top-.5&&s.bottom<=r.bottom+.5,
                                colors:[...sample.querySelectorAll('[data-color-slot]')].map(e=>({slot:e.dataset.colorSlot,matches:getComputedStyle(e)[e.dataset.colorPaint||'fill']===rgb(e.dataset.colorValue)}))}})};
                    })()""")
                    assertFalse(schematic.getBoolean("checked"));assertTrue("Real-view checkbox is clipped: $schematic",schematic.getBoolean("toggleFits"))
                    val simple=schematic.getJSONArray("cards");assertEquals(8,simple.length())
                    for(i in 0 until simple.length()){
                        val card=simple.getJSONObject(i);assertEquals(6,card.getInt("keys"));assertEquals(4,card.getInt("columns"))
                        assertTrue("Default scheme overflowed its four-column card: $schematic",card.getBoolean("sampleFits")&&card.getDouble("left")>=0&&card.getDouble("right")<=schematic.getInt("width")+1&&card.getDouble("height") in 44.0..92.0)
                        val colors=card.getJSONArray("colors");assertEquals(8,colors.length())
                        for(j in 0 until colors.length())assertTrue("A schematic palette color was lost: $schematic",colors.getJSONObject(j).getBoolean("matches"))
                    }
                    schemes.put(schematic)
                    if(texture in setOf("jelly","trigger","flat")){run(active,"document.querySelector('.studio-palette-panel').scrollTop=0");screenshot(active,"scheme-$texture")}
                    val oldTheme=prefs.text("theme");val nativeHeight=prefs.number("settingsPreviewHeightPx",0)
                    click(active,"#palette-live-preview")
                    waitFor("palette miniatures follow $texture"){prefs.text("texture")==texture&&boolean(active,"document.querySelectorAll('.palette-keyboard[data-texture=$texture]').length===8")}
                    assertTrue(boolean(active,"document.querySelector('#palette-live-preview').checked&&document.querySelectorAll('.palette-scheme').length===0"))
                    assertEquals("Viewing real effects changed the selected palette",oldTheme,prefs.text("theme"));assertEquals(nativeHeight,prefs.number("settingsPreviewHeightPx",0))
                    if(texture=="jelly"){
                        tab(active,0);assertFalse(boolean(active,"!!document.querySelector('#palette-live-preview')"))
                        tab(active,1);assertTrue(boolean(active,"document.querySelector('#palette-live-preview').checked"))
                    }
                    for((group,id) in listOf(1 to "porcelain",2 to "ink")){
                        val selector=".theme-group:nth-child($group) .theme-choice:first-child"
                        run(active,"const card=document.querySelector('$selector'),panel=card.closest('.studio-panel');panel.scrollTop+=card.getBoundingClientRect().top-panel.getBoundingClientRect().top-4")
                        click(active,selector)
                        waitFor("actual palette selection $id"){prefs.text("theme")==id&&boolean(active,"document.querySelector('$selector').getAttribute('aria-pressed')==='true'")}
                        val layout=inspect(active,"""(()=>{
                            const rgb=hex=>'rgb('+[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16)).join(', ')+')';
                            const cards=[...document.querySelectorAll('.theme-choice')];
                            const details=cards.map(card=>{const r=card.getBoundingClientRect(),sample=card.querySelector('.palette-keyboard'),s=sample.getBoundingClientRect();
                                return {left:r.left,right:r.right,height:r.height,sampleFits:s.left>=r.left-.5&&s.right<=r.right+.5&&s.top>=r.top-.5&&s.bottom<=r.bottom+.5,
                                    columns:getComputedStyle(card.parentElement).gridTemplateColumns.split(' ').length,
                                    rows:[...sample.querySelectorAll('[data-key-row]')].map(row=>[...row.querySelectorAll('[data-key-action]')].map(key=>({action:key.dataset.keyAction,weight:Number(key.dataset.keyWeight)}))),
                                    roles:[...sample.querySelectorAll('[data-color-slot]')].map(key=>{const k=key.getBoundingClientRect();return {slot:key.dataset.colorSlot,matches:getComputedStyle(key).fill===rgb(key.dataset.colorValue),fits:k.left>=s.left-.5&&k.right<=s.right+.5&&k.top>=s.top-.5&&k.bottom<=s.bottom+.5,width:k.width}})}});
                            const selected=document.querySelector('.theme-choice.selected').getBoundingClientRect(),panel=document.querySelector('.studio-palette-panel').getBoundingClientRect();
                            return {texture:'$texture',theme:'$id',width:innerWidth,count:cards.length,selectedVisible:selected.top>=panel.top&&selected.bottom<=panel.bottom,details};
                        })()""")
                        assertEquals(8,layout.getInt("count"));assertTrue("Selected palette is clipped: $layout",layout.getBoolean("selectedVisible"))
                        val cards=layout.getJSONArray("details")
                        for(i in 0 until cards.length()){
                            val card=cards.getJSONObject(i)
                            assertTrue("Palette thumbnail or label overflowed: $layout",card.getDouble("left")>=0&&card.getDouble("right")<=layout.getInt("width")+1&&card.getDouble("height") in 44.0..92.0&&card.getBoolean("sampleFits"))
                            assertEquals("Four small cards must share each row",4,card.getInt("columns"))
                            val expected=me.djyx.modularime.core.Layouts.rows(me.djyx.modularime.core.InputMode.ZH26,false,"↵")
                            val actual=card.getJSONArray("rows");assertEquals(expected.size,actual.length())
                            expected.forEachIndexed {r,keys->
                                val row=actual.getJSONArray(r);assertEquals(keys.size,row.length())
                                keys.forEachIndexed {k,key->assertEquals(key.action,row.getJSONObject(k).getString("action"));assertEquals(key.weight.toDouble(),row.getJSONObject(k).getDouble("weight"),.0001)}
                            }
                            val roles=card.getJSONArray("roles");assertEquals(8,roles.length())
                            for(j in 0 until roles.length())assertTrue("A real palette colour was lost or clipped: $layout",roles.getJSONObject(j).let {it.getBoolean("matches")&&it.getBoolean("fits")&&it.getDouble("width")>1})

                        }
                        samples.put(layout)
                        if((texture=="jelly"&&group==1)||(texture=="trigger"&&group==1)||(texture=="flat"&&group==2))screenshot(active,"palette-$texture-$id")
                    }
                    click(active,"#palette-live-preview")
                    waitFor("unchecked preview releases real keyboard renderers"){boolean(active,"document.querySelectorAll('.palette-keyboard').length===0&&document.querySelectorAll('.palette-scheme').length===8")}
                    assertEquals("Turning off real effects changed the selected palette","ink",prefs.text("theme"))
                }
                evidence.put("complete",true).put("scope","Default six-key palette schemes with all eight colors; opt-in real native key positions and weights, four columns, six textures and unchanged native IME preview").put("schemeSamples",schemes).put("samples",samples);writeEvidence();return
            }
            val fullWidth=prefs.number("settingsPreviewWidthPx",0)
            for((texture,name) in listOf("jelly" to "02-jelly","material" to "03-material","glass" to "04-glass","lan" to "05-lan","trigger" to "05a-trigger","flat" to "05b-flat")){
                tab(active,0)
                run(active,"const card=document.querySelector('.texture-choice-$texture'),panel=card.closest('.studio-panel');panel.scrollTop+=card.getBoundingClientRect().top-panel.getBoundingClientRect().top-8")
                val cardBounds=inspect(active,"(()=>{const e=document.querySelector('.texture-choice-$texture'),r=e.getBoundingClientRect(),p=e.closest('.studio-panel').getBoundingClientRect();return {texture:'$texture',top:r.top,bottom:r.bottom,panelTop:p.top,panelBottom:p.bottom,viewport:innerHeight,chrome:[...document.querySelectorAll('.app-topbar,.resource-banner,.studio-heading,.studio-tabs')].map(e=>({className:e.className,height:e.getBoundingClientRect().height}))}})()")
                evidence.put("lastCardBounds",cardBounds);writeEvidence()
                assertTrue("Texture card is clipped inside its scrollable panel: $cardBounds",cardBounds.getDouble("top")>=cardBounds.getDouble("panelTop")-1&&cardBounds.getDouble("bottom")<=cardBounds.getDouble("panelBottom")+1)
                click(active,".texture-choice-$texture");waitFor("persisted texture $texture"){prefs.text("texture")==texture}
                assertTabsFit(active);screenshot(active,name)
            }
            if(texturesOnly){
                val cards=inspect(active,"({count:document.querySelectorAll('.texture-choice').length,width:innerWidth,rects:[...document.querySelectorAll('.texture-choice')].map(e=>{const r=e.getBoundingClientRect();return {left:r.left,right:r.right}})})")
                assertEquals(6,cards.getInt("count"));val rects=cards.getJSONArray("rects")
                for(n in 0 until rects.length())assertTrue(rects.getJSONObject(n).getDouble("left")>=-1&&rects.getJSONObject(n).getDouble("right")<=cards.getInt("width")+1)
                evidence.put("complete",true).put("scope","Six actual texture controls, native preview and palette-preserving bridge");writeEvidence();return
            }
            tab(active,4)
            for((layout,label,name) in listOf(Triple("split","分离","06-split"),Triple("one-handed","单手","07-onehand"),Triple("floating","悬浮","08-floating"))){
                run(active,"const button=[...document.querySelectorAll('.layout-options button')].find(b=>b.querySelector('strong')?.textContent===${JSONObject.quote(label)});if(!button||button.disabled)throw Error('layout unavailable');button.click()")
                waitFor("persisted layout $layout"){prefs.text("layout")==layout}
                if(layout!="split")waitFor("actual reduced-width native layout"){prefs.number("settingsPreviewWidthPx",0) in 1 until fullWidth}
                assertTabsFit(active);screenshot(active,name)
            }
            set(active,"layout","full");waitFor("restored full native width"){prefs.text("layout")=="full"&&prefs.number("settingsPreviewWidthPx",0)==fullWidth}
            tab(active,1);click(active,".create-theme-actions button:first-child");waitDom(active,".studio-subpage .eight-colors")
            val syntheticColors=listOf("#EDF3F8","#DDE7F0","#172B40","#526C82","#285C91","#467D91","#FFFFFF","#A4B8CC")
            run(active,"const name=document.querySelector('.theme-editor-meta input');name.value='回放八色草稿';name.dispatchEvent(new Event('input',{bubbles:true}));const values=${JSONArray(syntheticColors)};[...document.querySelectorAll('.color-slot input:not([type=color])')].forEach((input,i)=>{input.value=values[i];input.dispatchEvent(new Event('input',{bubbles:true}))})")
            waitFor("real temporary eight-color preview"){runCatching {JSONObject(prefs.text("settingsThemePreview")).getJSONObject("colors").length()==8}.getOrDefault(false)}
            assertEquals("porcelain",prefs.text("theme"));assertEquals(0,JSONArray(prefs.text("customThemes")).length())
            val draft=prefs.text("settingsThemePreview");assertDraft(active,syntheticColors)
            run(active,"document.querySelector('.eight-colors').scrollIntoView({block:'start'})");assertChromeVisible(active)
            run(active,"document.querySelector('.theme-editor-meta input').focus()")
            waitFor("actual theme name input focus"){boolean(active,"document.activeElement===document.querySelector('.theme-editor-meta input')")}
            screenshot(active,"09-custom8color-editor")
            val invalid=JSONObject(draft);invalid.getJSONObject("colors").remove("fill")
            bridge(active,invalid.put("action","previewTheme"))
            waitFor("native rejection of malformed preview"){boolean(active,"document.querySelector('.toast-message')?.textContent.includes('操作未完成')===true")}
            assertEquals("Invalid preview replaced a valid native draft",draft,prefs.text("settingsThemePreview"));assertEquals("porcelain",prefs.text("theme"))
            // Fill the real native library to its actual limit, then use the real Vue Save button.
            val fullLibrary=JSONArray((0 until 24).map {index->JSONObject(draft).put("id","custom_replay_$index").put("name","回放预设$index")})
            set(active,"customThemes",fullLibrary.toString());waitFor("real 24-palette limit"){JSONArray(prefs.text("customThemes")).length()==24}
            click(active,".studio-subpage .theme-apply")
            waitFor("native save rejection displayed without closing editor"){boolean(active,"!!document.querySelector('.studio-subpage [role=alert]')&&document.querySelector('.theme-editor-meta input')?.value==='回放八色草稿'&&!document.querySelector('.studio-subpage .theme-apply')?.disabled")}
            assertEquals(24,JSONArray(prefs.text("customThemes")).length());assertEquals("porcelain",prefs.text("theme"));assertEquals(draft,prefs.text("settingsThemePreview"))
            assertDraft(active,syntheticColors);run(active,"document.querySelector('.studio-subpage [role=alert]').scrollIntoView({block:'center'})")
            screenshot(active,"10-custom8color-rejected")
            set(active,"customThemes","[]");waitFor("cleared synthetic palette library"){JSONArray(prefs.text("customThemes")).length()==0}
            click(active,".studio-subpage .theme-apply")
            waitFor("native save acknowledgement closes editor"){!boolean(active,"document.querySelector('.studio-subpage')!==null")&&prefs.text("theme").startsWith("custom_")&&prefs.text("settingsThemePreview").isEmpty()}
            assertEquals(1,JSONArray(prefs.text("customThemes")).length());assertEquals(8,JSONArray(prefs.text("customThemes")).getJSONObject(0).getJSONObject("colors").length())
            assertTrue("Saved custom palette is not selected in the real picker",boolean(active,"document.querySelector('.theme-choice.selected .theme-name')?.textContent==='回放八色草稿'"))
            run(active,"document.querySelector('.theme-choice.selected').scrollIntoView({block:'center'})")
            screenshot(active,"11-custom8color-saved")
            // Raw eight-color values stay untouched even when none of them contrast with each other.
            click(active,".create-theme-actions button:first-child");waitDom(active,".studio-subpage .eight-colors")
            run(active,"const name=document.querySelector('.theme-editor-meta input');name.value='回放全黑';name.dispatchEvent(new Event('input',{bubbles:true}));document.querySelectorAll('.color-slot input:not([type=color])').forEach(input=>{input.value='#000000';input.dispatchEvent(new Event('input',{bubbles:true}))})")
            waitFor("all-black raw native preview"){runCatching {val colors=JSONObject(prefs.text("settingsThemePreview")).getJSONObject("colors");colors.length()==8&&colors.keys().asSequence().all {colors.getString(it)=="#000000"}}.getOrDefault(false)}
            click(active,".studio-subpage .theme-apply")
            waitFor("all-black real save acknowledgement"){!boolean(active,"document.querySelector('.studio-subpage')!==null")&&JSONArray(prefs.text("customThemes")).length()==2}
            val rawBlack=JSONArray(prefs.text("customThemes")).getJSONObject(1).getJSONObject("colors")
            assertTrue("Raw saved colors were silently rewritten",rawBlack.keys().asSequence().all {rawBlack.getString(it)=="#000000"})
            val contrast=inspect(active,"(()=>{const css=getComputedStyle(document.body),root=getComputedStyle(document.documentElement);const rgb=s=>(s.match(/[0-9.]+/g)||[]).slice(0,3).map(Number);const lum=c=>c.map(v=>{v/=255;return v<=.04045?v/12.92:((v+.055)/1.055)**2.4}).reduce((n,v,i)=>n+v*[.2126,.7152,.0722][i],0);const ratio=(a,b)=>(Math.max(lum(a),lum(b))+.05)/(Math.min(lum(a),lum(b))+.05);return {primary:ratio(rgb(css.color),rgb(css.backgroundColor)),backVisible:!!document.querySelector('.bottom-nav button'),customBase:root.getPropertyValue('--bg').trim().toLowerCase()==='#000000'}})()")
            assertTrue("An all-black keyboard palette made settings text unreadable",contrast.getDouble("primary")>=4.5);assertTrue(contrast.getBoolean("backVisible"));assertTrue(contrast.getBoolean("customBase"))
            click(active,".create-theme-actions button:first-child");waitDom(active,".studio-subpage .eight-colors");assertDraft(active,List(8){"#000000"},"我的配色")
            run(active,"document.querySelectorAll('.color-slot input:not([type=color])')[7].focus()")
            waitFor("actual deep color input focus"){boolean(active,"document.activeElement===document.querySelectorAll('.color-slot input:not([type=color])')[7]")}
            screenshot(active,"12-lowcontrast-editor");click(active,".studio-subpage .settings-back")
            route(active,"#/settings/completion","[data-settings-page=completion]")
            waitFor("appearance releases native preview"){!prefs.flag("settingsAppearancePreview")&&prefs.text("settingsThemePreview").isEmpty()&&prefs.number("settingsPreviewWidthPx",0)==0&&prefs.number("settingsPreviewHeightPx",0)==0}
            assertTrue("Dedicated completion page is missing",boolean(active,"getComputedStyle(document.querySelector('#ai-feature-ghost')).display!=='none'"))
            assertTrue("Unrelated service section leaked into completion page",boolean(active,"getComputedStyle(document.querySelector('.ai-service-section')).display==='none'"))
            assertFalse(prefs.flag("aiConsent"));screenshot(active,"13-settings-completion")
            evidence.put("complete",true).put("cases",1).put("screenshotsCount",screenshots.size).put("realLocalAssets",true).put("realImePreview",true).put("nativeSaveRejectionRetainsDraft",true).put("rawBlackPaletteRetained",true).put("settingsContrast",contrast.getDouble("primary"));writeEvidence()
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();before.forEach {(key,value)->put(edit,key,value)};check(edit.commit())}
        }
    }

    @Test fun manualServiceChoicesFitAndAnUnavailableChoiceKeepsTheOldSelection(){
        assumeTrue("Run real settings replay explicitly",InstrumentationRegistry.getArguments().getString("meetingReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","animations","aiConsent","apiBase","fimBaseUrl","model","aiCompletionMode","speechBackend","cloudSpeechBinding","speechLively","aiUndoBadge")
        val saved=keys.associateWith {prefs.raw.all[it]};var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("animations",false).putBoolean("aiConsent",false)
                .putString("apiBase","").putString("fimBaseUrl","").putString("model","").putString("aiCompletionMode","chat")
                .putString("speechBackend","local").putString("cloudSpeechBinding","").putBoolean("speechLively",false).remove("aiUndoBadge").commit()}
            directory=File(context.filesDir,"manual-service-replay").apply {check(isDirectory||mkdirs())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","ai").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            // The initial native navigation is acknowledged after the local Vue app
            // mounts. Do not let that acknowledgement overwrite the replay's route.
            waitDom(active,"[data-settings-page=ai]")
            route(active,"#/settings/service",".completion-mode-picker")
            waitDom(active,"#pref-aiUndoBadge")
            assertTrue("Undo feedback must default to enabled",boolean(active,"document.querySelector('#pref-aiUndoBadge').checked"))
            click(active,"#pref-aiUndoBadge");waitFor("Disabled undo hint persisted"){!prefs.flag("aiUndoBadge",true)}
            route(active,"#/settings/ai","[data-settings-page=ai]");route(active,"#/settings/service","#pref-aiUndoBadge")
            assertFalse(boolean(active,"document.querySelector('#pref-aiUndoBadge').checked"))
            click(active,"#pref-aiUndoBadge");waitFor("Undo hint re-enabled"){prefs.flag("aiUndoBadge",false)}
            run(active,"document.querySelector('.completion-mode-picker').scrollIntoView({block:'center'})")
            val cards=inspect(active,"({width:innerWidth,cards:[...document.querySelectorAll('[data-completion-mode]')].map(e=>{const r=e.getBoundingClientRect();return {left:r.left,right:r.right,height:r.height}})})")
            assertEquals(3,cards.getJSONArray("cards").length())
            for(i in 0..2){val r=cards.getJSONArray("cards").getJSONObject(i);assertTrue(r.getDouble("left")>=-1&&r.getDouble("right")<=cards.getInt("width")+1&&r.getDouble("height")>=32)}
            click(active,"[data-completion-mode=fim]");SystemClock.sleep(200)
            assertEquals("chat",prefs.text("aiCompletionMode"));assertTrue(boolean(active,"document.querySelector('[data-completion-mode=chat]')?.getAttribute('aria-pressed')==='true'"))
            assertFalse(boolean(active,"!!document.querySelector('[name=fimBaseUrl],#pref-fimBaseUrl')"))
            screenshot(active,"manual-completion-modes")
            route(active,"#/settings/speech",".speech-backend-settings")
            click(active,"[data-speech-backend=bailian]");SystemClock.sleep(200)
            assertEquals("local",prefs.text("speechBackend"));assertEquals("",prefs.text("cloudSpeechBinding"))
            val voice=inspect(active,"({width:innerWidth,controls:[...document.querySelectorAll('[data-speech-backend],#cloud-speech-model')].map(e=>{const r=e.getBoundingClientRect();return {left:r.left,right:r.right,height:r.height}})})")
            val controls=voice.getJSONArray("controls");assertEquals(3,controls.length())
            for(i in 0 until controls.length()){val r=controls.getJSONObject(i);assertTrue(r.getDouble("left")>=-1&&r.getDouble("right")<=voice.getInt("width")+1&&r.getDouble("height")>=30)}
            // Expression decoration now also supports the explicitly enabled generic LLM path.
            assertTrue(boolean(active,"document.querySelector('section[aria-label=\"活泼语音\"]')!==null"));assertFalse(prefs.flag("speechLively"))
            screenshot(active,"speech-backend-local")
        }finally {scenario?.close();instrumentation.runOnMainSync {val edit=prefs.raw.edit();saved.forEach {(key,value)->put(edit,key,value)};edit.commit()}}
    }

    @Test fun onboardingFimUsesACheckboxAndFindsItsEndpointWithoutAnotherAddressField(){
        assumeTrue("Run actual onboarding with offline protocol fixtures explicitly",InstrumentationRegistry.getArguments().getString("meetingReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","animations","apiBase","model","fimBaseUrl","aiCompletionMode","aiConsent","aiApps","private","excludedApps","selfAiDefaultInitialized","speechBackend","cloudSpeechBinding")
        val saved=keys.associateWith {prefs.raw.all[it]};val isolated=ResourceTestFixtures.isolatedContext("fim-onboarding")
        val paths=java.util.Collections.synchronizedList(mutableListOf<String>())
        val http=OkHttpClient.Builder().addInterceptor {chain->
            val path=chain.request().url.encodedPath;paths+=path
            val chat=path=="/v1/chat/completions";val success=chat||path=="/beta/completions"
            val choice=if(chat)"\"delta\":{\"content\":\"OK\"}"else "\"text\":\"1\""
            val body=if(success)"data: {\"choices\":[{\"index\":0,$choice,\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"else "{}"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if(success)200 else 404).message("offline fixture")
                .body(body.toResponseBody((if(success)"text/event-stream"else "application/json").toMediaType())).build()
        }.build()
        val client=CompletionClient(http,{task->android.os.Handler(android.os.Looper.getMainLooper()).post {task()}},{SystemClock.uptimeMillis()})
        var original:CompletionClient?=null;var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putBoolean("animations",false)
                .putString("apiBase","").putString("model","").putString("fimBaseUrl","").putString("aiCompletionMode","chat")
                .putBoolean("aiConsent",false).putBoolean("private",false).putString("excludedApps","").commit()}
            directory=File(context.filesDir,"fim-onboarding-ui").apply {check(isDirectory||mkdirs())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","ai").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitDom(active,"[data-settings-page=ai]")
            active.onActivity {activity->
                fun field(name:String)=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}
                original=field("testClient").get(activity) as CompletionClient;field("testClient").set(activity,client)
                field("secrets").set(activity,SecretStore(isolated))
            }
            route(active,"#/settings/privacy","[data-settings-page=privacy]")
            run(active,"[...document.querySelectorAll('button')].find(e=>e.textContent.includes('重新查看引导')).click()")
            waitDom(active,".setup-hero-cta");click(active,".setup-hero-cta")
            click(active,"dialog[open] .privacy-consent input");click(active,"dialog[open] .modal-footer .button.primary")
            for(page in listOf("resources","enable","select")){
                waitDom(active,"[data-setup-page=$page]");click(active,".setup-footer>.button.primary")
            }
            waitDom(active,".setup-api-question");click(active,".setup-api-question>.setup-choice:first-child")
            waitDom(active,"#setup-api-key");assertFalse(boolean(active,"!!document.querySelector('#setup-fim-base')"))
            screenshot(active,"main-service-address-only")
            run(active,"for(const [id,value] of [['setup-api-base','https://fim-ui.invalid/v1'],['setup-api-model','fixture-model'],['setup-api-key','offline-fim-fixture']]){const e=document.getElementById(id);e.value=value;e.dispatchEvent(new Event('input',{bubbles:true}))}")
            click(active,".setup-api-form>.button.primary");waitDom(active,"[data-setup-page=ai-enable]")
            click(active,".setup-footer>.button.primary");waitDom(active,".completion-checks")
            assertTrue(boolean(active,"document.querySelectorAll('.completion-checks [role=checkbox]').length===2&&!document.querySelector('.completion-mode-picker input[type=url]')"))
            assertTrue(boolean(active,"document.querySelector('[data-completion-mode=fim]').getAttribute('aria-checked')==='false'"))
            waitFor("completion page has finished its entrance"){boolean(active,"!document.querySelector('.setup-stage .setup-next-enter-active,.setup-stage .setup-next-leave-active')")}
            screenshot(active,"fim-unchecked")
            click(active,"[data-completion-mode=fim]")
            waitFor("verified FIM checkbox and saved discovered URL"){prefs.completionMode()=="fim"&&prefs.text("fimBaseUrl")=="https://fim-ui.invalid/beta/completions"&&boolean(active,"document.querySelector('[data-completion-mode=fim]').getAttribute('aria-checked')==='true'")}
            assertEquals(listOf("/v1/chat/completions","/v1/completions","/beta/completions"),paths.toList())
            assertFalse(prefs.flag("aiConsent"))
            assertTrue(boolean(active,"!!document.querySelector('.completion-mode-picker [data-test-kind=completion][data-test-phase=success].is-success')"))
            screenshot(active,"fim-verified-checked")
            click(active,"[data-completion-mode=fim]");waitFor("uncheck returns to verified Chat"){prefs.completionMode()=="chat"}
            val assistantStages=JSONArray()
            for(page in listOf("completion","spelling","prediction","assistant","reply","write","proofread","translate")){
                click(active,".setup-footer>.button.primary");waitDom(active,"[data-setup-page=$page]")
                assertTrue("No automatic tutorial on $page",boolean(active,"!!document.querySelector('[data-setup-page=$page] [data-demo-play]')"))
                if(page in listOf("reply","write","proofread","translate")){
                    click(active,".setup-assistant-settings>summary")
                    assertTrue("No independent settings for $page",boolean(active,"!!document.querySelector('.setup-assistant-settings[open] .assistant-settings')"))
                    if(page=="write"){
                        assertTrue(boolean(active,"!!document.querySelector('#pref-aiWriteThinking')&&document.querySelectorAll('[aria-labelledby=pref-aiWriteOutput-label] button').length===2"))
                        click(active,"[data-demo-play]")
                        waitFor("inline writing guide explains its real native step"){
                            var nativeStarted=false
                            active.onActivity {activity->nativeStarted=MainActivity::class.java.getDeclaredField("tourCount").apply {isAccessible=true}.getInt(activity)>0&&ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true}
                            nativeStarted&&boolean(active,"(()=>{const c=document.querySelector('[data-demo-caption]');return c?.dataset.demoPhase==='observe'&&c.getBoundingClientRect().top>=document.querySelector('.setup-stage').getBoundingClientRect().top&&c.getBoundingClientRect().bottom<=document.querySelector('.setup-stage').getBoundingClientRect().bottom})()")
                        }
                        screenshot(active,"writing-guidance-inline")
                        click(active,"[data-demo-play]")
                        waitFor("inline stop clears explanation"){boolean(active,"!document.querySelector('[data-demo-caption]')")}
                    }
                    assistantStages.put(page)
                }
            }
            click(active,".setup-footer>.button.primary");waitDom(active,"[data-setup-page=accessibility]")
            evidence.put("complete",true).put("scope","actual-vue-and-native-binding-offline-http-fixtures")
                .put("addressFields",1).put("checkboxes",2).put("verifiedPath","/beta/completions").put("globalNetworkRemainedOff",true)
                .put("assistantStages",assistantStages)
            writeEvidence()
        } finally {
            scenario?.close();client.close();original?.close();ResourceTestFixtures.cleanup(isolated)
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();saved.forEach {(key,value)->put(edit,key,value)};edit.commit()}
        }
    }

    @Test fun downloadBannerStaysReachableThroughoutSetupAndFailure(){
        assumeTrue("Run resource UI state replay explicitly",InstrumentationRegistry.getArguments().getString("meetingReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","animations")
        val saved=keys.associateWith {prefs.raw.all[it]}
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",0).putBoolean("animations",false).commit()}
            directory=File(context.filesDir,"resource-download-ui").apply {check(isDirectory||mkdirs())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitDom(active,".setup-flow")
            // Test-only UI metadata fixture. No resource readiness, files, native models or
            // production bridges are changed; actual HTTP/SHA are tested separately.
            run(active,"window.__resourcePublish=window.onNativeState;window.onNativeState=next=>{window.__resourceNative=next;window.__resourcePublish(window.__resourceFixture?{...next,resources:{...next.resources,...window.__resourceFixture}}:next)};window.Jiayu.postMessage(JSON.stringify({action:'ready'}))")
            waitFor("native state available to UI replay"){boolean(active,"!!window.__resourceNative")}
            val layouts=JSONArray()
            fun publish(phase:String,running:Boolean){
                val fixture=JSONObject().put("phase",phase).put("consented",true).put("running",running)
                    .put("allReady",false).put("canFinish",false).put("checking",false).put("indeterminate",false)
                    .put("progressStage","download").put("percent",37).put("downloadPercent",37)
                    .put("error",if(phase=="error")"状态测试：下载源暂时不可用" else "")
                run(active,"window.__resourceFixture=$fixture;window.onNativeState(window.__resourceNative)")
                waitFor("visible setup banner: $phase"){boolean(active,"!!document.querySelector('.global-download strong')&&document.querySelector('.global-download strong').textContent==='37%'")}
                waitFor("setup reserves the banner height: $phase"){boolean(active,"(()=>{const bar=document.querySelector('.global-download'),flow=document.querySelector('.setup-flow');return !!bar&&!!flow&&flow.getBoundingClientRect().top>=bar.getBoundingClientRect().bottom-1})()")}
                val bounds=inspect(active,"(()=>{const bar=document.querySelector('.global-download').getBoundingClientRect(),flow=document.querySelector('.setup-flow').getBoundingClientRect();return {barTop:bar.top,barBottom:bar.bottom,flowTop:flow.top,barRight:bar.right,width:innerWidth}})()")
                assertTrue("Banner is outside the viewport",bounds.getDouble("barTop")>=-1&&bounds.getDouble("barRight")<=bounds.getInt("width")+1)
                assertTrue("Banner covers the setup header: $bounds",bounds.getDouble("flowTop")>=bounds.getDouble("barBottom")-1)
                layouts.put(bounds.put("phase",phase))
            }
            publish("speech",true);screenshot(active,"setup-download-banner-state-fixture")
            click(active,".global-download>button");waitDom(active,"dialog[open] .resource-bundle")
            assertTrue(boolean(active,"document.querySelector('dialog[open] .resource-total strong').textContent==='37%'"))
            click(active,"dialog[open] .modal-header button");waitFor("download status closes"){boolean(active,"!document.querySelector('dialog[open]')")}
            publish("paused",false)
            publish("error",false);screenshot(active,"setup-error-banner-state-fixture")
            assertTrue(boolean(active,"document.querySelector('.global-download').textContent.includes('遇到问题')"))
            run(active,"window.onNativeState=window.__resourcePublish;delete window.__resourceFixture;delete window.__resourceNative;delete window.__resourcePublish;window.Jiayu.postMessage(JSON.stringify({action:'ready'}))")
            evidence.put("complete",true).put("scope","resource-status-ui-fixtures-only")
                .put("setupHeaderAvoided",true).put("downloadModalReachable",true).put("pausedAndErrorVisible",true)
                .put("layouts",layouts)
            writeEvidence()
        } finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();saved.forEach {(key,value)->put(edit,key,value)};edit.commit()}
        }
    }

    @Test fun customPaletteLongPressEditsRemovesAndColorsTheActualApp(){
        assumeTrue("Run the real settings workspace replay explicitly",InstrumentationRegistry.getArguments().getString("meetingReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val keys=setOf("onboardingVersion","appTheme","theme","themeLight","themeDark","colorMode","customThemes","appearanceTab","aiConsent","learning","backgroundEnabled")
        val saved=keys.associateWith {prefs.raw.all[it]}
        val colors=JSONObject().put("canvas","#E7F1F6").put("candidate","#DDE9F1").put("label","#172B40").put("muted","#526C82")
            .put("accent","#285C91").put("accent2","#467D91").put("fill","#F6FAFC").put("border","#A4B8CC")
        val palette=JSONObject().put("id","custom_window_fixture").put("name","回放配色长名称省略测试").put("dark",false).put("colors",colors)
        var scenario:ActivityScenario<MainActivity>?=null
        try {
            instrumentation.runOnMainSync {prefs.raw.edit().putInt("onboardingVersion",2).putString("appTheme","system").putString("colorMode","custom")
                .putString("theme","custom_window_fixture").putString("customThemes",JSONArray().put(palette).toString()).putInt("appearanceTab",1)
                .putBoolean("aiConsent",false).putBoolean("learning",false).putBoolean("backgroundEnabled",false).commit()}
            directory=File(context.filesDir,"burst-appearance").apply {check(isDirectory||mkdirs())}
            val active=ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java).putExtra("page","appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));scenario=active
            waitDom(active,".studio-tabs");tab(active,1)
            waitFor("custom canvas reaches the App"){boolean(active,"getComputedStyle(document.documentElement).getPropertyValue('--bg').trim().toUpperCase()==='#E7F1F6'")}
            val nameStyle=inspect(active,"(()=>{const e=document.querySelector('.theme-choice.selected .theme-name'),s=getComputedStyle(e);return {overflow:s.textOverflow,wrap:s.whiteSpace}})()")
            assertEquals("ellipsis",nameStyle.getString("overflow"));assertEquals("nowrap",nameStyle.getString("wrap"))
            longPress(active,".theme-choice.selected");waitDom(active,"dialog[open] .modal-footer")
            click(active,"dialog[open] .modal-footer button:first-child");waitDom(active,".theme-editor-meta input")
            run(active,"const e=document.querySelector('.theme-editor-meta input');e.value='回放海风';e.dispatchEvent(new Event('input',{bubbles:true}))")
            click(active,".studio-subpage .theme-apply")
            waitFor("long-press edit updates the original palette"){JSONArray(prefs.text("customThemes")).let {it.length()==1&&it.getJSONObject(0).getString("id")=="custom_window_fixture"&&it.getJSONObject(0).getString("name")=="回放海风"}&&!boolean(active,"!!document.querySelector('.studio-subpage')")}
            screenshot(active,"custom-palette-edited")
            longPress(active,".theme-choice.selected");waitDom(active,"dialog[open] .modal-footer")
            click(active,"dialog[open] .modal-footer button.danger")
            waitFor("long-press deletion removes the palette and restores default"){JSONArray(prefs.text("customThemes")).length()==0&&prefs.text("theme")=="porcelain"}
            waitFor("App follows the restored palette"){boolean(active,"getComputedStyle(document.documentElement).getPropertyValue('--bg').trim().toLowerCase()==='#eff1f5'")}
            screenshot(active,"custom-palette-deleted")
        }finally {
            scenario?.close()
            instrumentation.runOnMainSync {val edit=prefs.raw.edit();saved.forEach {(key,value)->put(edit,key,value)};edit.commit()}
        }
    }
}
