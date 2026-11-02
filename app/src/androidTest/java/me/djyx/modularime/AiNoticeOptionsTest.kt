package me.djyx.modularime

import android.graphics.Matrix
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.AiEditNotice
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** First-visible coordinates, late cursor races and presentation timing on real native windows. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion=29)
class AiNoticeOptionsTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun descendants(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))}
    private fun badge()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).singleOrNull {it.tag=="ai_edit_undo"&&it.isShown}
    private fun alpha()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::descendants).single {it.tag=="ai_edit_notice"}.alpha
    private fun bounds():Rect {val view=badge()?:error("No undo badge");val at=IntArray(2);view.getLocationOnScreen(at);return Rect(at[0],at[1],at[0]+view.width,at[1]+view.height)}
    private fun waitFor(s:ActivityScenario<PhraseEditorActivity>,label:String,condition:()->Boolean){
        val until=SystemClock.uptimeMillis()+4000
        while(SystemClock.uptimeMillis()<until){var passed=false;s.onActivity {passed=condition()};if(passed)return;SystemClock.sleep(10)}
        fail(label)
    }
    private fun caret(root:KeyboardRoot,editor:EditText):CursorAnchorInfo {
        val at=IntArray(2);editor.getLocationOnScreen(at)
        val x=at[0]+editor.compoundPaddingLeft+editor.layout.getPrimaryHorizontal(editor.selectionEnd)
        val top=at[1]+editor.compoundPaddingTop.toFloat()
        return CursorAnchorInfo.Builder().setMatrix(Matrix()).setSelectionRange(2,2)
            .setInsertionMarkerLocation(x,top,top+root.dp(20),top+root.dp(24),CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION).build()
    }
    private fun fixture(body:(ActivityScenario<PhraseEditorActivity>,KeyboardRoot,EditText,AiEditNotice)->Unit){
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;lateinit var editor:EditText
        val context=ResourceTestFixtures.isolatedContext("undo-options");val prefs=AppPrefs(context);val notice=AiEditNotice()
        ActivityScenario.launch(PhraseEditorActivity::class.java).use {s->
            try{
                s.onActivity {activity->
                    activity.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                    prefs.raw.edit().putBoolean("haptic",false).putBoolean("sound",false).putBoolean("animations",true).putInt("aiUndoDuration",1000).apply()
                    feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){};root.keyboard(InputMode.ZH26)
                    editor=EditText(activity).apply {setText("原生焦点");setSelection(2);showSoftInputOnFocus=false}
                    activity.setContentView(FrameLayout(activity).apply {
                        addView(editor,FrameLayout.LayoutParams(-1,root.dp(60),Gravity.TOP).apply {topMargin=root.dp(80)})
                        addView(root,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
                    });editor.requestFocus()
                }
                inst.waitForIdleSync();body(s,root,editor,notice)
            }finally{s.onActivity {notice.dismiss();root.dispose();feedback.close()};context.cleanup()}
        }
    }
    @Test fun caretModeHasNoCornerPopupBeforeItsFirstValidCursor()=fixture {s,root,editor,notice->
        var expired=0;var keyboardHeight=0
        s.onActivity {
            keyboardHeight=root.height;assertTrue(notice.show(root,"输入完成",{fail("Unexpected undo")},{expired++}))
            assertTrue(notice.active);assertTrue(notice.wantsCursor);assertFalse(notice.showing);assertNull(badge())
        }
        SystemClock.sleep(50)
        s.onActivity {
            assertNull(badge());root.undoCursor(caret(root,editor));notice.cursorChanged();assertTrue(notice.showing)
        }
        waitFor(s,"Caret badge was not laid out"){(badge()?.width?:0)>0}
        s.onActivity {
            val shown=bounds();val marker=root.aiNoticeCaret!!
            assertEquals(marker.left+root.dp(3),shown.left);assertEquals(marker.bottom+root.dp(3),shown.top)
            assertEquals(keyboardHeight,root.height);assertTrue(editor.hasFocus());assertEquals(2,editor.selectionEnd);assertEquals(0,expired)
        }
    }
    @Test fun unsupportedCursorUsesOneFixedFallbackAndLateCoordinatesNeverMoveIt()=fixture {s,root,editor,notice->
        s.onActivity {
            assertTrue(notice.show(root,"输入完成",{},{}));assertFalse(notice.showing)
            notice.cursorUnavailable();assertTrue(notice.showing);assertFalse(notice.wantsCursor)
        }
        waitFor(s,"Fallback badge was not laid out"){(badge()?.width?:0)>0}
        var original=Rect()
        s.onActivity {original=bounds();val at=IntArray(2);root.aiNoticeAnchorView.getLocationOnScreen(at);assertEquals(at[0]+root.dp(4),original.left)
            root.undoCursor(caret(root,editor));notice.cursorChanged()}
        inst.waitForIdleSync();s.onActivity {assertEquals(original,bounds());assertFalse(notice.wantsCursor)}
    }
    @Test fun timeoutFallbackStartsItsLifetimeOnlyWhenVisibleAndCanBeCancelledWhilePending()=fixture {s,root,_,notice->
        var endedAt=0L;var cancelled=0;var started=0L
        s.onActivity {
            assertTrue(notice.show(root,"输入完成",{},{cancelled++}));assertTrue(notice.active);assertFalse(notice.showing)
            notice.dismiss();assertEquals(1,cancelled);assertFalse(notice.active)
            root.prefs.put("aiUndoDuration",500);root.prefs.put("aiUndoFade",false);started=SystemClock.uptimeMillis()
            assertTrue(notice.show(root,"输入完成",{},{endedAt=SystemClock.uptimeMillis()}))
        }
        SystemClock.sleep(80);s.onActivity {assertNull(badge())}
        waitFor(s,"Cursor timeout did not reveal its fallback"){notice.showing}
        s.onActivity {assertFalse(notice.wantsCursor);assertEquals(1f,alpha(),0f)}
        waitFor(s,"Fallback did not expire"){!notice.active}
        assertTrue("Pending time consumed the display duration: ${endedAt-started}",endedAt-started in 700L..1600L)
        s.onActivity {assertEquals(1,cancelled);root.prefs.put("aiUndoBadge",false);assertFalse(notice.show(root,"输入完成",{},{}));assertFalse(notice.wantsCursor)}
    }
    @Test fun fixedRightCornerAndConfiguredFadeOffKeepFullOpacityUntilTheDeadline()=fixture {s,root,editor,notice->
        var ended=0L;var started=0L
        s.onActivity {
            root.prefs.put("aiUndoPosition","right");root.prefs.put("aiUndoFade",false);root.prefs.put("aiUndoDuration",1000)
            root.undoCursor(caret(root,editor));started=SystemClock.uptimeMillis()
            assertTrue(notice.show(root,"输入完成",{},{ended=SystemClock.uptimeMillis()}));assertFalse(notice.wantsCursor)
        }
        waitFor(s,"Right badge did not layout"){(badge()?.width?:0)>0}
        s.onActivity {val at=IntArray(2);root.aiNoticeAnchorView.getLocationOnScreen(at);assertEquals(at[0]+root.aiNoticeAnchorView.width-root.dp(4),bounds().right)}
        SystemClock.sleep(550);s.onActivity {assertTrue(notice.showing);assertEquals(1f,alpha(),0f)}
        waitFor(s,"Non-fading badge did not expire"){!notice.active}
        assertTrue("Configured lifetime not used: ${ended-started}",ended-started in 950L..1700L)
    }
    @Test fun fadeUsesTheConfiguredDurationFromTheFirstVisibleFrame()=fixture {s,root,_,notice->
        org.junit.Assume.assumeTrue(android.animation.ValueAnimator.areAnimatorsEnabled())
        var ended=0L;var started=0L
        s.onActivity {
            root.prefs.put("aiUndoPosition","left");root.prefs.put("aiUndoFade",true);root.prefs.put("aiUndoDuration",1000)
            started=SystemClock.uptimeMillis();assertTrue(notice.show(root,"输入完成",{},{ended=SystemClock.uptimeMillis()}))
        }
        SystemClock.sleep(350);s.onActivity {assertTrue(notice.showing);val value=alpha();assertTrue("Custom fade did not progress: $value",value>.3f&&value<.85f)}
        waitFor(s,"Configured fade did not expire"){!notice.active}
        assertTrue("Fade did not use configured lifetime: ${ended-started}",ended-started in 950L..1700L)
    }

}
