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

/** Native geometry and interaction contracts, exercised on an Android test device. */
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
                        val nav=root.getChildAt(3);assertTrue(nav.height>=root.dp(if(mode=="system")42 else 36))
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
    @Test fun customAccessoryUsesOneRowAndOnlyTheActualNavigationInset(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val saved=prefs.text("bottomMode","system");val feedback=Feedback(i.targetContext,prefs)
            prefs.put("bottomMode","accessory")
            val root=KeyboardRoot(i.targetContext,prefs,feedback){}
            try {
                root.keyboard(InputMode.ZH26)
                val accessory=root.getChildAt(3) as ViewGroup
                assertEquals(root.dp(54),accessory.layoutParams.height)
                assertEquals(root.dp(6),accessory.paddingBottom)
                assertEquals(root.dp(16),accessory.paddingLeft);assertEquals(root.dp(16),accessory.paddingRight)
                if(android.os.Build.VERSION.SDK_INT>=30){
                    val inset=root.dp(24)
                    root.dispatchApplyWindowInsets(android.view.WindowInsets.Builder().setInsets(android.view.WindowInsets.Type.navigationBars(),android.graphics.Insets.of(0,0,0,inset)).build())
                    root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)
                    assertEquals(root.dp(54)+inset,accessory.height);assertEquals(inset+root.dp(6),accessory.paddingBottom)
                    for(n in 0 until accessory.childCount)assertTrue(accessory.getChildAt(n).bottom<=accessory.height-inset)
                    assertFalse(root.touchRegion().contains(540,root.solidTop/2))
                    assertTrue(root.touchRegion().contains(540,accessory.top+root.dp(18)))
                }
            }finally{root.dispose();prefs.put("bottomMode",saved);feedback.close()}
        }
    }
    @Test fun ghostPencilPreservesSlotAndUpdatesHandwritingEnter(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            fun keys(v:View):List<KeyView> = if(v is KeyView)listOf(v)else if(v is ViewGroup)(0 until v.childCount).flatMap {keys(v.getChildAt(it))}else emptyList()
            try {
                root.keyboard(InputMode.EN26,false,"完成")
                val slot=root.getChildAt(1) as ViewGroup;val toolbar=slot.getChildAt(0)
                val enter=keys(root).first {it.spec.action=="enter"}
                root.setGhostAvailable(true)
                assertSame(toolbar,slot.getChildAt(0));assertEquals(root.dp(42),slot.layoutParams.height);assertTrue(enter.aiGhostAvailable)
                enter.performClick();assertEquals(listOf("accept_ai"),actions)
                enter.performLongClick();assertEquals(listOf("accept_ai","ai_refresh"),actions)
                root.setGhostAvailable(false);assertFalse(enter.aiGhostAvailable);enter.performClick();assertEquals("enter",actions.last())
                root.setGhostAvailable(true)
                val ink=root.panel("手写","ink");val inkEnter=root.actionKey("回车","enter","enter");ink.addView(inkEnter)
                assertTrue(inkEnter.aiGhostAvailable);inkEnter.performClick();assertEquals("accept_ai",actions.last())
                root.setGhostAvailable(false);assertFalse(inkEnter.aiGhostAvailable)
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun explicitKeywordEntryKeepsNativeAndAssociationChoicesIndependent(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            fun labels(v:View):List<android.widget.TextView> = if(v.visibility!=View.VISIBLE)emptyList()else if(v is android.widget.TextView)listOf(v)else if(v is ViewGroup)(0 until v.childCount).flatMap {labels(v.getChildAt(it))}else emptyList()
            try {
                root.keyboard(InputMode.ZH26)
                val frame=EngineFrame(raw="ni",preedit="ni",candidates=listOf(Candidate("你",index=7),Candidate("拟",index=12)))
                root.frame(frame)
                var aiTaps=0;root.setAiCandidate("好吗"){aiTaps++}
                val slot=root.getChildAt(1);val text=labels(slot)
                assertEquals(listOf("你","好吗","拟"),text.map {it.text.toString()})
                text[0].performClick();text[2].performClick();text[1].performClick();assertEquals(listOf("candidate:0:7","candidate:0:12"),actions);assertEquals(1,aiTaps);assertEquals(frame,root.lastFrame)
                text[1].performLongClick();assertEquals("ai_settings:wake",actions.last())
                var association="";root.candidateOnly(listOf("本地联想"),true){association=it}
                assertEquals(listOf("本地联想","好吗"),labels(slot).map {it.text.toString()})
                root.clearAiCandidate();assertEquals(listOf("本地联想"),labels(slot).map {it.text.toString()})
                val localRow=(slot as ViewGroup).getChildAt(0);root.clearAiCandidate();assertSame(localRow,slot.getChildAt(0))
                labels(slot).single().performClick();assertEquals("本地联想",association);assertEquals(root.dp(42),slot.layoutParams.height)
                root.frame(EngineFrame());root.setAiCandidate("继续"){}
                fun keys(v:View):List<KeyView> = if(v is KeyView)listOf(v)else if(v is ViewGroup)(0 until v.childCount).flatMap {keys(v.getChildAt(it))}else emptyList()
                val close=keys(slot).single {it.spec.action=="close_associations"}
                close.performClick();assertEquals("close_associations",actions.last())
            }finally{root.dispose();feedback.close()}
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
