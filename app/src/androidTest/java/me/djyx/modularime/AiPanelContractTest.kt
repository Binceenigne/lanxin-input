package me.djyx.modularime

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiPanelContractTest {
    private fun labels(view:View):List<TextView> = if(view is TextView)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {labels(view.getChildAt(it))}else emptyList()
    private fun keys(view:View):List<KeyView> = if(view is KeyView)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {keys(view.getChildAt(it))}else emptyList()
    private fun layout(root:KeyboardRoot){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(root.dp(360),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(root.dp(900),View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    @Test fun scenarioTabsAndFooterDispatchOnlyTheirOwnActions(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val choices=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            try {
                AiPanel(root,"proofread",choices::add,actions::add)
                val header=labels(root.getChildAt(1))
                assertEquals(listOf("回复","写作","润色","翻译"),header.map {it.text.toString()})
                root.findViewWithTag<View>("ai_tab_proofread").performClick();assertEquals(listOf("proofread"),choices)
                val content=labels(root.getChildAt(2))
                assertFalse(content.any {it.text.toString()=="AI 输入"})
                for(label in listOf("默认动作","设置","停止"))content.first {it.text.toString()==label}.performClick()
                assertEquals(listOf("ai_default","ai_settings:proofread","ai_stop"),actions)
                assertEquals(root.dp(42),root.getChildAt(1).layoutParams.height)
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun customizableAiInputToolReflectsPersistedToggle(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val savedToolbar=prefs.raw.getString("toolbar",null);val hadMode=prefs.raw.contains("aiInputMode");val savedMode=prefs.flag("aiInputMode");val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            try {
                prefs.put("toolbar","ai_mode,menu")
                for(enabled in listOf(false,true)){
                    prefs.put("aiInputMode",enabled);root.keyboard(InputMode.ZH26)
                    val key=keys(root.getChildAt(1)).first {it.spec.action=="ai_mode"}
                    assertEquals(enabled,key.isSelected);key.performClick();assertEquals("ai_mode",actions.last())
                }
            }finally{val restore=prefs.raw.edit();if(savedToolbar==null)restore.remove("toolbar")else restore.putString("toolbar",savedToolbar);if(hadMode)restore.putBoolean("aiInputMode",savedMode)else restore.remove("aiInputMode");restore.commit();root.dispose();feedback.close()}
        }
    }
    @Test fun emptySceneCentersItsWholeGroupAndFooterUsesCompactTextTargets(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val root=KeyboardRoot(i.targetContext,prefs,feedback){}
            try {
                val panel=AiPanel(root,"reply",{},{});layout(root)
                fun centered(){
                    val group=root.findViewWithTag<LinearLayout>("ai_empty")
                    val top=group.getChildAt(0).top;val bottom=group.getChildAt(group.childCount-1).bottom
                    assertEquals("The scene group is not centered in its available area",group.height/2f,(top+bottom)/2f,root.dp(2).toFloat())
                }
                centered();panel.status("等待系统确认后返回键盘。\n仅处理本次主动截取的画面。");layout(root);centered()
                val footer=root.findViewWithTag<LinearLayout>("ai_footer")
                assertEquals(root.dp(40),footer.height)
                assertEquals(listOf("截屏回复","默认动作","设置","停止"),labels(footer).map {it.text.toString()})
                assertTrue(labels(footer).all {it.height>=root.dp(40)&&it.compoundDrawables.all {drawable->drawable==null}})
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun defaultScenarioUsesTwoByTwoIconChoicesWithOneExplicitSelection(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val root=KeyboardRoot(i.targetContext,prefs,feedback){};val choices=mutableListOf<String>()
            try {
                DefaultScenarioPanel(root,"proofread",choices::add);layout(root)
                val grid=root.findViewWithTag<LinearLayout>("ai_default_grid")
                assertEquals(2,grid.childCount)
                val tiles=(0 until grid.childCount).flatMap {row->
                    val line=grid.getChildAt(row) as LinearLayout;assertEquals(2,line.childCount)
                    (0 until line.childCount).map {line.getChildAt(it) as LinearLayout}
                }
                assertEquals(listOf("scenario:reply","scenario:write","scenario:proofread","scenario:translate"),tiles.map {it.tag})
                assertEquals(listOf("scenario:proofread"),tiles.filter {it.isSelected}.map {it.tag})
                assertTrue(tiles.all {tile->
                    val heading=tile.getChildAt(0) as LinearLayout
                    (heading.getChildAt(0) as ImageView).drawable!=null&&tile.isClickable&&tile.background!=null
                })
                val selected=tiles.single {it.isSelected};val heading=selected.getChildAt(0) as LinearLayout
                assertEquals(View.VISIBLE,heading.getChildAt(2).visibility);assertTrue(selected.contentDescription.contains("当前默认"))
                tiles[1].performClick();selected.performClick();assertEquals(listOf("write","proofread"),choices)
                assertEquals(root.dp(42),root.getChildAt(1).layoutParams.height)
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun concurrentIdenticalErrorsUseOneStatusAndCannotBeAdopted(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val adopted=mutableListOf<Int>();val root=KeyboardRoot(i.targetContext,prefs,feedback){}
            try {
                val panel=AiPanel(root,"reply",{},actions::add);panel.prepare(3,adopted::add)
                panel.result(0,"尚未完成的片段",false)
                repeat(3){panel.error(it,"HTTP 401：请检查 API Key")};layout(root)
                val error=root.findViewWithTag<LinearLayout>("ai_errors")
                assertEquals(View.VISIBLE,error.visibility)
                assertEquals(1,labels(root).count {it.text.toString()=="HTTP 401：请检查 API Key"})
                @Suppress("UNCHECKED_CAST")
                val cards=AiPanel::class.java.getDeclaredField("cards").apply {isAccessible=true}.get(panel) as List<TextView>
                assertTrue(cards.all {it.visibility==View.GONE&&!it.isEnabled&&!it.isClickable&&it.text.isEmpty()})
                cards.forEach {it.performClick()};assertTrue(adopted.isEmpty())
                labels(error).single {it.text.toString()=="重试"}.performClick();assertEquals(listOf("ai_capture"),actions)
                panel.prepare(1,adopted::add);panel.result(0,"有效回复",true)
                assertEquals(View.GONE,error.visibility);assertEquals("",root.findViewWithTag<TextView>("ai_error_message").text.toString())
                labels(root).single {it.text.toString()=="有效回复"}.performClick();assertEquals(listOf(0),adopted)
            }finally{root.dispose();feedback.close()}
        }
    }
    @Test fun failedVariantDoesNotHideSuccessfulAlternativesOrTheirAction(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val adopted=mutableListOf<Int>();val root=KeyboardRoot(i.targetContext,prefs,feedback){}
            try {
                val panel=AiPanel(root,"reply",{},{});panel.prepare(3,adopted::add)
                panel.error(0,"连接中断");panel.result(1,"可采用的真实结果",true);panel.error(2,"连接中断");panel.result(0,"迟到的失败片段",true)
                assertEquals(1,labels(root).count {it.text.toString()=="连接中断"})
                assertFalse(labels(root).any {it.text.toString()=="迟到的失败片段"})
                val good=labels(root).single {it.text.toString()=="可采用的真实结果"};assertTrue(good.isEnabled);good.performClick();assertEquals(listOf(1),adopted)
            }finally{root.dispose();feedback.close()}
        }
    }
}
