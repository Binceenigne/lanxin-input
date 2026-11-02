package me.djyx.modularime

import android.content.ContextWrapper
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.AssistantPreferences
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AssistantControlTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(n in 0 until v.childCount)yieldAll(views(v.getChildAt(n)))}
    private fun main(block:()->Unit)=i.runOnMainSync(block)
    private fun layout(root:KeyboardRoot,width:Int=390,maxHeight:Int=850){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(root.dp(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(root.dp(maxHeight),View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    private fun fixture(landscape:Boolean=false,block:(KeyboardRoot,AppPrefs,MutableList<String>)->Unit){
        val base=i.targetContext;val name="assistant-control-${java.util.UUID.randomUUID()}";lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;lateinit var prefs:AppPrefs;val actions=mutableListOf<String>()
        main {val render=if(landscape)base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply {orientation=android.content.res.Configuration.ORIENTATION_LANDSCAPE;screenWidthDp=640;screenHeightDp=360})else base;val ctx=object:ContextWrapper(render){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)};prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){actions+=it};root.keyboard(InputMode.EN26,enter="↵")}
        try{block(root,prefs,actions)}finally{main {root.dispose();feedback.close();base.deleteSharedPreferences(name)}}
    }
    private fun event(view:View,action:Int,x:Float,y:Float,started:Long=SystemClock.uptimeMillis()){
        val e=MotionEvent.obtain(started,SystemClock.uptimeMillis(),action,x,y,0);try{view.dispatchTouchEvent(e)}finally{e.recycle()}
    }
    private fun screenshot(root:KeyboardRoot,name:String){
        val image=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888);image.eraseColor(root.theme.canvas.toInt());root.draw(android.graphics.Canvas(image))
        val folder=java.io.File(i.targetContext.filesDir,"assistant-controls").apply {mkdirs()};java.io.File(folder,"$name.png").outputStream().use {image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun promptUsesOneTrailingSendButtonAndKeepsEnterForNewlines()=fixture {root,_,actions->main {
        val bar=AssistantPromptEditor(root){};bar.bind("轻思考",true);root.assistantEditor(bar);layout(root)
        assertNotNull(views(root).firstOrNull {it.tag=="assistant_prompt_close"});assertNull(views(root).firstOrNull {it.tag=="assistant_prompt_send"})
        bar.editor.setText("第一行\n第二行");layout(root)
        val send=views(root).single {it.tag=="assistant_prompt_send"};assertNotNull(send.background)
        screenshot(root,"prompt-portrait")
        assertNull(views(root).firstOrNull {it.tag=="assistant_prompt_clear"||it.tag=="assistant_prompt_close"})
        views(root).filterIsInstance<KeyView>().single {it.spec.action=="enter"}.performClick();assertEquals(listOf("enter"),actions)
        send.performClick();assertEquals(listOf("enter","ai_prompt_send"),actions)
        bar.bind("轻思考",true,"思考中…");layout(root);assertNull(views(root).firstOrNull {it.tag=="assistant_prompt_send"});assertNotNull(views(root).firstOrNull {it.tag=="assistant_prompt_close"})
        bar.bind("轻思考",true);bar.editor.text.clear();assertNotNull(views(root).firstOrNull {it.tag=="assistant_prompt_close"})
    }}
    @Test fun preeditStaysAtTheKeyboardEdgeInsteadOfAboveThePrompt()=fixture {root,_,_->main {
        val bar=AssistantPromptEditor(root){};bar.editor.setText("一行\n二行\n三行\n四行");root.assistantEditor(bar)
        root.frame(EngineFrame(raw="nihao",preedit="ni'hao"));root.aiText("你好",true);layout(root)
        val overlay=root.preedit.parent.parent as View
        assertEquals(root.candidateContentView.top.toFloat(),overlay.bottom+overlay.translationY,.6f)
        assertTrue(overlay.top+overlay.translationY>=bar.top)
        assertTrue(overlay.top+overlay.translationY<bar.bottom)
        val rect=Rect();root.preedit.getDrawingRect(rect);root.offsetDescendantRectToMyCoords(root.preedit,rect)
        rect.offset(0,overlay.translationY.toInt())
        assertTrue("Floating preedit touch rect $rect outside native region ${root.touchRegion().bounds}",root.touchRegion().contains(rect.centerX(),rect.centerY()))
    }}
    @Test fun scenarioPressFeedbackAndBusyLockBlockRepeatedActions()=fixture {root,_,_->main {
        val panel=AiPanel(root,"proofread",{},{})
        var selected=0;panel.options(listOf("one" to "自然润色","two" to "高情商"),"one","选择情景",{selected++;panel.setBusy(true)})
        layout(root);val first=views(root).single {it.tag=="ai_option_one"};val second=views(root).single {it.tag=="ai_option_two"}
        assertTrue(first.background.isStateful);first.performClick();assertEquals(1,selected);assertTrue(first.isActivated);assertFalse(first.isEnabled);assertFalse(second.isEnabled)
        val footer=views(root).single {it.tag=="ai_footer"} as ViewGroup
        assertFalse(footer.getChildAt(0).isEnabled);assertFalse(footer.getChildAt(1).isEnabled);assertFalse(footer.getChildAt(2).isEnabled);assertTrue(footer.getChildAt(3).isEnabled)
        panel.status("思考中…");screenshot(root,"polish-busy")
        second.performClick();assertEquals(1,selected);panel.setBusy(false);assertTrue(second.isEnabled);second.performClick();assertEquals(2,selected)
    }}
    @Test fun aLongPromptLeavesTheWholeKeyboardUsableInShortLandscape()=fixture(landscape=true){root,_,_->main {
        val bar=AssistantPromptEditor(root){};bar.bind("轻思考",true);bar.editor.setText("第一行要求\n第二行要求\n第三行要求\n第四行要求\n第五行要求\n第六行要求");root.assistantEditor(bar);layout(root,640,360)
        assertEquals(2,bar.editor.maxLines);assertTrue(root.keyboardContentView.bottom<=root.height)
        val send=views(root).single {it.tag=="assistant_prompt_send"};assertTrue(send.width>0&&send.height>0);screenshot(root,"prompt-landscape")
    }}
    @Test fun languageReorderingPersistsFirstDefaultAndLegacyChoiceMigrates()=fixture {root,prefs,_->main {
        prefs.put("aiTranslateLanguage","ja");assertEquals("ja",AssistantPreferences.defaultLanguage(prefs));assertEquals("ja",AssistantPreferences.orderedLanguages(prefs).keys.first())
        prefs.put("aiTranslateLanguages","[\"fr\",\"ja\",\"en\"]");assertEquals("fr",prefs.text("aiTranslateLanguage"));assertEquals("fr",AssistantPreferences.defaultLanguage(AppPrefs(prefs.context)))
        val panel=AiPanel(root,"translate",{},{})
        panel.options(AssistantPreferences.orderedLanguages(prefs).toList(),"fr","点选语言直接翻译",{panel.setBusy(true)})
        layout(root);views(root).single {it.tag=="ai_option_fr"}.performClick();panel.status("思考中…");screenshot(root,"translate-busy")
        val footer=views(root).single {it.tag=="ai_footer"} as ViewGroup;assertFalse(footer.getChildAt(0).isEnabled);assertTrue(footer.getChildAt(3).isEnabled)
        prefs.raw.edit().remove("aiTranslateLanguages").putString("aiTranslateLanguage","lzh").commit();assertEquals("lzh",AssistantPreferences.defaultLanguage(prefs))
    }}
    @Test fun heldDirectionRepeatsAndReleaseOrCancelStopsIt()=fixture {root,_,actions->
        lateinit var sector:View;var x=0f;var y=0f;var started=0L
        main {root.editPad(false);layout(root);sector=views(root).single {it.contentDescription=="向右移动"};x=sector.width*.84f;y=sector.height/2f;started=SystemClock.uptimeMillis();event(sector,MotionEvent.ACTION_DOWN,x,y,started)}
        SystemClock.sleep(580)
        var count=0;main {assertTrue(actions.count {it=="right"}>=3);event(sector,MotionEvent.ACTION_UP,x,y,started);count=actions.size}
        SystemClock.sleep(170);main {assertEquals(count,actions.size);event(sector,MotionEvent.ACTION_DOWN,x,y);event(sector,MotionEvent.ACTION_CANCEL,x,y)}
        SystemClock.sleep(400);main {assertEquals(count,actions.size)}
    }
    @Test fun toolbarArrowHoldRepeatsWithoutAnExtraReleaseClick()=fixture {root,prefs,actions->
        lateinit var key:KeyView;var started=0L
        main {prefs.put("toolbar","menu,left,right,hide");root.keyboard(InputMode.EN26);layout(root);key=views(root).filterIsInstance<KeyView>().single {it.spec.action=="left"};started=SystemClock.uptimeMillis();event(key,MotionEvent.ACTION_DOWN,key.width/2f,key.height/2f,started)}
        SystemClock.sleep(580);var count=0;main {assertTrue(actions.count {it=="left"}>=3);count=actions.size;event(key,MotionEvent.ACTION_UP,key.width/2f,key.height/2f,started);assertEquals(count,actions.size)}
        SystemClock.sleep(160);main {assertEquals(count,actions.size)}
    }
    @Test fun bothHistoryToolsSwipeEitherDirectionAndDisabledRedoCannotBeTapped()=fixture {root,prefs,actions->main {
        var redo=false;root.featureAvailability={it!="redo"||redo};prefs.put("toolbar","menu,undo,redo,hide");root.keyboard(InputMode.EN26);layout(root)
        fun key(id:String)=views(root).filterIsInstance<KeyView>().single {it.spec.action==id}
        assertFalse(key("redo").actionAvailable);assertFalse(key("redo").performClick());assertTrue(actions.isEmpty())
        fun swipe(view:View,left:Boolean){val start=SystemClock.uptimeMillis();val x=if(left)view.width*.8f else view.width*.2f;val end=if(left)view.width*.2f else view.width*.8f;event(view,MotionEvent.ACTION_DOWN,x,view.height/2f,start);event(view,MotionEvent.ACTION_MOVE,end,view.height/2f,start);event(view,MotionEvent.ACTION_UP,end,view.height/2f,start)}
        swipe(key("redo"),true);assertEquals(listOf("undo"),actions)
        redo=true;root.refreshAvailability();swipe(key("undo"),false);assertEquals(listOf("undo","redo"),actions)
        root.grid("工具","menu",listOf("撤回" to "undo","重做" to "redo"));layout(root)
        swipe(views(root).single {it.tag=="undo"},false);swipe(views(root).single {it.tag=="redo"},true);assertEquals(listOf("undo","redo","redo","undo"),actions)
        prefs.put("bottomMode","accessory");prefs.put("bottomActions","undo,redo");root.renderAccessory();layout(root);assertTrue(views(root).filterIsInstance<KeyView>().count {it.spec.action in setOf("undo","redo")}>=4)
    }}
}
