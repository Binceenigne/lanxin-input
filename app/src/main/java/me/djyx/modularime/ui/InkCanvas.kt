package me.djyx.modularime.ui
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.*
import me.djyx.modularime.handwriting.InkProvider.Point

/** Recognition geometry and per-stroke visual fading have independent lifetimes. */
class InkCanvas(context:Context,private val color:Int,private val begin:()->Unit={},private val animateInk:Boolean=true,private val changed:(List<List<Point>>)->Unit):View(context) {
    private class Stroke(val points:MutableList<Point>){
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
    private var drawing:Stroke?=null
    private var nextCharacter=false
    val hasPreview:Boolean get()=nextCharacter
    val isDrawing:Boolean get()=active>=0
    init{contentDescription="手写区域";isFocusable=true}
    fun stageNext(){nextCharacter=true}
    /** Visual tails may outlive a committed character; recognition and undo data cannot. */
    fun completeCharacter(){strokes.clear();nextCharacter=false;active=-1;drawing=null;invalidate()}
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
        strokes.clear();visible.clear();active=-1;drawing=null;nextCharacter=false;invalidate()
    }
    fun clear(){clearSilently();changed(emptyList())}
    fun undo(){
        pauseFade();nextCharacter=false
        if(strokes.isNotEmpty()){val last=strokes.removeAt(strokes.lastIndex);visible.remove(last)}
        resumeFade();invalidate();changed(snapshot())
    }
    fun snapshot()=strokes.map {it.points.toList()}
    override fun onDraw(c:Canvas){super.onDraw(c)
        if(strokes.isEmpty())c.drawText("在此书写 · 停笔后识别",width/2f,height/2f,hint)
        visible.forEach {stroke->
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
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                pauseFade()
                if(nextCharacter){
                    // First candidate is already composing in the host. Finalize it now,
                    // then start fresh recognition geometry. Older visual tails finish fading.
                    begin();completeCharacter()
                }
                if(strokes.size>=100)return true
                active=e.getPointerId(0)
                drawing=Stroke(mutableListOf(Point(e.x,e.y,e.eventTime))).also {strokes.add(it);visible.add(it)}
                parent?.requestDisallowInterceptTouchEvent(true);changed(emptyList())
            }
            MotionEvent.ACTION_MOVE->{
                val index=e.findPointerIndex(active);val stroke=drawing
                if(index>=0 && stroke!=null){
                    for(i in 0 until e.historySize)if(stroke.points.size<4096)stroke.points.add(Point(e.getHistoricalX(index,i),e.getHistoricalY(index,i),e.getHistoricalEventTime(i)))
                    if(stroke.points.size<4096)stroke.points.add(Point(e.getX(index),e.getY(index),e.eventTime))
                    changed(emptyList())
                }
            }
            MotionEvent.ACTION_UP->{if(active<0)return true;active=-1;drawing=null;resumeFade();changed(snapshot());performClick()}
            MotionEvent.ACTION_POINTER_UP->if(e.getPointerId(e.actionIndex)==active){drawing?.let {strokes.remove(it);visible.remove(it)};drawing=null;active=-1;resumeFade();changed(snapshot())}
            MotionEvent.ACTION_CANCEL->{drawing?.let {strokes.remove(it);visible.remove(it)};drawing=null;active=-1;resumeFade();changed(snapshot())}
        }
        invalidate();return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){pauseFade();super.onDetachedFromWindow()}
}
