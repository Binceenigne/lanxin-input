package me.djyx.modularime.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import me.djyx.modularime.core.TouchpadMotion
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.handwriting.InkProvider.Point
import kotlin.math.hypot

/** Transient ink over the alphabet area. A normal upward symbol flick is never enough. */
class GlobalInkArea(context:Context,private val prefs:AppPrefs,private val feedback:Feedback,
    private val onStarted:(InkCanvas)->Unit,private val onStrokes:(InkCanvas,List<List<Point>>)->Unit):FrameLayout(context) {
    private val d=resources.displayMetrics.density
    private val events=ArrayList<MotionEvent>()
    private var ink:InkCanvas?=null
    private var drawing=false
    private var stylusStream=false
    private var penNearbyUntil=0L
    var allowFingerInk=true
    var onCharacterComplete:(InkCanvas)->Unit={}
    private var keysTarget:View?=null
    private var downAt=0L;private var x=0f;private var y=0f
    private var minX=0f;private var maxX=0f;private var minY=0f;private var maxY=0f;private var length=0f
    private fun releaseEvents(){events.forEach(MotionEvent::recycle);events.clear()}
    private fun cancelKeysTarget(){
        val target=keysTarget;keysTarget=null
        if(target!=null){val now=android.os.SystemClock.uptimeMillis();val cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,0f,0f,0);target.dispatchTouchEvent(cancel);cancel.recycle()}
    }
    fun endInk(){ink?.let {it.clearSilently();removeView(it)};ink=null;drawing=false;releaseEvents()}
    private fun keyAt(view:View,x:Float,y:Float):KeyView? {
        if(view is KeyView)return view
        if(view is android.view.ViewGroup)for(index in view.childCount-1 downTo 0){
            val child=view.getChildAt(index)
            if(child.visibility==View.VISIBLE&&x>=child.left&&x<child.right&&y>=child.top&&y<child.bottom)return keyAt(child,x-child.left,y-child.top)
        }
        return null
    }
    private fun pen(event:MotionEvent,index:Int):Boolean {val tool=event.getToolType(index);return tool==MotionEvent.TOOL_TYPE_STYLUS||tool==MotionEvent.TOOL_TYPE_ERASER}
    private fun openInk():InkCanvas {
        lateinit var canvas:InkCanvas
        canvas=InkCanvas(context,prefs.inkColor(),{onStarted(canvas)},prefs.flag("animations",true)){strokes->onStrokes(canvas,strokes)}
        ink=canvas;drawing=true;addView(canvas,LayoutParams(-1,(height*.75f).toInt()))
        canvas.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((height*.75f).toInt(),View.MeasureSpec.EXACTLY))
        canvas.layout(0,0,width,canvas.measuredHeight);onStarted(canvas)
        return canvas
    }
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN)stylusStream=false
        if(ink==null&&stylusStream){
            if(event.actionMasked in setOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL))stylusStream=false
            return true // Remaining palm pointers must not resume a canceled key stream.
        }
        // Ending ink can start held-space voice. Keep that key's original UP route alive.
        // A genuinely new DOWN retires an abandoned stream before choosing a new target.
        if(event.actionMasked==MotionEvent.ACTION_DOWN&&keysTarget!=null)cancelKeysTarget()
        keysTarget?.let {target->
            val handled=target.dispatchTouchEvent(event)
            if(event.actionMasked in setOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL))keysTarget=null
            return handled
        }
        ink?.takeIf {event.actionMasked==MotionEvent.ACTION_DOWN&&!pen(event,0)&&it.hasPreview}?.let {preview->
            val next=if(childCount>0)keyAt(getChildAt(0),event.x,event.y)?.spec?.action.orEmpty()else ""
            if(next.length==1&&next[0] in 'a'..'z'){
                // Finish before routing this DOWN: a key tap resumes pinyin, while a new
                // crossing stroke keeps its DOWN in the detector's replay buffer.
                onCharacterComplete(preview)
                if(ink===preview)endInk()
            }
        }
        val current=ink
        if(current!=null){
            if(event.actionMasked==MotionEvent.ACTION_DOWN){
                val deleteKey=childCount>0&&keyAt(getChildAt(0),event.x,event.y)?.spec?.action=="backspace"
                drawing=event.y<current.height&&!deleteKey
                if(!drawing){keysTarget=getChildAt(0);return keysTarget?.dispatchTouchEvent(event)?:false}
            }
            if(drawing){current.onTouchEvent(event);if(event.actionMasked in setOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL))drawing=false;return true}
            return super.dispatchTouchEvent(event)
        }
        val index=event.actionIndex
        if((event.actionMasked==MotionEvent.ACTION_DOWN||event.actionMasked==MotionEvent.ACTION_POINTER_DOWN)&&pen(event,index)&&prefs.flag("stylusQuickInk",true)){
            val px=event.getX(index);val py=event.getY(index)
            val key=if(childCount>0)keyAt(getChildAt(0),px,py)else null
            if(py<height*.75f&&key?.spec?.action?.let {it.length==1&&it[0] in 'a'..'z'}==true){
                releaseEvents()
                val cancel=MotionEvent.obtain(event).apply {action=MotionEvent.ACTION_CANCEL};super.dispatchTouchEvent(cancel);cancel.recycle()
                stylusStream=true;penNearbyUntil=event.eventTime+350
                val canvas=openInk()
                if(ink===canvas)canvas.onTouchEvent(event)
                return true
            }
        }
        if(event.actionMasked==MotionEvent.ACTION_DOWN&&event.eventTime<penNearbyUntil&&!pen(event,0)&&event.y<height*.75f){stylusStream=true;return true}
        if(!allowFingerInk||!prefs.flag("globalHandwriting",true))return super.dispatchTouchEvent(event)
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{
                releaseEvents()
                val key=if(childCount>0)keyAt(getChildAt(0),event.x,event.y)else null
                val keyAction=key?.spec?.action.orEmpty()
                if(event.y>=height*.75f||keyAction.length!=1||keyAction[0] !in 'a'..'z')return super.dispatchTouchEvent(event)
                events.add(MotionEvent.obtain(event));downAt=event.eventTime;x=event.x;y=event.y
                minX=x;maxX=x;minY=y;maxY=y;length=0f
            }
            MotionEvent.ACTION_MOVE->if(events.isNotEmpty()&&event.pointerCount==1){
                length+=hypot(event.x-x,event.y-y);x=event.x;y=event.y
                minX=minOf(minX,x);maxX=maxOf(maxX,x);minY=minOf(minY,y);maxY=maxOf(maxY,y)
                if(events.size<256)events.add(MotionEvent.obtain(event))
                if(TouchpadMotion.startsInk((maxX-minX)/d,(maxY-minY)/d,length/d,event.eventTime-downAt,width/d/10)){
                    val cancel=MotionEvent.obtain(event).apply {action=MotionEvent.ACTION_CANCEL};super.dispatchTouchEvent(cancel);cancel.recycle()
                    val canvas=openInk();feedback.tap(this,"flick")
                    // A privacy/model gate may reject the canvas synchronously.
                    if(ink===canvas)events.forEach(canvas::onTouchEvent)
                    releaseEvents();return true
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->releaseEvents()
            MotionEvent.ACTION_POINTER_DOWN->releaseEvents()
        }
        return super.dispatchTouchEvent(event)
    }
    override fun dispatchHoverEvent(event:MotionEvent):Boolean {
        if(pen(event,event.actionIndex))penNearbyUntil=event.eventTime+if(event.actionMasked==MotionEvent.ACTION_HOVER_EXIT)120 else 350
        return ink?.onHoverEvent(event)?:super.dispatchHoverEvent(event)
    }
    override fun onDetachedFromWindow(){cancelKeysTarget();endInk();super.onDetachedFromWindow()}
}
