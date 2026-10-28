package me.djyx.modularime.ui
import android.content.Context
import android.graphics.*
import android.view.*
import me.djyx.modularime.handwriting.InkProvider.Point

class InkCanvas(context:Context,private val color:Int,private val changed:(List<List<Point>>)->Unit):View(context) {
    private val strokes=mutableListOf<MutableList<Point>>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=color;strokeWidth=3.5f*resources.displayMetrics.density;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private var active=-1
    init {contentDescription="手写区域";isFocusable=true}
    fun clear(){strokes.clear();active=-1;invalidate();changed(emptyList())}
    fun undo(){if(strokes.isNotEmpty())strokes.removeAt(strokes.lastIndex);invalidate();changed(snapshot())}
    fun snapshot()=strokes.map {it.toList()}
    override fun onDraw(c:Canvas){super.onDraw(c)
        if(strokes.isEmpty()){val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=this@InkCanvas.color;alpha=90;textSize=18*resources.displayMetrics.density;textAlign=Paint.Align.CENTER};c.drawText("在此书写 · 停笔后识别",width/2f,height/2f,p)}
        strokes.forEach {points->if(points.isNotEmpty()){val path=Path();path.moveTo(points[0].x,points[0].y);points.drop(1).forEach {path.lineTo(it.x,it.y)};c.drawPath(path,paint)}}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{if(strokes.size>=100)return true;active=e.getPointerId(0);strokes.add(mutableListOf(Point(e.x,e.y,e.eventTime)));parent.requestDisallowInterceptTouchEvent(true);changed(emptyList())}
            MotionEvent.ACTION_MOVE->{val i=e.findPointerIndex(active);if(i>=0 && strokes.isNotEmpty()){val s=strokes.last();for(j in 0 until e.historySize){if(s.size<4096)s.add(Point(e.getHistoricalX(i,j),e.getHistoricalY(i,j),e.getHistoricalEventTime(j)))};if(s.size<4096)s.add(Point(e.getX(i),e.getY(i),e.eventTime));changed(emptyList())}}
            MotionEvent.ACTION_UP->{active=-1;changed(snapshot());performClick()}
            MotionEvent.ACTION_CANCEL->{if(active!=-1 && strokes.isNotEmpty())strokes.removeAt(strokes.lastIndex);active=-1;changed(snapshot())}
        };invalidate();return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}
