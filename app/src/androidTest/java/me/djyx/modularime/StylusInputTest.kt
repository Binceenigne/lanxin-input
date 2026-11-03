package me.djyx.modularime

import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic MotionEvents exercise real native views, not fabricated recognition output. */
@RunWith(AndroidJUnit4::class)
class StylusInputTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private data class P(val id:Int,val tool:Int,val x:Float,val y:Float,val pressure:Float=.5f)
    private fun event(action:Int,time:Long,vararg points:P,flags:Int=0):MotionEvent {
        val properties=points.map {p->MotionEvent.PointerProperties().apply {id=p.id;toolType=p.tool}}.toTypedArray()
        val coords=points.map {p->MotionEvent.PointerCoords().apply {x=p.x;y=p.y;pressure=p.pressure;size=.1f}}.toTypedArray()
        return MotionEvent.obtain(1000,time,action,points.size,properties,coords,0,0,1f,1f,-1,0,InputDevice.SOURCE_STYLUS,flags)
    }
    private fun touch(view:View,action:Int,time:Long,vararg points:P,flags:Int=0){
        val e=event(action,time,*points,flags=flags);try {assertTrue(view.dispatchTouchEvent(e))}finally{e.recycle()}
    }
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private fun run(block:(android.content.Context)->Unit){
        val context=ResourceTestFixtures.isolatedContext("stylus-events")
        try {inst.runOnMainSync {
            AppPrefs(context).raw.edit().putBoolean("haptic",false).putBoolean("sound",false).putBoolean("animations",false).putBoolean("stylusHaptic",false).commit()
            block(context)
        }}finally{context.filesDir.deleteRecursively()}
    }
    @Test fun stationaryScreenTapIsNotAFlickWhenTheKeyboardWindowMoves()=run {context->
        val prefs=AppPrefs(context);val feedback=Feedback(context,prefs);val actions=mutableListOf<String>()
        val key=KeyView(context,me.djyx.modularime.core.KeySpec("W","w","2"),me.djyx.modularime.core.ThemeTokens.presets.first(),prefs,feedback){actions.add(it)}
        val parent=android.widget.FrameLayout(context);parent.addView(key);key.layout(0,0,120,120)
        try {
            fun send(kind:Int,time:Long,offsetY:Float,screenY:Float=600f){
                // Raw screen position stays fixed; local position changes as the IME slides up.
                val e=MotionEvent.obtain(1000,time,kind,300f,screenY,0).apply {offsetLocation(-250f,offsetY)}
                try {assertTrue(key.onTouchEvent(e))}finally{e.recycle()}
            }
            send(MotionEvent.ACTION_DOWN,1000,-550f);send(MotionEvent.ACTION_MOVE,1020,-390f);send(MotionEvent.ACTION_UP,1040,-390f)
            assertEquals("Window movement must not erase a real finger tap",listOf("w"),actions)
            actions.clear()
            send(MotionEvent.ACTION_DOWN,2000,-550f)
            send(MotionEvent.ACTION_MOVE,2020,-350f,400f);send(MotionEvent.ACTION_UP,2040,-350f,400f)
            assertEquals("Real upward screen motion must still type the hint",listOf("literal:2"),actions)
        }finally{key.resetTransientState();feedback.close()}
    }
    @Test fun penReplacesProvisionalPalmAndOwnsItsNonzeroPointerIndex()=run {context->
        val c=InkCanvas(context,0xff334455.toInt(),animateInk=false){}
        touch(c,MotionEvent.ACTION_DOWN,1000,P(5,MotionEvent.TOOL_TYPE_FINGER,1f,2f))
        touch(c,MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),1010,P(5,1,2f,3f),P(9,2,60f,70f))
        touch(c,MotionEvent.ACTION_MOVE,1040,P(5,1,900f,900f),P(9,2,80f,90f))
        touch(c,MotionEvent.ACTION_POINTER_UP,1050,P(5,1,900f,900f),P(9,2,80f,90f))
        assertTrue(c.isDrawing)
        touch(c,MotionEvent.ACTION_UP,1060,P(9,2,100f,110f))
        assertFalse(c.isDrawing);assertEquals(listOf(60f,80f,100f),c.snapshot().single().map {it.x});c.clearSilently()
    }
    @Test fun penPointerUpKeepsTheStrokeWhilePalmRemains()=run {context->
        val c=InkCanvas(context,0xff334455.toInt(),animateInk=false){}
        touch(c,MotionEvent.ACTION_DOWN,1000,P(9,2,10f,20f))
        touch(c,MotionEvent.ACTION_POINTER_DOWN or (1 shl 8),1010,P(9,2,10f,20f),P(5,1,400f,500f))
        touch(c,MotionEvent.ACTION_POINTER_UP,1050,P(9,2,80f,90f),P(5,1,400f,500f))
        assertFalse(c.isDrawing);assertEquals(listOf(10f,80f),c.snapshot().single().map {it.x})
        touch(c,MotionEvent.ACTION_UP,1060,P(5,1,900f,900f));assertEquals(1,c.snapshot().size);c.clearSilently()
    }
    @Test fun canceledReleaseNeverBecomesRecognizableInk()=run {context->
        val c=InkCanvas(context,0xff334455.toInt(),animateInk=false){}
        touch(c,MotionEvent.ACTION_DOWN,1000,P(9,2,10f,20f))
        touch(c,MotionEvent.ACTION_MOVE,1040,P(9,2,80f,90f))
        touch(c,MotionEvent.ACTION_UP,1050,P(9,2,100f,110f),flags=MotionEvent.FLAG_CANCELED)
        assertTrue(c.snapshot().isEmpty());assertFalse(c.isDrawing)
        touch(c,MotionEvent.ACTION_DOWN,1100,P(9,2,20f,20f));touch(c,MotionEvent.ACTION_CANCEL,1120,P(9,2,30f,30f))
        assertTrue(c.snapshot().isEmpty());c.clearSilently()
    }
    @Test fun historyUsesTheOwnedPenAndNotPalmCoordinates()=run {context->
        val c=InkCanvas(context,0xff334455.toInt(),animateInk=false){}
        touch(c,MotionEvent.ACTION_DOWN,1000,P(9,2,10f,20f))
        val move=event(MotionEvent.ACTION_MOVE,1020,P(9,2,30f,40f))
        move.addBatch(1040,arrayOf(MotionEvent.PointerCoords().apply {x=50f;y=60f;pressure=.8f}),0)
        try {c.dispatchTouchEvent(move)}finally{move.recycle()}
        touch(c,MotionEvent.ACTION_UP,1060,P(9,2,70f,80f))
        assertEquals(listOf(10f,30f,50f,70f),c.snapshot().single().map {it.x});c.clearSilently()
    }
    @Test fun hoveringRejectsPalmAndEraserIsNotHandwriting()=run {context->
        val c=InkCanvas(context,0xff334455.toInt(),animateInk=false){}
        val hover=event(MotionEvent.ACTION_HOVER_ENTER,1000,P(9,2,50f,50f));try {assertTrue(c.onHoverEvent(hover))}finally{hover.recycle()}
        touch(c,MotionEvent.ACTION_DOWN,1020,P(5,1,60f,60f));touch(c,MotionEvent.ACTION_UP,1050,P(5,1,70f,70f))
        assertTrue(c.snapshot().isEmpty())
        touch(c,MotionEvent.ACTION_DOWN,1500,P(9,MotionEvent.TOOL_TYPE_ERASER,60f,60f));touch(c,MotionEvent.ACTION_UP,1550,P(9,4,70f,70f))
        assertTrue(c.snapshot().isEmpty());c.clearSilently()
    }
    private fun quick(mode:InputMode,enabled:Boolean=true,block:(KeyboardRoot,GlobalInkArea,AppPrefs,MutableList<String>)->Unit)=run {context->
        val prefs=AppPrefs(context).apply {put("globalHandwriting",false);put("stylusQuickInk",enabled)}
        val actions=mutableListOf<String>();val feedback=Feedback(context,prefs);val root=KeyboardRoot(context,prefs,feedback){actions.add(it)}
        try {
            root.keyboard(mode);root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)
            block(root,views(root).filterIsInstance<GlobalInkArea>().single(),prefs,actions)
        }finally{root.dispose();feedback.close()}
    }
    private fun at(area:GlobalInkArea):Pair<Float,Float>{
        val key=views(area).filterIsInstance<KeyView>().first {it.spec.action=="w"};val rect=Rect(0,0,key.width,key.height);area.offsetDescendantRectToMyCoords(key,rect)
        return rect.exactCenterX() to rect.exactCenterY()
    }
    @Test fun quickPenBeginsImmediatelyWithoutAKeyboardLetterAndFingerStillTaps()=quick(InputMode.ZH26){_,area,_,actions->
        val(x,y)=at(area)
        touch(area,MotionEvent.ACTION_DOWN,1000,P(5,1,x,y));touch(area,MotionEvent.ACTION_UP,1020,P(5,1,x,y));assertEquals(listOf("w"),actions);actions.clear()
        touch(area,MotionEvent.ACTION_DOWN,1400,P(9,2,x,y));assertTrue(views(area).any {it is InkCanvas})
        touch(area,MotionEvent.ACTION_MOVE,1440,P(9,2,x+30,y+25));touch(area,MotionEvent.ACTION_UP,1470,P(9,2,x+40,y+30))
        assertTrue(actions.isEmpty());assertEquals(1,views(area).filterIsInstance<InkCanvas>().single().snapshot().size)
    }
    @Test fun palmThenPenCancelsTheKeyAndPenQuickSettingCanBeDisabled()=quick(InputMode.ZH26){_,area,prefs,actions->
        val(x,y)=at(area)
        touch(area,MotionEvent.ACTION_DOWN,1000,P(5,1,x,y))
        touch(area,MotionEvent.ACTION_POINTER_DOWN or (1 shl 8),1010,P(5,1,x,y),P(9,2,x+10,y+10))
        touch(area,MotionEvent.ACTION_POINTER_UP or (1 shl 8),1050,P(5,1,x,y),P(9,2,x+30,y+20))
        area.endInk();touch(area,MotionEvent.ACTION_UP,1060,P(5,1,x,y));assertTrue(actions.isEmpty())
        prefs.put("stylusQuickInk",false)
        touch(area,MotionEvent.ACTION_DOWN,2000,P(9,2,x,y));touch(area,MotionEvent.ACTION_UP,2020,P(9,2,x,y))
        assertEquals(listOf("w"),actions);assertFalse(views(area).any {it is InkCanvas})
    }
    @Test fun englishQuickInkUsesPenWithoutEnablingFingerGesture()=quick(InputMode.EN26){_,area,_,actions->
        assertFalse(area.allowFingerInk);val(x,y)=at(area)
        touch(area,MotionEvent.ACTION_DOWN,1000,P(9,2,x,y));touch(area,MotionEvent.ACTION_UP,1050,P(9,2,x+25,y+20))
        assertTrue(actions.isEmpty());assertTrue(views(area).any {it is InkCanvas})
    }
}
