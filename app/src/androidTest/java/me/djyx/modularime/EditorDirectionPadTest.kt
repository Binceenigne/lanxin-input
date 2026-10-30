package me.djyx.modularime

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.EditorDirectionPad
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.*

@RunWith(AndroidJUnit4::class)
class EditorDirectionPadTest {
    private fun fixture(block:(KeyboardRoot,EditorDirectionPad,MutableList<String>)->Unit){
        val inst=InstrumentationRegistry.getInstrumentation();val base=inst.targetContext;val name="editor-gap-${java.util.UUID.randomUUID()}"
        inst.runOnMainSync {
            val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
            val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false)};val feedback=Feedback(context,prefs)
            val ui=KeyboardRoot(context,prefs,feedback){};val actions=mutableListOf<String>();val pad=EditorDirectionPad(ui,actions::add)
            pad.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(240),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ui.dp(240),View.MeasureSpec.EXACTLY));pad.layout(0,0,pad.measuredWidth,pad.measuredHeight)
            try {block(ui,pad,actions)}finally {ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    private fun tap(pad:View,x:Float,y:Float){
        val time=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(time,time+16,action,x,y,0);try {pad.dispatchTouchEvent(event)}finally {event.recycle()}
        }
    }
    @Test fun allFourSeparatorsAndTheCenterRingHaveTheSameVisiblePixelGap()=fixture {ui,pad,_->
        val bitmap=Bitmap.createBitmap(pad.width,pad.height,Bitmap.Config.ARGB_8888);pad.draw(Canvas(bitmap))
        val cx=pad.selection.left+pad.selection.width/2f;val cy=pad.selection.top+pad.selection.height/2f
        val center=pad.selection.width/2f;val outer=pad.getChildAt(0).width/2f
        fun alpha(x:Float,y:Float)=bitmap.getPixel(x.roundToInt(),y.roundToInt()) ushr 24
        fun emptyWidth(x:Float,y:Float,dx:Float,dy:Float):Float {
            assertEquals("A separator contains painted pixels",0,alpha(x,y))
            fun edge(sign:Float):Float {var at=0f;while(at<pad.gapPx*3+4&&alpha(x+dx*at*sign,y+dy*at*sign)==0)at++;return at}
            return edge(1f)+edge(-1f)-1f
        }
        try {
            for(degrees in listOf(45,135,225,315)){
                val angle=Math.toRadians(degrees.toDouble());val dx=cos(angle).toFloat();val dy=sin(angle).toFloat()
                for(radius in listOf(center+pad.gapPx+ui.dp(10),outer-ui.dp(12)))
                    assertEquals("Radial separator $degrees at $radius",pad.gapPx,emptyWidth(cx+dx*radius,cy+dy*radius,-dy,dx),3f)
            }
            for(degrees in listOf(0,90,180,270)){
                val angle=Math.toRadians(degrees.toDouble());val dx=cos(angle).toFloat();val dy=sin(angle).toFloat();val radius=center+pad.gapPx/2
                assertEquals("Center-ring separator $degrees",pad.gapPx,emptyWidth(cx+dx*radius,cy+dy*radius,dx,dy),3f)
            }
        }finally {bitmap.recycle()}
    }
    @Test fun visibleInnerAndOuterSectorPointsHitOnlyTheirOwnDirection()=fixture {ui,pad,actions->
        val cx=pad.selection.left+pad.selection.width/2f;val cy=pad.selection.top+pad.selection.height/2f
        val center=pad.selection.width/2f;val outer=pad.getChildAt(0).width/2f
        for((id,degrees) in listOf("right" to 0,"down" to 90,"left" to 180,"up" to 270)){
            for(offset in listOf(-35,0,35))for(radius in listOf(center+pad.gapPx+ui.dp(3),outer-ui.dp(4))){
                val angle=Math.toRadians((degrees+offset).toDouble());actions.clear();tap(pad,cx+cos(angle).toFloat()*radius,cy+sin(angle).toFloat()*radius)
                assertEquals("$id at offset $offset radius $radius",listOf(id),actions)
            }
            // These points are in the center TextView's square bounds, outside its
            // visible circle, and visibly inside a direction sector. They must not select.
            val angle=Math.toRadians(degrees.toDouble());val u=center*.96f;val v=center*.72f
            actions.clear();tap(pad,cx+u*cos(angle).toFloat()-v*sin(angle).toFloat(),cy+u*sin(angle).toFloat()+v*cos(angle).toFloat())
            assertEquals("The center stole a visible $id corner",listOf(id),actions)
        }
        actions.clear();tap(pad,cx,cy);assertEquals(listOf("select"),actions)
    }
    @Test fun onlyDeliberateEmptyGapsRejectClicks()=fixture {_,pad,actions->
        val cx=pad.selection.left+pad.selection.width/2f;val cy=pad.selection.top+pad.selection.height/2f
        val center=pad.selection.width/2f;val outer=pad.getChildAt(0).width/2f
        for(degrees in listOf(45,135,225,315)){
            val angle=Math.toRadians(degrees.toDouble());val radius=(center+outer)/2
            tap(pad,cx+cos(angle).toFloat()*radius,cy+sin(angle).toFloat()*radius)
        }
        for(degrees in listOf(0,90,180,270)){
            val angle=Math.toRadians(degrees.toDouble());val radius=center+pad.gapPx/2
            tap(pad,cx+cos(angle).toFloat()*radius,cy+sin(angle).toFloat()*radius)
        }
        assertTrue("An empty gap dispatched a direction or selection",actions.isEmpty())
    }
}
