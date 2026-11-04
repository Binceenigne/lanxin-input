package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.agent.PublicWebSearch
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Native layouts, real spans and public parser fixtures; no production sample content. */
@RunWith(AndroidJUnit4::class)
class AgentControlsTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap {views(v.getChildAt(it))}else emptyList()
    private fun layout(v:View,width:Int){v.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));v.layout(0,0,v.measuredWidth,v.measuredHeight)}
    @Test fun markdownUsesNativeSpansAndNeverCreatesExecutableOrCredentialLinks()=inst.runOnMainSync {
        val text=MarkdownText.render("# 标题\n**重点**与*斜体*\n- 条目\n[官方](https://developer.android.com/) [坏](javascript:alert(1)) [密钥](https://user:pass@example.org/)\n```kotlin\nval safe = true\n```",0xff336699.toInt()) as Spanned
        assertTrue(text.toString().contains("标题"));assertFalse(text.toString().contains("**重点**"));assertTrue(text.getSpans(0,text.length,StyleSpan::class.java).size>=3)
        assertEquals(listOf("https://developer.android.com/"),text.getSpans(0,text.length,URLSpan::class.java).map {it.url})
        val view=TextView(inst.targetContext);MarkdownText.bind(view,"**重点**",0xff336699.toInt(),true);assertNotNull(view.movementMethod)
        MarkdownText.bind(view,"**重点**",0xff336699.toInt(),false);assertNull(view.movementMethod)
    }
    @Test fun compactTranscriptKeepsTextToolTextOrderAndReusesExistingAnswerView(){
        val context=ResourceTestFixtures.isolatedContext("agent-compact");val prefs=AppPrefs(context);prefs.put("animations",false);prefs.put("haptic",false)
        inst.runOnMainSync {
            val feedback=Feedback(context,prefs);val ui=KeyboardRoot(context,prefs,feedback){}
            try {
                ui.keyboard(InputMode.ZH26);val panel=AgentPanel(ui,{},true)
                val parts=JSONArray().put(JSONObject().put("id","p1").put("type","text").put("text","**前段正文**"))
                    .put(JSONObject().put("id","t1").put("type","tool").put("trace",JSONObject().put("name","web_search").put("status","done").put("summary","工具结果")))
                    .put(JSONObject().put("id","p2").put("type","text").put("text","后段正文"))
                val turn=JSONObject().put("id","turn").put("prompt","合成布局测试").put("status","done").put("text","后段正文").put("parts",parts).put("cards",JSONArray())
                val state=JSONObject().put("busy",false).put("turns",JSONArray().put(turn))
                panel.bind(state);layout(panel.view,ui.dp(320))
                val before=views(panel.view).filterIsInstance<TextView>().single {it.text.toString()=="前段正文"}
                val labels=views(panel.view).filterIsInstance<TextView>().map {it.text.toString()}
                assertTrue(labels.indexOf("前段正文")<labels.indexOfFirst {it.contains("工具结果")});assertTrue(labels.indexOfFirst {it.contains("工具结果")}<labels.indexOf("后段正文"))
                assertTrue(panel.view.measuredHeight<=ui.dp(180));assertEquals("",ui.panel)
                parts.getJSONObject(2).put("text","后段正文更新");panel.bind(state)
                assertSame(before,views(panel.view).filterIsInstance<TextView>().single {it.text.toString()=="前段正文"})
                val bitmap=Bitmap.createBitmap(panel.view.width,panel.view.height,Bitmap.Config.ARGB_8888);panel.view.draw(Canvas(bitmap));File(inst.targetContext.cacheDir,"agent-compact-native.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }finally {ui.dispose();feedback.close()}
        };ResourceTestFixtures.cleanup(context)
    }
    @Test fun returnChoiceStaysOnOneLineAtPhoneAndLandscapeWidths()=inst.runOnMainSync {
        val context=ResourceTestFixtures.isolatedContext("agent-choice");val prefs=AppPrefs(context);prefs.put("animations",false);val feedback=Feedback(context,prefs);val ui=KeyboardRoot(context,prefs,feedback){}
        try {
            for(width in listOf(280,320,640)){
                var back=false
                AssistantChoicePanel.show(ui,"小蓝思考深度",mapOf("low" to "低","high" to "高"),"high",{back=true},{})
                layout(ui,ui.dp(width));val button=views(ui).filterIsInstance<TextView>().single {it.text.toString()=="返回"}
                assertEquals(1,button.lineCount);assertEquals(1,button.maxLines);assertTrue(button.width>button.paddingLeft+button.paddingRight)
                val rect=android.graphics.Rect(0,0,button.width,button.height);ui.offsetDescendantRectToMyCoords(button,rect);assertTrue(rect.left>=0&&rect.right<=ui.width);button.performClick();assertTrue(back)
            }
        }finally {ui.dispose();feedback.close();ResourceTestFixtures.cleanup(context)}
    }
    @Test fun searchParsersBoundResultsRejectUnsafeLinksAndDecodeEntities(){
        val rss="<?xml version='1.0'?><rss><channel><item><title>Android &amp; 输入</title><link>https://developer.android.com/</link><description><![CDATA[<b>官方</b>文档]]></description></item><item><title>坏链接</title><link>javascript:alert(1)</link></item></channel></rss>"
        val result=PublicWebSearch.parseRss(rss);assertEquals(1,result.length());assertEquals("Android & 输入",result.getJSONObject(0).getString("title"));assertEquals("官方文档",result.getJSONObject(0).getString("snippet"))
        val html="<h3><a href='/link?a=1&amp;b=2'>真实 <b>结果</b></a></h3><p>可读摘要</p><h3><a href='https://u:p@example.org/'>凭据链接</a></h3><h3><a href='javascript:alert(1)'>脚本</a></h3>"
        val parsed=PublicWebSearch.parseHtml(html,"https://www.baidu.com/s".toHttpUrl());assertEquals(1,parsed.length());assertEquals("https://www.baidu.com/link?a=1&b=2",parsed.getJSONObject(0).getString("url"))
    }
    @Test fun realPublicSearchRecordsOnlyFixedTestOutcome(){
        org.junit.Assume.assumeTrue("Explicit public network probe only",InstrumentationRegistry.getArguments().getString("agentSearch")=="true")
        val search=PublicWebSearch();try {
            val result=search.search("Android InputMethodService documentation"){true}
            File(inst.targetContext.cacheDir,"agent-public-search.json").writeText(result.toString(2))
            assertTrue(result.optString("summary"),result.optBoolean("ok"));assertTrue(result.getJSONArray("results").length()>0)
        }finally {search.close()}
    }
    @Test fun searchesFollowOnlyKnownHttpsRedirectsAndActuallyUseHtmlFallback(){
        val requests=mutableListOf<String>();val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor {chain->
            val request=chain.request();requests.add(request.url.host);assertNull(request.header("Authorization"))
            val response=Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            when {
                requests.size==1->response.code(302).message("Redirect").header("Location","https://www.bing.com/allowlisted-test").body("".toResponseBody()).build()
                request.url.encodedPath=="/allowlisted-test"->response.code(302).message("Unsafe redirect").header("Location","https://credential-stealing.invalid/").body("".toResponseBody()).build()
                else->response.code(200).message("OK").body("<h3><a href='https://developer.android.com/reference/'>官方资料</a></h3><p>公开资料摘要</p>".toResponseBody("text/html".toMediaType())).build()
            }
        }.build();val search=PublicWebSearch(http)
        try {val result=search.search("固定测试查询"){true};assertTrue(result.toString(),result.getBoolean("ok"));assertEquals(3,requests.size);assertEquals("www.bing.com",requests[1]);assertFalse(requests.any {it=="credential-stealing.invalid"})}finally {search.close()}
    }
}
