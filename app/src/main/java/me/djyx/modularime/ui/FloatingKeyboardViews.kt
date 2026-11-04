package me.djyx.modularime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** The handle stays inside the IME touch region; its transparent surroundings do not. */
internal class FloatingKeyboardHandle(context:Context,private val begin:()->Unit,
                                      private val move:(Float,Float)->Unit,private val adjust:()->Unit,private val end:()->Unit={}):View(context) {
    var color=0xff687082.toInt()
    var adjusting=false
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND}
    private var downX=0f;private var downY=0f;private var dragging=false;private var pointer=-1
    init {isClickable=true;isFocusable=true;contentDescription="浮动键盘把手，拖动位置，点按调节大小"}
    override fun onDraw(canvas:Canvas){
        paint.color=color;paint.strokeWidth=3*d
        canvas.drawLine(width/2f-18*d,height/2f,width/2f+18*d,height/2f,paint)
        if(adjusting){paint.strokeWidth=1.5f*d;canvas.drawLine(width-21*d,height/2f-4*d,width-17*d,height/2f,paint);canvas.drawLine(width-17*d,height/2f,width-21*d,height/2f+4*d,paint)}
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{pointer=event.getPointerId(0);downX=event.rawX;downY=event.rawY;dragging=false;begin();parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_MOVE->{if(pointer<0)return true;val dx=event.rawX-downX;val dy=event.rawY-downY
                if(!dragging&&kotlin.math.abs(dx)+kotlin.math.abs(dy)>ViewConfiguration.get(context).scaledTouchSlop)dragging=true
                if(dragging)move(dx,dy)
            }
            MotionEvent.ACTION_UP->{if(pointer>=0&&!dragging)performClick();pointer=-1;end()}
            MotionEvent.ACTION_CANCEL->{pointer=-1;end()}
        };return true
    }
    override fun performClick():Boolean {super.performClick();adjust();return true}
}

/** An always available grip in the handle row, outside all typing keys. */
internal class FloatingKeyboardResize(context:Context,private val begin:()->Unit,private val resize:(Float,Float)->Unit,private val end:()->Unit={}):View(context) {
    var color=0xff274a7e.toInt()
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;strokeWidth=2*d}
    private var downX=0f;private var downY=0f
    init {isClickable=true;isFocusable=true;contentDescription="拖动调整浮动键盘宽度与高度"}
    override fun onDraw(canvas:Canvas){paint.color=color;for(i in 0..2){val length=(6+i*5)*d;canvas.drawLine(width-length,height-5*d,width-5*d,height-length,paint)}}
    override fun onTouchEvent(event:MotionEvent):Boolean {when(event.actionMasked){
        MotionEvent.ACTION_DOWN->{downX=event.rawX;downY=event.rawY;begin();parent?.requestDisallowInterceptTouchEvent(true)}
        MotionEvent.ACTION_MOVE->resize(event.rawX-downX,event.rawY-downY)
        MotionEvent.ACTION_UP->{performClick();end()}
        MotionEvent.ACTION_CANCEL->end()
    };return true}
    override fun performClick():Boolean {super.performClick();return true}
}
