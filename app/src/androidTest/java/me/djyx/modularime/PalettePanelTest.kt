package me.djyx.modularime

import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PalettePanelTest {
    private fun descendants(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList())
    private fun withRoot(block:(KeyboardRoot)->Unit){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {val ctx=i.targetContext;val prefs=AppPrefs(ctx);val feedback=Feedback(ctx,prefs);val root=KeyboardRoot(ctx,prefs,feedback){}
            try{block(root)}finally{root.dispose();feedback.close()}
        }
    }
    private fun layout(root:KeyboardRoot){root.measure(View.MeasureSpec.makeMeasureSpec(1216,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2640,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
    @Test fun searchUsesRealAliasesAndLocalQueryDoesNotCommitToHost()=withRoot {root->
        val lexicon=me.djyx.modularime.core.EmojiLexicon(root.context.assets.open("emoji.tsv").bufferedReader().use {it.readLines()})
        assertTrue(lexicon.search("猫",500).isNotEmpty());assertTrue(lexicon.search("cat",500).isNotEmpty())
        var inserted=""
        root.emojiBoard("常用",listOf("常用"),listOf("😂"),emptySet(),{inserted=it},{},{lexicon.search(it,500)});layout(root)
        descendants(root).first {it.contentDescription=="搜索表情关键词"}.performClick();layout(root)
        for(c in "cat")descendants(root).filterIsInstance<TextView>().first {it.text==c.toString()}.performClick();layout(root)
        assertEquals("",inserted)
        val result=descendants(root).filterIsInstance<ListView>().single()
        assertTrue(result.adapter.count>0)
        repeat(3){descendants(root).filterIsInstance<TextView>().first {it.text=="⌫"}.performClick()};layout(root)
        assertFalse(descendants(root).filterIsInstance<TextView>().any {it.text=="粘贴"||it.text=="清空"})
        assertTrue(descendants(root).filterIsInstance<TextView>().any {it.text=="😂"})
    }
    @Test fun voiceCompletionStaysIdleAndLanguagePickerDoesNotRecord()=withRoot {root->
        var starts=0;var stops=0;var pauses=0;var language="auto"
        val voice=VoicePanel(root,{language},{language=it},{starts++},{stops++},{pauses++})
        layout(root)
        fun click(text:String){descendants(root).filterIsInstance<TextView>().first {it.text==text}.performClick();layout(root)}
        voice.began();click("说完了");assertEquals(1,stops)
        voice.status("识别完成");voice.ended();layout(root)
        assertEquals("voice",root.panel);assertFalse(voice.recording);assertEquals(0,starts)
        click("自动");assertTrue(descendants(root).any {it is ScrollView})
        click("English");assertEquals("en",language);assertEquals(0,starts)
        click("开始录音");assertEquals(1,starts)
        voice.began();click("English");assertEquals(1,pauses);assertFalse(voice.recording)
        click("普通话");assertEquals("zh",language);assertEquals(1,starts)
    }
    @Test fun modeTilesAreSquareAndHaveSingleClickTargets()=withRoot {root->
        root.inputModes();layout(root)
        val titles=listOf("9键拼音","26键拼音","26键英文","半屏手写","全屏手写")
        val tiles=descendants(root).filter {it.contentDescription in titles}
        assertEquals(5,tiles.size)
        tiles.forEach {assertEquals(it.width,it.height);assertTrue(it.isClickable);assertFalse(descendants(it).drop(1).any {child->child.isClickable})}
    }
    @Test fun expressionsHaveOneScrollableTierAndFixedActions()=withRoot {root->
        var selected="";var inserted=""
        val tabs=listOf("常用","黄脸","动物","手势","心形","运动","交通","美食","植物","物品","旗帜","颜·开心","颜·喜欢","颜·难过")
        root.emojiBoard("常用",tabs,listOf("😊","(｡･ω･｡)"),setOf("(｡･ω･｡)"),{inserted=it},{selected=it});layout(root)
        val all=descendants(root);val scroll=all.filterIsInstance<HorizontalScrollView>().single()
        assertTrue(scroll.getChildAt(0).width>scroll.width)
        assertEquals(1,all.filterIsInstance<ListView>().size)
        assertTrue(all.filterIsInstance<KeyView>().filter {it.spec.action in listOf("panel_delete","back_panel")}.all {it !in descendants(scroll)})
        all.filterIsInstance<TextView>().first {it.text=="颜·开心"}.performClick();assertEquals("颜·开心",selected)
        all.filterIsInstance<TextView>().first {it.text=="(｡･ω･｡)"}.performClick();assertEquals("(｡･ω･｡)",inserted)
        assertFalse(all.filterIsInstance<TextView>().any {it.text=="Emoji"||it.text=="颜文字"})
    }
    @Test fun symbolCategoriesScrollButLockAndReturnStayOutside()=withRoot {root->
        val categories=listOf("常用","中文","英文","网址","邮箱","数学","希腊","日文","制表")
        root.symbolBoard("常用",false,categories,listOf("#" to "symbol:#"));layout(root)
        val side=descendants(root).filterIsInstance<ScrollView>().single {scroll->descendants(scroll).filterIsInstance<TextView>().any {it.text=="常用"}}
        assertTrue(side.getChildAt(0).height>side.height)
        assertFalse(descendants(side).filterIsInstance<KeyView>().any {it.spec.action in listOf("symbol_lock","back_panel")})
        assertTrue(descendants(root).filterIsInstance<KeyView>().any {it.spec.action=="symbol_lock"})
        root.symbolBoard("日文",true,categories,listOf("あ" to "symbol:あ"));layout(root)
        val keys=descendants(root).filterIsInstance<KeyView>().map {it.spec.action}
        assertTrue("panel_delete" in keys);assertFalse("symbol_lock" in keys)
    }
}
