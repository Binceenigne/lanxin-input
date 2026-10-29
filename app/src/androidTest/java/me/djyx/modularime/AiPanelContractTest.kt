package me.djyx.modularime

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
    @Test fun scenarioTabsAndFooterDispatchOnlyTheirOwnActions(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val prefs=AppPrefs(i.targetContext);val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val choices=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            try {
                AiPanel(root,"proofread",choices::add,actions::add)
                val header=labels(root.getChildAt(1))
                assertEquals(listOf("回复","写作","润色","翻译"),header.map {it.text.toString()})
                header[2].performClick();assertEquals(listOf("proofread"),choices)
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
            val prefs=AppPrefs(i.targetContext);val savedToolbar=prefs.text("toolbar");val savedMode=prefs.flag("aiInputMode");val feedback=Feedback(i.targetContext,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(i.targetContext,prefs,feedback){actions.add(it)}
            try {
                prefs.put("toolbar","ai_mode,menu")
                for(enabled in listOf(false,true)){
                    prefs.put("aiInputMode",enabled);root.keyboard(InputMode.ZH26)
                    val key=keys(root.getChildAt(1)).first {it.spec.action=="ai_mode"}
                    assertEquals(enabled,key.isSelected);key.performClick();assertEquals("ai_mode",actions.last())
                }
            }finally{prefs.put("toolbar",savedToolbar);prefs.put("aiInputMode",savedMode);root.dispose();feedback.close()}
        }
    }
}
