package me.djyx.modularime

import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.ToolbarConfig
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import me.djyx.modularime.ui.ToolbarEditor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolbarEditorTest {
    private fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap {views(v.getChildAt(it))}else emptyList())
    @Test fun bottomEditorSharesTopToolsKeepsDuplicateSlotsAndRestoresOnlyActiveBar(){
        val i=InstrumentationRegistry.getInstrumentation();val base=i.targetContext;val name="toolbar-both-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false)
            val feedback=Feedback(ctx,prefs);val ui=KeyboardRoot(ctx,prefs,feedback){}
            fun click(prefix:String)=views(ui).first {it.contentDescription?.startsWith(prefix)==true}.performClick()
            fun tab(){click("底部工具栏")}
            try {
                ToolbarEditor(ui){};val top=prefs.toolbarItems();tab()
                assertEquals("accessory",prefs.text("bottomMode"));assertEquals("toolbar",ui.panel)
                click("剪贴板，长按");assertEquals("ime,hide,clipboard",prefs.text("bottomActions"))
                tab();click("剪贴板，已添加");assertEquals("ime,hide,clipboard,clipboard",prefs.text("bottomActions"))
                assertEquals(top,prefs.toolbarItems());tab()
                assertEquals(1,views(ui).count {it.contentDescription?.startsWith("剪贴板，已添加")==true})
                val header=ui.getChildAt(1) as ViewGroup
                assertEquals(2,views(header).count {it.contentDescription?.startsWith("移除 剪贴板")==true})
                click("移除 剪贴板");assertEquals("ime,hide,clipboard",prefs.text("bottomActions"));assertEquals(top,prefs.toolbarItems())
                ui.keyboard(InputMode.ZH26);ToolbarEditor(ui){};tab()
                assertEquals("ime,hide,clipboard",prefs.text("bottomActions"))
                views(ui).filterIsInstance<android.widget.TextView>().first {it.text=="恢复默认"}.performClick()
                assertEquals("ime,hide",prefs.text("bottomActions"));assertEquals(top,prefs.toolbarItems())
                click("顶部工具栏");click("移除 剪贴板");assertEquals("ime,hide",prefs.text("bottomActions"))
            }finally {ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun addingCenterToolsAsksBeforeDisablingBottomTouchpad(){
        val i=InstrumentationRegistry.getInstrumentation();val base=i.targetContext;val name="toolbar-pad-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false);prefs.setGesturePreference("touchpadLocation","bottom")
            val feedback=Feedback(ctx,prefs);val ui=KeyboardRoot(ctx,prefs,feedback){}
            fun click(prefix:String)=views(ui).first {it.contentDescription?.startsWith(prefix)==true}.performClick()
            fun button(text:String)=views(ui).filterIsInstance<android.widget.TextView>().first {it.text==text}.performClick()
            try {
                ToolbarEditor(ui){};click("底部工具栏");click("剪贴板，长按")
                assertNotNull(ui.findViewWithTag<View>("gesture_confirmation"));assertTrue(prefs.bottomTouchpad());assertEquals("ime,hide",prefs.text("bottomActions","ime,hide"))
                button("取消");assertTrue(prefs.bottomTouchpad());assertEquals("ime,hide",prefs.text("bottomActions","ime,hide"))
                click("剪贴板，长按");button("关闭触摸板并添加")
                assertFalse(prefs.bottomTouchpad());assertEquals("ime,hide,clipboard",prefs.text("bottomActions"));assertEquals("toolbar",ui.panel)
            }finally {ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun duplicateBottomButtonsDoNotDuplicateToolGrid(){
        val i=InstrumentationRegistry.getInstrumentation();val base=i.targetContext;val name="bottom-tools-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("bottomMode","accessory");prefs.put("bottomActions","clipboard,clipboard");prefs.put("animations",false)
            val feedback=Feedback(ctx,prefs);val ui=KeyboardRoot(ctx,prefs,feedback){}
            try {
                ui.keyboard(InputMode.ZH26)
                ui.grid("工具","menu",me.djyx.modularime.core.Layouts.actions.filterKeys {it!="menu"}.map {it.value to it.key},4,true)
                val keys=views(ui).filterIsInstance<KeyView>()
                assertEquals(3,keys.count {it.spec.action=="clipboard"}) // Two bottom slots, one catalog entry.
                assertEquals(1,keys.count {it.spec.action=="ai_mode"})
            }finally{ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun editorKeepsEndsAndPersistsFiveMiddleItemsAcrossReentry(){
        val i=InstrumentationRegistry.getInstrumentation();val base=i.targetContext;val name="toolbar-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("animations",false);prefs.put("haptic",false)
            val feedback=Feedback(ctx,prefs);val ui=KeyboardRoot(ctx,prefs,feedback){}
            fun click(prefix:String)=views(ui).first {it.contentDescription?.startsWith(prefix)==true}.performClick()
            try {
                ToolbarEditor(ui){};assertEquals(ToolbarConfig.defaultItems,prefs.toolbarItems())
                click("AI 输入，长按拖到工具栏")
                // The editor posts hierarchy updates until the current drag dispatch has ended.
                assertEquals(listOf("menu","clipboard","emoji","edit","voice","ai_mode","hide"),prefs.toolbarItems())
                click("AI 助手，长按拖到工具栏")
                assertEquals(7,prefs.toolbarItems().size)
                ToolbarEditor(ui){}
                click("移除 剪贴板")
                assertFalse("clipboard" in prefs.toolbarItems());assertEquals("menu",prefs.toolbarItems().first());assertEquals("hide",prefs.toolbarItems().last())
                for(title in listOf("表情","文字编辑","离线语音","AI 输入"))click("移除 $title")
                assertEquals(listOf("menu","hide"),prefs.toolbarItems())
                assertTrue(views(ui).filter {it.contentDescription?.contains("固定位置")==true}.all {!it.isClickable})
                views(ui).filterIsInstance<android.widget.TextView>().first {it.text=="恢复默认"}.performClick()
                assertEquals(ToolbarConfig.defaultItems,prefs.toolbarItems())
                ui.keyboard(InputMode.ZH26);ToolbarEditor(ui){}
                assertEquals(ToolbarConfig.defaultItems,prefs.toolbarItems())
            }finally {ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun toggleStateIsCheckableWhileAiFunctionRemainsAnAction(){
        val i=InstrumentationRegistry.getInstrumentation();val base=i.targetContext;val name="toolbar-state-${java.util.UUID.randomUUID()}"
        i.runOnMainSync {
            val ctx=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(ctx);prefs.put("toolbar","menu,ai_mode,private,night,ai,hide");prefs.put("aiInputMode",true);prefs.put("private",true);prefs.put("colorMode","dark")
            val feedback=Feedback(ctx,prefs);val ui=KeyboardRoot(ctx,prefs,feedback){}
            try {
                ui.keyboard(InputMode.ZH26)
                for(id in listOf("ai_mode","private","night")){
                    val key=views(ui).filterIsInstance<KeyView>().first {it.spec.action==id}
                    assertTrue(key.isSelected);val info=android.view.accessibility.AccessibilityNodeInfo.obtain();key.onInitializeAccessibilityNodeInfo(info)
                    assertTrue(info.isCheckable);assertTrue(info.isChecked);info.recycle()
                }
                assertFalse(views(ui).filterIsInstance<KeyView>().first {it.spec.action=="ai"}.isSelected)
            }finally{ui.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
}
