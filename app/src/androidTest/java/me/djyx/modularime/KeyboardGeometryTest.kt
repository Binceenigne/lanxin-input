package me.djyx.modularime
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.view.View
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Instrumentation test SOURCE. Not executed in the delivery environment. */
@RunWith(AndroidJUnit4::class)
class KeyboardGeometryTest {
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
}
