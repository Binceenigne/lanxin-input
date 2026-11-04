package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Native controls only; all input is fixed synthetic test content. */
@RunWith(AndroidJUnit4::class)
class LargeScreenPresentationTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun fixture(block:(KeyboardRoot,AppPrefs,MutableList<String>)->Unit){
        val context=ResourceTestFixtures.isolatedContext("large-presentation")
        try {instrumentation.runOnMainSync {
            val prefs=AppPrefs(context);prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("backgroundEnabled",false).commit()
            val feedback=Feedback(context,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(context,prefs,feedback){actions.add(it)}
            try {block(root,prefs,actions)}finally{root.dispose();feedback.close()}
        }}finally{ResourceTestFixtures.cleanup(context)}
    }
    private fun layout(root:KeyboardRoot){
        val metrics=root.resources.displayMetrics
        root.setFloatingViewportHeight(metrics.heightPixels)
        root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
    }
    private fun rect(root:KeyboardRoot,view:View)=Rect(0,0,view.width,view.height).apply {root.offsetDescendantRectToMyCoords(view,this)}
    private fun touch(view:View,action:Int,x:Float,y:Float){
        val now=SystemClock.uptimeMillis();val event=MotionEvent.obtain(now,now,action,x,y,0)
        try {assertTrue(view.dispatchTouchEvent(event))}finally{event.recycle()}
    }
    private fun record(root:KeyboardRoot,label:String){
        val folder=File(instrumentation.targetContext.cacheDir,"large-presentation").apply {mkdirs()}
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        try {root.draw(Canvas(bitmap));File(folder,"${root.width}x${root.height}-$label.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{bitmap.recycle()}
    }
    @Test fun splitNineKeyAndNumbersKeepUsableCompleteKeypads()=fixture {root,prefs,actions->
        prefs.put("layout","split")
        for(mode in listOf(InputMode.ZH9,InputMode.NUMBERS)){
            root.keyboard(mode);layout(root)
            val copies=descendants(root).filterIsInstance<KeyView>().filter {it.spec.action=="5"||it.spec.action=="literal:5"}.toList()
            assertEquals(2,copies.size)
            assertTrue(rect(root,copies[0]).right<root.width/2);assertTrue(rect(root,copies[1]).left>root.width/2)
            copies.forEach {it.performClick()};assertEquals(if(mode==InputMode.ZH9)listOf("literal:5","5")else listOf("literal:5","literal:5"),actions.takeLast(2))
            record(root,mode.name)
        }
    }
    @Test fun symbolsAndEmojiKeepTheirSplitGapAndInnerScrolling()=fixture {root,prefs,_->
        prefs.put("layout","split");root.keyboard(InputMode.ZH26)
        root.symbolBoard("常用",true,listOf("常用","中文","英文"),(1..120).map {it.toString() to "literal:$it"});layout(root)
        val scroll=descendants(root).filterIsInstance<android.widget.ScrollView>().first {it.tag=="symbol_grid_scroll"}
        scroll.scrollTo(0,10000);assertTrue(scroll.scrollY>0)
        val rows=descendants(root).filter {it.tag=="split_panel_row"}.filterIsInstance<ViewGroup>().toList()
        assertTrue(rows.isNotEmpty());assertTrue(rows.all {it.getChildAt(1).width>root.dp(20)})
        record(root,"symbols")
        root.emojiBoard("常用",listOf("常用"),listOf("😊","👋","(｡･ω･｡)","🎉","😀","✨"),setOf("(｡･ω･｡)"),{},{});layout(root)
        assertTrue(descendants(root).any {it.tag=="split_panel_row"})
        assertTrue(descendants(root).filterIsInstance<TextView>().any {it.text.toString()=="(｡･ω･｡)"&&it.width>0})
        record(root,"emoji")
    }
    @Test fun idleStatusUsesOneCompactRowInBothLanguagesAndHiddenNeverHidesSpelling()=fixture {root,prefs,_->
        root.hardwareMode=true
        for(mode in listOf(InputMode.ZH26,InputMode.EN26)){
            root.keyboard(mode);root.frame(EngineFrame());layout(root)
            val menu=descendants(root).first {it.tag=="hardware_candidate_menu"}
            assertEquals(View.VISIBLE,root.getChildAt(1).visibility);assertEquals(View.VISIBLE,menu.visibility);assertEquals(root.dp(40),menu.height)
            assertTrue(menu.width<root.dp(240))
            prefs.put("hardwareIdleIndicator","hidden");root.frame(EngineFrame());layout(root)
            assertEquals(View.INVISIBLE,root.getChildAt(1).visibility)
            root.frame(EngineFrame(raw="ni",preedit="ni"));layout(root)
            assertEquals(View.VISIBLE,root.getChildAt(1).visibility)
            prefs.put("hardwareIdleIndicator","always")
        }
        root.hardwareMode=false;layout(root)
        assertEquals(View.VISIBLE,root.keyboardContentView.visibility)
        assertFalse(descendants(root.getChildAt(1)).any {it.tag=="hardware_candidate_menu"})
    }
    @Test fun floatingDragAndResizeMoveBeforeReleaseAndPersistOnlyAtTheEnd()=fixture {root,prefs,_->
        prefs.put("layout","floating");prefs.put("floatY",40);root.keyboard(InputMode.ZH26);layout(root)
        val handle=descendants(root).first {it.contentDescription?.toString()?.startsWith("浮动键盘把手")==true}
        val before=rect(root,root.getChildAt(1));val savedX=prefs.number("floatX",50)
        touch(handle,MotionEvent.ACTION_DOWN,30f,10f);touch(handle,MotionEvent.ACTION_MOVE,160f,-50f);layout(root)
        val moved=rect(root,root.getChildAt(1));assertTrue(moved.left>before.left);assertTrue(moved.top<before.top)
        assertEquals(savedX,prefs.number("floatX",50))
        touch(handle,MotionEvent.ACTION_UP,160f,-50f);assertNotEquals(savedX,prefs.number("floatX",50))
        layout(root);assertTrue(kotlin.math.abs(rect(root,root.getChildAt(1)).left-moved.left)<=1)
        prefs.put("floatX",50);assertFalse(prefs.raw.contains("floatXFine"))
        val resize=descendants(root).first {it.contentDescription=="拖动调整浮动键盘宽度与高度"}
        val body=root.getChildAt(2);val oldWidth=body.width;val oldHeight=body.height
        touch(resize,MotionEvent.ACTION_DOWN,5f,5f);touch(resize,MotionEvent.ACTION_MOVE,90f,55f);layout(root)
        assertTrue(body.width>oldWidth);assertTrue(body.height>oldHeight)
        touch(resize,MotionEvent.ACTION_UP,90f,55f);layout(root);record(root,"floating")
        assertTrue(rect(root,body).left>=0);assertTrue(rect(root,body).right<=root.width)
    }
    @Test fun splitHandwritingIgnoresHingeAndAcceptsEitherWritingArea()=fixture {root,prefs,_->
        val ink=InkCanvas(root.context,0xff123456.toInt(),animateInk=false){}
        ink.splitGapPercent=20;ink.layout(0,0,1000,400)
        touch(ink,MotionEvent.ACTION_DOWN,500f,200f);touch(ink,MotionEvent.ACTION_UP,500f,200f)
        assertTrue(ink.snapshot().isEmpty())
        for(x in listOf(100f,800f)){
            touch(ink,MotionEvent.ACTION_DOWN,x,100f);touch(ink,MotionEvent.ACTION_UP,x+20,130f)
            assertEquals(1,ink.snapshot().size);ink.clearSilently()
        }
    }
}
