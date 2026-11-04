package me.djyx.modularime

import android.app.UiAutomation
import android.os.SystemClock
import android.text.InputType
import android.view.*
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.agent.AgentSession
import me.djyx.modularime.agent.AgentSessions
import me.djyx.modularime.agent.AgentClient
import me.djyx.modularime.agent.FormAccessibilityService
import me.djyx.modularime.data.SecretStore
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.OwnEditorEditText
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real windows + real accessibility + CommitController. Fixed fictional profile only;
 * tool arguments are deterministic tests, never a production STT/LLM substitute. */
@RunWith(AndroidJUnit4::class)
class AgentFormWindowTest {
    private var debug:()->String={""}
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private val automation get()=inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private fun <T> main(block:()->T):T {if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return block();val result=AtomicReference<T>();inst.runOnMainSync {result.set(block())};return result.get()}
    private fun shell(command:String)=automation.executeShellCommand(command).use {p->android.os.ParcelFileDescriptor.AutoCloseInputStream(p).bufferedReader().use {it.readText().trim()}}
    private fun waitFor(label:String,ready:()->Boolean){val end=SystemClock.uptimeMillis()+15000;while(SystemClock.uptimeMillis()<end){if(ready())return;SystemClock.sleep(40)};fail(label+"; "+debug())}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))}
    private fun capture(name:String){SystemClock.sleep(220);automation.takeScreenshot()?.let {bitmap->try {java.io.File(inst.targetContext.cacheDir,name).outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}finally {bitmap.recycle()}}}
    private fun service()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}?.context as? ModularImeService
    private fun <T> await(start:((T)->Unit)->Unit):T {val value=AtomicReference<T>();val latch=CountDownLatch(1);main {start {value.set(it);latch.countDown()}};assertTrue("Async form operation timed out",latch.await(10,TimeUnit.SECONDS));return value.get()}
    private fun read()=await<Result<JSONObject>> {done->FormAccessibilityService.connected!!.read(inst.targetContext.packageName,{check(android.os.Looper.myLooper()==android.os.Looper.getMainLooper());true},done)}.getOrThrow()
    private fun fill(service:ModularImeService,snapshot:JSONObject,id:String,value:String,replace:Boolean=false):JSONObject {
        val args=JSONObject().put("snapshot",snapshot.getString("snapshot")).put("field",id).put("text",value).put("replace_existing",replace)
        return await<AgentSession.ToolResult> {done->
            val method=ModularImeService::class.java.declaredMethods.single {it.name=="fillAgentFormField"};method.isAccessible=true
            val adopt:(Any)->Unit={};method.invoke(service,args,{true},adopt,done)
        }.value
    }
    private fun exercise(block:(ActivityScenario<PhraseEditorActivity>,AppPrefs)->Unit){
        val component="me.djyx.modularime/.agent.FormAccessibilityService"
        val originalAccess=shell("settings get secure enabled_accessibility_services");val originalEnabled=shell("settings get secure accessibility_enabled")
        val method="me.djyx.modularime/.ime.ModularImeService";val originalIme=shell("settings get secure default_input_method")
        shell("settings get secure enabled_input_methods").split(':').map {it.substringBefore(';')}.firstOrNull {it!=method&&it.contains('/')}?.let {shell("ime set $it")};shell("ime set $method")
        val prefs=AppPrefs(inst.targetContext);val keys=setOf("aiConsent","aiApps","private","excludedApps","settingsAppearancePinned","settingsHardwarePreview","aiInputMode","aiInline","aiProofread","layout")
        val saved=main {prefs.raw.all.filterKeys {it in keys}}
        try {
            main {prefs.raw.edit().putBoolean("aiConsent",true).putString("aiApps",inst.targetContext.packageName).putBoolean("private",false).putString("excludedApps","")
                .putBoolean("settingsAppearancePinned",false).putBoolean("settingsHardwarePreview",false).putBoolean("aiInputMode",false).putBoolean("aiInline",false).putBoolean("aiProofread",false).putString("layout","full").commit()}
            // APK replacement/instrumentation can leave Android's old binding pending.
            // Retire it explicitly before enabling this test-only opt-in again.
            shell("settings delete secure enabled_accessibility_services")
            waitFor("Old form service did not disconnect"){!FormAccessibilityService.ready()}
            shell("settings put secure enabled_accessibility_services $component");shell("settings put secure accessibility_enabled 1")
            waitFor("Form accessibility service never connected"){FormAccessibilityService.ready()}
            ActivityScenario.launch(PhraseEditorActivity::class.java).use {block(it,prefs)}
        }finally {
            main {prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(key,value)->when(value){is String->putString(key,value);is Boolean->putBoolean(key,value);is Int->putInt(key,value)}}}.commit()}
            if(originalAccess.isBlank()||originalAccess=="null")shell("settings delete secure enabled_accessibility_services")
            else shell("settings put secure enabled_accessibility_services $originalAccess")
            shell("settings put secure accessibility_enabled ${if(originalEnabled=="1")1 else 0}")
            if(originalIme!=method&&originalIme.contains('/'))shell("ime set $originalIme")
        }
    }
    private fun native(scenario:ActivityScenario<PhraseEditorActivity>):Map<String,OwnEditorEditText> {
        val result=linkedMapOf<String,OwnEditorEditText>()
        scenario.onActivity {activity->
            val root=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL;setPadding(24,20,24,20)}
            root.setOnApplyWindowInsetsListener {view,insets->val bars=insets.getInsets(WindowInsets.Type.systemBars());view.setPadding(24,bars.top+20,24,bars.bottom+20);insets}
            for((name,type) in listOf("姓名" to 1,"电子邮箱" to 0x21,"收货地址" to 1,"密码" to 0x81,"验证码" to 1,"手机号" to 3)){
                val row=LinearLayout(activity);val edit=OwnEditorEditText(activity).apply {id=View.generateViewId();inputType=type;setSingleLine();hint=name;privateImeOptions="lanxin.form.synthetic";isFocusable=true;isFocusableInTouchMode=true}
                val label=TextView(activity).apply {text=name;labelFor=edit.id;gravity=Gravity.CENTER_VERTICAL}
                row.addView(label,LinearLayout.LayoutParams(180,70));row.addView(edit,LinearLayout.LayoutParams(0,70,1f));root.addView(row);result[name]=edit
            }
            root.addView(Button(activity).apply {text="提交（测试不得触发）";tag="submit";setOnClickListener {error("Form tool clicked submit")}})
            activity.setContentView(root);activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            result.getValue("姓名").post {val first=result.getValue("姓名");first.requestFocus();activity.getSystemService(InputMethodManager::class.java).showSoftInput(first,InputMethodManager.SHOW_IMPLICIT)}
        }
        waitFor("Native form has no focused window"){main {result.getValue("姓名").let {it.hasWindowFocus()&&it.isShown}}}
        main {result.getValue("姓名").let {it.requestFocus();it.context.getSystemService(InputMethodManager::class.java).restartInput(it);it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it,InputMethodManager.SHOW_FORCED)}}
        waitFor("Native form was not served after focus"){main {result.getValue("姓名").let {it.hasWindowFocus()&&it.hasFocus()&&it.context.getSystemService(InputMethodManager::class.java).isActive(it)}}}
        waitFor("Native form has no input method"){main {service()!=null}}
        return result
    }
    @Test fun nativeFormReadsLabelsSkipsProtectedFieldsAndFillsThreeFieldsThroughTheIme()=exercise {scenario,_->
        val editors=native(scenario);val snapshot=read();val fields=snapshot.getJSONArray("fields")
        assertTrue(snapshot.toString(),snapshot.getBoolean("ok"));assertEquals(snapshot.toString(),3,fields.length())
        val values=mapOf("姓名" to "林小舟","电子邮箱" to "xiaozhou@example.invalid","收货地址" to "测试路二号")
        for(i in 0 until fields.length()){val field=fields.getJSONObject(i);assertFalse(field.has("text"));val value=values.getValue(field.getString("label"));val result=fill(main {service()!!},snapshot,field.getString("id"),value);assertTrue(result.toString(),result.getBoolean("ok"))}
        main {for((name,value) in values)assertEquals(value,editors.getValue(name).text.toString());for(name in listOf("密码","验证码","手机号"))assertTrue(editors.getValue(name).text.isNullOrEmpty())}
    }
    @Test fun staleSnapshotForeignChangesExistingTextAndRevocationNeverOverwrite()=exercise {scenario,_->
        val editors=native(scenario);val old=read();val current=read();val owner=main {service()!!}
        val stale=fill(owner,old,"f1","不得写入");assertFalse(stale.toString(),stale.getBoolean("ok"))
        main {editors.getValue("姓名").setText("用户的新内容")}
        val changed=fill(owner,current,"f1","不得覆盖");assertFalse(changed.toString(),changed.getBoolean("ok"));assertEquals("用户的新内容",main {editors.getValue("姓名").text.toString()})
        val snapshot=read();val existing=fill(owner,snapshot,"f1","不得覆盖");assertFalse(existing.toString(),existing.getBoolean("ok"))
        val replaced=fill(owner,snapshot,"f1","林小舟",true);assertTrue(replaced.toString(),replaced.getBoolean("ok"))
        val denied=await<Result<JSONObject>> {done->FormAccessibilityService.connected!!.read(inst.targetContext.packageName,{false},done)};assertTrue(denied.isFailure)
    }
    @Test fun keyboardAgentKeepsDraftsAcrossReadingModesAndWritesThenStrictlyUndoes()=exercise {scenario,prefs->
        val editors=native(scenario);val service=main {service()!!};val secrets=SecretStore(inst.targetContext)
        val oldKey=secrets.get("apiKey");val keys=setOf("apiBase","model");val saved=main {prefs.raw.all.filterKeys {it in keys}}
        val release=CountDownLatch(1);val responseText="固定验收答复：保持当前光标。".repeat(12)+"\n"+"这里验证长回答的阅读、写入和撤销。".repeat(8)
        val http=OkHttpClient.Builder().addInterceptor {chain->
            check(release.await(30,TimeUnit.SECONDS))
            val chunk=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject().put("content",responseText))))
            val end=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject()).put("finish_reason","stop")))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(("data: $chunk\n\ndata: $end\n\ndata: [DONE]\n\n").toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val session=main {AgentSessions.keyboard};val clientField=AgentSession::class.java.getDeclaredField("client").apply {isAccessible=true}
        val oldClient=main {session.newConversation();clientField.get(session).also {clientField.set(session,AgentClient(http,false))}}
        fun act(id:String)=main {ModularImeService::class.java.getDeclaredMethod("act",String::class.java).apply {isAccessible=true}.invoke(service,id)}
        fun editor()=main {WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<android.widget.EditText>().single {it.tag=="assistant_prompt_input"&&it.isShown}}
        fun panel()=main {WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).single {it.tag=="agent_transcript"&&it.isShown}}
        fun rootPanel()=main {ModularImeService::class.java.getDeclaredField("root").apply {isAccessible=true}.get(service) as KeyboardRoot}
        debug={main {"synthetic-session="+session.snapshot()+" panel="+rootPanel().panel+" hardware="+rootPanel().hardwareMode+" rows="+views(rootPanel()).filter {it.tag in setOf("agent_transcript","agent_stop","assistant_prompt_bar")}.joinToString {"${it.tag}:visible=${it.visibility},shown=${it.isShown},height=${it.height}"}}}
        try {
            main {prefs.put("apiBase","https://fixture.invalid/v1");prefs.put("model","fixture-model");secrets.put("apiKey","synthetic-form-fixture")}
            act("agent");waitFor("Agent prompt did not open"){main {WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).any {it.tag=="assistant_prompt_input"&&it.isShown}}}
            capture("agent-live-empty.png")
            main {editor().setText("解释一下这个测试问题")};act("ai_prompt_send")
            waitFor("Agent preview was not shown during generation"){main {session.busy&&WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).any {it.tag=="agent_stop"&&it.isShown}}}
            val before=main {panel().height}
            capture("agent-live-running.png")
            act("agent_history");waitFor("Full reading mode did not replace the key area"){main {rootPanel().panel=="agent"}}
            main {editor().performClick()};waitFor("Touching the composer did not restore the keyboard"){main {rootPanel().panel==""}}
            assertTrue(main {session.busy});release.countDown();waitFor("Mock request did not finish"){main {!session.busy}}
            waitFor("Current answer was not rendered"){main {views(panel()).filterIsInstance<TextView>().any {it.text.toString().contains(responseText)}}}
            assertEquals(before,main {panel().height})
            capture("agent-live-preview.png")
            act("agent_collapse");assertEquals(main {rootPanel().dp(28)},main {panel().height})
            capture("agent-live-collapsed.png")
            act("agent_expand");assertEquals(1,main {session.snapshot().getJSONArray("turns").length()})
            act("agent_prompt");main {editor().setText("尚未发送的草稿");editor().setSelection(3)}
            act("agent_history");waitFor("History mode did not open"){main {rootPanel().panel=="agent"}}
            capture("agent-live-focus.png")
            act("agent_prompt");assertEquals("尚未发送的草稿",main {editor().text.toString()});assertEquals(3,main {editor().selectionStart})
            act("agent_apply");waitFor("Explicit adoption did not reach the host"){main {editors.getValue("姓名").text.toString()==responseText}}
            act("agent_undo");waitFor("Strict undo did not restore the original host"){main {editors.getValue("姓名").text.isNullOrEmpty()}}
            assertEquals("尚未发送的草稿",main {editor().text.toString()})
            act("ai_prompt_cancel");assertEquals(1,main {session.snapshot().getJSONArray("turns").length()})
            act("agent");waitFor("Reopen did not restore the unsent draft"){main {WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<android.widget.EditText>().any {it.tag=="assistant_prompt_input"&&it.isShown&&it.text.toString()=="尚未发送的草稿"}}}
            act("agent_more");waitFor("More menu did not open"){main {rootPanel().panel=="agent_menu"}}
            capture("agent-live-menu.png")
            act("agent_new");assertEquals(0,main {session.snapshot().getJSONArray("turns").length()});assertEquals("",main {editor().text.toString()})
        }finally {
            release.countDown();main {session.newConversation();(clientField.get(session) as AgentClient).close();clientField.set(session,oldClient);secrets.put("apiKey",oldKey);prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->if(v is String)putString(k,v)}}.commit()}
            http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()
        }
    }
    @Test fun realAgentToolLoopReadsTheFormAndAdoptsEachNewFieldWithoutCancellingTheRun()=exercise {scenario,prefs->
        val editors=native(scenario);val service=main {service()!!};val secrets=SecretStore(inst.targetContext)
        val oldKey=secrets.get("apiKey");val keys=setOf("apiBase","model");val saved=main {prefs.raw.all.filterKeys {it in keys}}
        val count=java.util.concurrent.atomic.AtomicInteger()
        fun tool(index:Int,name:String,args:JSONObject)=JSONObject().put("index",index).put("id","form-$index-$name").put("type","function").put("function",JSONObject().put("name",name).put("arguments",args.toString()))
        val http=OkHttpClient.Builder().addInterceptor {chain->
            val body=okio.Buffer().also {chain.request().body!!.writeTo(it)}.readUtf8();val request=JSONObject(body)
            val stage=count.incrementAndGet();val delta=JSONObject();var finish="tool_calls"
            if(stage==1)delta.put("tool_calls",org.json.JSONArray().put(tool(0,"read_form",JSONObject())))
            else if(stage==2){
                val messages=request.getJSONArray("messages");val result=(0 until messages.length()).map {messages.getJSONObject(it)}.last {it.optString("role")=="tool"}.getString("content").let(::JSONObject)
                check(result.getBoolean("ok"));val fields=result.getJSONArray("fields");val calls=org.json.JSONArray()
                for((i,pair) in listOf("姓名" to "林小舟","电子邮箱" to "xiaozhou@example.invalid").withIndex()){
                    val field=(0 until fields.length()).map {fields.getJSONObject(it)}.single {it.getString("label")==pair.first}
                    calls.put(tool(i,"fill_form_field",JSONObject().put("snapshot",result.getString("snapshot")).put("field",field.getString("id")).put("text",pair.second)))
                };delta.put("tool_calls",calls)
            }else {check(stage==3);delta.put("content","已填写两项，请核对后自行提交。");finish="stop"}
            val chunk=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",delta)))
            val end=JSONObject().put("choices",org.json.JSONArray().put(JSONObject().put("delta",JSONObject()).put("finish_reason",finish)))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(("data: $chunk\n\ndata: $end\n\ndata: [DONE]\n\n").toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val session=main {AgentSessions.keyboard};val clientField=AgentSession::class.java.getDeclaredField("client").apply {isAccessible=true};val oldClient=main {session.newConversation();clientField.get(session).also {clientField.set(session,AgentClient(http,false))}}
        fun act(id:String)=main {ModularImeService::class.java.getDeclaredMethod("act",String::class.java).apply {isAccessible=true}.invoke(service,id)}
        fun prompt()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<android.widget.EditText>().firstOrNull {it.tag=="assistant_prompt_input"&&it.isShown}
        try {
            main {prefs.put("apiBase","https://fixture.invalid/v1");prefs.put("model","fixture-model");secrets.put("apiKey","synthetic-form-fixture")}
            act("agent");waitFor("Agent prompt was not ready"){main {prompt()!=null}}
            main {prompt()!!.setText("请填写这个测试表单：姓名林小舟，电子邮箱xiaozhou@example.invalid。不要提交。")};act("ai_prompt_send")
            waitFor("Mock form agent never started"){count.get()>0}
            waitFor("Agent form handoff did not finish"){main {!session.busy}}
            main {
                assertEquals(session.snapshot().toString(),"",session.error);assertEquals(3,count.get())
                assertEquals("林小舟",editors.getValue("姓名").text.toString());assertEquals("xiaozhou@example.invalid",editors.getValue("电子邮箱").text.toString())
                for(name in listOf("收货地址","密码","验证码","手机号"))assertTrue(editors.getValue(name).text.isNullOrEmpty())
                val turn=session.snapshot().getJSONArray("turns").getJSONObject(0);val traces=turn.getJSONArray("traces");assertEquals(3,traces.length())
                for(i in 0 until traces.length())assertEquals(traces.toString(),"done",traces.getJSONObject(i).getString("status"))
                assertEquals("已填写两项，请核对后自行提交。",turn.getString("text"))
                assertTrue(WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<TextView>().any {it.tag=="agent_apply"&&it.text.toString()=="已写入 · 撤销"&&it.isShown})
            }
            capture("agent-live-form-filled.png")
        }finally {
            main {session.newConversation();(clientField.get(session) as AgentClient).close();clientField.set(session,oldClient);secrets.put("apiKey",oldKey);prefs.raw.edit().apply {keys.forEach(::remove);saved.forEach {(k,v)->if(v is String)putString(k,v)}}.commit()}
            http.dispatcher.executorService.shutdown();http.connectionPool.evictAll()
        }
    }
    @Test fun realChromiumFormExposesVirtualFieldsAndReceivesVerifiedTextWithoutSubmission()=exercise {scenario,_->
        lateinit var web:WebView;var loaded=false
        scenario.onActivity {activity->
            web=object:WebView(activity){override fun onCreateInputConnection(info:android.view.inputmethod.EditorInfo)=me.djyx.modularime.ime.OwnEditorReadbacks.capture(this,info,super.onCreateInputConnection(info))}.apply {id=View.generateViewId();importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES;settings.javaScriptEnabled=true;settings.blockNetworkLoads=true;settings.allowFileAccess=false;settings.allowContentAccess=false}
            web.webViewClient=object:WebViewClient(){override fun onPageFinished(view:WebView,url:String){loaded=true;view.requestFocus();view.evaluateJavascript("document.querySelector('#name').focus()",null);view.post {activity.getSystemService(InputMethodManager::class.java).showSoftInput(view,InputMethodManager.SHOW_IMPLICIT)}}}
            val frame=FrameLayout(activity).apply {addView(web,FrameLayout.LayoutParams(-1,-1));setOnApplyWindowInsetsListener {view,insets->val bars=insets.getInsets(WindowInsets.Type.systemBars());view.setPadding(0,bars.top,0,bars.bottom);insets}}
            activity.setContentView(frame);activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            web.loadDataWithBaseURL("https://form.invalid/","""<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{font:16px sans-serif;margin:20px}label{display:block;margin:8px}input{font-size:18px;padding:5px}</style><form onsubmit="window.submits++;return false"><label>姓名<input id="name" aria-label="姓名"></label><label>电子邮箱<input id="email" type="email" aria-label="电子邮箱"></label><label>密码<input id="secret" type="password" aria-label="密码"></label><label>编号<input id="number" type="number" aria-label="编号"></label><button>提交</button></form><script>window.submits=0</script>""","text/html","UTF-8",null)
        }
        try {
            waitFor("Chromium form not focused"){main {loaded&&service()!=null&&web.hasFocus()}}
            SystemClock.sleep(500)
            val snapshot=read();val fields=snapshot.getJSONArray("fields")
            if(fields.length()!=3){
                val tree=StringBuilder()
                @Suppress("DEPRECATION") fun dump(n:android.view.accessibility.AccessibilityNodeInfo,depth:Int){try{tree.append(" ".repeat(depth)).append(n.className).append(" visible=").append(n.isVisibleToUser).append(" editable=").append(n.isEditable).append(" enabled=").append(n.isEnabled).append(" type=").append(n.inputType).append(" children=").append(n.childCount).append('\n');if(depth<12)for(i in 0 until n.childCount)n.getChild(i)?.let {dump(it,depth+1)}}finally{n.recycle()}}
                FormAccessibilityService.connected!!.windows.forEach {w->tree.append("SERVICE WINDOW ").append(w.id).append('\n');w.root?.let {dump(it,0)}}
                automation.rootInActiveWindow?.let {tree.append("AUTOMATION\n");dump(it,0)}
                SystemClock.sleep(300)
                tree.append("RETRY ").append(read()).append('\n')
                java.io.File(inst.targetContext.cacheDir,"form-browser-tree.txt").writeText(tree.toString())
            }
            assertEquals(snapshot.toString(),3,fields.length())
            for(i in 0 until fields.length()){val field=fields.getJSONObject(i);assertTrue(field.getBoolean("requiresEditorCheck"));assertTrue(field.isNull("hasValue"));if(field.getString("label")=="编号")continue;val text=if(field.getString("label").contains("姓名"))"林小舟"else"xiaozhou@example.invalid";val result=fill(main {service()!!},snapshot,field.getString("id"),text);assertTrue(result.toString(),result.getBoolean("ok"))}
            val numeric=(0 until fields.length()).map {fields.getJSONObject(it)}.single {it.getString("label")=="编号"}
            val blocked=fill(main {service()!!},snapshot,numeric.getString("id"),"12");assertFalse(blocked.toString(),blocked.getBoolean("ok"))
            val json=await<String> {done->web.evaluateJavascript("JSON.stringify({name:document.querySelector('#name').value,email:document.querySelector('#email').value,password:document.querySelector('#secret').value,number:document.querySelector('#number').value,submits:window.submits})",done)}
            val result=JSONObject(org.json.JSONTokener(json).nextValue() as String)
            assertEquals("林小舟",result.getString("name"));assertEquals("xiaozhou@example.invalid",result.getString("email"));assertEquals("",result.getString("password"));assertEquals("",result.getString("number"));assertEquals(0,result.getInt("submits"))
        }finally {main {web.destroy()}}
    }
}
