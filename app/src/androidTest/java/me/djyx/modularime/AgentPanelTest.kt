package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.AgentPanel
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AgentPanelTest {
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap {views(v.getChildAt(it))}else emptyList()
    @Test fun toolCallsStayOneLineBetweenReadableBodyParagraphsAndExpandOnDemand(){
        val inst=InstrumentationRegistry.getInstrumentation();inst.runOnMainSync {
            val context=ResourceTestFixtures.isolatedContext("agent-readable");val prefs=AppPrefs(context);val feedback=Feedback(context,prefs)
            try {for(width in listOf(320,740))for(compact in listOf(false,true)){
                val ui=KeyboardRoot(context,prefs,feedback){};val panel=AgentPanel(ui,{},compact)
                if(compact)ui.addView(panel.view)
                val trace=JSONObject().put("name","web_search").put("status","done").put("summary","找到三条与表单填写相关的公开资料。".repeat(8))
                val parts=JSONArray().put(JSONObject().put("id","before").put("type","text").put("text","先核对表单。"))
                    .put(JSONObject().put("id","call").put("type","tool").put("trace",trace))
                    .put(JSONObject().put("id","after").put("type","text").put("text","**字段已填写**，请核对后自行提交。"))
                val turn=JSONObject().put("id","turn").put("prompt","用提供的测试资料填写表单").put("text","完成").put("parts",parts).put("traces",JSONArray().put(trace)).put("cards",JSONArray())
                val state=JSONObject().put("busy",false).put("turns",JSONArray().put(turn));panel.bind(state)
                fun layout(){panel.view.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ui.dp(600),View.MeasureSpec.AT_MOST));panel.view.layout(0,0,panel.view.measuredWidth,panel.view.measuredHeight)}
                layout();val labels=views(panel.view).filterIsInstance<TextView>();val tool=labels.single {it.tag=="agent-tool:web_search"}
                assertEquals(1,tool.lineCount);assertEquals(1,tool.maxLines);assertNotNull(tool.compoundDrawables[0])
                val before=labels.single {it.text.toString()=="先核对表单。"};val after=labels.single {it.text.toString().contains("字段已填写")}
                assertTrue(before.textSize>tool.textSize);assertTrue(after.textSize>tool.textSize)
                val parent=tool.parent as ViewGroup;assertTrue(parent.indexOfChild(before)<parent.indexOfChild(tool));assertTrue(parent.indexOfChild(tool)<parent.indexOfChild(after))
                val defaultImage=Bitmap.createBitmap(panel.view.width,panel.view.height,Bitmap.Config.ARGB_8888);val defaultCanvas=Canvas(defaultImage);defaultCanvas.drawColor(ui.theme.candidate.toInt());panel.view.draw(defaultCanvas);File(inst.targetContext.cacheDir,"agent-readable-default-$width-$compact.png").outputStream().use {defaultImage.compress(Bitmap.CompressFormat.PNG,100,it)};defaultImage.recycle()
                tool.performClick();layout();assertTrue(tool.lineCount>1)
                state.put("revision",2);panel.bind(state);layout();assertTrue(tool.lineCount>1)
                val image=Bitmap.createBitmap(panel.view.width,panel.view.height,Bitmap.Config.ARGB_8888);Canvas(image).also {it.drawColor(ui.theme.candidate.toInt());panel.view.draw(it)};File(inst.targetContext.cacheDir,"agent-readable-$width-$compact.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle();ui.dispose()
            }}finally {feedback.close();ResourceTestFixtures.cleanup(context)}
        }
    }
    @Test fun nativeAgentPanelRetainsControlsAndThoughtExpansionAtPhoneAndLandscapeWidths(){
        val inst=InstrumentationRegistry.getInstrumentation();inst.runOnMainSync {
            val prefix="agent-panel-${UUID.randomUUID()}-";val names=mutableListOf<String>()
            val context=object:ContextWrapper(inst.targetContext){override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode).also {names.add(prefix+name)}}
            val prefs=AppPrefs(context);prefs.put("animations",false);prefs.put("haptic",false);prefs.put("sound",false)
            val feedback=Feedback(context,prefs)
            try {for(width in listOf(320,640)){
                val actions=mutableListOf<String>();val ui=KeyboardRoot(context,prefs,feedback){actions.add(it)}
                val panel=AgentPanel(ui){actions.add(it)}
                val turn=JSONObject().put("id","synthetic-turn").put("prompt","合成布局问题").put("text","合成布局回答。\n第二段正文。")
                    .put("thinking","合成思考，仅验证显示").put("status","done").put("cards",JSONArray()).put("traces",JSONArray().put(JSONObject().put("name","web_search").put("status","done").put("summary","合成工具轨迹")))
                val state=JSONObject().put("turns",JSONArray().put(turn)).put("busy",false).put("error","")
                panel.bind(state)
                fun layout(){ui.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));ui.layout(0,0,ui.measuredWidth,ui.measuredHeight)}
                layout();assertEquals("agent",ui.panel)
                val labels=views(ui).filterIsInstance<TextView>()
                labels.single {it.text.toString()=="思考过程 ▾"}.performClick()
                assertEquals(View.VISIBLE,labels.single {it.text.toString()=="合成思考，仅验证显示"}.visibility)
                turn.put("text","更新后的合成回答。");panel.bind(state);layout()
                assertEquals(View.VISIBLE,views(ui).filterIsInstance<TextView>().single {it.text.toString()=="合成思考，仅验证显示"}.visibility)
                for((title,id) in listOf("回到键盘" to "agent_prompt","更多" to "agent_more","停止" to "agent_stop")){
                    if(id=="agent_stop"){val stop=views(ui).filterIsInstance<TextView>().single {it.text.toString()==title};assertFalse(stop.isEnabled);state.put("busy",true);panel.bind(state);layout()}
                    val button=views(ui).filterIsInstance<TextView>().single {it.text.toString()==title&&it.visibility==View.VISIBLE};assertTrue(button.width>0);button.performClick();assertEquals(id,actions.last())
                    val rect=android.graphics.Rect(0,0,button.width,button.height);ui.offsetDescendantRectToMyCoords(button,rect);assertTrue(rect.left>=0&&rect.right<=ui.width)
                }
                val bitmap=Bitmap.createBitmap(ui.width,ui.height,Bitmap.Config.ARGB_8888);ui.draw(Canvas(bitmap));File(inst.targetContext.cacheDir,"agent-native-$width.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle();ui.dispose()
            }}finally{feedback.close();names.forEach {inst.targetContext.deleteSharedPreferences(it)}}
        }
    }
}
