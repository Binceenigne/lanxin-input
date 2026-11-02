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
        val cell=descendants(scroll).filterIsInstance<KeyView>().first {it.top+it.height<scroll.height&&it.spec.action=="symbol:12"}
        val rect=Rect(0,0,cell.width,cell.height);root.offsetDescendantRectToMyCoords(cell,rect)
        val x=rect.exactCenterX();val y=rect.exactCenterY();val start=SystemClock.uptimeMillis()
        fun send(action:Int,dy:Float,t:Long){val e=MotionEvent.obtain(start,start+t,action,x,y+dy,0);try{root.dispatchTouchEvent(e)}finally{e.recycle()}}
        send(MotionEvent.ACTION_DOWN,0f,0);for(n in 1..8)send(MotionEvent.ACTION_MOVE,-n*root.dp(12).toFloat(),n*20L);send(MotionEvent.ACTION_CANCEL,-root.dp(96).toFloat(),180)
        assertTrue("Symbol key intercepted the vertical drag",scroll.scrollY>root.dp(20));assertTrue(actions.isEmpty())
        val key=descendants(scroll).filterIsInstance<KeyView>().first();key.performClick();assertEquals("symbol:0",actions.single())
    }
    @Test fun everyTextureRepaintsTheSymbolCapsAndDefaultSpacingWorksOnShortLandscape()=withRoot {root,prefs,_->
        val symbols=listOf("！","？","（","）","＋","－","×","÷").map {it to "symbol:$it"}
        val images=mutableListOf<IntArray>()
        for(texture in listOf("jelly","material","glass","lan")){
            prefs.put("texture",texture)
            if(root.panel!="symbols")root.symbolBoard("数学",true,listOf("常用","数学"),symbols)else root.refreshTheme()
            layout(root)
            val key=descendants(root).filterIsInstance<KeyView>().first {it.spec.action=="symbol:！"}
            assertTrue(key.typingKey);assertTrue(key.scrollable)
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
            val folder=File(i.targetContext.filesDir,"symbols-ai-undo").apply {mkdirs()};File(folder,"symbols-$texture.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            val rect=Rect(0,0,key.width,key.height);root.offsetDescendantRectToMyCoords(key,rect)
            val pixels=IntArray(rect.width()*rect.height());bitmap.getPixels(pixels,0,rect.width(),rect.left,rect.top,rect.width(),rect.height());images+=pixels;bitmap.recycle()
        }
        for(n in 1 until images.size)assertFalse("Texture did not change the symbol cap",images[0].contentEquals(images[n]))
        layout(root,720);val scroll=descendants(root).filterIsInstance<ScrollView>().single {it.tag=="symbol_grid_scroll"};assertTrue(scroll.width>0);assertTrue(scroll.height>0)
    }
    @androidx.test.filters.SdkSuppress(minSdkVersion=29)
    @Test fun completionNoticeIsTappableAndKeepsEditorFocusAndKeyboardHeight(){
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;lateinit var editor:EditText
        val notice=AiEditNotice();var invoked=0;var expired=0;var height=0
        val name="ai-notice-${java.util.UUID.randomUUID()}";val base=i.targetContext
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {s->
            try{
                s.onActivity {a->
                    a.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                    val ctx=object:ContextWrapper(a){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                    val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    val frame=FrameLayout(a);editor=EditText(a).apply {setText("保留焦点");setSelection(2);showSoftInputOnFocus=false}
                    frame.addView(editor,FrameLayout.LayoutParams(-1,root.dp(60),Gravity.TOP));frame.addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));a.setContentView(frame);editor.requestFocus()
                }
                i.waitForIdleSync();s.onActivity {a->height=root.height;assertTrue(notice.show(root,"替换完成",{invoked++},{expired++}));assertSame(editor,a.currentFocus)}
                i.waitForIdleSync()
                val screenshot=i.uiAutomation.takeScreenshot()?:error("No screenshot")
                val folder=File(base.filesDir,"symbols-ai-undo").apply {mkdirs()};File(folder,"ai-edit-notice.png").outputStream().use {screenshot.compress(Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
                s.onActivity {a->
                    val action=android.view.inspector.WindowInspector.getGlobalWindowViews().asSequence().flatMap {descendants(it)}.single {it.tag=="ai_edit_undo"}
                    assertTrue(action.isShown);assertSame(editor,a.currentFocus);assertEquals(height,root.height);assertEquals(2,editor.selectionEnd)
                    action.performClick();assertEquals(1,invoked);assertEquals(0,expired);assertFalse(notice.showing)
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
                    val prefs=AppPrefs(ctx);prefs.put("animations",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    a.setContentView(FrameLayout(a).apply {addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))});root.post {assertTrue(notice.show(root,"输入完成",{fail("Expired action clicked")},{ready.countDown()}))}
                }
                assertTrue(ready.await(5,TimeUnit.SECONDS));s.onActivity {assertFalse(notice.showing)}
            }finally{s.onActivity {notice.dismiss();root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
}
