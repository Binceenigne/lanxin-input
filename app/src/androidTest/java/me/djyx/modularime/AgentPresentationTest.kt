package me.djyx.modularime

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgentPresentationTest {
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap {views(v.getChildAt(it))}else emptyList()
    private fun turn(id:String,text:String)=JSONObject().put("id",id).put("prompt","问题$id").put("text",text).put("thinking","").put("status","done").put("traces",JSONArray()).put("cards",JSONArray())
    private fun state(vararg turns:JSONObject)=JSONObject().put("turns",JSONArray(turns.toList())).put("busy",false).put("revision",1).put("error","")
    private fun layout(ui:KeyboardRoot,panel:AgentPanel){panel.view.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(320),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ui.dp(640),View.MeasureSpec.AT_MOST));panel.view.layout(0,0,panel.view.measuredWidth,panel.view.measuredHeight)}
    private fun exercise(block:(KeyboardRoot)->Unit)=InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val c=ResourceTestFixtures.isolatedContext("agent-presentation");val p=AppPrefs(c);p.put("animations",false);val feedback=Feedback(c,p);val ui=KeyboardRoot(c,p,feedback){}
        try {block(ui)}finally {ui.dispose();feedback.close();ResourceTestFixtures.cleanup(c)}
    }
    @Test fun firstOpenHasNoEmptyTranscriptAndPreviewContainsOnlyCurrentTurn()=exercise {ui->
        val memory=AgentPanel.Presentation();val calls=mutableListOf<String>();val panel=AgentPanel(ui,{calls+=it},true,memory)
        panel.bind(state());assertEquals(View.GONE,panel.view.visibility)
        val data=state(turn("1","上一轮完整正文"),turn("2","当前轮正文")).put("revision",2);panel.bind(data);layout(ui,panel)
        val labels=views(panel.view).filterIsInstance<TextView>();assertTrue(labels.any {it.text.toString()=="当前轮正文"});assertFalse(labels.any {it.text.toString()=="上一轮完整正文"})
        assertEquals("问题2",labels.single {it.tag=="agent_current_question"}.text.toString())
        assertEquals("上轮 · 问题1",labels.single {it.tag=="agent_previous_turn"}.text.toString())
        labels.single {it.tag=="agent_more"}.performClick();assertEquals("agent_more",calls.last())
        assertEquals(View.GONE,labels.single {it.tag=="agent_stop"}.visibility)
    }
    @Test fun restoringAnEditableKeepsTheVisiblePromptAndSubmittedDocumentIdentical()=exercise {ui->
        val editor=android.widget.EditText(ui.context)
        val draft=me.djyx.modularime.ime.AssistantDraft(ui.context,editor)
        val old=draft.text
        editor.setText("恢复的草稿");editor.setSelection(editor.length())
        assertNotSame(old,draft.text);assertEquals("恢复的草稿",draft.text.toString())
        me.djyx.modularime.ime.CommitController {draft.connection}.commit("，继续")
        assertEquals("恢复的草稿，继续",draft.text.toString());assertEquals(editor.text.toString(),draft.text.toString())
    }
    @Test fun collapseKeepsOneStatusLineAndGenerationNeverChangesPreviewHeight()=exercise {ui->
        val memory=AgentPanel.Presentation();val panel=AgentPanel(ui,{},true,memory);val answer=turn("1","短回答");val data=state(answer)
        panel.bind(data);layout(ui,panel);val normal=panel.view.height
        data.put("busy",true)
        for(i in 1..6){answer.put("text","正文逐步增加。".repeat(i*20));data.put("revision",i+2);panel.bind(data);layout(ui,panel);assertEquals(normal,panel.view.height)}
        assertEquals(View.VISIBLE,views(panel.view).single {it.tag=="agent_stop"}.visibility)
        memory.mode=AgentPanel.Mode.COLLAPSED;panel.bind(data);layout(ui,panel)
        assertEquals(ui.dp(28),panel.view.height);assertEquals(View.GONE,views(panel.view).single {it.tag=="agent_transcript_scroll"}.visibility)
        memory.mode=AgentPanel.Mode.PREVIEW;panel.bind(data);layout(ui,panel);assertEquals(normal,panel.view.height)
    }
    @Test fun readingUpOffersNewContentAndFullViewContainsTheWholeConversation()=exercise {ui->
        val memory=AgentPanel.Presentation();val panel=AgentPanel(ui,{},true,memory);val answer=turn("2","当前回答".repeat(100));val data=state(turn("1","历史正文"),answer)
        panel.bind(data);layout(ui,panel)
        val scroll=views(panel.view).filterIsInstance<android.widget.ScrollView>().single();scroll.scrollTo(0,scroll.getChildAt(0).height)
        val now=android.os.SystemClock.uptimeMillis();val down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,20f,20f,0);scroll.dispatchTouchEvent(down);down.recycle();scroll.scrollTo(0,0)
        assertFalse("Reading a selectable answer must stop following",memory.followPreview)
        val up=android.view.MotionEvent.obtain(now,now+50,android.view.MotionEvent.ACTION_UP,20f,20f,0);scroll.dispatchTouchEvent(up);up.recycle()
        answer.put("text","当前回答".repeat(100)+"继续");data.put("revision",2);panel.bind(data);layout(ui,panel)
        val fresh=views(panel.view).filterIsInstance<TextView>().single {it.tag=="agent_new_content"};assertEquals(View.VISIBLE,fresh.visibility);fresh.performClick();assertTrue(memory.followPreview);assertFalse(memory.unseenPreview)
        val full=AgentPanel(ui,{},false,memory);full.bind(data);layout(ui,full)
        val labels=views(full.view).filterIsInstance<TextView>();assertTrue(labels.any {it.text.toString()=="历史正文"});assertTrue(labels.any {it.text.toString()=="当前回答".repeat(100)+"继续"})
    }
    @Test fun toolWritesExposeUndoWithoutOfferingADuplicateInsertion()=exercise {ui->
        val memory=AgentPanel.Presentation();val calls=mutableListOf<String>();val panel=AgentPanel(ui,{calls+=it},true,memory)
        val answer=turn("1","正文已写入。 ");answer.getJSONArray("traces").put(JSONObject().put("name","write_input").put("status","done").put("summary","输入完成"));val data=state(answer)
        memory.appliedTurn="1";memory.undoId=7;panel.bind(data);layout(ui,panel)
        val button=views(panel.view).filterIsInstance<TextView>().single {it.tag=="agent_apply"};assertEquals("已写入 · 撤销",button.text.toString());button.performClick();assertEquals("agent_undo",calls.last())
        memory.undoId=null;panel.bind(data);assertFalse(button.isEnabled);assertEquals("已写入",button.text.toString())
        memory.undoneTurn="1";memory.appliedTurn="";panel.bind(data);assertEquals("已撤销",button.text.toString());assertFalse(button.isEnabled)
        memory.draft="尚未发送";memory.historyY=100;memory.reset();assertEquals("",memory.draft);assertEquals(0,memory.historyY);assertNull(memory.undoId)
    }
    @Test fun repeatedProviderToolIdsNeverMergeTwoTurnsOrReorderTheirRows()=exercise {ui->
        fun call(summary:String)=JSONObject().put("id","tool:call_0").put("type","tool").put("trace",JSONObject().put("name","web_search").put("status","done").put("summary",summary))
        val a=turn("1","第一轮").put("parts",JSONArray().put(call("第一轮来源")))
        val b=turn("2","第二轮").put("parts",JSONArray().put(call("第二轮来源")))
        val panel=AgentPanel(ui,{});val data=state(a,b);panel.bind(data);layout(ui,panel)
        val calls=views(panel.view).filterIsInstance<TextView>().filter {it.tag=="agent-tool:web_search"}
        assertEquals(2,calls.size);assertTrue(calls[0].text.toString().contains("第一轮来源"));assertTrue(calls[1].text.toString().contains("第二轮来源"))
    }
}
