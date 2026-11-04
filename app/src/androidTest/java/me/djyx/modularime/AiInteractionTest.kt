package me.djyx.modularime

import me.djyx.modularime.ui.AssistantPromptEditor

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.Candidate
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.AssistantDraft
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ui.AiPanel
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Native interaction tests; synthetic text below exercises routing, not decoder/STT accuracy. */
@RunWith(AndroidJUnit4::class)
class AiInteractionTest {
    @Test fun pendingDecodeKeepsEveryCandidatePixelIncludingCorrectionMarks(){
        val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val edit=me.djyx.modularime.core.SpellingCorrection(me.djyx.modularime.core.CorrectionKind.MISSING,3,3,"o","niha")
            val frame=EngineFrame(raw="niha",candidates=listOf(Candidate("你好",corrections=listOf(edit)),Candidate("你哈",index=1)),candidateVersion=10)
            root.frame(frame);layout(root)
            val slot=root.getChildAt(1)
            fun pixels():android.graphics.Bitmap=android.graphics.Bitmap.createBitmap(slot.width,slot.height,android.graphics.Bitmap.Config.ARGB_8888).also {slot.draw(android.graphics.Canvas(it))}
            val before=pixels()
            repeat(4){
                root.pendingNativeInput(frame.copy(raw="niha"+"m".repeat(it+1)));layout(root)
                val pending=pixels()
                try {assertTrue("Pending decode changed candidate pixels",before.sameAs(pending))}finally{pending.recycle()}
                descendants(slot).filterIsInstance<TextView>().forEach {it.performClick()}
                assertTrue("Frozen pixels retained an active commit",actions.isEmpty())
            }
            root.frame(frame.copy(candidateVersion=11));layout(root)
            val after=pixels();try{assertTrue(before.sameAs(after))}finally{before.recycle();after.recycle()}
            descendants(slot).filterIsInstance<TextView>().single {it.text=="你好"}.performClick()
            assertEquals(listOf("candidate:11:0"),actions)
        }}
    }
    @Test fun wakeEntryIsFirstAndRequiresItsOwnDeliberateTap(){
        var wakes=0;val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->InstrumentationRegistry.getInstrumentation().runOnMainSync {
            root.frame(EngineFrame(raw="nihaoxiaolan",candidates=listOf(Candidate("你好小兰",index=0),Candidate("你好小蓝",index=1))))
            root.setKeywordEntry("小蓝 · AI"){wakes++};layout(root)
            val entries=descendants(root.getChildAt(1)).filterIsInstance<TextView>().filter {it.text.toString() in setOf("小蓝 · AI","你好小兰","你好小蓝")}
            assertEquals(listOf("小蓝 · AI","你好小兰","你好小蓝"),entries.map {it.text.toString()})
            assertEquals(0,wakes);assertTrue(actions.isEmpty())
            entries.first().performClick();assertEquals(1,wakes);assertTrue(actions.isEmpty())
        }}
    }
    @Test fun refreshingGhostDoesNotDispatchEnterOnRelease(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>();val refreshed=CountDownLatch(1)
        lateinit var current:KeyboardRoot
        withRoot({id->actions+=id;if(id=="ai_refresh"){current.setGhostAvailable(false);refreshed.countDown()}}){root->
            current=root;lateinit var enter:KeyView;var down=0L
            instrumentation.runOnMainSync {
                root.setGhostAvailable(true);enter=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="enter"}
                down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down)
            }
            assertTrue(refreshed.await(3,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {touch(enter,MotionEvent.ACTION_UP,down);assertEquals(listOf("ai_refresh"),actions)}
        }
    }
    @Test fun aDisappearingGhostCannotTurnTheAcceptanceTapIntoANewline(){
        val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->InstrumentationRegistry.getInstrumentation().runOnMainSync {
            root.setGhostAvailable(true)
            val enter=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="enter"}
            var down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down)
            root.setGhostAvailable(false);touch(enter,MotionEvent.ACTION_UP,down)
            assertTrue("A canceled suggestion dispatched Enter",actions.isEmpty())
            down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down);touch(enter,MotionEvent.ACTION_UP,down)
            assertEquals(listOf("enter"),actions)
        }}
    }
    @Test fun aReplacementGhostRequiresAFreshAcceptanceTap(){
        val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->InstrumentationRegistry.getInstrumentation().runOnMainSync {
            root.setGhostAvailable(true)
            val enter=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="enter"}
            var down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down)
            root.setGhostAvailable(false);root.setGhostAvailable(true);touch(enter,MotionEvent.ACTION_UP,down)
            assertTrue("The first press adopted a replacement suggestion",actions.isEmpty())
            down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down);touch(enter,MotionEvent.ACTION_UP,down)
            assertEquals(listOf("accept_ai"),actions)
        }}
    }
    @Test fun aGhostArrivingDuringAnEnterPressCannotBeAcceptedOnRelease(){
        val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val enter=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="enter"}
            val down=SystemClock.uptimeMillis();touch(enter,MotionEvent.ACTION_DOWN,down)
            root.setGhostAvailable(true);touch(enter,MotionEvent.ACTION_UP,down)
            assertTrue("A result arriving after DOWN was implicitly accepted",actions.isEmpty())
        }}
    }
    private fun descendants(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList())
    private fun layout(root:KeyboardRoot){
        root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
    }
    private fun touch(view:View,action:Int,downTime:Long,x:Float=view.width/2f,y:Float=view.height/2f){
        val event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,x,y,0)
        try{view.dispatchTouchEvent(event)}finally{event.recycle()}
    }
    private fun withRoot(onAction:(String)->Unit={},block:(KeyboardRoot)->Unit){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val base=instrumentation.targetContext
        val prefix="ai-interaction-${UUID.randomUUID()}-";val preferenceNames=mutableSetOf<String>()
        val directory=File(base.cacheDir,prefix).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=directory
            override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {preferenceNames+=prefix+name}
        }
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback
        instrumentation.runOnMainSync {
            val prefs=AppPrefs(context)
            check(prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putString("toolbar","menu").commit())
            feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback,onAction)
            root.keyboard(InputMode.ZH26);layout(root)
        }
        try{block(root)}finally{
            instrumentation.runOnMainSync {
                // Views are not attached to a window here; explicitly cancel any failed-test hold.
                descendants(root).filterIsInstance<KeyView>().forEach {touch(it,MotionEvent.ACTION_CANCEL,SystemClock.uptimeMillis())}
                root.dispose();feedback.close();root.removeAllViews()
            }
            preferenceNames.forEach {base.deleteSharedPreferences(it)}
            check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()
        }
    }
    private fun assertSameHierarchy(expected:List<View>,root:View){
        val current=descendants(root);assertEquals("Streaming changed the number of native views",expected.size,current.size)
        expected.zip(current).forEach {(before,after)->assertSame("Streaming replaced a native view",before,after)}
    }

    @Test fun menuTapDispatchesOnlyMenuAndCancelsAiHold(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>();val ai=CountDownLatch(1)
        withRoot({actions+=it;if(it=="ai_key")ai.countDown()}) {root->
            instrumentation.runOnMainSync {
                val menu=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="menu"}
                val started=SystemClock.uptimeMillis();touch(menu,MotionEvent.ACTION_DOWN,started);touch(menu,MotionEvent.ACTION_UP,started)
                assertEquals(listOf("menu"),actions)
            }
            assertFalse("A released tap later dispatched AI",ai.await(650,TimeUnit.MILLISECONDS))
            instrumentation.runOnMainSync {assertEquals(listOf("menu"),actions)}
        }
    }

    @Test fun menuHoldDispatchesAiOnceAfterHalfSecondAndReleaseDoesNotOpenMenu(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<Pair<String,Long>>();val ai=CountDownLatch(1)
        withRoot({actions+=it to SystemClock.uptimeMillis();if(it=="ai_key")ai.countDown()}) {root->
            lateinit var menu:KeyView;var started=0L
            instrumentation.runOnMainSync {
                menu=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="menu"}
                started=SystemClock.uptimeMillis();touch(menu,MotionEvent.ACTION_DOWN,started)
            }
            assertTrue("Holding the menu did not dispatch AI",ai.await(3,TimeUnit.SECONDS))
            // Keep holding through several more animation ticks to catch repeated dispatches.
            SystemClock.sleep(180)
            instrumentation.runOnMainSync {
                touch(menu,MotionEvent.ACTION_UP,started)
                assertEquals(listOf("ai_key"),actions.map {it.first})
                assertTrue("AI dispatched before the 500 ms hold threshold",actions.single().second-started>=500)
            }
        }
    }

    @Test fun movingOutsideMenuCancelsAiAndReenteringDoesNotClick(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>();val ai=CountDownLatch(1)
        withRoot({actions+=it;if(it=="ai_key")ai.countDown()}) {root->
            lateinit var menu:KeyView;var started=0L
            instrumentation.runOnMainSync {
                menu=descendants(root).filterIsInstance<KeyView>().single {it.spec.action=="menu"}
                started=SystemClock.uptimeMillis();touch(menu,MotionEvent.ACTION_DOWN,started)
                touch(menu,MotionEvent.ACTION_MOVE,started,menu.width+root.dp(60).toFloat())
            }
            assertFalse("A cancelled menu drag still dispatched AI",ai.await(650,TimeUnit.MILLISECONDS))
            instrumentation.runOnMainSync {
                touch(menu,MotionEvent.ACTION_MOVE,started);touch(menu,MotionEvent.ACTION_UP,started)
                assertTrue("A cancelled drag opened the menu on release",actions.isEmpty())
            }
        }
    }

    @Test fun draftRoutesPinyinCommitsAndSpeechRevisionsAwayFromHost(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context=instrumentation.targetContext
            val host=EditText(context).apply {setText("宿主原文");setSelection(2)}
            val hostConnection=host.onCreateInputConnection(EditorInfo())!!
            var draft:AssistantDraft?=AssistantDraft(context)
            val local=draft!!;val writer=CommitController {draft?.connection?:hostConnection}
            fun unchanged(){assertEquals("宿主原文",host.text.toString());assertEquals(2,host.selectionStart);assertEquals(2,host.selectionEnd)}
            writer.compose("ni");writer.compose("ni hao")
            assertEquals("ni hao",local.text.toString());assertTrue(BaseInputConnection.getComposingSpanStart(local.text)>=0);unchanged()
            writer.commit("你好")
            assertEquals("你好",local.text.toString());assertEquals(-1,BaseInputConnection.getComposingSpanStart(local.text));unchanged()
            // Recognition hypotheses are deliberately supplied by this test, never by a fake provider.
            writer.compose("明天");writer.compose("明天开会")
            assertEquals("你好明天开会",local.text.toString());unchanged()
            writer.finish();writer.compose("下午");writer.commit("下午三点")
            assertEquals("你好明天开会下午三点",local.text.toString());unchanged()
            writer.finish();draft=null;writer.forget()
            // Prove the separate host connection is usable when the explicit draft route ends.
            writer.commit("采用");assertEquals("宿主采用原文",host.text.toString())
            assertEquals("你好明天开会下午三点",local.text.toString())
        }
    }

    @Test fun streamingPanelKeepsViewsAndOnlyReadyCardsCanBeAdopted(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        withRoot {root->instrumentation.runOnMainSync {
            val selections=mutableListOf<Int>();val panel=AiPanel(root,"write",{},{});panel.prepare(3){selections+=it};layout(root)
            @Suppress("UNCHECKED_CAST")
            val cards=(AiPanel::class.java.getDeclaredField("cards").apply {isAccessible=true}.get(panel) as List<TextView>).toList()
            assertEquals(3,cards.size)
            val hierarchy=descendants(root);val measuredHeight=root.measuredHeight
            for(text in listOf("你","你好","你好，这是一段持续生成的文本。".repeat(12))){
                panel.status("正在生成");panel.result(0,text,false);layout(root)
                assertSameHierarchy(hierarchy,root);assertEquals(measuredHeight,root.measuredHeight)
                assertEquals(text,cards[0].text.toString());assertFalse(cards[0].isEnabled)
                assertFalse("An unfinished result accepted an accessibility click",cards[0].performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null))
                assertTrue(selections.isEmpty())
            }
            panel.result(0,"完成的结果",true)
            assertTrue(cards[0].isEnabled);assertEquals("采用此结果：完成的结果",cards[0].contentDescription.toString())
            assertTrue(cards[0].performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));assertEquals(listOf(0),selections)
            panel.result(0,"下一次生成尚未完成",false)
            assertFalse(cards[0].performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));assertEquals(listOf(0),selections)
            assertFalse(cards[1].performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));assertEquals(listOf(0),selections)
            assertSameHierarchy(hierarchy,root)
        }}
    }

    @Test fun localPromptBarPreservesTheFixedCandidateSlotAndNormalToolbar(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>()
        withRoot({actions+=it}) {root->instrumentation.runOnMainSync {
            root.keyboard(InputMode.ZH26)
            val toolbar=descendants(root.getChildAt(1)).filterIsInstance<KeyView>().map {it.spec.action}
            val frame=EngineFrame(raw="ni",preedit="ni",preview="你",candidates=listOf(Candidate("你",index=0),Candidate("呢",index=1)))
            root.frame(frame);layout(root)
            val slot=root.getChildAt(1);val candidates=descendants(slot)
            val bar=AssistantPromptEditor(root){};bar.editor.setText("请帮我写一封信");bar.bind("轻思考",true)
            root.assistantEditor(bar);layout(root)
            assertSameHierarchy(candidates,slot);assertEquals(root.dp(42),slot.height);assertEquals(frame,root.lastFrame)
            assertFalse(root.ai.text.toString().startsWith("指令"))
            descendants(slot).filterIsInstance<TextView>().single {it.text=="你"}.performClick()
            assertEquals(listOf("candidate:0:0"),actions)
            root.frame(EngineFrame());layout(root)
            assertEquals(root.dp(42),slot.height)
            assertFalse(descendants(slot).filterIsInstance<TextView>().any {it.text in listOf("取消","生成 ↵")})
            assertEquals(toolbar,descendants(slot).filterIsInstance<KeyView>().map {it.spec.action})
            root.assistantEditor(null);layout(root);assertEquals(root.dp(42),slot.height)
        }}
    }
    @Test fun candidateRebindingReusesViewsAndRejectsFingerDownOnAnOlderList(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>()
        withRoot({actions+=it}) {root->instrumentation.runOnMainSync {
            val first=EngineFrame(raw="ni",preedit="ni",candidates=listOf(Candidate("你",index=0),Candidate("呢",index=1)),candidateVersion=91)
            root.frame(first);layout(root)
            val slot=root.getChildAt(1);val hierarchy=descendants(slot)
            val label=hierarchy.filterIsInstance<TextView>().single {it.text=="你"}
            val started=SystemClock.uptimeMillis();touch(label,MotionEvent.ACTION_DOWN,started)
            root.frame(first.copy(raw="hao",preedit="hao",candidates=listOf(Candidate("好",index=0),Candidate("号",index=1)),candidateVersion=92));layout(root)
            assertSameHierarchy(hierarchy,slot);assertEquals("好",label.text.toString())
            label.performClick();assertTrue("Old press was retargeted to a new candidate",actions.isEmpty())
            touch(label,MotionEvent.ACTION_CANCEL,started)
            label.performClick();assertEquals(listOf("candidate:92:0"),actions)
            touch(label,MotionEvent.ACTION_DOWN,started);label.performLongClick();touch(label,MotionEvent.ACTION_UP,started)
            root.frame(first.copy(candidateVersion=93));layout(root)
            actions.clear();label.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null)
            assertEquals(listOf("candidate:93:0"),actions)
            root.candidateOnly(listOf("好的","朋友"),true){};val associated=descendants(slot)
            root.candidateOnly(listOf("明天","再见"),true){};assertSameHierarchy(associated,slot)
            assertEquals(root.dp(42),slot.height)
        }}
    }
    @Test fun committedCandidateDisappearsBeforeAssociationsWithoutFlashingTheToolbar(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>()
        withRoot({actions+=it}){root->instrumentation.runOnMainSync {
            root.frame(EngineFrame(raw="nihao",preedit="ni'hao",candidates=listOf(Candidate("你好")),candidateVersion=501));layout(root)
            val slot=root.getChildAt(1);val layer=(slot as ViewGroup).getChildAt(0)
            val old=descendants(slot).filterIsInstance<TextView>().single {it.text=="你好"}
            root.frame(EngineFrame(candidateVersion=502),true);layout(root)
            assertSame(layer,(slot as ViewGroup).getChildAt(0));assertEquals(root.dp(42),slot.height)
            assertTrue(old.visibility!=View.VISIBLE);assertEquals("",old.text.toString())
            old.performClick();assertTrue(actions.isEmpty())
            assertFalse(descendants(slot).any {it is KeyView && it.spec.action=="menu"})
            root.setKeywordEntry("入口"){};root.clearAiCandidate();layout(root)
            assertFalse(descendants(slot).filterIsInstance<TextView>().any {it.text=="你好"})
            root.candidateOnly(listOf("朋友","世界"),true){};layout(root)
            assertSame(layer,(slot as ViewGroup).getChildAt(0));assertEquals(root.dp(42),slot.height)
            assertTrue(descendants(slot).filterIsInstance<TextView>().any {it.visibility==View.VISIBLE&&it.text=="朋友"})
            root.pendingCandidates();layout(root)
            assertFalse(descendants(slot).filterIsInstance<TextView>().any {it.visibility==View.VISIBLE&&it.text=="朋友"})
            root.frame(EngineFrame());layout(root)
            assertTrue(descendants(slot).any {it is KeyView&&it.spec.action=="menu"})
        }}
    }
    @Test fun newAssociationResetsHorizontalScrollButKeywordRedrawKeepsIt(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        withRoot {root->instrumentation.runOnMainSync {
            root.candidateOnly(List(16){"固定测试联想$it"},true){};layout(root)
            val scroll=descendants(root.getChildAt(1)).filterIsInstance<android.widget.HorizontalScrollView>().single()
            scroll.scrollTo(400,0);assertTrue(scroll.scrollX>0)
            root.setKeywordEntry("AI"){};layout(root);assertTrue(scroll.scrollX>0)
            root.candidateOnly(listOf("下一组","首候选"),true){};layout(root);assertEquals(0,scroll.scrollX)
        }}
    }
    @Test fun associationWaitRetiresOnlyTheChosenWordAndNeverReactivatesOldCells(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val selected=mutableListOf<String>()
        withRoot {root->instrumentation.runOnMainSync {
            root.candidateOnly(listOf("朋友","世界","明天"),true){selected+=it};layout(root)
            val slot=root.getChildAt(1) as ViewGroup;val layer=slot.getChildAt(0)
            val chosen=descendants(slot).filterIsInstance<TextView>().single {it.text=="朋友"}
            val remaining=descendants(slot).filterIsInstance<TextView>().single {it.text=="世界"}
            val remainingLeft=remaining.left
            val remainingWidth=remaining.width
            root.transitionCandidates("朋友");layout(root)
            assertSame(layer,slot.getChildAt(0));assertTrue(chosen.visibility!=View.VISIBLE)
            assertEquals("世界",remaining.text.toString());assertEquals(View.VISIBLE,remaining.visibility);assertFalse(remaining.isEnabled)
            assertEquals("Retiring the chosen word shifted the remaining words",remainingLeft,remaining.left)
            assertEquals(remainingWidth,remaining.width)
            chosen.performClick();remaining.performClick();assertTrue(selected.isEmpty())
            root.setKeywordEntry("AI"){};root.clearAiCandidate();layout(root)
            assertEquals("世界",remaining.text.toString());assertFalse(remaining.isEnabled)
            assertFalse(descendants(slot).any {it is KeyView&&it.spec.action=="menu"})
            root.candidateOnly(listOf("再见","下次"),true){selected+=it};layout(root)
            root.frame(EngineFrame(),preserveCandidates=true);layout(root)
            assertSame(layer,slot.getChildAt(0))
            val fresh=descendants(slot).filterIsInstance<TextView>().single {it.text=="再见"}
            assertTrue(fresh.isEnabled);fresh.performClick();assertEquals(listOf("再见"),selected)
            root.frame(EngineFrame(raw="x"));layout(root)
            assertFalse("An unresolved composition exposed the toolbar",descendants(slot).any {it is KeyView&&it.spec.action=="menu"})
            root.frame(EngineFrame());layout(root)
            assertTrue(descendants(slot).any {it is KeyView&&it.spec.action=="menu"})
        }}
    }
    @Test fun cachedToolbarReturnsWithoutStuckPressScaleOrDelayedRelease(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val actions=mutableListOf<String>()
        withRoot({actions+=it}) {root->instrumentation.runOnMainSync {
            val menu=descendants(root.getChildAt(1)).filterIsInstance<KeyView>().single {it.spec.action=="menu"}
            val started=SystemClock.uptimeMillis();touch(menu,MotionEvent.ACTION_DOWN,started);menu.scaleX=.96f;menu.scaleY=.96f
            root.panel("测试面板","test");root.keyboard(InputMode.ZH26);layout(root)
            assertSame(menu,descendants(root.getChildAt(1)).filterIsInstance<KeyView>().single {it.spec.action=="menu"})
            assertEquals(1f,menu.scaleX,0f);assertEquals(1f,menu.scaleY,0f)
            touch(menu,MotionEvent.ACTION_UP,started);assertTrue(actions.isEmpty())
        }}
    }
}
