package me.djyx.modularime
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.view.View
import android.view.ViewGroup
import android.graphics.Rect
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Instrumentation test SOURCE. Not executed in the delivery environment. */
@RunWith(AndroidJUnit4::class)
class KeyboardGeometryTest {
    @Test fun resizeMovesBeforeReleaseWithoutReplacingGestureTarget(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val old=prefs.number("rowHeight",54);val feedback=Feedback(i.targetContext,prefs)
            val root=KeyboardRoot(i.targetContext,prefs,feedback){}
            try {
                prefs.put("rowHeight",54);root.keyboard(InputMode.ZH26);root.adjustKeyboard()
                root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)
                val body=root.getChildAt(2) as ViewGroup;val handle=body.getChildAt(body.childCount-1)
                val startHeight=body.layoutParams.height;val now=android.os.SystemClock.uptimeMillis()
                fun touch(action:Int,y:Float){val e=android.view.MotionEvent.obtain(now,now+16,action,540f,y,0);handle.dispatchTouchEvent(e);e.recycle()}
                touch(android.view.MotionEvent.ACTION_DOWN,8f);touch(android.view.MotionEvent.ACTION_MOVE,-80f)
                assertTrue(body.layoutParams.height>startHeight);assertSame(handle,body.getChildAt(body.childCount-1))
                touch(android.view.MotionEvent.ACTION_UP,-80f)
            } finally {prefs.put("rowHeight",old);root.dispose();feedback.close()}
        }
    }
    @Test fun systemNavigationNeverCoversTypingKeys(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val ctx=instrumentation.targetContext;val prefs=AppPrefs(ctx);val feedback=Feedback(ctx,prefs)
            val saved=prefs.text("bottomMode","system")
            try {
                for(mode in listOf("system","accessory")){
                    prefs.put("bottomMode",mode)
                    val root=KeyboardRoot(ctx,prefs,feedback){}
                    try {
                        root.keyboard(InputMode.ZH26,false,"↵")
                        root.measure(View.MeasureSpec.makeMeasureSpec(1216,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2640,View.MeasureSpec.AT_MOST))
                        root.layout(0,0,root.measuredWidth,root.measuredHeight)
                        val nav=root.getChildAt(3);assertTrue(nav.height>=root.dp(42))
                        fun visit(view:View){
                            if(view is KeyView && view.spec.action in listOf("enter","space","symbols")){
                                val rect=Rect(0,0,view.width,view.height);root.offsetDescendantRectToMyCoords(view,rect)
                                assertTrue("Typing key overlaps navigation",rect.bottom<=nav.top)
                            }
                            if(view is ViewGroup)for(i in 0 until view.childCount)visit(view.getChildAt(i))
                        }
                        visit(root.getChildAt(2))
                    }finally{root.dispose()}
                }
            }finally{prefs.put("bottomMode",saved);feedback.close()}
        }
    }
    @Test fun streamingDoesNotMutateCandidatesOrHeight(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val ctx=instrumentation.targetContext;val prefs=AppPrefs(ctx);val feedback=Feedback(ctx,prefs)
            val root=KeyboardRoot(ctx,prefs,feedback){}
            try {
                root.keyboard(InputMode.ZH26)
                val frame=EngineFrame(raw="nihao",preedit="ni hao",preview="你好",candidates=listOf(Candidate("你好"),Candidate("拟好",index=1)))
                root.frame(frame)
                fun layout(){root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
                layout();val height=root.measuredHeight;val slot=root.getChildAt(1);val top=slot.top;val h=slot.height
                for(i in 1..30){root.aiText("世界".repeat(i),i==30);layout();assertEquals(height,root.measuredHeight);assertEquals(top,slot.top);assertEquals(h,slot.height);assertEquals(frame,root.lastFrame)}
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun hiddenGhostsPassTouchesThroughAndFullscreenInkOptsIn(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val ctx=instrumentation.targetContext;val prefs=AppPrefs(ctx);val feedback=Feedback(ctx,prefs);val root=KeyboardRoot(ctx,prefs,feedback){}
            fun layout(){root.measure(View.MeasureSpec.makeMeasureSpec(1216,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2640,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
            try {
                root.keyboard(InputMode.ZH26);layout()
                assertFalse(root.touchRegion().contains(1100,root.solidTop/2))
                root.aiText("测试建议",true);layout()
                assertTrue(root.touchRegion().contains(1100,root.solidTop/2))
                assertFalse(root.touchRegion().contains(600,root.solidTop/2))
                root.clearAi();layout();assertFalse(root.touchRegion().contains(1100,root.solidTop/2))
                root.fullscreenInk(InkCanvas(ctx,android.graphics.Color.BLACK){});layout()
                assertTrue(root.touchRegion().contains(600,root.solidTop/2))
                root.resetGhosts();layout();assertFalse(root.touchRegion().contains(1100,root.solidTop/2))
            }finally{root.dispose();feedback.close()}
        }
    }
}
