package me.djyx.modularime.ui

import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** Both history tools share left=undo/right=redo. Vertical drags still scroll the
 * tools page; an unavailable redo tap can still begin a leftward undo swipe. */
internal class HistoryToolGesture(private val view:View,private val feedback:Feedback,private val tap:()->Unit,
    private val available:(String)->Boolean,private val action:(String)->Unit,private val pressed:(Boolean)->Unit={view.isPressed=it}) {
    private val threshold=24*view.resources.displayMetrics.density
    private var pointer=-1;private var x=0f;private var y=0f;private var swipe=false;private var cancelled=false
    fun touch(event:MotionEvent):Boolean {
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{pointer=event.getPointerId(0);x=event.x;y=event.y;swipe=false;cancelled=false;pressed(true);view.parent?.requestDisallowInterceptTouchEvent(false);return true}
            MotionEvent.ACTION_MOVE->{
                val i=event.findPointerIndex(pointer);if(i<0)return true
                val dx=event.getX(i)-x;val dy=event.getY(i)-y
                if(!swipe&&abs(dy)>threshold/2&&abs(dy)>abs(dx)){cancelled=true;pressed(false)}
                if(!cancelled&&abs(dx)>=threshold&&abs(dx)>abs(dy)*1.3f){swipe=true;view.parent?.requestDisallowInterceptTouchEvent(true)}
            }
            MotionEvent.ACTION_UP->{
                if(pointer<0)return true
                val i=event.findPointerIndex(pointer);val dx=if(i>=0)event.getX(i)-x else 0f;val dy=if(i>=0)event.getY(i)-y else 0f
                val id=if(dx<0)"undo"else"redo"
                if(!cancelled&&(swipe||abs(dx)>=threshold&&abs(dx)>abs(dy)*1.3f)){if(available(id)){feedback.tap(view,"flick");action(id)}}
                else if(!cancelled&&abs(dx)<threshold&&abs(dy)<threshold)tap()
                dispose()
            }
            MotionEvent.ACTION_CANCEL->dispose()
            MotionEvent.ACTION_POINTER_UP->if(event.getPointerId(event.actionIndex)==pointer)dispose()
        }
        return true
    }
    fun dispose(){pointer=-1;swipe=false;cancelled=false;pressed(false)}
}
