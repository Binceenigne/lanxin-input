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
                for((title,id) in listOf("输入问题" to "agent_prompt","新对话" to "agent_new","停止" to "agent_stop")){
                    if(id=="agent_stop"){val stop=views(ui).filterIsInstance<TextView>().single {it.text.toString()==title};assertFalse(stop.isEnabled);state.put("busy",true);panel.bind(state);layout()}
                    val button=views(ui).filterIsInstance<TextView>().single {it.text.toString()==title};assertTrue(button.width>0);button.performClick();assertEquals(id,actions.last())
                    val rect=android.graphics.Rect(0,0,button.width,button.height);ui.offsetDescendantRectToMyCoords(button,rect);assertTrue(rect.left>=0&&rect.right<=ui.width)
                }
                val bitmap=Bitmap.createBitmap(ui.width,ui.height,Bitmap.Config.ARGB_8888);ui.draw(Canvas(bitmap));File(inst.targetContext.cacheDir,"agent-native-$width.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle();ui.dispose()
            }}finally{feedback.close();names.forEach {inst.targetContext.deleteSharedPreferences(it)}}
        }
    }
}
