package me.djyx.modularime.ui
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.*
import me.djyx.modularime.core.StylusFriction
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.handwriting.InkProvider.Point

/** Recognition geometry and per-stroke visual fading have independent lifetimes. */
class InkCanvas(context:Context,private val color:Int,private val begin:()->Unit={},private val animateInk:Boolean=true,private val changed:(List<List<Point>>)->Unit):View(context) {
    private class Stroke(val points:MutableList<Point>,val width:Float){
        var alpha=255
    }
    private val strokes=mutableListOf<Stroke>()
    private val visible=mutableListOf<Stroke>()
    private val handler=Handler(Looper.getMainLooper())
    private var fade:ValueAnimator?=null
    private var fadeTask:Runnable?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=this@InkCanvas.color;strokeWidth=3.5f*resources.displayMetrics.density;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val hint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=this@InkCanvas.color;alpha=90;textSize=18*resources.displayMetrics.density;textAlign=Paint.Align.CENTER}
    private var active=-1
    private var activeTool=MotionEvent.TOOL_TYPE_FINGER
    private var penNearbyUntil=0L
    private val friction=StylusFriction()
    private val penFeedbackDelegate=lazy(LazyThreadSafetyMode.NONE){StylusHaptics(context,AppPrefs(context))}
    private val penFeedback by penFeedbackDelegate
    private val penPrefs by lazy(LazyThreadSafetyMode.NONE){AppPrefs(context)}
    private var drawing:Stroke?=null
    private var nextCharacter=false
    var splitGapPercent=0
    private fun gapWidth()=width*splitGapPercent.coerceIn(0,40)/100f
    val hasPreview:Boolean get()=nextCharacter
    val isDrawing:Boolean get()=active>=0
    init{contentDescription="手写区域";isFocusable=true}
    fun stageNext(){nextCharacter=true}
    /** Visual tails may outlive a committed character; recognition and undo data cannot. */
    fun completeCharacter(){stopPen();strokes.clear();nextCharacter=false;active=-1;drawing=null;invalidate()}
    private fun stopPen(){friction.stop();if(penFeedbackDelegate.isInitialized())penFeedback.stop()}
    private fun pauseFade(){
        fadeTask?.let(handler::removeCallbacks);fadeTask=null
        fade?.removeAllListeners();fade?.cancel();fade=null
    }
    private fun resumeFade(){
        pauseFade()
        val batch=visible.toList();val starting=batch.map {it.alpha}
        if(batch.isEmpty())return
        if(animateInk && ValueAnimator.areAnimatorsEnabled()){
            fade=ValueAnimator.ofFloat(0f,660f).apply {
                duration=660;interpolator=android.view.animation.LinearInterpolator()
                addUpdateListener {animation->
                    val elapsed=animation.animatedValue as Float
                    batch.forEachIndexed {i,stroke->
                        // Spread pen-order tails across the stroke count, with a fixed 660ms envelope.
                        val delay=50f
                        val duration=if(batch.size==1)610f else 410f+200f*i/(batch.size-1)
                        stroke.alpha=(starting[i]*(1f-((elapsed-delay)/duration).coerceIn(0f,1f))).toInt()
                    };invalidate()
                }
                addListener(object:AnimatorListenerAdapter(){override fun onAnimationEnd(animation:Animator){visible.removeAll(batch.toSet());fade=null;invalidate()}})
                start()
            }
        }else{
            fadeTask=Runnable {visible.removeAll(batch.toSet());invalidate()}.also {handler.postDelayed(it,660)}
        }
    }
    fun clearSilently(){
        pauseFade()
        stopPen();strokes.clear();visible.clear();active=-1;drawing=null;nextCharacter=false;invalidate()
    }
    fun clear(){clearSilently();changed(emptyList())}
    fun undo(){
        pauseFade();nextCharacter=false
        if(strokes.isNotEmpty()){val last=strokes.removeAt(strokes.lastIndex);visible.remove(last)}
        resumeFade();invalidate();changed(snapshot())
    }
    fun snapshot()=strokes.map {it.points.toList()}
    override fun onDraw(c:Canvas){super.onDraw(c)
        if(strokes.isEmpty()){
            if(splitGapPercent>0){val center=(width-gapWidth())/4;c.drawText("在此书写",center,height/2f,hint);c.drawText("在此书写",width-center,height/2f,hint)}
            else c.drawText("在此书写 · 停笔后识别",width/2f,height/2f,hint)
        }
        visible.forEach {stroke->
            paint.strokeWidth=stroke.width
            paint.alpha=Color.alpha(color)*stroke.alpha/255
            val points=stroke.points
            if(points.size==1)c.drawPoint(points[0].x,points[0].y,paint)
            else if(points.isNotEmpty()){
                val path=Path();path.moveTo(points[0].x,points[0].y)
                for(i in 1 until points.size)path.lineTo(points[i].x,points[i].y)
                c.drawPath(path,paint)
            }
        }
    }
    private fun isPen(tool:Int)=tool==MotionEvent.TOOL_TYPE_STYLUS||tool==MotionEvent.TOOL_TYPE_ERASER
    private fun canceled(e:MotionEvent)=android.os.Build.VERSION.SDK_INT>=33&&e.flags and MotionEvent.FLAG_CANCELED!=0
    private fun discardDrawing(){drawing?.let {strokes.remove(it);visible.remove(it)};drawing=null;active=-1;stopPen()}
    private fun startStroke(e:MotionEvent,index:Int){
        if(splitGapPercent>0&&kotlin.math.abs(e.getX(index)-width/2f)<gapWidth()/2)return
        val tool=e.getToolType(index)
        if(canceled(e)||(!isPen(tool)&&e.eventTime<penNearbyUntil))return
        if(e.actionMasked==MotionEvent.ACTION_DOWN&&active>=0)discardDrawing()
        if(active>=0){
            // A pen may replace a provisional palm, never the other way round.
            if(!isPen(tool)||isPen(activeTool))return
            discardDrawing()
        }
        pauseFade()
        if(nextCharacter){begin();completeCharacter()}
        if(strokes.size>=100)return
        active=e.getPointerId(index);activeTool=tool
        if(isPen(tool))penNearbyUntil=e.eventTime+350
        parent?.requestDisallowInterceptTouchEvent(true)
        // An eraser is not a handwriting sample and cannot delete confirmed host text.
        if(tool!=MotionEvent.TOOL_TYPE_ERASER){
            val pressure=e.getPressure(index).let {if(it.isFinite())it.coerceIn(.05f,1f)else .5f}
            val width=(if(isPen(tool))2.4f+2f*pressure else 3.5f)*resources.displayMetrics.density
            drawing=Stroke(mutableListOf(Point(e.getX(index),e.getY(index),e.eventTime)),width).also {strokes.add(it);visible.add(it)}
            if(isPen(tool)){
                friction.begin(e.getX(index)/resources.displayMetrics.density,e.getY(index)/resources.displayMetrics.density,e.eventTime)
                if(penPrefs.flag("stylusHaptic",true))penFeedback.begin(e.deviceId)
            }
        }
        changed(emptyList())
    }
    private fun append(e:MotionEvent,index:Int){
        val stroke=drawing?:return
        for(i in 0 until e.historySize)if(stroke.points.size<4096)
            stroke.points.add(Point(e.getHistoricalX(index,i),e.getHistoricalY(index,i),e.getHistoricalEventTime(i)))
        if(stroke.points.size<4096&&(e.actionMasked==MotionEvent.ACTION_MOVE||stroke.points.lastOrNull()?.let {it.x!=e.getX(index)||it.y!=e.getY(index)}!=false))
            stroke.points.add(Point(e.getX(index),e.getY(index),e.eventTime))
        if(isPen(activeTool)){
            penNearbyUntil=e.eventTime+350
            if(penPrefs.flag("stylusHaptic",true)){
                val d=resources.displayMetrics.density
                penFeedback.pulse(friction.move(e.getX(index)/d,e.getY(index)/d,e.getPressure(index),e.eventTime,penPrefs.number("stylusHapticStrength",45)))
            }else stopPen()
        }
    }
    private fun endStroke(e:MotionEvent,index:Int){
        if(canceled(e))discardDrawing()else {append(e,index);drawing=null;active=-1;stopPen()}
        resumeFade();changed(snapshot());performClick()
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->startStroke(e,0)
            MotionEvent.ACTION_POINTER_DOWN->startStroke(e,e.actionIndex)
            MotionEvent.ACTION_MOVE->{
                val index=e.findPointerIndex(active)
                if(index>=0&&drawing!=null){append(e,index);changed(emptyList())}
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->{
                val index=e.actionIndex
                if(e.getPointerId(index)==active)endStroke(e,index)
            }
            MotionEvent.ACTION_CANCEL->{discardDrawing();resumeFade();changed(snapshot())}
        }
        invalidate();return true
    }
    override fun onHoverEvent(event:MotionEvent):Boolean {
        if(isPen(event.getToolType(event.actionIndex))){
            penNearbyUntil=event.eventTime+if(event.actionMasked==MotionEvent.ACTION_HOVER_EXIT)120 else 350
            return true
        }
        return super.onHoverEvent(event)
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){stopPen();pauseFade();active=-1;drawing=null;super.onDetachedFromWindow()}
}
