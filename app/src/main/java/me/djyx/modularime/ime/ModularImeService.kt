package me.djyx.modularime.ime

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import me.djyx.modularime.R
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.speech.*
import me.djyx.modularime.ui.*

class ModularImeService:InputMethodService() {
    private lateinit var prefs:AppPrefs
    private lateinit var feedback:Feedback
    private lateinit var engine:RimeEngine
    private lateinit var local:LocalStore
    private lateinit var secrets:SecretStore
    private lateinit var english:EnglishEngine
    private var root:KeyboardRoot?=null
    private val main=Handler(Looper.getMainLooper())
    private val gate=SessionGate()
    private val writer=CommitController {currentInputConnection}
    private val completion=CompletionClient()
    private lateinit var speech:SystemSpeech
    private val ink=InkProvider()
    private var active=false
    private var viewVisible=false
    private var mode=InputMode.ZH26
    private var previous=InputMode.ZH26
    private var shift=false
    private var frame=EngineFrame()
    private var en=""
    private var engineAvailable=false
    private var nativePending=0
    private var selecting=false
    private var inkCanvas:InkCanvas?=null
    private var inkExpanded=false
    private var inkRevision=0L
    private var speechRevision=0L
    private var aiText=""
    private var aiQuery:CompletionClient.Query?=null
    private var aiReady=false
    private var aiTask:Runnable?=null
    private var lastEngineError=""
    private var prefSnapshot=""

    override fun onCreate(){setTheme(R.style.ImeTheme);super.onCreate()
        prefs=AppPrefs(this);feedback=Feedback(this,prefs);engine=RimeEngine(this);local=LocalStore(this);secrets=SecretStore(this);speech=SystemSpeech(this)
        english=EnglishEngine(assets.open("english.txt").bufferedReader().use {it.readLines()})
    }
    override fun onEvaluateFullscreenMode()=false
    override fun onCreateInputView():View {
        root?.dispose()
        val view=KeyboardRoot(this,prefs,feedback,::act);root=view;view.keyboard(mode,shift,enterLabel());view.frame(frame);return view
    }
    override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){super.onStartInput(attribute,restarting)
        active=true;cancelAsync();gate.newSession();writer.forget();frame=EngineFrame();en="";selecting=false;shift=false;lastEngineError=""
        val cls=(attribute?.inputType?:0) and InputType.TYPE_MASK_CLASS
        mode=when {
            cls==InputType.TYPE_CLASS_NUMBER || cls==InputType.TYPE_CLASS_PHONE || cls==InputType.TYPE_CLASS_DATETIME->InputMode.NUMBERS
            privacy().sensitive->InputMode.EN26
            else->prefs.mode
        }
        if(mode in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26))previous=mode
        beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)
    }
    override fun onStartInputView(info:EditorInfo?,restarting:Boolean){super.onStartInputView(info,restarting)
        active=true;viewVisible=true;feedback.reload();root?.refreshTheme();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)
        val snapshot=prefs.text("excludedApps")+prefs.flag("private").toString()+prefs.flag("learning",true)+prefs.number("resetLearning",0)
        if(prefSnapshot.isNotEmpty() && prefSnapshot!=snapshot)restartInputState()
        prefSnapshot=snapshot
        if(lastEngineError.isNotEmpty())root?.notice(lastEngineError)
    }
    override fun onFinishInputView(finishingInput:Boolean){viewVisible=false;cancelAsync();super.onFinishInputView(finishingInput)}
    override fun onFinishInput(){active=false;viewVisible=false;cancelAsync();gate.newSession();engine.finish();writer.forget();en="";frame=EngineFrame();super.onFinishInput()}
    override fun onDestroy(){cancelAsync();completion.close();engine.close();ink.close();feedback.close();root?.dispose();super.onDestroy()}
    override fun onUpdateSelection(oldStart:Int,oldEnd:Int,newStart:Int,newEnd:Int,candidatesStart:Int,candidatesEnd:Int){
        super.onUpdateSelection(oldStart,oldEnd,newStart,newEnd,candidatesStart,candidatesEnd)
        if(!active || (oldStart==newStart && oldEnd==newEnd))return
        cancelAi();gate.edit()
        if(writer.composing.isNotEmpty() && candidatesEnd>=0 && (newStart!=candidatesEnd || newEnd!=candidatesEnd)) {
            // A real cursor relocation ends the previous composition, invalidating queued host writes.
            restartInputState()
        }else scheduleAi()
    }
    override fun onKeyDown(keyCode:Int,event:KeyEvent?):Boolean {
        if(keyCode==KeyEvent.KEYCODE_BACK && root?.panel?.isNotEmpty()==true){backPanel();return true}
        return super.onKeyDown(keyCode,event)
    }
    private fun pkg()=currentInputEditorInfo?.packageName.orEmpty()
    private fun privacy()=PrivacyPolicy.evaluate(currentInputEditorInfo?.inputType?:0,currentInputEditorInfo?.imeOptions?:0,
        prefs.flag("private") || prefs.excluded(pkg()),prefs.flag("aiConsent"),prefs.allowed(pkg()))
    private fun chinese()=mode==InputMode.ZH26 || mode==InputMode.ZH9
    private fun beginEngine() {
        engineAvailable=false;nativePending=0
        if(!chinese()){engine.finish();return}
        val s=gate.stamp();val reset=prefs.number("resetLearning",0)!=prefs.number("appliedLearningReset",0)
        nativePending++
        engine.start(s,mode,privacy().learn && prefs.flag("learning",true),reset){result ->
            if(!gate.sameEditor(s)||!active)return@start
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {engineAvailable=true;lastEngineError="";if(reset)prefs.put("appliedLearningReset",prefs.number("resetLearning",0));applyFrame(it,s)}
                .onFailure {engineAvailable=false;nativePending=0;lastEngineError="中文引擎未就绪；请检查安装包词库与原生构建。可先切换英文。";root?.notice(lastEngineError)}
        }
    }
    private fun restartInputState(){cancelAsync();writer.finish();en="";frame=EngineFrame();gate.newSession();beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
    private fun changed():SessionStamp {cancelAi();return gate.edit()}
    private fun command(op:Int,value:Int=0,after:((EngineFrame)->Unit)?=null) {
        if(!engineAvailable && !engine.busy){root?.notice(lastEngineError.ifEmpty {"中文引擎未就绪"});return}
        val s=changed();nativePending++
        engine.command(s,op,value){result ->
            if(!active || !gate.sameEditor(s))return@command
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {f -> applyFrame(f,s);after?.invoke(f)}.onFailure {root?.notice("本地引擎错误，请切换布局重新载入")}
        }
    }
    private fun applyFrame(value:EngineFrame,stamp:SessionStamp) {
        // Commits from older revisions in the SAME ordered native session must not be discarded.
        if(value.commit.isNotEmpty())writer.commit(value.commit)
        writer.compose(value.preedit)
        frame=value.copy(commit="");root?.frame(frame)
        if(gate.accepts(stamp))scheduleAi()
    }
    private fun updateEnglish(){
        writer.compose(en)
        frame=EngineFrame(raw=en,preedit=en,preview=en,candidates=if(en.isBlank()||privacy().sensitive)emptyList()else english.suggest(en,if(privacy().learn && prefs.flag("learning",true))local.englishCounts()else emptyMap()).mapIndexed {i,s->Candidate(s,index=i)})
        root?.frame(frame);scheduleAi()
    }
    private fun commitEnglish(text:String=en){if(text.isNotEmpty()){writer.commit(text);if(privacy().learn && prefs.flag("learning",true))local.learnEnglish(text)};en="";frame=EngineFrame();root?.frame(frame)}
    private fun flushThen(callback:(String)->Unit) {
        if(chinese()) {
            if(!engineAvailable && !engine.busy){root?.notice(lastEngineError.ifEmpty {"中文引擎尚未就绪"});return}
            command(3){callback(it.commit)}
        }else {changed();val text=en;commitEnglish();callback(text)}
    }
    private fun insert(text:String){if(text.isEmpty())return;flushThen {writer.commit(text);scheduleAi()}}
    private fun setMode(new:InputMode){
        if(chinese() && !engineAvailable && !engine.busy){setModeWithoutEngine(new);return}
        flushThen {
        cancelAsync();gate.newSession();mode=new;en="";frame=EngineFrame()
        if(new in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26)){previous=new;prefs.mode=new}
        beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)
    }}
    private fun setModeWithoutEngine(new:InputMode){ // Recovery path when native initialization failed.
        writer.finish();gate.newSession();mode=new;frame=EngineFrame();en="";previous=new;prefs.mode=new;beginEngine();root?.keyboard(mode,shift,enterLabel())
    }
    private fun enterLabel():String=when((currentInputEditorInfo?.imeOptions?:0) and EditorInfo.IME_MASK_ACTION){
        EditorInfo.IME_ACTION_SEARCH->"搜索";EditorInfo.IME_ACTION_SEND->"发送";EditorInfo.IME_ACTION_GO->"前往";EditorInfo.IME_ACTION_NEXT->"下一项";EditorInfo.IME_ACTION_DONE->"完成";else->"↵"
    }
    private fun cancelAi(){aiTask?.let {main.removeCallbacks(it)};aiTask=null;completion.cancel();aiText="";aiReady=false;aiQuery=null;root?.clearAi()}
    private fun cancelAsync(){cancelAi();speechRevision++;speech.close();ink.cancel();inkRevision++;main.removeCallbacksAndMessages("ink")}
    private fun scheduleAi(force:Boolean=false) {
        aiTask?.let {main.removeCallbacks(it)}
        if(!active || !viewVisible || !privacy().network || root?.panel?.isNotEmpty()==true)return
        val s=gate.stamp()
        val task=Runnable {
            if(!gate.accepts(s)||!active||!viewVisible||!privacy().network)return@Runnable
            val base=if(chinese())frame.preview else en
            if(chinese() && frame.raw.isNotEmpty() && base.isBlank())return@Runnable
            val context=TextSafety.tailCodePoints(writer.context(160),80)
            if(context.isBlank() && base.isBlank())return@Runnable
            if(TextSafety.looksSecret(context+base))return@Runnable
            val key=runCatching {secrets.get("apiKey")}.getOrDefault("")
            if(key.isBlank() && !force)return@Runnable
            val query=CompletionClient.Query(s,context,base,if(mode==InputMode.EN26)"en"else"zh");aiQuery=query
            completion.request(CompletionClient.Config(prefs.text("apiBase"),key,prefs.text("model")),query){event ->
                if(!gate.accepts(s)||!active||!viewVisible||!privacy().network)return@request
                when(event){
                    is CompletionClient.Event.Text->{aiText=event.text;aiReady=event.done;root?.aiText(aiText,aiReady)}
                    is CompletionClient.Event.Error->{root?.clearAi();aiReady=false;if(force)root?.notice(event.message)}
                }
            }
        };aiTask=task;main.postDelayed(task,if(force)0 else prefs.number("aiDelay",350).coerceIn(200,1500).toLong())
    }
    private fun acceptAi(){
        val q=aiQuery?:return
        if(!aiReady||!gate.accepts(q.stamp)||!privacy().network||nativePending>0)return
        val currentContext=TextSafety.tailCodePoints(writer.context(160),80)
        val currentBase=if(chinese())frame.preview else en
        if(currentContext!=q.context || currentBase!=q.base){cancelAi();root?.notice("输入内容已变化，补全已丢弃");return}
        val suffix=aiText;cancelAi();val s=gate.edit()
        if(chinese() && frame.raw.isNotEmpty()) {
            engine.command(s,3){result -> if(active&&gate.sameEditor(s))result.onSuccess {value ->
                val unchanged=gate.accepts(s) && viewVisible && privacy().network && TextSafety.tailCodePoints(writer.context(160),80)==q.context
                applyFrame(value,s)
                if(unchanged && value.commit==q.base){writer.commit(suffix);scheduleAi()}else root?.notice("输入已变化，补全未插入")
            }}
        }else {if(en.isNotEmpty())commitEnglish();writer.commit(suffix);scheduleAi()}
    }
    private fun backPanel(){speechRevision++;speech.close();ink.cancel();inkRevision++;inkCanvas=null;root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
    private fun act(id:String) {
        if(!active || !viewVisible)return
        val ui=root?:return
        when {
            id.startsWith("literal:")->{insert(id.removePrefix("literal:"));return}
            id.startsWith("candidate:")->{val i=id.substringAfter(':').toIntOrNull()?:return;if(chinese()){if(nativePending>0 || !engineAvailable){ui.notice("候选更新中，请稍后选择");return};command(2,i)}else {changed();frame.candidates.getOrNull(i)?.let {commitEnglish(it.text)};scheduleAi()};return}
            id.startsWith("mode:")->{val new=runCatching {InputMode.valueOf(id.substringAfter(':'))}.getOrNull()?:return;if(chinese()&&!engineAvailable&&!engine.busy)setModeWithoutEngine(new)else setMode(new);return}
        }
        when(id) {
            "backspace"->{if(chinese())command(1,0xff08) {if(!it.handled)writer.delete()}else {changed();if(en.isNotEmpty()){en=en.dropLast(1);updateEnglish()}else writer.delete()}}
            "clear"->{if(chinese())command(4)else {changed();en="";writer.compose("");updateEnglish()}}
            "space"->{if(chinese())command(1,0x20){if(!it.handled)writer.commit(" ")}else {changed();commitEnglish();writer.commit(" ");scheduleAi()}}
            "enter"->{
                val composing=frame.raw.isNotEmpty() || en.isNotEmpty() || (chinese() && nativePending>0)
                flushThen {if(!composing)writer.enter(currentInputEditorInfo)}
            }
            "comma"->insert(if(mode==InputMode.EN26)","else"，")
            "period"->insert(if(mode==InputMode.EN26)"."else"。")
            "apostrophe"->{if(chinese())command(1,39)else insert("'")}
            "shift"->{shift=!shift;ui.keyboard(mode,shift,enterLabel())}
            "symbols"->setMode(InputMode.SYMBOLS)
            "numbers"->setMode(InputMode.NUMBERS)
            "return"->setMode(previous)
            "zh26"->setMode(InputMode.ZH26)
            "language"->{val new=if(mode==InputMode.EN26)InputMode.ZH26 else InputMode.EN26;if(chinese()&&!engineAvailable&&!engine.busy)setModeWithoutEngine(new)else setMode(new)}
            "layout"->ui.grid("输入方式","layout",InputMode.values().map {it.label to "mode:${it.name}"},2)
            "hide"->{cancelAsync();requestHideSelf(0)}
            "ime"->getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            "back_panel"->backPanel()
            "menu"->{cancelAi();ui.grid("工具","menu",Layouts.actions.filterKeys {it!="menu"}.map {it.value to it.key},4,true)}
            "candidates"->{cancelAi();val choices=frame.candidates.map {it.text to "candidate:${it.index}"}.toMutableList();if(frame.page>0)choices.add("上一页" to "page_previous");if(frame.hasNext)choices.add("下一页" to "page_next");choices.add("返回" to "back_panel");ui.grid("候选词 · 第 ${frame.page+1} 页","candidates",choices,3)}
            "page_next"->{command(5){act("candidates")}}
            "page_previous"->{command(6){act("candidates")}}
            "emoji"->{cancelAi();ui.grid("Emoji","emoji",listOf("😀","😄","😂","🥹","😊","😍","🥰","😘","🤔","😎","😴","😭","😡","🥳","👍","👎","👏","🙏","❤️","💔","🔥","✨","🎉","💯","🐱","🐶","🐼","🦊","🌸","🌈","☀️","🌙","🍎","🍉","☕","🍰","⚽","🎮","📷","💻","🚀","🎵","✅","❌","💡","📌","🙂‍↔️","👨‍💻").map {it to "literal:$it"},8)}
            "clipboard"->showClipboard()
            "phrases"->{cancelAi();ui.grid("常用语 · 在设置中编辑","phrases",prefs.text("phrases","你好\n谢谢\n稍后回复你").lineSequence().filter {it.isNotBlank()}.take(100).map {it to "literal:$it"}.toList(),2)}
            "edit"->{cancelAi();ui.grid("文字编辑 · 选取${if(selecting)"开"else"关"}","edit",listOf("全选" to "select_all","↑" to "up","复制" to "copy","删除" to "backspace","←" to "left","选取" to "select","→" to "right","粘贴" to "paste","剪切" to "cut","↓" to "down","回车" to "enter","返回" to "back_panel"),4)}
            "select"->{selecting=!selecting;act("edit")}
            "left","right","up","down"->flushThen {writer.key(when(id){"left"->KeyEvent.KEYCODE_DPAD_LEFT;"right"->KeyEvent.KEYCODE_DPAD_RIGHT;"up"->KeyEvent.KEYCODE_DPAD_UP;else->KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            "select_all","copy","cut","paste"->flushThen {
                if(privacy().sensitive && id in listOf("copy","cut","paste")){ui.notice("私密输入中禁用剪贴板操作");return@flushThen}
                if(!writer.menu(when(id){"select_all"->android.R.id.selectAll;"copy"->android.R.id.copy;"cut"->android.R.id.cut;else->android.R.id.paste}))ui.notice("当前编辑器不支持此操作")
            }
            "settings"->{cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            "theme"->{val list=ThemeTokens.presets;val i=list.indexOfFirst {it.id==prefs.text("theme","blue")};prefs.put("theme",list[(i+1)%list.size].id);ui.refreshTheme();ui.keyboard(mode,shift,enterLabel())}
            "private"->{prefs.put("private",!prefs.flag("private"));restartInputState();ui.notice(if(prefs.flag("private"))"已开启私密输入"else"已关闭私密输入")}
            "ai"->{backPanel();if(!privacy().network)ui.notice("先在设置中开启云端授权，并添加当前应用包名：${pkg()}")else scheduleAi(true)}
            "accept_ai"->acceptAi()
            "dismiss_ai"->cancelAi()
            "voice"->flushThen {showVoice()}
            "ink"->flushThen {showInk()}
            else -> if(id.length==1) {
                if(chinese()) {
                    if(!engineAvailable&&!engine.busy)ui.notice(lastEngineError.ifEmpty {"引擎初始化中"})else command(1,id[0].code)
                }else if(mode==InputMode.EN26 && id[0].isLetter()) {
                    changed();val letter=if(shift)id.uppercase()else id
                    if(privacy().sensitive)writer.commit(letter)else {en+=letter;updateEnglish()}
                }else insert(id)
            }
        }
    }
    private fun showClipboard(){val ui=root?:return;cancelAi()
        if(privacy().sensitive){ui.notice("私密或敏感输入框禁用剪贴板面板");return}
        val box=ui.panel("剪贴板 · 主动读取","clipboard")
        val manager=getSystemService(ClipboardManager::class.java)
        val clip=manager.primaryClip
        val sensitive=clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)?:false
        val current=if(!sensitive && clip!=null && clip.itemCount>0)clip.getItemAt(0).text?.toString().orEmpty()else ""
        if(prefs.flag("clipboardHistory") && current.isNotBlank())runCatching {local.capture(current)}.onFailure {ui.notice("剪贴板历史加密存储不可用")}
        val scroll=ScrollView(this);val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL};scroll.addView(list);box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val items=if(prefs.flag("clipboardHistory"))local.clips()else if(current.isNotBlank())listOf(LocalStore.Clip(current))else emptyList()
        if(items.isEmpty())list.addView(ui.label(if(sensitive)"系统将该剪贴板标记为敏感内容"else"没有可用文本；历史默认关闭"))
        items.forEach {entry->val row=LinearLayout(this);row.addView(ui.button((if(entry.pinned)"📌 "else"")+TextSafety.headCodePoints(entry.text,90)){insert(entry.text)},LinearLayout.LayoutParams(0,ui.dp(70),1f));if(prefs.flag("clipboardHistory")) {
            row.addView(ui.button("置顶"){runCatching {local.pin(entry.text)};showClipboard()},LinearLayout.LayoutParams(ui.dp(48),-1));row.addView(ui.button("删除"){runCatching {local.delete(entry.text)};showClipboard()},LinearLayout.LayoutParams(ui.dp(48),-1))
        };list.addView(row)}
        box.addView(ui.button("清空历史"){local.clearClips();showClipboard()})
    }
    private fun showVoice(){val ui=root?:return;cancelAi()
        if(privacy().sensitive){ui.notice("私密输入中禁用语音服务");return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){startActivity(Intent(this,MicrophonePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
        val offline=prefs.flag("speechOffline",true)
        if(!offline && !prefs.flag("speechNetworkConsent")){ui.notice("请先在设置中允许系统语音服务可能联网");return}
        val ticket=++speechRevision;val session=gate.stamp()
        val box=ui.panel("语音输入","voice")
        val status=ui.label("准备识别");box.addView(status)
        val text=ui.label("",22f);text.gravity=Gravity.CENTER;box.addView(text,LinearLayout.LayoutParams(-1,0,1f));var finalText=""
        val controls=LinearLayout(this);controls.addView(ui.button("停止"){speech.stop()},LinearLayout.LayoutParams(0,ui.dp(48),1f));controls.addView(ui.button("重录"){showVoice()},LinearLayout.LayoutParams(0,ui.dp(48),1f));controls.addView(ui.button("插入"){if(finalText.isNotEmpty()){val value=finalText;backPanel();insert(value)}else ui.notice("等待完整识别结果")},LinearLayout.LayoutParams(0,ui.dp(48),1f));box.addView(controls)
        speech.start(if(mode==InputMode.EN26)"en-US"else"zh-CN",offline,{value,done->if(active&&gate.sameEditor(session)&&ticket==speechRevision&&ui.panel=="voice"){text.text=value;if(done)finalText=value}},{msg->if(ticket==speechRevision&&ui.panel=="voice")status.text=msg})
    }
    private fun showInk(){val ui=root?:return;cancelAi();speech.close();ink.cancel();val ticket=++inkRevision
        if(privacy().sensitive){ui.notice("私密输入中暂不启用手写学习以外的识别后端");return}
        val lang=if(mode==InputMode.EN26)"en-US"else"zh-Hans"
        val box=ui.panel("手写 · ${if(lang=="zh-Hans")"中文"else"English"}","ink",if(inkExpanded)420 else 248)
        val status=ui.label("需要在设置中先下载语言模型",13f);box.addView(status,LinearLayout.LayoutParams(-1,ui.dp(30)))
        var delayed:Runnable?=null
        val canvas=InkCanvas(this,ui.theme.label.toInt()){strokes ->
            delayed?.let {main.removeCallbacks(it)};ink.cancel();ui.candidateOnly(emptyList()){}
            if(strokes.isNotEmpty()){
                val s=gate.stamp();val work=Runnable {
                    if(ticket!=inkRevision || ui.panel!="ink")return@Runnable
                    ink.recognize(strokes,lang){words,error->
                        if(active&&gate.accepts(s)&&ticket==inkRevision&&ui.panel=="ink") {
                            status.text=error?:"${words.size} 个候选 · 点击上屏"
                            ui.candidateOnly(words){word->insert(word);inkCanvas?.clear()}
                        }
                    }
                };delayed=work;main.postDelayed(work,450)
            }
        };inkCanvas=canvas;box.addView(canvas,LinearLayout.LayoutParams(-1,0,1f))
        val row=LinearLayout(this);listOf("撤销" to {canvas.undo()},"清空" to {canvas.clear()},(if(inkExpanded)"键盘高度"else"半屏") to {inkExpanded=!inkExpanded;showInk()},"返回" to {backPanel()}).forEach {(label,fn)->row.addView(ui.button(label,fn),LinearLayout.LayoutParams(0,ui.dp(44),1f))};box.addView(row)
        ink.ready(lang){ready->if(ticket==inkRevision)status.text=if(ready)"语言模型已就绪 · 停笔识别"else"请在设置 → 手写下载语言模型"}
    }
}
