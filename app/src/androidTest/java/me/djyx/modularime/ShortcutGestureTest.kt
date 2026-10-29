package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Real view event streams and main-looper timers; no recognizer or microphone output is fabricated. */
@RunWith(AndroidJUnit4::class)
class ShortcutGestureTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun ui(block:()->Unit)=instrumentation.runOnMainSync {block()}
    private inner class Fixture(val context:Context) {
        val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false);put("backgroundEnabled",false)}
        val actions=mutableListOf<String>()
        var onAction:(String)->Unit={}
        private val action:(String)->Unit={actions.add(it);onAction(it)}
        val feedback=Feedback(context,prefs)
        val root=KeyboardRoot(context,prefs,feedback,action)
        private val routers=mutableListOf<KeyGestureRouter>()
        val downTime=SystemClock.uptimeMillis()
        fun key(id:String):KeyView {
            val key=KeyView(context,KeySpec(if(id=="space")""else"删除",id),prefs.theme(),prefs,feedback,action)
            val router=KeyGestureRouter(key,prefs,feedback,action);routers.add(router)
            key.gestureDelegate=router::onTouch;key.gestureCleanup=router::dispose
            FrameLayout(context).addView(key,FrameLayout.LayoutParams(dp(200),dp(100)))
            key.measure(View.MeasureSpec.makeMeasureSpec(dp(200),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(dp(100),View.MeasureSpec.EXACTLY));key.layout(0,0,key.measuredWidth,key.measuredHeight)
            return key
        }
        fun dp(value:Int)=(value*context.resources.displayMetrics.density+.5f).toInt()
        fun event(view:View,action:Int,x:Float,y:Float,time:Long){
            val d=context.resources.displayMetrics.density;val event=MotionEvent.obtain(downTime,downTime+time,action,x*d,y*d,0)
            view.dispatchTouchEvent(event);event.recycle()
        }
        fun pointers(view:View,action:Int,ids:IntArray,time:Long){
            val d=context.resources.displayMetrics.density
            val properties=ids.map {id->MotionEvent.PointerProperties().apply {this.id=id;toolType=MotionEvent.TOOL_TYPE_FINGER}}.toTypedArray()
            val coords=ids.map {id->MotionEvent.PointerCoords().apply {x=(60+id*30)*d;y=40*d;pressure=1f;size=1f}}.toTypedArray()
            val event=MotionEvent.obtain(downTime,downTime+time,action,ids.size,properties,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            view.dispatchTouchEvent(event);event.recycle()
        }
        fun area():GlobalInkArea {
            root.keyboard(InputMode.ZH26)
            repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(dp(400),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(dp(900),View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
            return (root.getChildAt(2) as ViewGroup).getChildAt(0) as GlobalInkArea
        }
        fun close(){
            fun cancel(view:View){if(view is KeyView)view.gestureCleanup?.invoke();if(view is ViewGroup)for(index in 0 until view.childCount)cancel(view.getChildAt(index))}
            routers.forEach {it.dispose()};cancel(root);root.endGlobalInk();root.dispose();feedback.close()
        }
    }
    private fun fixture(test:(Fixture)->Unit){
        val base=instrumentation.targetContext;val name="shortcut-${UUID.randomUUID()}";val names=mutableSetOf<String>()
        val directory=File(base.cacheDir,name).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=directory
            override fun getSharedPreferences(key:String,mode:Int)=base.getSharedPreferences("$name-$key",mode).also {names+="$name-$key"}
        }
        lateinit var f:Fixture;ui {f=Fixture(context)}
        try {test(f)}finally{ui {f.close()};names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()}
    }
    @Test fun heldSpaceWaitsASecondAndReleasesToFinishWithoutInsertingSpace()=fixture {f->
        lateinit var key:KeyView;ui {key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,60f,40f,0)}
        SystemClock.sleep(600);ui {assertFalse(f.actions.contains("hold_voice_start"))}
        SystemClock.sleep(500);ui {
            assertEquals(listOf("hold_voice_start"),f.actions)
            f.event(key,MotionEvent.ACTION_UP,60f,40f,1120)
            assertEquals(listOf("hold_voice_start","hold_voice_end"),f.actions)
        }
    }
    @Test fun upwardReleaseCancelsHeldVoiceAndPointerCancellationCannotFinishIt()=fixture {f->
        lateinit var key:KeyView;ui {key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,60f,70f,0)}
        SystemClock.sleep(1075);ui {
            f.event(key,MotionEvent.ACTION_MOVE,60f,0f,1080);f.event(key,MotionEvent.ACTION_UP,60f,0f,1100)
            assertEquals(listOf("hold_voice_start","hold_voice_cancel_on","hold_voice_cancel"),f.actions)
            f.actions.clear();f.event(key,MotionEvent.ACTION_DOWN,60f,40f,1200);f.event(key,MotionEvent.ACTION_CANCEL,60f,40f,1220)
        }
        SystemClock.sleep(1050);ui {assertTrue(f.actions.isEmpty())}
    }
    @Test fun movingSpaceBecomesTwoDimensionalTouchpadAndDoubleTapSelects()=fixture {f->
        lateinit var key:KeyView;ui {
            key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,30f,30f,0)
            f.event(key,MotionEvent.ACTION_MOVE,90f,85f,100)
            assertEquals("cursor_begin",f.actions.first());assertTrue("cursor_right" in f.actions);assertTrue("cursor_down" in f.actions)
        }
        SystemClock.sleep(1050);ui {
            assertFalse("hold_voice_start" in f.actions);f.event(key,MotionEvent.ACTION_UP,90f,85f,1200);assertEquals("cursor_end",f.actions.last())
            f.actions.clear();f.event(key,MotionEvent.ACTION_DOWN,30f,30f,1400);f.event(key,MotionEvent.ACTION_UP,30f,30f,1430)
            f.event(key,MotionEvent.ACTION_DOWN,30f,30f,1500);f.event(key,MotionEvent.ACTION_MOVE,90f,30f,1530);f.event(key,MotionEvent.ACTION_UP,90f,30f,1550)
            assertEquals("space",f.actions.first());assertTrue("cursor_select_begin" in f.actions);assertEquals("cursor_end",f.actions.last())
        }
    }
    @Test fun disabledTouchpadStillCancelsARecordingHoldWhenTheFingerDrags()=fixture {f->
        lateinit var key:KeyView;ui {f.prefs.put("spaceTouchpad",false);key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,30f,40f,0);f.event(key,MotionEvent.ACTION_MOVE,130f,40f,100)}
        SystemClock.sleep(1050);ui {f.event(key,MotionEvent.ACTION_UP,130f,40f,1100);assertTrue(f.actions.isEmpty())}
    }
    @Test fun doubleDeleteSwipeCanBeEnabledIndependentlyFromPreeditSwipe()=fixture {f->ui {
        f.prefs.put("swipeDeletePreedit",false);f.prefs.put("doubleSwipeDeleteAll",true);val key=f.key("backspace")
        for(start in listOf(0L,200L)){f.event(key,MotionEvent.ACTION_DOWN,120f,40f,start);f.event(key,MotionEvent.ACTION_MOVE,50f,40f,start+70);f.event(key,MotionEvent.ACTION_UP,50f,40f,start+90)}
        assertEquals(listOf("gesture_delete_all"),f.actions)
    }}
    @Test fun alphabetUpFlickAndDeleteSwipeNeverStartGlobalInk()=fixture {f->ui {
        var starts=0;f.root.onGlobalInkStarted={starts++};val area=f.area()
        f.event(area,MotionEvent.ACTION_DOWN,20f,35f,0);f.event(area,MotionEvent.ACTION_MOVE,21f,5f,100);f.event(area,MotionEvent.ACTION_UP,21f,5f,120)
        assertTrue("literal:1" in f.actions);assertEquals(0,starts)
        val y=area.height/f.context.resources.displayMetrics.density*.62f
        f.event(area,MotionEvent.ACTION_DOWN,380f,y,300);f.event(area,MotionEvent.ACTION_MOVE,315f,y,400);f.event(area,MotionEvent.ACTION_UP,315f,y,420)
        assertTrue("gesture_clear_preedit" in f.actions);assertEquals(0,starts)
    }}
    @Test fun globalInkKeepsTheHeldSpaceReleaseRouteAfterInkIsRemoved()=fixture {f->
        lateinit var area:GlobalInkArea;var starts=0;var ink:InkCanvas?=null
        ui {
            f.root.onGlobalInkStarted={starts++;ink=it};area=f.area()
            f.event(area,MotionEvent.ACTION_DOWN,20f,25f,0);f.event(area,MotionEvent.ACTION_MOVE,70f,48f,100);f.event(area,MotionEvent.ACTION_UP,90f,60f,150)
            assertEquals(1,starts);assertNotNull(ink);assertTrue(ink!!.snapshot().isNotEmpty());assertFalse("q" in f.actions)
            f.onAction={if(it=="hold_voice_start")area.endInk()}
            val y=area.height/f.context.resources.displayMetrics.density*.90f
            f.event(area,MotionEvent.ACTION_DOWN,200f,y,220)
        }
        SystemClock.sleep(1075);ui {
            assertTrue("hold_voice_start" in f.actions)
            val y=area.height/f.context.resources.displayMetrics.density*.90f
            f.event(area,MotionEvent.ACTION_UP,200f,y,1400)
            assertEquals("hold_voice_end",f.actions.last());assertFalse("hold_voice_cancel" in f.actions);assertFalse("space" in f.actions)
        }
    }
    @Test fun liftingTheOwnedPointerEndsTheTouchpadOnlyOnce()=fixture {f->ui {
        val pad=CursorTouchpad(f.root){f.actions.add(it)}
        pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(300),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
        f.pointers(pad,MotionEvent.ACTION_DOWN,intArrayOf(0),0)
        f.pointers(pad,MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),intArrayOf(0,1),30)
        f.pointers(pad,MotionEvent.ACTION_POINTER_UP,intArrayOf(0,1),60)
        f.pointers(pad,MotionEvent.ACTION_UP,intArrayOf(1),90)
        assertEquals(listOf("cursor_begin","cursor_end"),f.actions)
    }}
}
