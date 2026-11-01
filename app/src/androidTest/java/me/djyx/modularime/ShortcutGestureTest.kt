package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import java.util.UUID

/** Real view event streams and main-looper timers; no recognizer or microphone output is fabricated. */
@RunWith(AndroidJUnit4::class)
class ShortcutGestureTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun ui(block:()->Unit)=instrumentation.runOnMainSync {block()}
    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList()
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
    @Test fun heldSpaceStartsAfter400msAndReleasesWithoutInsertingSpace()=fixture {f->
        lateinit var key:KeyView;ui {key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,60f,40f,0)}
        SystemClock.sleep(250);ui {assertFalse(f.actions.contains("hold_voice_start"))}
        SystemClock.sleep(260);ui {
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
            assertTrue(f.actions.first().startsWith("space_tap:"));assertTrue(f.actions.any {it.startsWith("cursor_space_select_begin:")});assertEquals("cursor_end",f.actions.last())
        }
    }
    @Test fun spaceAndBottomPadIncludeCoalescedReleaseDisplacement()=fixture {f->ui {
        val key=f.key("space")
        f.event(key,MotionEvent.ACTION_DOWN,100f,40f,0);f.event(key,MotionEvent.ACTION_UP,100f,40f,30)
        f.event(key,MotionEvent.ACTION_DOWN,100f,40f,100);f.event(key,MotionEvent.ACTION_MOVE,80f,40f,150)
        val before=f.actions.count {it=="cursor_left"};f.event(key,MotionEvent.ACTION_UP,40f,40f,200)
        assertTrue(f.actions.count {it=="cursor_left"}>before);assertEquals("cursor_end",f.actions.last())
        assertEquals(1,f.actions.count {it.startsWith("space_tap:")});f.actions.clear()
        val pad=CursorTouchpad(f.root,true){f.actions.add(it)};pad.layout(0,0,f.dp(200),f.dp(60))
        f.event(pad,MotionEvent.ACTION_DOWN,100f,30f,300);f.event(pad,MotionEvent.ACTION_MOVE,80f,30f,350)
        val padBefore=f.actions.count {it=="cursor_left"};f.event(pad,MotionEvent.ACTION_UP,40f,30f,400)
        assertTrue(f.actions.count {it=="cursor_left"}>padBefore);assertEquals("cursor_end",f.actions.last())
    }}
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
    @Test fun spaceOnlyRepeatsInOuterZoneAndCenterStopsItsTimer()=fixture {f->
        lateinit var key:KeyView;var count=0
        ui {f.prefs.put("touchpadEdgeRepeat",true);key=f.key("space");f.event(key,MotionEvent.ACTION_DOWN,60f,40f,0);f.event(key,MotionEvent.ACTION_MOVE,90f,40f,80);count=f.actions.size}
        SystemClock.sleep(310);ui {
            assertEquals("A medium stationary displacement repeated",count,f.actions.size)
            f.event(key,MotionEvent.ACTION_MOVE,190f,40f,450);count=f.actions.count {it=="cursor_right"}
        }
        SystemClock.sleep(310);ui {
            assertTrue("Outer-zone stationary finger did not repeat",f.actions.count {it=="cursor_right"}>=count+2)
            f.event(key,MotionEvent.ACTION_MOVE,60f,40f,800);count=f.actions.size
        }
        SystemClock.sleep(210);ui {
            assertEquals(count,f.actions.size);assertFalse("hold_voice_start" in f.actions)
            f.event(key,MotionEvent.ACTION_UP,60f,40f,1100);assertEquals("cursor_end",f.actions.last());count=f.actions.size
        }
        SystemClock.sleep(150);ui {assertEquals(count,f.actions.size)}
    }
    @Test fun editorOuterZoneRepeatsAwayFromEdgesAndCancelStopsItsTimer()=fixture {f->
        lateinit var pad:CursorTouchpad;var count=0
        ui {
            f.prefs.put("touchpadEdgeRepeat",true)
            pad=CursorTouchpad(f.root){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(300),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,150f,90f,0);f.event(pad,MotionEvent.ACTION_MOVE,185f,90f,80);count=f.actions.size
        }
        SystemClock.sleep(310);ui {
            assertEquals("A medium drag started joystick repeat",count,f.actions.size)
            f.event(pad,MotionEvent.ACTION_MOVE,275f,90f,450);count=f.actions.count {it=="cursor_right"}
        }
        SystemClock.sleep(310);ui {
            assertTrue("Outer displacement inside the pad did not repeat",f.actions.count {it=="cursor_right"}>=count+2)
            f.event(pad,MotionEvent.ACTION_CANCEL,275f,90f,800);assertEquals("cursor_end",f.actions.last());count=f.actions.size
        }
        SystemClock.sleep(160);ui {assertEquals(count,f.actions.size)}
    }
    @Test fun completedGlobalPreviewRetiresBeforeNextTapAndReplaysQuickNextStroke()=fixture {f->ui {
        var starts=0;var completions=0;var current:InkCanvas?=null
        f.root.onGlobalInkStarted={starts++;current=it};val area=f.area()
        f.root.onGlobalInkFinished={completions++;area.endInk()}
        fun stroke(start:Long){f.event(area,MotionEvent.ACTION_DOWN,20f,25f,start);f.event(area,MotionEvent.ACTION_MOVE,70f,48f,start+90);f.event(area,MotionEvent.ACTION_UP,90f,60f,start+120)}
        stroke(0);val first=current!!;first.stageNext()
        f.event(area,MotionEvent.ACTION_DOWN,20f,25f,200);f.event(area,MotionEvent.ACTION_UP,20f,25f,240)
        assertEquals(1,completions);assertTrue("A plain letter tap stayed trapped in ink","q" in f.actions);assertEquals(1,starts)
        stroke(300);val second=current!!;second.stageNext();stroke(500)
        assertEquals(2,completions);assertEquals(3,starts);assertNotSame(second,current)
        assertEquals("The next stroke lost its original DOWN",20f,current!!.snapshot().single().first().x/f.context.resources.displayMetrics.density,.01f)
    }}
    @Test fun completedGlobalPreviewKeepsTheBackspaceUpRouteWhenDismissed()=fixture {f->ui {
        var current:InkCanvas?=null;f.root.onGlobalInkStarted={current=it};val area=f.area()
        f.event(area,MotionEvent.ACTION_DOWN,20f,25f,0);f.event(area,MotionEvent.ACTION_MOVE,70f,48f,90);f.event(area,MotionEvent.ACTION_UP,90f,60f,120);current!!.stageNext()
        f.onAction={if(it=="backspace")area.endInk()}
        val y=area.height/f.context.resources.displayMetrics.density*.62f
        f.event(area,MotionEvent.ACTION_DOWN,380f,y,200);f.event(area,MotionEvent.ACTION_UP,380f,y,240)
        assertEquals(listOf("backspace"),f.actions);assertEquals(1,area.childCount)
    }}
    @Test fun nativeBottomTouchpadRequiresVisibleConfirmationAndKeepsItsPreviewVisible()=fixture {f->ui {
        f.prefs.put("bottomActions","ime,clipboard,hide");f.root.adjustBottomToolbar()
        fun click(text:String){views(f.root).filterIsInstance<TextView>().single {it.text.toString()==text}.performClick()}
        click("底栏中央")
        assertNotNull(f.root.findViewWithTag<View>("gesture_confirmation"));assertEquals("ime,clipboard,hide",f.prefs.text("bottomActions"))
        click("取消");assertNull(f.root.findViewWithTag<View>("gesture_confirmation"));assertFalse(f.prefs.bottomTouchpad())
        click("底栏中央");click("移除中间工具并启用")
        assertTrue(f.prefs.bottomTouchpad());assertEquals("ime,hide",f.prefs.text("bottomActions"))
        f.prefs.put("bottomHeight",96);f.root.renderAccessory()
        repeat(2){f.root.measure(View.MeasureSpec.makeMeasureSpec(f.dp(400),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(900),View.MeasureSpec.AT_MOST));f.root.layout(0,0,f.root.measuredWidth,f.root.measuredHeight)}
        val accessory=f.root.getChildAt(3)
        assertEquals(View.VISIBLE,accessory.visibility);assertTrue(accessory.height>=f.dp(96));assertTrue(accessory.bottom<=f.root.height)
        assertTrue(views(accessory).any {it is CursorTouchpad})
    }}
    @Test fun bottomHoldArmsSelectionAt400msThenMotionExtendsEndpoint()=fixture {f->
        lateinit var pad:CursorTouchpad
        ui {
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(300),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(54),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,150f,27f,0)
        }
        SystemClock.sleep(250);ui {assertFalse("cursor_select_begin" in f.actions)}
        SystemClock.sleep(240);ui {
            assertEquals(listOf("cursor_begin","cursor_end","cursor_select_begin"),f.actions)
            f.event(pad,MotionEvent.ACTION_MOVE,190f,27f,510)
            assertTrue(f.actions.indexOf("cursor_right")>f.actions.indexOf("cursor_select_begin"))
            f.event(pad,MotionEvent.ACTION_UP,190f,27f,530);assertEquals("cursor_end",f.actions.last())
        }
    }
    @Test fun bottomPendingHoldIsCancelledBySmallMotionBoundsExitAndRelease()=fixture {f->
        lateinit var pad:CursorTouchpad
        ui {
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(300),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(54),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,150f,27f,0);f.event(pad,MotionEvent.ACTION_MOVE,157f,27f,100)
        }
        SystemClock.sleep(450);ui {
            assertFalse("cursor_select_begin" in f.actions);f.event(pad,MotionEvent.ACTION_UP,157f,27f,600);f.actions.clear()
            f.event(pad,MotionEvent.ACTION_DOWN,2f,27f,1000);f.event(pad,MotionEvent.ACTION_MOVE,-1f,27f,1100)
        }
        SystemClock.sleep(450);ui {
            assertFalse("cursor_select_begin" in f.actions);f.event(pad,MotionEvent.ACTION_UP,-1f,27f,1600);f.actions.clear()
            f.event(pad,MotionEvent.ACTION_DOWN,150f,27f,2000);f.event(pad,MotionEvent.ACTION_UP,150f,27f,2050)
        }
        SystemClock.sleep(450);ui {assertFalse("cursor_select_begin" in f.actions)}
    }
    @Test fun compactVerticalOuterZoneIsReachableBeforeTheFingerLeavesItsSurface()=fixture {f->
        lateinit var pad:CursorTouchpad;var count=0
        ui {
            f.prefs.put("touchpadEdgeRepeat",true)
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,90f,24f,0);f.event(pad,MotionEvent.ACTION_MOVE,90f,36f,80);count=f.actions.size
        }
        SystemClock.sleep(250);ui {
            assertEquals("Inner compact motion repeated",count,f.actions.size)
            f.event(pad,MotionEvent.ACTION_MOVE,90f,47f,400);count=f.actions.count {it=="cursor_down"}
        }
        SystemClock.sleep(280);ui {
            assertTrue("Compact vertical outer zone was unreachable",f.actions.count {it=="cursor_down"}>=count+2)
            f.event(pad,MotionEvent.ACTION_CANCEL,90f,47f,750);assertEquals("cursor_end",f.actions.last())
        }
    }
    @Test fun defaultDisabledRepeatLeavesStationarySpaceAndCompactPadStill()=fixture {f->
        lateinit var key:KeyView;lateinit var pad:CursorTouchpad;var count=0
        ui {
            assertFalse(f.prefs.flag("touchpadEdgeRepeat",false));key=f.key("space")
            f.event(key,MotionEvent.ACTION_DOWN,30f,40f,0);f.event(key,MotionEvent.ACTION_MOVE,190f,40f,80)
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,90f,24f,100);f.event(pad,MotionEvent.ACTION_MOVE,90f,47f,180);count=f.actions.size
        }
        SystemClock.sleep(450);ui {
            assertEquals("Default-off surfaces repeated at a stationary outer point",count,f.actions.size)
            f.event(key,MotionEvent.ACTION_CANCEL,190f,40f,700);f.event(pad,MotionEvent.ACTION_CANCEL,90f,47f,700)
        }
    }
    @Test fun joystickRepeatsFromSmallDisplacementAndCenterOrCancelStopsBothSurfaces()=fixture {f->
        lateinit var key:KeyView;lateinit var pad:CursorTouchpad;var count=0
        ui {
            f.prefs.put("touchpadMode","joystick");assertFalse(f.prefs.flag("touchpadEdgeRepeat"));key=f.key("space")
            f.event(key,MotionEvent.ACTION_DOWN,60f,40f,0);f.event(key,MotionEvent.ACTION_MOVE,80f,40f,80)
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,90f,24f,100);f.event(pad,MotionEvent.ACTION_MOVE,70f,24f,180);count=f.actions.size
        }
        SystemClock.sleep(550);ui {
            assertTrue("The slower default joystick did not move on both surfaces",f.actions.size>=count+2)
            f.event(key,MotionEvent.ACTION_MOVE,60f,40f,800);f.event(pad,MotionEvent.ACTION_MOVE,90f,24f,800);count=f.actions.size
        }
        SystemClock.sleep(300);ui {
            assertEquals("Centered joystick kept moving",count,f.actions.size)
            f.event(key,MotionEvent.ACTION_CANCEL,60f,40f,1200);f.event(pad,MotionEvent.ACTION_CANCEL,90f,24f,1200);count=f.actions.size
        }
        SystemClock.sleep(250);ui {assertEquals(count,f.actions.size)}
    }
    @Test fun joystickPreservesOwnedSpaceDoubleTapAndBottomStationarySelection()=fixture {f->
        lateinit var pad:CursorTouchpad
        ui {
            f.prefs.put("touchpadMode","joystick");val key=f.key("space")
            f.event(key,MotionEvent.ACTION_DOWN,60f,40f,0);f.event(key,MotionEvent.ACTION_UP,60f,40f,30)
            f.event(key,MotionEvent.ACTION_DOWN,60f,40f,100);f.event(key,MotionEvent.ACTION_MOVE,80f,40f,140);f.event(key,MotionEvent.ACTION_UP,80f,40f,160)
            assertTrue(f.actions.any {it.startsWith("cursor_space_select_begin:")});assertEquals("cursor_end",f.actions.last());f.actions.clear()
            pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(pad,MotionEvent.ACTION_DOWN,90f,24f,300)
        }
        SystemClock.sleep(480);ui {
            assertEquals(listOf("cursor_begin","cursor_end","cursor_select_begin"),f.actions)
            f.event(pad,MotionEvent.ACTION_MOVE,70f,24f,800);assertEquals("cursor_left",f.actions.last());f.event(pad,MotionEvent.ACTION_UP,70f,24f,830)
        }
    }
    @Test fun joystickSpeedSettingControlsRealSpaceAndBottomRepeatWithoutReleaseSteps()=fixture {f->
        lateinit var key:KeyView;lateinit var pad:CursorTouchpad
        ui {
            f.prefs.put("touchpadMode","joystick");key=f.key("space");pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
        }
        val repeats=mutableListOf<Int>()
        for((iteration,speed) in listOf(50,100,200).withIndex()){
            val time=iteration*2000L
            ui {
                f.prefs.put("touchpadJoystickSpeed",speed)
                f.event(key,MotionEvent.ACTION_DOWN,100f,40f,time);f.event(key,MotionEvent.ACTION_MOVE,200f,40f,time+80)
                f.event(pad,MotionEvent.ACTION_DOWN,90f,24f,time+100);f.event(pad,MotionEvent.ACTION_MOVE,0f,24f,time+180)
                f.actions.clear()
            }
            SystemClock.sleep(650);ui {
                repeats.add(f.actions.count {it=="cursor_right"||it=="cursor_left"})
                f.event(key,MotionEvent.ACTION_CANCEL,200f,40f,time+900);f.event(pad,MotionEvent.ACTION_CANCEL,0f,24f,time+900)
                assertFalse(f.actions.any {it.startsWith("space_tap:")||it.startsWith("hold_voice_")})
            }
        }
        assertTrue("Minimum speed failed to repeat on both surfaces",repeats[0]>=2)
        assertTrue("Default speed did not increase the minimum rate",repeats[1]>=repeats[0]+4)
        assertTrue("Maximum speed did not increase the default rate",repeats[2]>=repeats[1]+6)
        val stopped=IntArray(1);ui {stopped[0]=f.actions.size};SystemClock.sleep(450);ui {assertEquals("Cancelled repeats survived release",stopped[0],f.actions.size)}
    }
    @Test fun joystickCanUseTheLastFewVerticalDpWithoutStartingAStationaryHold()=fixture {f->
        lateinit var key:KeyView;lateinit var pad:CursorTouchpad
        ui {
            f.prefs.put("touchpadMode","joystick");key=f.key("space");pad=CursorTouchpad(f.root,true){f.actions.add(it)}
            pad.measure(View.MeasureSpec.makeMeasureSpec(f.dp(180),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(48),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            f.event(key,MotionEvent.ACTION_DOWN,100f,97f,0);f.event(key,MotionEvent.ACTION_MOVE,100f,99f,80)
            f.event(pad,MotionEvent.ACTION_DOWN,90f,45f,100);f.event(pad,MotionEvent.ACTION_MOVE,90f,47f,180)
            assertEquals("A short vertical range never activated the actual views",2,f.actions.count {it=="cursor_down"})
        }
        SystemClock.sleep(450);ui {
            assertFalse("A moving short-axis joystick was mistaken for stationary selection",f.actions.contains("cursor_select_begin"))
            assertFalse("A moving space joystick was mistaken for stationary voice",f.actions.contains("hold_voice_start"))
            f.event(key,MotionEvent.ACTION_CANCEL,100f,99f,800);f.event(pad,MotionEvent.ACTION_CANCEL,90f,47f,800)
        }
    }
    @Test fun followHasNoIndicatorAndActiveSpaceJoystickIsAboveTheKeyCaps()=fixture {f->ui {
        f.root.keyboard(InputMode.EN26)
        repeat(2){f.root.measure(View.MeasureSpec.makeMeasureSpec(f.dp(400),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(f.dp(900),View.MeasureSpec.AT_MOST));f.root.layout(0,0,f.root.measuredWidth,f.root.measuredHeight)}
        val key=views(f.root).filterIsInstance<KeyView>().first {it.spec.action=="space"}
        f.event(key,MotionEvent.ACTION_DOWN,40f,20f,0);f.event(key,MotionEvent.ACTION_MOVE,70f,20f,80)
        assertFalse(f.root.joystickIndicatorVisible);f.event(key,MotionEvent.ACTION_CANCEL,70f,20f,100)
        f.prefs.put("touchpadMode","joystick")
        f.event(key,MotionEvent.ACTION_DOWN,40f,20f,200);f.event(key,MotionEvent.ACTION_MOVE,40f,-35f,280)
        assertTrue("Space joystick must use the root overlay",f.root.joystickIndicatorVisible)
        val shown=android.graphics.Bitmap.createBitmap(f.root.width,f.root.height,android.graphics.Bitmap.Config.ARGB_8888);f.root.draw(android.graphics.Canvas(shown))
        val rect=android.graphics.Rect(0,0,key.width,key.height);f.root.offsetDescendantRectToMyCoords(key,rect)
        val x=rect.left+f.dp(40);val y=rect.top-f.dp(35);val marked=shown.getPixel(x,y)
        f.event(key,MotionEvent.ACTION_CANCEL,40f,-35f,320);assertFalse(f.root.joystickIndicatorVisible)
        val cleared=android.graphics.Bitmap.createBitmap(f.root.width,f.root.height,android.graphics.Bitmap.Config.ARGB_8888);f.root.draw(android.graphics.Canvas(cleared))
        assertNotEquals("Joystick endpoint was hidden under a key cap",marked,cleared.getPixel(x,y));shown.recycle();cleared.recycle()
        val pad=CursorTouchpad(f.root,true){};pad.layout(0,0,f.dp(180),f.dp(48))
        val idle=android.graphics.Bitmap.createBitmap(f.dp(180),f.dp(48),android.graphics.Bitmap.Config.ARGB_8888);pad.draw(android.graphics.Canvas(idle))
        val pixels=IntArray(idle.width*idle.height);idle.getPixels(pixels,0,idle.width,0,0,idle.width,idle.height);assertTrue("Idle bottom touchpad drew an icon",pixels.all {it==0});idle.recycle()
    }}
}
