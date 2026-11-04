package me.djyx.modularime.agent

import android.text.Html
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.concurrent.TimeUnit

/** Public, bounded search only. No API credential or editor text is attached to these requests. */
class PublicWebSearch internal constructor(private val http:OkHttpClient) {
    constructor():this(OkHttpClient.Builder().connectTimeout(6,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build())
    @Volatile private var call:okhttp3.Call?=null
    fun close(){call?.cancel();http.dispatcher.executorService.shutdown();cleanup.execute {http.connectionPool.evictAll()}}
    fun search(query:String,current:()->Boolean):JSONObject {
        val errors=mutableListOf<String>();val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(28)
        for(engine in listOf("bing","baidu","sogou").sortedBy {if(it==preferred)0 else 1}){
            check(current()){"已停止"}
            try {
                var url=when(engine){
                    "bing"->HttpUrl.Builder().scheme("https").host("cn.bing.com").addPathSegment("search").addQueryParameter("q",query).addQueryParameter("format","rss").build()
                    "baidu"->HttpUrl.Builder().scheme("https").host("www.baidu.com").addPathSegment("s").addQueryParameter("wd",query).build()
                    else->HttpUrl.Builder().scheme("https").host("www.sogou.com").addPathSegment("web").addQueryParameter("query",query).build()
                }
                var body="";var complete=false
                for(redirect in 0..4){
                    check(current()){"已停止"}
                    val remaining=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());check(remaining>0){"总等待超时"}
                    val active=http.newCall(Request.Builder().url(url).header("User-Agent",USER_AGENT).header("Accept","application/rss+xml,application/xml,text/html;q=0.9,*/*;q=0.5").build());call=active
                    active.timeout().timeout(minOf(12000L,remaining),TimeUnit.MILLISECONDS)
                    active.execute().use {response->
                        if(response.code in 300..399){
                            val next=response.header("Location")?.let(url::resolve)?:error("跳转地址缺失")
                            require(redirect<4&&next.isHttps&&next.host in redirectHosts&&next.username.isEmpty()&&next.password.isEmpty()){"跳转不被允许"};url=next
                        }else {
                            check(response.isSuccessful){"HTTP ${response.code}"}
                            val source=requireNotNull(response.body).source();source.request(LIMIT+1L)
                            body=source.readString(minOf(source.buffer.size,LIMIT.toLong()),Charsets.UTF_8);complete=true
                        }
                    };if(complete)break
                }
                require(complete){"跳转次数过多"}
                val results=if(body.trimStart().startsWith("<?xml")||body.contains("<rss"))parseRss(body)else parseHtml(body,url)
                check(results.length()>0){if(body.contains("captcha",true)||body.contains("验证"))"搜索源要求验证"else"未获得可解析结果"}
                preferred=engine
                return AgentTools.success("获得 ${results.length()} 条网络结果").put("results",results).put("source",engine).put("untrusted",true)
            }catch(e:Exception){
                if(!current())throw IllegalStateException("已停止")
                val reason=when(e){is java.net.UnknownHostException->"DNS不可用";is java.net.SocketTimeoutException,is java.io.InterruptedIOException->"连接超时";is javax.net.ssl.SSLException->"TLS连接失败";is java.net.ConnectException->"连接失败";else->e.message?.takeIf {it.startsWith("HTTP ")||it in setOf("跳转次数过多","跳转不被允许","搜索源要求验证","未获得可解析结果")}?:"响应无法读取"}
                errors.add("${when(engine){"bing"->"Bing";"baidu"->"百度";else->"搜狗"}}：$reason")
                if(System.nanoTime()>=deadline)break
            }
        }
        return AgentTools.failure("搜索未完成，未获得结果。"+errors.joinToString("；")).put("sources",JSONArray(errors))
    }
    companion object {
        private const val LIMIT=1024*1024
        private const val USER_AGENT="Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
        private val redirectHosts=setOf("cn.bing.com","www.bing.com","www.baidu.com","m.baidu.com","www.sogou.com","m.sogou.com")
        @Volatile private var preferred="bing"
        private val cleanup=java.util.concurrent.Executors.newSingleThreadExecutor {r->Thread(r,"search-socket-cleanup").apply {isDaemon=true}}
        private fun text(html:String)=Html.fromHtml(html,Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+")," ").trim()
        internal fun parseRss(body:String):JSONArray {
            val parser=XmlPullParserFactory.newInstance().newPullParser();parser.setInput(body.reader())
            val result=JSONArray();var item:JSONObject?=null
            while(parser.eventType!=XmlPullParser.END_DOCUMENT&&result.length()<8){
                if(parser.eventType==XmlPullParser.START_TAG){val tag=parser.name
                    if(tag=="item")item=JSONObject()else if(item!=null&&tag in setOf("title","link","description"))item.put(when(tag){"link"->"url";"description"->"snippet";else->tag},text(parser.nextText()).take(1600))
                }else if(parser.eventType==XmlPullParser.END_TAG&&parser.name=="item"){
                    item?.takeIf {it.optString("url").startsWith("https://")&&it.optString("title").isNotBlank()}?.let(result::put);item=null
                };parser.next()
            };return result
        }
        internal fun parseHtml(body:String,base:HttpUrl):JSONArray {
            val result=JSONArray();val seen=hashSetOf<String>()
            val headers=Regex("<h[234]\\b[^>]*>([\\s\\S]*?)</h[234]>",RegexOption.IGNORE_CASE).findAll(body.take(LIMIT)).toList()
            for(header in headers){
                val anchor=Regex("<a\\b[^>]*href\\s*=\\s*['\"]([^'\"]+)['\"][^>]*>([\\s\\S]*?)</a>",RegexOption.IGNORE_CASE).find(header.groupValues[1])?:continue
                val url=base.resolve(text(anchor.groupValues[1]))?:continue
                val title=text(anchor.groupValues[2]);if(!url.isHttps||url.username.isNotEmpty()||url.password.isNotEmpty()||title.isBlank()||!seen.add(url.toString()))continue
                val following=body.substring(header.range.last+1,minOf(body.length,header.range.last+1+700))
                result.put(JSONObject().put("title",title.take(200)).put("url",url.toString()).put("snippet",text(following.substringBefore("<h3")).take(360)))
                if(result.length()>=8)break
            };return result
        }
    }
}
