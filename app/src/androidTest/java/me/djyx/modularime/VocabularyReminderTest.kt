package me.djyx.modularime

import android.content.ContextWrapper
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyView
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.VocabularyReminder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Attached native-window fixtures only: no learned words, model output, host commits, or network. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion=29)
class VocabularyReminderTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private class Fixture(val root:KeyboardRoot,val editor:EditText,val feedback:Feedback,val reminder:VocabularyReminder,
                          val keyCount:AtomicInteger) {
        val reviewed=AtomicInteger();val later=AtomicInteger()
        fun show()=reminder.show(root,{reviewed.incrementAndGet()},{later.incrementAndGet()})
    }
    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun prompt()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).singleOrNull {it.tag=="vocabulary_reminder"}
    private fun screenBounds(view:View):Rect {
        val origin=IntArray(2);view.getLocationOnScreen(origin)
        return Rect(origin[0],origin[1],origin[0]+view.width,origin[1]+view.height)
    }
    private fun waitFor(scenario:ActivityScenario<PhraseEditorActivity>,label:String,condition:()->Boolean){
        val deadline=SystemClock.uptimeMillis()+5_000
        while(SystemClock.uptimeMillis()<deadline){
            var ready=false;scenario.onActivity {ready=condition()}
            if(ready){instrumentation.waitForIdleSync();return}
            SystemClock.sleep(30)
        }
        fail("Timed out: $label")
    }
    private fun withRoot(timeoutMillis:Long=6_000,widthDp:Int?=null,block:(ActivityScenario<PhraseEditorActivity>,Fixture)->Unit){
        val base=instrumentation.targetContext;val name="vocabulary-reminder-${UUID.randomUUID()}"
        val directory=File(base.cacheDir,name).apply {check(mkdirs())}
        lateinit var fixture:Fixture
        var created=false
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
            try {
                scenario.onActivity {activity->
                    activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                    val context=object:ContextWrapper(activity){
                        override fun getFilesDir()=directory
                        override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)
                    }
                    val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false)}
                    val feedback=Feedback(context,prefs);val keyCount=AtomicInteger()
                    val root=KeyboardRoot(context,prefs,feedback){if(it=="q")keyCount.incrementAndGet()}
                    val editor=EditText(activity).apply {
                        setSingleLine();showSoftInputOnFocus=false;setText("Synthetic reminder focus fixture")
                    }
                    val outer=FrameLayout(activity)
                    outer.addView(editor,FrameLayout.LayoutParams(-1,root.dp(56),Gravity.TOP))
                    outer.addView(root,FrameLayout.LayoutParams(widthDp?.let(root::dp)?:-1,-2,Gravity.BOTTOM or Gravity.RIGHT))
                    activity.setContentView(outer);root.keyboard(InputMode.EN26);editor.requestFocus()
                    activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                    fixture=Fixture(root,editor,feedback,VocabularyReminder(timeoutMillis),keyCount)
                    created=true
                }
                waitFor(scenario,"attached native keyboard"){fixture.root.isAttachedToWindow&&fixture.root.isLaidOut&&fixture.root.width>0}
                block(scenario,fixture)
            }finally{
                if(created)scenario.onActivity {fixture.reminder.dismiss();fixture.root.dispose();fixture.feedback.close()}
                base.deleteSharedPreferences(name)
                check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()
            }
        }
    }
    private fun show(scenario:ActivityScenario<PhraseEditorActivity>,fixture:Fixture){
        scenario.onActivity {assertTrue(fixture.show())}
        waitFor(scenario,"visible native reminder"){fixture.reminder.showing&&prompt()?.width?.let {it>0}==true}
    }

    @Test fun reviewKeepsEditorFocusAndTheFixedCandidateSlotAndRunsOnlyOnce()=withRoot {scenario,fixture->
        val root=fixture.root;var children=emptyList<View>();var candidateHeight=0
        scenario.onActivity {children=(0 until root.childCount).map(root::getChildAt);candidateHeight=root.getChildAt(1).height;assertTrue(fixture.editor.hasFocus())}
        show(scenario,fixture)
        scenario.onActivity {
            assertEquals(children,(0 until root.childCount).map(root::getChildAt))
            assertEquals(root.dp(42),candidateHeight);assertEquals(candidateHeight,root.getChildAt(1).height)
            assertTrue(fixture.editor.hasFocus())
            val content=prompt()!!;val bounds=screenBounds(content);val keyboard=screenBounds(root)
            assertTrue(keyboard.contains(bounds));assertTrue(bounds.bottom<=keyboard.top+root.solidTop)
            assertEquals(root.applicationWindowToken,content.applicationWindowToken)
            val button=descendants(content).single {it.tag=="vocabulary_reminder_review"}
            val node=button.createAccessibilityNodeInfo()
            assertEquals("android.widget.Button",node.className.toString());assertTrue(node.isClickable);assertTrue(node.isFocusable)
            assertEquals("整理",(button as TextView).text.toString())
            button.performClick();button.performClick();fixture.reminder.dismiss()
            assertFalse(fixture.reminder.showing);assertEquals(1,fixture.reviewed.get());assertEquals(0,fixture.later.get())
            assertTrue(fixture.editor.hasFocus())
            assertFalse(fixture.show());assertFalse(VocabularyReminder().show(root,{},{}))
        }
    }

    @Test fun closeAndExplicitDismissEachHaveOneLaterCallback(){
        for(close in listOf(true,false))withRoot {scenario,fixture->
            show(scenario,fixture)
            scenario.onActivity {
                if(close){val button=descendants(prompt()!!).single {it.tag=="vocabulary_reminder_later"};assertEquals("稍后整理词库",button.contentDescription);button.performClick();button.performClick()}
                else fixture.reminder.dismiss()
                fixture.reminder.dismiss()
                assertFalse(fixture.reminder.showing);assertEquals(1,fixture.later.get());assertEquals(0,fixture.reviewed.get())
                assertTrue(fixture.editor.hasFocus())
            }
        }
    }

    @Test fun timeoutCountsAsLaterAndLeavesNoWindowOrLateCallback()=withRoot(timeoutMillis=120){scenario,fixture->
        scenario.onActivity {assertTrue(fixture.show())}
        waitFor(scenario,"reminder timeout"){!fixture.reminder.showing&&fixture.later.get()==1}
        scenario.onActivity {fixture.reminder.dismiss();assertNull(prompt());assertEquals(1,fixture.later.get());assertEquals(0,fixture.reviewed.get())}
    }

    @Test fun aKeyboardTouchDismissesThePopupAndStillReachesTheSameNativeKey()=withRoot {scenario,fixture->
        show(scenario,fixture)
        var x=0f;var y=0f
        scenario.onActivity {
            val q=descendants(fixture.root.keyboardContentView).filterIsInstance<KeyView>().single {it.spec.action=="q"}
            val bounds=screenBounds(q);x=bounds.exactCenterX();y=bounds.exactCenterY()
        }
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try{instrumentation.sendPointerSync(event)}finally{event.recycle()}
        }
        waitFor(scenario,"outside touch passed to keyboard"){!fixture.reminder.showing&&fixture.keyCount.get()==1}
        scenario.onActivity {assertEquals(1,fixture.later.get());assertEquals(0,fixture.reviewed.get());assertTrue(fixture.editor.hasFocus())}
    }

    @Test fun compositionOrPanelChangesRemoveTheReminderWithoutAnExtraOverlay(){
        for(panel in listOf(false,true))withRoot {scenario,fixture->
            show(scenario,fixture)
            scenario.onActivity {if(panel)fixture.root.panel("工具","menu")else fixture.root.frame(EngineFrame(raw="ni",preedit="ni"))}
            waitFor(scenario,"ordinary keyboard ended"){!fixture.reminder.showing&&fixture.later.get()==1}
            scenario.onActivity {assertNull(prompt());fixture.reminder.dismiss();assertEquals(1,fixture.later.get());assertEquals(0,fixture.reviewed.get())}
        }
    }

    @Test fun hidingOrDetachingTheRootRemovesTheReminderAndItsTimer(){
        for(detach in listOf(false,true))withRoot {scenario,fixture->
            show(scenario,fixture)
            scenario.onActivity {if(detach)(fixture.root.parent as ViewGroup).removeView(fixture.root)else fixture.root.visibility=View.GONE}
            waitFor(scenario,"keyboard hidden"){!fixture.reminder.showing&&fixture.later.get()==1}
            scenario.onActivity {assertNull(prompt());fixture.reminder.dismiss();assertEquals(1,fixture.later.get())}
        }
    }

    @Test fun aNarrowWindowKeepsBothControlsInsideTheImeAndARejectedPanelDoesNotConsumeTheReminder()=withRoot(widthDp=220){scenario,fixture->
        scenario.onActivity {
            fixture.root.panel("工具","menu");assertFalse(fixture.show());assertEquals(0,fixture.later.get())
            fixture.root.keyboard(InputMode.EN26)
        }
        waitFor(scenario,"narrow ordinary keyboard"){fixture.root.panel.isEmpty()&&fixture.root.keyboardContentView.height>0}
        show(scenario,fixture)
        scenario.onActivity {
            val content=prompt()!!;val bounds=screenBounds(content);assertTrue(screenBounds(fixture.root).contains(bounds))
            for(tag in listOf("vocabulary_reminder_review","vocabulary_reminder_later")){
                val button=descendants(content).single {it.tag==tag};assertTrue(button.isShown)
                assertTrue(bounds.contains(screenBounds(button)));assertTrue(button.width>=fixture.root.dp(36));assertTrue(button.height>=fixture.root.dp(36))
            }
            assertEquals(fixture.root.dp(42),fixture.root.getChildAt(1).height)
        }
    }

    @Test fun theSameRootCanBeUsedOnALaterDayWithoutRepeatingWithinOneDay()=withRoot {scenario,fixture->
        var day=100L;val reminder=VocabularyReminder(currentDay={day});val later=AtomicInteger()
        try {
            scenario.onActivity {
                assertTrue(reminder.show(fixture.root,{}, {later.incrementAndGet()}));reminder.dismiss()
                assertFalse(reminder.show(fixture.root,{}, {later.incrementAndGet()}))
                day++
                assertTrue(reminder.show(fixture.root,{}, {later.incrementAndGet()}));reminder.dismiss()
                assertEquals(2,later.get())
                assertFalse(reminder.show(fixture.root,{}, {later.incrementAndGet()}))
            }
        }finally{scenario.onActivity {reminder.dismiss()}}
    }
}
