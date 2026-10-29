package me.djyx.modularime

import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompositionOverlayTest {
    @Test fun completionFallbackIsSeparateFromCandidatesAndNeverInterceptsHostTouches(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val actions=mutableListOf<String>();val overlay=CompositionOverlay(i.targetContext){actions.add(it)}
            overlay.completionText("未接受的建议")
            overlay.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(200,android.view.View.MeasureSpec.EXACTLY));overlay.layout(0,0,1080,200)
            assertTrue(overlay.preedit.text.toString().contains("未接受的建议"))
            assertTrue(overlay.touchRects().isEmpty());overlay.preedit.performClick();assertTrue(actions.isEmpty())
            overlay.aiText("另一短语",true,"inline")
            assertEquals(1,overlay.touchRects().size)
            overlay.completionText("");overlay.aiText("",false);assertTrue(overlay.touchRects().isEmpty())
        }
    }
    @Test fun edgeSizingOverflowAndHiddenTouchRegions(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val overlay=CompositionOverlay(i.targetContext){}
            fun layout(){overlay.measure(View.MeasureSpec.makeMeasureSpec(1216,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.AT_MOST));overlay.layout(0,0,1216,overlay.measuredHeight)}
            overlay.frame(EngineFrame(raw="ni",preedit="ni",selectionEnd=2));layout()
            val small=overlay.getChildAt(0).width;assertEquals(0,overlay.getChildAt(0).left)
            overlay.frame(EngineFrame(raw="nihao",preedit="ni'hao",selectionEnd=6));layout();assertTrue(overlay.getChildAt(0).width>small)
            overlay.frame(EngineFrame(raw="nihao".repeat(30),preedit="ni'hao'".repeat(30)));overlay.aiText("测试建议".repeat(40),true);layout()
            assertEquals(1216,overlay.getChildAt(1).right);assertTrue(overlay.getChildAt(0).right<overlay.getChildAt(1).left)
            overlay.preedit.performClick();layout();assertEquals(1216,overlay.getChildAt(0).width);assertEquals(View.INVISIBLE,overlay.ai.visibility);assertEquals(Int.MAX_VALUE,overlay.preedit.maxLines)
            overlay.frame(EngineFrame(raw="nihaozhongguo",preedit="ni'haozhongguo",selectionEnd=13,caret=6));layout()
            val text=overlay.preedit.text as android.text.Spanned
            val accent=text.getSpans(0,text.length,android.text.style.ForegroundColorSpan::class.java).single()
            assertEquals(6,text.getSpanEnd(accent))
            // Clickable spans must preserve per-character colors when a Rime segment straddles the caret.
            val paint=android.text.TextPaint().apply {color=android.graphics.Color.WHITE}
            text.getSpans(0,text.length,android.text.style.ClickableSpan::class.java).forEach {it.updateDrawState(paint)}
            assertEquals(android.graphics.Color.WHITE,paint.color)
            overlay.getChildAt(2).performClick();overlay.frame(EngineFrame());overlay.aiText("",false);layout();assertTrue(overlay.touchRects().isEmpty())
        }
    }
    @Test fun englishModesHaveIndependentVisibleStateAndAssociationCloseIsFixed(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val saved=prefs.flag("englishWordMode");val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            fun keys(v:View):List<KeyView> = if(v is KeyView)listOf(v)else if(v is ViewGroup)(0 until v.childCount).flatMap {keys(v.getChildAt(it))}else emptyList()
            try{
                prefs.put("englishWordMode",false);root.keyboard(InputMode.EN26,false)
                assertFalse(keys(root).first {it.spec.action=="shift"}.isSelected);assertFalse(keys(root).first {it.spec.action=="english_word"}.isSelected)
                prefs.put("englishWordMode",true);root.keyboard(InputMode.EN26,true)
                assertTrue(keys(root).first {it.spec.action=="shift"}.isSelected);assertTrue(keys(root).first {it.spec.action=="english_word"}.isSelected)
                root.candidateOnly(listOf("测试"),true){}
                keys(root).first {it.spec.action=="close_associations"}.performClick();assertEquals(listOf("close_associations"),actions)
                assertEquals(root.dp(42),root.getChildAt(1).layoutParams.height)
            }finally{prefs.put("englishWordMode",saved);root.dispose();feedback.close()}
        }
    }
    @Test fun aiOverlayUsesOnlyASmallSparkleAndScenarioSettings(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val actions=mutableListOf<String>();val overlay=CompositionOverlay(i.targetContext){actions.add(it)}
            overlay.frame(EngineFrame(raw="ni",preedit="ni",selectionEnd=2));overlay.aiText("你",true)
            assertEquals("你",overlay.ai.text.toString());assertNotNull(overlay.ai.compoundDrawables[0])
            assertEquals((12*i.targetContext.resources.displayMetrics.density+.5f).toInt(),overlay.ai.compoundDrawables[0].bounds.width())
            overlay.ai.performLongClick();assertEquals(listOf("ai_settings:spell"),actions)
            overlay.ai.performClick();assertEquals("accept_spelling",actions.last())
            overlay.aiText("可以试试",true,"inline");overlay.ai.performClick();assertEquals("accept_phrase",actions.last())
            overlay.ai.performLongClick();assertEquals("ai_settings:inline",actions.last())
            overlay.promptText("指令 · 写一句话");assertNull(overlay.ai.compoundDrawables[0])
        }
    }
}
