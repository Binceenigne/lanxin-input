package me.djyx.modularime

import android.view.View
import android.view.Gravity
import android.widget.FrameLayout
import android.content.ContextWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.Feedback
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PanelMotionTest {
    @Test fun agentFullScreenshotKeepsMeasuredKeyboardAndItsPrompt(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext;val name="agent-capture-layout-${java.util.UUID.randomUUID()}"
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;var before=0;val ready=CountDownLatch(1)
        ActivityScenario.launch(me.djyx.modularime.settings.PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {activity->
                activity.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                val ctx=object:ContextWrapper(activity){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false);feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){}
                root.keyboard(InputMode.ZH26);root.assistantEditor(android.widget.TextView(ctx).apply {text="合成指令栏";layoutParams=android.widget.LinearLayout.LayoutParams(-1,root.dp(45))})
                val frame=FrameLayout(activity);frame.addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));activity.setContentView(frame)
                root.postDelayed({before=root.height;root.prepareAgentCapture(true){ready.countDown()}},150)
            }
            try {assertTrue(ready.await(4,TimeUnit.SECONDS));scenario.onActivity {assertFalse(root.captureCompact);assertEquals(before,root.height);assertTrue(root.height>root.dp(150));assertEquals("",root.panel)}}
            finally {scenario.onActivity {root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
    @Test fun attachedWindowCollapsesToToolbarAndRestoresToolHeight(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val name="panel-motion-test-${java.util.UUID.randomUUID()}"
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback
        val collapsed=CountDownLatch(1);val heights=mutableListOf<Int>();val times=mutableListOf<Long>()
        var requested=0f;var originalRate=0f
        ActivityScenario.launch(me.djyx.modularime.settings.PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {activity->
                activity.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                val ctx=object:ContextWrapper(activity){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
                val prefs=AppPrefs(ctx);prefs.put("animations",true);prefs.put("bottomMode","accessory");prefs.put("haptic",false)
                feedback=Feedback(ctx,prefs);root=KeyboardRoot(ctx,prefs,feedback){}
                originalRate=activity.window.attributes.preferredRefreshRate
                val refresh=me.djyx.modularime.ui.MotionFrameRate {activity.window}
                root.onHeightMotion={running->refresh.request(running);if(running)requested=activity.window.attributes.preferredRefreshRate}
                val outer=FrameLayout(activity);outer.addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));activity.setContentView(outer)
                root.keyboard(InputMode.ZH26)
                root.viewTreeObserver.addOnGlobalLayoutListener(object:android.view.ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout(){
                        if(!root.isLaidOut||root.height<=root.dp(42))return
                        root.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        root.postDelayed({
                            root.getChildAt(2).addOnLayoutChangeListener {v,_,_,_,_,_,_,_,_->heights.add(v.height);times.add(android.os.SystemClock.elapsedRealtimeNanos())}
                            root.collapseForCapture {collapsed.countDown()}
                        },300)
                    }
                })
            }
            try{
                assertTrue(collapsed.await(5,TimeUnit.SECONDS))
                scenario.onActivity {activity->
                    assertEquals(root.dp(42),root.height);assertEquals(0,root.solidTop)
                    assertTrue(root.touchRegion().contains(root.width/2,root.dp(20)))
                    assertEquals(0,root.getChildAt(2).height);assertEquals(0,root.getChildAt(3).height)
                    if(android.animation.ValueAnimator.areAnimatorsEnabled())assertTrue("No intermediate resizing frames",heights.distinct().size>2)
                    if(requested>0f){
                        val mode=root.display.mode
                        assertEquals(root.display.supportedModes.filter {it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}.maxOf {it.refreshRate},requested,.01f)
                    }
                    assertEquals(originalRate,activity.window.attributes.preferredRefreshRate,.01f)
                    val intervals=times.zipWithNext {a,b->(b-a)/1_000_000.0}
                    val metrics=org.json.JSONObject().put("displayHz",root.display.refreshRate).put("requestedHz",requested).put("heightSamples",org.json.JSONArray(heights)).put("intervalsMs",org.json.JSONArray(intervals))
                    java.io.File(base.cacheDir,"height-motion-metrics.json").writeText(metrics.toString())
                    root.panel("","clipboard")
                }
                android.os.SystemClock.sleep(350)
                scenario.onActivity {assertFalse(root.captureCompact);assertEquals(root.dp(root.keyboardHeight()+32),root.getChildAt(2).height);assertEquals(root.dp(42),root.getChildAt(1).height)}
            }finally{scenario.onActivity {root.dispose();feedback.close()};base.deleteSharedPreferences(name)}
        }
    }
}
