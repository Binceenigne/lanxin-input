package me.djyx.modularime

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.AiEditNotice
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SymbolAndNoticeTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(n in 0 until view.childCount)yieldAll(descendants(view.getChildAt(n)))}
    private fun layout(root:KeyboardRoot,width:Int=1080){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2200,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
    private fun withRoot(block:(KeyboardRoot,AppPrefs,MutableList<String>)->Unit){
        val base=i.targetContext;val name="symbol-notice-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false);prefs.put("backgroundEnabled",false);prefs.put("layout","full")
            val actions=mutableListOf<String>();val feedback=Feedback(ctx,prefs);val root=KeyboardRoot(ctx,prefs,feedback){actions+=it}
            try{block(root,prefs,actions)}finally{root.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun aDragStartingOnASymbolScrollsTheRightGridWithoutTyping()=withRoot {root,_,actions->
        val symbols=(0..159).map {"字$it" to "symbol:$it"}
        root.symbolBoard("数学",true,listOf("常用","数学"),symbols);layout(root)
        val scroll=descendants(root).filterIsInstance<ScrollView>().single {it.tag=="symbol_grid_scroll"}
        assertTrue(scroll.getChildAt(0).height>scroll.height)
        val cell=descendants(scroll).filterIsInstance<TextView>().single {it.tag=="symbol:12"}
        val rect=Rect(0,0,cell.width,cell.height);root.offsetDescendantRectToMyCoords(cell,rect)
        val x=rect.exactCenterX();val y=rect.exactCenterY();val start=SystemClock.uptimeMillis()
        fun send(action:Int,dy:Float,t:Long){val e=MotionEvent.obtain(start,start+t,action,x,y+dy,0);try{root.dispatchTouchEvent(e)}finally{e.recycle()}}
        send(MotionEvent.ACTION_DOWN,0f,0);for(n in 1..8)send(MotionEvent.ACTION_MOVE,-n*root.dp(12).toFloat(),n*20L);send(MotionEvent.ACTION_CANCEL,-root.dp(96).toFloat(),180)
        assertTrue("Symbol key intercepted the vertical drag",scroll.scrollY>root.dp(20));assertTrue(actions.isEmpty())
        val key=descendants(scroll).filterIsInstance<TextView>().first();key.performClick();assertEquals("symbol:0",actions.single())
    }
    @Test fun symbolsShareAFlatSurfaceAcrossTexturesAndStillFollowThePalette()=withRoot {root,prefs,_->
        val symbols=listOf("！","？","（","）","＋","－","×","÷").map {it to "symbol:$it"}
        for(texture in listOf("jelly","material","glass","lan","trigger","flat")){
            prefs.put("texture",texture)
            if(root.panel!="symbols")root.symbolBoard("数学",true,listOf("常用","数学"),symbols)else root.refreshTheme()
            layout(root)
            val scroll=descendants(root).filterIsInstance<ScrollView>().single {it.tag=="symbol_grid_scroll"}
            assertTrue(descendants(scroll).none {it is KeyView})
            val key=descendants(scroll).filterIsInstance<TextView>().single {it.tag=="symbol:！"}
            assertEquals(0f,key.elevation,0f)
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);bitmap.eraseColor(root.theme.canvas.toInt());root.draw(Canvas(bitmap))
            val folder=File(i.targetContext.filesDir,"symbol-panel-grid").apply {mkdirs()};File(folder,"symbols-$texture.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            val rect=Rect(0,0,key.width,key.height);root.offsetDescendantRectToMyCoords(key,rect)
            assertEquals("Symbol cells gained a per-key surface",root.theme.fill.toInt(),bitmap.getPixel(rect.left+root.dp(2),rect.top+root.dp(2)));bitmap.recycle()
        }
        prefs.put("theme","ink");root.refreshTheme();layout(root)
        val scroll=descendants(root).filterIsInstance<ScrollView>().single {it.tag=="symbol_grid_scroll"}
        val key=descendants(scroll).filterIsInstance<TextView>().single {it.tag=="symbol:！"}
        assertEquals(me.djyx.modularime.core.ThemeContrast.readable(root.theme.label,listOf(root.theme.fill),4.5).toInt(),key.currentTextColor)
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);bitmap.eraseColor(root.theme.canvas.toInt());root.draw(Canvas(bitmap))
        val folder=File(i.targetContext.filesDir,"symbol-panel-grid").apply {mkdirs()};File(folder,"symbols-dark.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun smallAndWideFlatPanelsKeepFourColumnsAndTheirActionsInBounds()=withRoot {root,_,actions->
        val symbols=(0..79).map {"符$it" to "symbol:$it"}
        for((width,height) in listOf(320 to 240,640 to 180)){
            val panel=me.djyx.modularime.ui.SymbolPanel(root,"常用",false,listOf("常用","中文","英文","数学","日文"),symbols,0,0,{},{})
            panel.measure(View.MeasureSpec.makeMeasureSpec(root.dp(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(root.dp(height),View.MeasureSpec.EXACTLY));panel.layout(0,0,panel.measuredWidth,panel.measuredHeight)
            val scroll=descendants(panel).filterIsInstance<ScrollView>().single {it.tag=="symbol_grid_scroll"}
            assertTrue(scroll.getChildAt(0).height>scroll.height)
            val cells=descendants(scroll).filterIsInstance<TextView>().filter {it.tag in listOf("symbol:0","symbol:1","symbol:2","symbol:3")}.toList()
            assertEquals(4,cells.size);assertTrue(cells.all {kotlin.math.abs(it.width-cells.first().width)<=1})
            val back=descendants(panel).single {it.tag=="back_panel"};val bounds=Rect(0,0,back.width,back.height);panel.offsetDescendantRectToMyCoords(back,bounds)
            assertTrue(bounds.left>=0&&bounds.bottom<=panel.height);back.performClick();assertEquals("back_panel",actions.last())
            val bitmap=Bitmap.createBitmap(panel.width,panel.height,Bitmap.Config.ARGB_8888);bitmap.eraseColor(root.theme.canvas.toInt());panel.draw(Canvas(bitmap))
            val folder=File(i.targetContext.filesDir,"symbol-panel-grid").apply {mkdirs()};File(folder,"panel-$width.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }
    }
    @Test fun flatPanelsRememberBothScrollsAcrossCategoriesAndThemeRefresh(){
        val base=i.targetContext;val name="symbol-scroll-${java.util.UUID.randomUUID()}";lateinit var root:KeyboardRoot;lateinit var prefs:AppPrefs;lateinit var feedback:Feedback
        val categories=listOf("常用","中文","英文","网址","邮箱","数字","数学","序号","拼音","日文","音标","希腊","拉丁","制表","箭头","货币")
        val japanese="あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをんアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン".map {it.toString() to "symbol:$it"}
        val math="＋－×÷＝≠≈≡≤≥±∞∑∏√∫∂∈∉∩∪∅∧∨¬∀∃⊂⊃⊆⊇∠⊥∥°′″".map {it.toString() to "symbol:$it"}
        fun scroll(tag:String)=descendants(root).filterIsInstance<ScrollView>().single {it.tag==tag}
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
            try {
                scenario.onActivity {activity->
                    activity.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                    activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                    val context=object:ContextWrapper(activity){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                    prefs=AppPrefs(context);prefs.put("animations",false);prefs.put("haptic",false);feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){}
                    root.symbolBoard("日文",true,categories,japanese)
                    activity.setContentView(FrameLayout(activity).apply {isFocusableInTouchMode=true;addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));requestFocus()})
                }
                i.waitForIdleSync();var categoryY=0;var japaneseY=0
                scenario.onActivity {
                    scroll("symbol_category_scroll").scrollTo(0,root.dp(90));scroll("symbol_grid_scroll").scrollTo(0,root.dp(80))
                    categoryY=scroll("symbol_category_scroll").scrollY;japaneseY=scroll("symbol_grid_scroll").scrollY
                    assertTrue(categoryY>0&&japaneseY>0);root.symbolBoard("数学",true,categories,math)
                }
                i.waitForIdleSync()
                scenario.onActivity {assertEquals(categoryY,scroll("symbol_category_scroll").scrollY);assertEquals(0,scroll("symbol_grid_scroll").scrollY)
                    scroll("symbol_grid_scroll").scrollTo(0,root.dp(60));root.symbolBoard("日文",true,categories,japanese)}
                i.waitForIdleSync()
                scenario.onActivity {assertEquals(categoryY,scroll("symbol_category_scroll").scrollY);assertEquals(japaneseY,scroll("symbol_grid_scroll").scrollY)
                    prefs.put("texture","material");root.refreshTheme()}
                i.waitForIdleSync()
                scenario.onActivity {
                    assertEquals(categoryY,scroll("symbol_category_scroll").scrollY);assertEquals(japaneseY,scroll("symbol_grid_scroll").scrollY)
                    root.keyboard(InputMode.ZH26)
                    val common=listOf("#","（）","“”",":","*","/","+","!","《》",";","=","-","！","_","[]","()","?","%")
                    root.symbolBoard("常用",false,categories,common.map {it to if(it in setOf("（）","“”","《》","[]","()"))"pair:$it"else"symbol:$it"})
                }
                i.waitForIdleSync();val bounds=Rect()
                scenario.onActivity {assertTrue(descendants(root).single {it.tag=="symbol_panel"}.getGlobalVisibleRect(bounds))}
                val screenshot=i.uiAutomation.takeScreenshot()?:error("No native capture")
                val cropped=Bitmap.createBitmap(screenshot,bounds.left,bounds.top,bounds.width(),bounds.height())
                val folder=File(base.filesDir,"symbol-panel-grid").apply {mkdirs()};File(folder,"reference-native.png").outputStream().use {cropped.compress(Bitmap.CompressFormat.PNG,100,it)};cropped.recycle();screenshot.recycle()
            }finally {scenario.onActivity {root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
    @androidx.test.filters.SdkSuppress(minSdkVersion=29)
    @Test fun completionNoticeIsTappableAndKeepsEditorFocusAndKeyboardHeight(){
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;lateinit var editor:EditText
        val notice=AiEditNotice(5_000);var invoked=0;var expired=0;var height=0;val hit=Rect()
        val name="ai-notice-${java.util.UUID.randomUUID()}";val base=i.targetContext
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {s->
            try{
                s.onActivity {a->
                    a.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                    val ctx=object:ContextWrapper(a){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                    val prefs=AppPrefs(ctx);prefs.put("aiUndoPosition","left");prefs.put("animations",false);prefs.put("haptic",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    val frame=FrameLayout(a);editor=EditText(a).apply {setText("保留焦点");setSelection(2);showSoftInputOnFocus=false}
                    frame.addView(editor,FrameLayout.LayoutParams(-1,root.dp(60),Gravity.TOP).apply {topMargin=root.dp(80)});frame.addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));a.setContentView(frame);editor.requestFocus()
                    root.aiText("独立联想区域",true,"inline")
                }
                i.waitForIdleSync();s.onActivity {a->height=root.height;assertTrue(notice.show(root,"替换完成",{invoked++},{expired++}));assertSame(editor,a.currentFocus)}
                i.waitForIdleSync()
                val screenshot=i.uiAutomation.takeScreenshot()?:error("No screenshot")
                val folder=File(base.filesDir,"symbols-ai-undo").apply {mkdirs()};File(folder,"ai-edit-badge.png").outputStream().use {screenshot.compress(Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
                s.onActivity {a->
                    val action=android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {descendants(it)}.single {it.tag=="ai_edit_undo"}
                    assertTrue(action.isShown);assertSame(editor,a.currentFocus);assertEquals(height,root.height);assertEquals(2,editor.selectionEnd)
                    assertEquals("撤销",(action as TextView).text.toString());assertTrue(action.width<=root.dp(40)&&action.height<=root.dp(24))
                    val at=IntArray(2);action.getLocationOnScreen(at);hit.set(at[0],at[1],at[0]+action.width,at[1]+action.height)
                    root.aiNoticeAnchorView.getLocationOnScreen(at);assertEquals(at[1]+root.aiNoticeAnchorView.height,hit.bottom);assertEquals(at[0]+root.dp(4),hit.left)
                    assertEquals(0f,((action.background as android.graphics.drawable.RippleDrawable).getDrawable(0) as android.graphics.drawable.GradientDrawable).cornerRadius)
                    assertTrue(root.ai.isShown);assertEquals("独立联想区域",root.ai.text.toString())
                }
                val down=SystemClock.uptimeMillis()
                for(type in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),type,hit.exactCenterX(),hit.exactCenterY(),0)
                    try{i.sendPointerSync(event)}finally{event.recycle()}
                }
                i.waitForIdleSync();s.onActivity {a->
                    assertEquals(1,invoked);assertEquals(0,expired);assertFalse(notice.showing);assertSame(editor,a.currentFocus);assertEquals(2,editor.selectionEnd)
                    val point=IntArray(2);editor.getLocationOnScreen(point)
                    val caretX=point[0]+editor.compoundPaddingLeft+editor.layout.getPrimaryHorizontal(editor.selectionEnd)
                    val caretTop=point[1]+editor.compoundPaddingTop.toFloat()
                    root.prefs.put("aiUndoPosition","caret")
                    root.undoCursor(android.view.inputmethod.CursorAnchorInfo.Builder().setMatrix(android.graphics.Matrix())
                        .setSelectionRange(2,2).setInsertionMarkerLocation(caretX,caretTop,caretTop+root.dp(20),caretTop+root.dp(24),android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION).build())
                    assertTrue(notice.show(root,"输入完成",{invoked++},{expired++}))
                }
                i.waitForIdleSync();s.onActivity {a->
                    val badge=android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {descendants(it)}.single {it.tag=="ai_edit_undo"}
                    val point=IntArray(2);badge.getLocationOnScreen(point);val caret=root.aiNoticeCaret!!
                    val host=IntArray(2);root.candidateContentView.getLocationOnScreen(host)
                    val visible=Rect();root.getWindowVisibleDisplayFrame(visible)
                    val diagnostic="caret=$caret host=${host.toList()} display=${root.resources.displayMetrics.widthPixels}x${root.resources.displayMetrics.heightPixels} frame=$visible actual=${point.toList()}"
                    assertEquals(diagnostic,caret.left+root.dp(3),point[0]);assertEquals(diagnostic,caret.bottom+root.dp(3),point[1]);assertSame(editor,a.currentFocus)
                    notice.dismiss()
                    root.prefs.put("aiUndoBadge",false);assertFalse(notice.show(root,"输入完成",{fail("Disabled badge clicked")},{expired++}));assertFalse(notice.showing)
                }
            }finally{s.onActivity {notice.dismiss();root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
    @Test fun completionNoticeExpiresAndDoesNotLeaveAnInvisibleUndoTarget(){
        val ready=CountDownLatch(1);val notice=AiEditNotice(180);lateinit var feedback:Feedback;lateinit var root:KeyboardRoot
        val base=i.targetContext;val name="ai-notice-timeout-${java.util.UUID.randomUUID()}"
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {s->
            try{
                s.onActivity {a->
                    val ctx=object:ContextWrapper(a){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                    val prefs=AppPrefs(ctx);prefs.put("aiUndoPosition","left");prefs.put("animations",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    a.setContentView(FrameLayout(a).apply {addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))});root.post {assertTrue(notice.show(root,"输入完成",{fail("Expired action clicked")},{ready.countDown()}))}
                }
                assertTrue(ready.await(5,TimeUnit.SECONDS));s.onActivity {assertFalse(notice.showing)}
            }finally{s.onActivity {notice.dismiss();root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
    @androidx.test.filters.SdkSuppress(minSdkVersion=29)
    @Test fun defaultCompletionBadgeFadesAndExpiresWithoutReplacingTheAiSuggestion(){
        org.junit.Assume.assumeTrue(android.animation.ValueAnimator.areAnimatorsEnabled())
        val ready=CountDownLatch(1);val sampled=CountDownLatch(1);val notice=AiEditNotice()
        lateinit var feedback:Feedback;lateinit var root:KeyboardRoot
        var start=0L;var elapsed=0L;var alpha=1f
        val base=i.targetContext;val name="ai-badge-fade-${java.util.UUID.randomUUID()}"
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {s->
            try{
                s.onActivity {a->
                    val ctx=object:ContextWrapper(a){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                    val prefs=AppPrefs(ctx);prefs.put("aiUndoPosition","left");prefs.put("animations",true);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    a.setContentView(FrameLayout(a).apply {addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))});root.aiText("保留联想",true,"inline")
                    root.post {
                        start=SystemClock.uptimeMillis();assertTrue(notice.show(root,"输入完成",{fail("Expired badge clicked")},{elapsed=SystemClock.uptimeMillis()-start;ready.countDown()}))
                        root.postDelayed({
                            alpha=android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {descendants(it)}.singleOrNull {it.tag=="ai_edit_notice"}?.alpha?:-1f
                            sampled.countDown()
                        },650)
                    }
                }
                assertTrue(sampled.await(5,TimeUnit.SECONDS));assertTrue("Badge did not fade immediately: $alpha",alpha>.15f&&alpha<.8f)
                assertTrue(ready.await(5,TimeUnit.SECONDS));assertTrue("Unexpected default badge lifetime: $elapsed",elapsed in 1_400L..2_400L)
                s.onActivity {
                    assertFalse(notice.showing);assertEquals("保留联想",root.ai.text.toString())
                    assertFalse(android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {descendants(it)}.any {it.tag=="ai_edit_undo"&&it.isShown})
                }
                File(base.filesDir,"symbols-ai-undo/badge-lifetime.json").apply {parentFile!!.mkdirs();writeText("{\"elapsedMs\":$elapsed,\"alphaAt650ms\":$alpha}")}
            }finally{s.onActivity {notice.dismiss();root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
}
