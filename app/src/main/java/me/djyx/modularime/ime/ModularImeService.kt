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
import me.djyx.modularime.ai.ScreenCaptureBroker
import me.djyx.modularime.ai.AccessibilityCaptureService
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.AssociationEngine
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
    private lateinit var emojis:EmojiLexicon
    private lateinit var associationEngine:AssociationEngine
    private var associationRequest=0L
    private var associationItems=emptyList<String>()
    private var associationAnchor=""
    private fun clearAssociations(){associationRequest++;associationItems=emptyList();associationAnchor=""}
    private fun speechLanguage()=prefs.text("speechLanguage","keyboard").let {if(it in setOf("auto","zh","en"))it else if(mode==InputMode.EN26)"en"else"auto"}
    private fun prewarmModels(){if(!privacy().sensitive){speech.prewarm(speechLanguage());ink.prewarm(if(mode==InputMode.EN26)"en-US"else"zh-Hans")}}
    private fun showAssociations(){
        val ui=root?:return
        if(assistantDraft!=null){renderDraft();return}
        if(privacy().sensitive || frame.raw.isNotEmpty() || en.isNotEmpty() || ui.panel !in listOf("","ink","candidates"))return
        val anchor=writer.context(24);if(anchor.isEmpty() || anchor.last() !in '㐀'..'鿿'){if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame);return}
        val ticket=++associationRequest;val session=gate.stamp()
        associationEngine.suggest(anchor){result->
            if(active&&viewVisible&&gate.sameEditor(session)&&ticket==associationRequest&&!privacy().sensitive&&frame.raw.isEmpty()&&en.isEmpty()&&ui.panel in listOf("","ink")&&writer.context(24)==anchor){
                associationItems=result.getOrDefault(emptyList());associationAnchor=anchor
                if(associationItems.isNotEmpty())ui.candidateOnly(associationItems,true){word->
                    if(word in associationItems && writer.context(24)==associationAnchor){clearAssociations();changed();writer.commit(word);markCommitted();showAssociations()}
                }else if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame)
            }
        }
    }
    private val expandedCandidates=mutableListOf<Candidate>()
    private var candidateLoading=false
    private var candidateRequest=0L
    private fun expandedCandidates(reset:Boolean){
        val ui=root?:return
        if(reset){candidateRequest++;expandedCandidates.clear();candidateLoading=false}
        if(!chinese() || PreeditMapping.hasInvalidUmlautInput(frame.raw)){ui.candidateBoard(frame);return}
        if(candidateLoading)return
        candidateLoading=true;val ticket=candidateRequest;val stamp=gate.stamp()
        if(reset)ui.candidateBoard(frame.copy(candidates=emptyList(),hasNext=true))
        engine.command(stamp,10,expandedCandidates.size){result->
            if(ticket!=candidateRequest||!gate.accepts(stamp)||ui.panel!="candidates")return@command
            candidateLoading=false
            result.onSuccess {batch->expandedCandidates.addAll(batch.candidates);ui.candidateBoard(batch.copy(candidates=expandedCandidates.toList()))}
                .onFailure {ui.notice("候选加载失败，请返回重试")}
        }
    }
    private var root:KeyboardRoot?=null
    private val main=Handler(Looper.getMainLooper())
    private val gate=SessionGate()
    private var assistantDraft:AssistantDraft?=null
    private data class DraftHost(val owner:InputConnection,val before:String,val after:String,val selected:String,val start:Int,val end:Int)
    private var draftHost:DraftHost?=null
    private fun readDraftHost():DraftHost? {
        val c=currentInputConnection?:return null
        val value=c.getExtractedText(ExtractedTextRequest(),0)?:return null
        return DraftHost(c,c.getTextBeforeCursor(1000,0)?.toString().orEmpty(),c.getTextAfterCursor(100,0)?.toString().orEmpty(),c.getSelectedText(0)?.toString().orEmpty(),value.startOffset+value.selectionStart,value.startOffset+value.selectionEnd)
    }
    private val writer=CommitController {assistantDraft?.connection?:currentInputConnection}
    private val completion=CompletionClient()
    private val inlineCompletion=CompletionClient()
    private var inlineTask:Runnable?=null
    private var inlineGeneration=0L
    private var inlineAnchor:String?=null
    private var inlineText=""
    private var inlineQuery:CompletionClient.Query?=null
    private var inkSpelling=emptyList<String>()
    private var lastInputWasInk=false
    private lateinit var speech:OfflineSpeech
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
    private var inkInput:HandwritingSession?=null
    private var inkTask:Runnable?=null
    private var inkRequest=0L
    private fun cancelInkRequest(){inkTask?.let(main::removeCallbacks);inkTask=null;ink.cancel();inkRequest++}
    private var inkExpanded=false
    private var inkRevision=0L
    private var speechRevision=0L
    private var aiText=""
    private var aiQuery:CompletionClient.Query?=null
    private var aiReady=false
    private var aiTask:Runnable?=null
    private var lastEngineError=""
    private var prefSnapshot=""
    private var symbolCategory="中文"
    private var symbolsLocked=false
    private var toolOriginInk=false
    private var emojiCategory="常用"
    private val kaomojiGroups=linkedMapOf(
        "颜·开心" to listOf("(๑•̀ㅂ•́)و✧","(｡･ω･｡)","(•̀ᴗ•́)و","(￣▽￣)ノ","(*^▽^*)","ヽ(✿ﾟ▽ﾟ)ノ"),
        "颜·喜欢" to listOf("(づ｡◕‿‿◕｡)づ","(๑•́ ₃ •̀๑)","(｡♥‿♥｡)","(つ≧▽≦)つ"),
        "颜·难过" to listOf("(ಥ_ಥ)","(╥﹏╥)","(；′⌒`)","(╯°□°）╯︵ ┻━┻"))
    private lateinit var emojiItems:List<String>
    private lateinit var expressionValues:Set<String>

    private var aiScenario="write"
    private var aiPanel:AiPanel?=null
    private val workClients=List(3){CompletionClient()}
    private var workGeneration=0L
    private var workStamp:SessionStamp?=null
    private var workAnchor=""
    private var workSelection=""
    private var workStreaming=false
    private var workResults=mutableListOf<String>()
    private var workReady=mutableListOf<Boolean>()
    private var workReplace=""
    private var workReplaceSelected=false
    private var aiProofreading=false
    private var aiConfirmedPrefix=""
    private var aiGhostShown=false
    private var aiDismissedAnchor:String?=null
    private data class CaptureEditor(val pkg:String,val field:Int,val inputType:Int,val anchor:String,val selected:String)
    private var captureEditor:CaptureEditor?=null
    private var captureToken:Long?=null
    private var captureResumed=false
    private fun aiConfig()=CompletionClient.Config(prefs.text("apiBase","https://nl.easyclin.cn/v1").ifBlank {"https://nl.easyclin.cn/v1"},runCatching {secrets.get("apiKey")}.getOrDefault(""),"deepseek-flash")
    private fun aiSettings(feature:String="panel"){cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("aiFeature",feature).putExtra("page","ai").putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}
    private fun withAiConsent(next:()->Unit){
        val ui=root?:return
        if(privacy().sensitive){ui.notice("当前输入框处于隐私保护，AI 不可用");return}
        if(!privacy().network){
            val stamp=gate.stamp();val app=pkg();val box=ui.panel("AI 授权","ai_consent")
            box.addView(ui.label("仅在你允许的应用使用 AI",20f))
            box.addView(ui.label("当前应用：$app\n输入片段和主动截取的画面会发送到 ${aiConfig().baseUrl}。可随时在设置关闭。",13f).apply {setPadding(ui.dp(12),ui.dp(12),ui.dp(12),ui.dp(12))})
            box.addView(ui.button("允许此应用使用 AI"){
                if(active&&gate.accepts(stamp)&&pkg()==app&&!privacy().sensitive){prefs.put("aiApps",(prefs.text("aiApps").lines()+app).filter {it.isNotBlank()}.distinct().joinToString("\n"));prefs.put("aiConsent",true);withAiConsent(next)}
            });box.addView(ui.button("配置 API 与授权"){aiSettings()});return
        }
        if(aiConfig().key.isBlank()){val box=ui.panel("连接 AI","ai_consent");box.addView(ui.label("请先在设置保存 API Key。密钥仅加密保存在本机。",15f));box.addView(ui.button("打开 AI 设置"){aiSettings()});return}
        next()
    }
    private fun cancelCapture(){ScreenCaptureBroker.cancel();captureEditor=null;captureToken=null;captureResumed=false}
    private fun cancelWork():Boolean {
        workGeneration++;workClients.forEach {it.cancel()};workStamp=null;workStreaming=false;workResults.clear();workReady.clear();workReplace="";workSelection=""
        return if(writer.hasGhost&&!aiGhostShown)writer.discardGhost()else true
    }
    private fun validWork(ticket:Long,stamp:SessionStamp)=active&&viewVisible&&privacy().network&&ticket==workGeneration&&gate.accepts(stamp)&&writer.context(1000)==workAnchor&&writer.selected()==workSelection
    private fun showAi(scenario:String=aiScenario){
        if(root?.panel=="ink"||toolOriginInk)lastInputWasInk=true
        if(assistantDraft!=null)closeDraft()
        cancelAi();cancelWork();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return};speechRevision++;speech.close();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish()
        aiScenario=scenario.takeIf {it in setOf("reply","write","proofread","translate")}?:"write"
        aiPanel=AiPanel(root?:return,aiScenario,{showAi(it)},::act)
    }
    private fun aiKey(){withAiConsent {
        val configured=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}")).optString(pkg())}.getOrDefault("")
        val scenario=configured.takeIf {it in setOf("reply","write","proofread","translate")}?:AiContracts.defaultScenario(pkg()).name.lowercase().also {saveDefaultScenario(it)}
        flushForAi {showAi(scenario);if(scenario=="reply")captureReply()else if(scenario=="write")beginDraft()else processText()}
    }}
    private fun saveDefaultScenario(scenario:String){
        val values=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}"))}.getOrDefault(org.json.JSONObject())
        values.put(pkg(),scenario);prefs.put("aiScenarios",values.toString())
    }
    private fun chooseDefaultScenario(){
        val ui=root?:return;val box=ui.panel("默认动作","ai_default")
        val selected=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}")).optString(pkg())}.getOrDefault("")
        listOf("reply" to "回复","write" to "写作","proofread" to "润色","translate" to "翻译").forEach {(id,label)->
            box.addView(ui.button(label+if(selected==id)" · 当前"else""){saveDefaultScenario(id);showAi(id)})
        }
    }
    private fun captureReply(){withAiConsent {
        if(writer.selected().isNotEmpty()){root?.notice("先取消文本选择再截屏回复");return@withAiConsent}
        showAi("reply");aiPanel?.status(if(AccessibilityCaptureService.ready())"正在截取当前画面，仅本次请求"else"等待系统截图授权；仅本次画面")
        val info=currentInputEditorInfo?:return@withAiConsent
        captureEditor=CaptureEditor(pkg(),info.fieldId,info.inputType,writer.context(1000),writer.selected());captureResumed=false
        val ui=root?:return@withAiConsent
        captureToken=ScreenCaptureBroker.begin(this,ui.height){result->
            val expected=captureEditor;captureToken=null;captureEditor=null;captureResumed=false
            val bytes=result.getOrNull()
            if(expected==null||!captureMatches(expected)){bytes?.fill(0);return@begin}
            result.onSuccess {jpeg->
                showAi("reply")
                try {startWork(CompletionClient.Task.REPLY,"请根据画面中的对话给出一句合适的回复",jpeg)}finally {jpeg.fill(0)}
            }.onFailure {showAi("reply");aiPanel?.status(it.message?:"截图失败，请重试")}
        }
        // Permission can resolve without restarting the IME window on some Android versions.
        main.postDelayed(::resumeCapture,400)
    }}
    private fun captureMatches(value:CaptureEditor):Boolean=active&&viewVisible&&privacy().network&&pkg()==value.pkg&&currentInputEditorInfo?.fieldId==value.field&&currentInputEditorInfo?.inputType==value.inputType&&writer.context(1000)==value.anchor&&writer.selected()==value.selected
    private fun resumeCapture(){
        val token=captureToken?:return;val expected=captureEditor?:return
        if(!ScreenCaptureBroker.isPending(token))return
        if(captureMatches(expected)){if(ScreenCaptureBroker.consumeWhenReady(token))captureResumed=true else main.postDelayed(::resumeCapture,300)}
        else if(viewVisible&&pkg()!=packageName)cancelCapture()
    }
    private fun beginDraft(){withAiConsent {
        cancelAi();cancelWork();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return@withAiConsent};clearAssociations();writer.finish();gate.newSession();engine.finish();frame=EngineFrame();en=""
        draftHost=readDraftHost()
        if(draftHost==null){beginEngine();root?.notice("此编辑器无法安全保存指令位置");return@withAiConsent}
        val restoreInk=lastInputWasInk||root?.panel=="ink"||toolOriginInk
        assistantDraft=AssistantDraft(this);writer.forget();beginEngine()
        if(restoreInk)showInk()else {root?.keyboard(mode,shift,"生成");root?.frame(frame)}
        renderDraft()
    }}
    private fun renderDraft(){assistantDraft?.let {root?.promptControls(TextSafety.tailCodePoints(it.text.toString(),90))}}
    private fun closeDraft(restart:Boolean=true){
        if(assistantDraft==null)return
        gate.newSession();engine.finish();writer.compose("");writer.finish();assistantDraft=null;draftHost=null;writer.forget();frame=EngineFrame();en="";if(restart)beginEngine()
    }
    private fun submitDraft(){
        if(assistantDraft==null)return
        if(readDraftHost()!=draftHost){closeDraft();backPanel();root?.notice("原输入位置已变化，指令已取消");return}
        flushForAi {
            val prompt=assistantDraft?.text?.toString().orEmpty().trim()
            if(prompt.isBlank()){root?.notice("先写下你的要求");return@flushForAi}
            if(prompt.length>4000){root?.notice("指令过长，请缩短后再试");return@flushForAi}
            closeDraft();showAi("write");startWork(CompletionClient.Task.WRITE,prompt,streamHost=prefs.number("aiWriteVariants",1)==1)
        }
    }
    private fun processText(){withAiConsent {
        flushForAi {
            val selected=writer.selected();val source=selected.ifBlank {TextSafety.tailCodePoints(writer.context(1000),500)}
            if(source.isBlank()){aiPanel?.status("先输入或选择需要处理的文字");return@flushForAi}
            startWork(if(aiScenario=="translate")CompletionClient.Task.TRANSLATE else CompletionClient.Task.PROOFREAD,source,replace=source,replaceSelected=selected.isNotEmpty())
        }
    }}
    private fun startWork(task:CompletionClient.Task,input:String,image:ByteArray?=null,streamHost:Boolean=false,replace:String="",replaceSelected:Boolean=false){
        if(!privacy().network||!active||!viewVisible)return
        val ui=root?:return
        cancelAi();cancelWork()
        if(writer.hasGhost){aiPanel?.status("编辑器拒绝撤销，请先处理预览文字");return}
        if(streamHost&&writer.selected().isNotEmpty()){aiPanel?.status("请先取消选区，再生成写作内容");return}
        val anchor=writer.context(1000);val selection=writer.selected()
        if(TextSafety.looksSecret(anchor+input+selection)){aiPanel?.status("内容可能包含敏感凭据，未发送");return}
        val ticket=workGeneration;val stamp=gate.stamp();workStamp=stamp;workAnchor=anchor;workSelection=selection;workStreaming=streamHost;workReplace=replace;workReplaceSelected=replaceSelected
        val count=when(task){CompletionClient.Task.REPLY->prefs.number("aiVariants",3);CompletionClient.Task.WRITE->prefs.number("aiWriteVariants",1);else->1}.coerceIn(1,3)
        workResults=MutableList(count){""};workReady=MutableList(count){false}
        aiPanel?.prepare(count){adoptWork(it)};aiPanel?.status(if(streamHost)"正在写入 · 点击停止可撤销未完成内容"else"正在生成 · 完成后点选采用")
        repeat(count){index->
            val thinking=if(task==CompletionClient.Task.REPLY)when(index){0->"disabled";1->"low";else->"medium"}else prefs.text("aiThinking","low")
            val limit=if(task==CompletionClient.Task.REPLY)160 else 1000
            workClients[index].requestWork(aiConfig(),CompletionClient.Work(anchor,input,task,if(mode==InputMode.EN26)"en"else"zh",image,index,if(task==CompletionClient.Task.REPLY&&index==0)256 else 1800,thinking,limit,domainKeywords=prefs.text("aiKeywords"))){event->
                if(!validWork(ticket,stamp))return@requestWork
                when(event){
                    is CompletionClient.Event.Text->{
                        workResults[index]=event.text;workReady[index]=event.done
                        aiPanel?.result(index,event.text,event.done&&!streamHost)
                        if(streamHost&&event.text.isNotEmpty()){
                            if(!writer.ghost(event.text,0xff7d8594.toInt())){cancelWork();aiPanel?.status("编辑器不支持安全预览，已停止");return@requestWork}
                            if(event.done){val accepted=writer.acceptGhost();workStreaming=false;workStamp=null;aiPanel?.status(if(accepted)"已写入，可继续编辑"else"编辑器拒绝定稿，请检查当前文字")}
                        }else if(event.done)aiPanel?.status("点击一条写入输入框")
                    }
                    is CompletionClient.Event.Error->{
                        val removed=if(streamHost)writer.discardGhost()else true
                        if(streamHost){workStreaming=false;workStamp=null}
                        aiPanel?.result(index,event.message,false);aiPanel?.status(if(removed)"生成未完成，可重试"else"编辑器拒绝撤销，请检查预览文字")
                    }
                }
            }
        }
    }
    private fun adoptWork(index:Int){
        val stamp=workStamp?:return
        if(!validWork(workGeneration,stamp)||workReady.getOrNull(index)!=true)return
        val text=workResults[index];val original=workReplace;val selected=workReplaceSelected
        val success=if(original.isNotEmpty())if(selected)writer.replaceSelected(original,text)else writer.replaceTail(original,text)else {writer.commit(text);true}
        cancelWork();gate.edit()
        if(success){backPanel();showAssociations()}else aiPanel?.status("原文已变化，未替换")
    }
    private fun wakeEnabled()=assistantDraft==null&&prefs.flag("aiWake")&&privacy().network
    private fun wakeRules()=prefs.aiWakeRules().filter {it.enabled}
    private fun wakePrefix(text:String)=wakeRules().sortedByDescending {it.word.length}.firstOrNull {text.trimStart().startsWith(it.word)}
    private fun wakeTail(text:String)=wakeRules().sortedByDescending {it.word.length}.firstOrNull {text.endsWith(it.word)}
    private fun invokeWake(action:String,prompt:String=""){
        when(action){
            "write"->{if(prompt.isBlank())beginDraft()else {showAi("write");startWork(CompletionClient.Task.WRITE,prompt,streamHost=prefs.number("aiWriteVariants",1)==1)}}
            "reply"->captureReply()
            "proofread","translate"->{showAi(action);processText()}
            else->showAi()
        }
    }
    private fun spellingWake():Boolean {
        if(!wakeEnabled()||nativePending>0||frame.raw.isEmpty())return false
        val raw=frame.raw.lowercase().replace("'","").replace(" ","")
        val aliases=mapOf("小蓝" to "xiaolan","小兰" to "xiaolan","写作" to "xiezuo","回复" to "huifu")
        val rule=wakeRules().firstOrNull {frame.preview==it.word || aliases[it.word]==raw || it.word.lowercase()==raw}?:return false
        command(4){invokeWake(rule.action)}
        return true
    }

    override fun onCreate(){setTheme(R.style.ImeTheme);super.onCreate()
        prefs=AppPrefs(this);feedback=Feedback(this,prefs);engine=RimeEngine(this);local=LocalStore(this);secrets=SecretStore(this);speech=OfflineSpeech(this)
        if(prefs.number("aiRoutesRevision",0)<1){
            if(prefs.text("toolbar")=="menu,clipboard,emoji,edit,voice,hide")prefs.put("toolbar","menu,clipboard,emoji,edit,voice,ai_mode")
            prefs.put("aiRoutesRevision",1)
        }
        if(prefs.number("layoutRevision",0)<2){
            prefs.put("rowHeight",54);prefs.put("keyFontSize",20);prefs.put("keyboardWidth",100);prefs.put("keyboardOffset",50);prefs.put("bottomMode","system");prefs.put("layoutRevision",2)
        }
        if(prefs.number("layoutRevision",0)<3){if(prefs.number("rowHeight",54)==54)prefs.put("rowHeight",52);prefs.put("flickMap","");prefs.put("gapDp",1);prefs.put("layoutRevision",3)}
        english=EnglishEngine(assets.open("english.txt").bufferedReader().use {it.readLines()})
        associationEngine=AssociationEngine(this)
        emojis=EmojiLexicon(assets.open("emoji.tsv").bufferedReader().use {it.readLines()})
        emojiItems=emojis.all().distinctBy {it.replace("\uFE0F","")}
        expressionValues=(emojiItems+kaomojiGroups.values.flatten()).toSet()
    }
    override fun onEvaluateFullscreenMode()=false
    override fun onComputeInsets(outInsets:Insets){
        super.onComputeInsets(outInsets)
        val ui=root?:return;val location=IntArray(2);ui.getLocationInWindow(location)
        outInsets.contentTopInsets=location[1]+ui.solidTop
        outInsets.visibleTopInsets=outInsets.contentTopInsets
        outInsets.touchableInsets=Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(ui.touchRegion());outInsets.touchableRegion.translate(location[0],location[1])
    }
    override fun onCreateInputView():View {
        root?.dispose()
        val view=KeyboardRoot(this,prefs,feedback,::act);root=view;view.keyboard(mode,shift,enterLabel());view.frame(frame);return view
    }
    override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){super.onStartInput(attribute,restarting)
        active=true;cancelAsync();aiDismissedAnchor=null;lastInputWasInk=false;gate.newSession();writer.forget();frame=EngineFrame();en="";selecting=false;toolOriginInk=false;shift=false;lastEngineError=""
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
        prewarmModels()
        if(chinese()&&engine.needsRestart())beginEngine()
        prefSnapshot=snapshot
        if(lastEngineError.isNotEmpty())root?.notice(lastEngineError)
        updateNavigationBar();main.postDelayed(::resumeCapture,400);scheduleAi()
    }
    override fun onWindowShown(){super.onWindowShown();root?.post {root?.syncNavigationInsets()};main.postDelayed(::resumeCapture,400);main.postDelayed({if(active&&viewVisible)scheduleAi()},250)}
    private fun updateNavigationBar(){
        val color=root?.theme?.canvas?.toInt()?:return
        val light=androidx.core.graphics.ColorUtils.calculateLuminance(color)>.5
        val w=window?.window?:return
        w.navigationBarColor=color
        if(Build.VERSION.SDK_INT>=29)w.isNavigationBarContrastEnforced=false
        if(Build.VERSION.SDK_INT>=30)w.decorView.windowInsetsController?.setSystemBarsAppearance(
            if(light)WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }
    override fun onFinishInputView(finishingInput:Boolean){viewVisible=false;cancelAsync();writer.finish();super.onFinishInputView(finishingInput)}
    override fun onFinishInput(){active=false;viewVisible=false;cancelAsync();gate.newSession();engine.finish();writer.forget();en="";frame=EngineFrame();super.onFinishInput()}
    override fun onDestroy(){cancelAsync();associationEngine.close();speech.dispose();completion.close();inlineCompletion.close();workClients.forEach {it.close()};cancelCapture();engine.close();ink.close();feedback.close();root?.dispose();super.onDestroy()}
    override fun onUpdateSelection(oldStart:Int,oldEnd:Int,newStart:Int,newEnd:Int,candidatesStart:Int,candidatesEnd:Int){
        super.onUpdateSelection(oldStart,oldEnd,newStart,newEnd,candidatesStart,candidatesEnd)
        if(!active || (oldStart==newStart && oldEnd==newEnd))return
        writer.selectionChanged(newStart,newEnd)
        if(writer.hasGhost && newStart==newEnd && newEnd==candidatesEnd &&
            ((workStreaming&&writer.context(1000)==workAnchor)||(aiGhostShown&&TextSafety.tailCodePoints(writer.context(160),80)==aiQuery?.context)))return
        if(assistantDraft!=null){
            if(readDraftHost()==draftHost)return // Delayed acknowledgement of the flush that opened this draft.
            closeDraft();root?.keyboard(mode,shift,enterLabel());root?.notice("光标已变化，指令已取消")
        }
        cancelWork();if(captureResumed)cancelCapture()
        if(root?.panel=="edit"){cancelAi();gate.edit();return}
        cancelAi();gate.edit()
        if((writer.composing.isNotEmpty() && (candidatesEnd<0 || newStart!=candidatesEnd || newEnd!=candidatesEnd)) || (chinese() && frame.raw.isNotEmpty() && oldStart==oldEnd && newStart!=oldStart)) {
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
    private fun changed():SessionStamp {aiDismissedAnchor=null;inlineAnchor=null;cancelAi();cancelWork();if(captureToken!=null)cancelCapture();return gate.edit()}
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
        // Chinese preedit belongs to the transparent ghost, not to the host editor.
        frame=value.copy(commit="",candidates=mixedCandidates(value),preedit=if(PreeditMapping.hasInvalidUmlautInput(value.raw))value.raw else value.preedit);root?.frame(frame,holdCandidates=value.commit.isNotEmpty()&&value.raw.isEmpty()&&!privacy().sensitive)
        if(gate.accepts(stamp)){
            if(spellingWake())return
            if(value.commit.isNotEmpty()&&value.raw.isEmpty()){markCommitted();showAssociations()}
            scheduleAi()
        }else if(nativePending==0)scheduleAi()
        renderDraft()
    }
    private fun mixedCandidates(value:EngineFrame):List<Candidate>{
        if(value.raw.isBlank())return value.candidates
        val native=if(mode==InputMode.ZH26&&PreeditMapping.hasInvalidUmlautInput(value.raw))emptyList()else value.candidates
        if(privacy().sensitive)return if(native.isEmpty())listOf(Candidate(value.raw,"原文",-1))else native
        val query=value.raw.replace("'","")
        val words=if(mode==InputMode.ZH26)english.suggest(query).take(3).map {it to "English"}else emptyList()
        val emoji=emojis.search(query,3).map {it to "Emoji"}
        val extras=(words.take(1)+emoji.take(2)+words.drop(1)+emoji.drop(2))
            .distinctBy {it.first}.mapIndexed {i,p->Candidate(p.first,p.second,-1-i)}
        return (native.take(2)+extras+native.drop(2)).distinctBy {it.text}
    }
    private fun updateEnglish(){
        writer.compose(en)
        frame=EngineFrame(raw=en,preedit="",preview=en,candidates=if(en.isBlank()||privacy().sensitive)emptyList()else (english.suggest(en,if(privacy().learn && prefs.flag("learning",true))local.englishCounts()else emptyMap()).take(6)+emojis.search(en,4)).mapIndexed {i,s->Candidate(s,index=i)})
        root?.frame(frame);scheduleAi();renderDraft()
    }
    private fun commitEnglish(text:String=en){if(text.isNotEmpty()){writer.commit(text);rememberExpression(text);if(privacy().learn && prefs.flag("learning",true))local.learnEnglish(text)};en="";frame=EngineFrame();root?.frame(frame);if(text.isNotEmpty())markCommitted()}
    private fun flushThen(callback:(String)->Unit) {
        if(chinese()) {
            if(!engineAvailable && !engine.busy){root?.notice(lastEngineError.ifEmpty {"中文引擎尚未就绪"});return}
            command(if(PreeditMapping.hasInvalidUmlautInput(frame.raw))7 else 3){callback(it.commit)}
        }else {changed();val text=en;commitEnglish();callback(text)}
    }
    private fun flushForAi(callback:()->Unit){
        val current=gate.stamp();val expected=current.copy(revision=current.revision+1)
        flushThen {if(active&&viewVisible&&gate.accepts(expected))callback()}
    }
    private fun insert(text:String){if(text.isEmpty())return;flushThen {writer.commit(text);scheduleAi()}}
    private fun setMode(new:InputMode){
        lastInputWasInk=false
        if(chinese() && !engineAvailable && !engine.busy){setModeWithoutEngine(new);return}
        flushThen {
        cancelAsync(keepDraft=assistantDraft!=null);gate.newSession();mode=new;en="";frame=EngineFrame()
        if(new in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26)){previous=new;prefs.mode=new}
        beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame);prewarmModels()
    }}
    private fun setModeWithoutEngine(new:InputMode){ // Recovery path when native initialization failed.
        writer.finish();gate.newSession();mode=new;frame=EngineFrame();en="";previous=new;prefs.mode=new;beginEngine();root?.keyboard(mode,shift,enterLabel());prewarmModels()
    }
    private fun enterLabel():String=if(chinese())"↵"else when((currentInputEditorInfo?.imeOptions?:0) and EditorInfo.IME_MASK_ACTION){
        EditorInfo.IME_ACTION_SEARCH->"搜索";EditorInfo.IME_ACTION_SEND->"发送";EditorInfo.IME_ACTION_GO->"前往";EditorInfo.IME_ACTION_NEXT->"下一项";EditorInfo.IME_ACTION_DONE->"完成";else->"↵"
    }
    private fun cancelInline(){
        inlineGeneration++;inlineTask?.let(main::removeCallbacks);inlineTask=null;inlineCompletion.cancel();inlineText="";inlineQuery=null;root?.clearAiCandidate()
    }
    private fun cancelAi(clearInline:Boolean=true){
        if(aiGhostShown){val cleared=writer.discardGhost();aiGhostShown=writer.hasGhost;if(!cleared)root?.notice("编辑器已变更或拒绝撤销，请检查预览文字")}
        root?.setGhostAvailable(aiGhostShown);aiProofreading=false;aiConfirmedPrefix="";aiTask?.let(main::removeCallbacks);aiTask=null;completion.cancel();aiText="";aiReady=false;aiQuery=null;root?.clearAi()
        if(clearInline)cancelInline()
    }
    private fun cancelAsync(keepDraft:Boolean=false){clearAssociations();inlineAnchor=null;inkSpelling=emptyList();cancelAi();cancelWork();if(captureResumed)cancelCapture();if(assistantDraft!=null&&!keepDraft)closeDraft(false);speechRevision++;speech.close();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null}
    private fun aiContext()=TextSafety.tailCodePoints(writer.context(160),80)
    private fun markCommitted(){if(assistantDraft==null&&!privacy().sensitive){inlineAnchor=aiContext();scheduleAi()}}
    private fun aiSurface()=root?.panel in listOf("","ink")
    private fun aiCanRun()=active&&viewVisible&&privacy().network&&assistantDraft==null&&!workStreaming&&aiSurface()&&writer.selected().isEmpty()
    private fun scheduleInline(){
        if(!prefs.flag("aiInline")||!aiCanRun()||frame.raw.isNotEmpty()||en.isNotEmpty()||inkSpelling.isNotEmpty())return
        val context=aiContext();if(context.isBlank()||inlineAnchor!=context||TextSafety.looksSecret(context))return
        if(inlineQuery?.context==context||inlineTask!=null)return
        val s=gate.stamp();val generation=inlineGeneration
        val task=Runnable {
            inlineTask=null
            if(!aiCanRun()||!gate.accepts(s)||generation!=inlineGeneration||inlineAnchor!=context||aiContext()!=context)return@Runnable
            if(aiConfig().key.isBlank())return@Runnable
            inlineQuery=CompletionClient.Query(s,context,"",if(mode==InputMode.EN26)"en"else"zh")
            inlineCompletion.requestWork(aiConfig(),CompletionClient.Work(context,"",CompletionClient.Task.COMPLETE,inlineQuery!!.language,maxTokens=256,thinking="disabled",maxChars=40,domainKeywords=prefs.text("aiKeywords"))){event->
                if(!aiCanRun()||!gate.accepts(s)||generation!=inlineGeneration||inlineAnchor!=context||aiContext()!=context)return@requestWork
                if(event is CompletionClient.Event.Text&&event.done){inlineText=event.text;root?.setAiCandidate(inlineText){acceptInline()}}
                else if(event is CompletionClient.Event.Error){inlineQuery=null;root?.clearAiCandidate()}
            }
        };inlineTask=task;main.postDelayed(task,prefs.number("aiInlineDelay",500).coerceIn(200,3000).toLong())
    }
    private fun acceptInline(){
        val q=inlineQuery?:return;val text=inlineText
        if(text.isEmpty()||!aiCanRun()||!gate.accepts(q.stamp)||aiContext()!=q.context||frame.raw.isNotEmpty()||en.isNotEmpty())return
        cancelAi();if(writer.hasGhost)return
        gate.edit();writer.commit(text);markCommitted();showAssociations()
    }
    private fun scheduleAi(force:Boolean=false) {
        aiTask?.let(main::removeCallbacks);aiTask=null
        if(!aiCanRun())return
        scheduleInline()
        val inkBase=if(root?.panel=="ink")inkSpelling.firstOrNull().orEmpty()else""
        val spelling=frame.raw.isNotEmpty()&&chinese()||inkBase.isNotEmpty()
        if(spelling&&!prefs.flag("aiProofread"))return
        if(!spelling&&(!prefs.flag("aiInputMode")||en.isNotEmpty()))return
        if(aiGhostShown&&!force)return
        val s=gate.stamp();val context=aiContext();val raw=frame.raw
        val evidence=if(spelling&&inkBase.isEmpty())AiSpelling.evidence(frame)?:return else null
        val base=if(inkBase.isNotEmpty())inkBase else if(spelling)frame.preview else ""
        if(context.isBlank()&&!spelling)return
        if(!force&&!spelling&&context==aiDismissedAnchor)return
        if(TextSafety.looksSecret(context+raw+base))return
        val task=Runnable {
            aiTask=null
            if(!aiCanRun()||!gate.accepts(s)||aiContext()!=context||nativePending>0)return@Runnable
            if(aiConfig().key.isBlank())return@Runnable
            val query=CompletionClient.Query(s,context,base,if(mode==InputMode.EN26)"en"else"zh");aiQuery=query;aiProofreading=spelling;aiConfirmedPrefix=evidence?.confirmedPrefix.orEmpty()
            // Raw spelling is primary evidence. Do not turn the local first choice into a claimed sentence.
            val input=if(inkBase.isNotEmpty())inkSpelling.take(6).joinToString("、")else""
            completion.requestWork(aiConfig(),CompletionClient.Work(context+aiConfirmedPrefix,input,if(spelling)CompletionClient.Task.SPELL else CompletionClient.Task.COMPLETE,query.language,maxTokens=512,thinking="disabled",maxChars=if(spelling)160 else prefs.number("aiLength",60).coerceIn(20,300),domainKeywords=prefs.text("aiKeywords"),rawSpelling=if(inkBase.isNotEmpty())inkBase else evidence?.raw.orEmpty())){event->
                if(!aiCanRun()||!gate.accepts(s)||aiContext()!=context)return@requestWork
                when(event){
                    is CompletionClient.Event.Text->{
                        aiText=event.text;aiReady=event.done
                        if(spelling)root?.aiText(aiText,aiReady)
                        else if(event.done){aiGhostShown=writer.ghost(aiText,0xff8a8f98.toInt());root?.setGhostAvailable(aiGhostShown)}
                    }
                    is CompletionClient.Event.Error->{root?.clearAi();aiReady=false;if(force)root?.notice(event.message)}
                }
            }
        };aiTask=task;main.postDelayed(task,if(force)0 else prefs.number(if(spelling)"aiSpellDelay"else"aiDelay",if(spelling)1000 else 500).coerceIn(200,3000).toLong())
    }
    private fun acceptAi(){
        if(aiGhostShown&&writer.hasGhost){
            if(!writer.acceptGhost()){root?.notice("光标或预览已变化，未采用");return}
            aiGhostShown=false;cancelAi();gate.edit();markCommitted();showAssociations();return
        }
        val q=aiQuery?:return
        if(!aiProofreading||!aiReady||!gate.accepts(q.stamp)||!aiCanRun()||nativePending>0||aiContext()!=q.context)return
        val text=aiConfirmedPrefix+aiText
        if(root?.panel=="ink"&&inkSpelling.isNotEmpty()){
            cancelAi();inkInput?.choose(text);inkSpelling=emptyList();gate.edit();markCommitted();showAssociations();return
        }
        if(!chinese()||frame.raw.isEmpty())return
        val s=changed();nativePending++
        engine.command(s,4){result->
            if(!active||!gate.sameEditor(s))return@command
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {value->
                val unchanged=gate.accepts(s)&&viewVisible&&privacy().network&&aiContext()==q.context
                applyFrame(value,s)
                if(unchanged){writer.commit(text);markCommitted();showAssociations()}
            }
        }
    }
    private fun backPanel(){cancelAi();cancelWork();cancelCapture();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return};inkSpelling=emptyList();speechRevision++;speech.close();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish();selecting=false;writer.selectionMode(false)
        if(toolOriginInk && root?.panel!="ink"){toolOriginInk=false;showInk();return}
        toolOriginInk=false;root?.keyboard(mode,shift,enterLabel());root?.frame(frame);updateNavigationBar();renderDraft()}
    private fun act(id:String){
        if(!active||!viewVisible)return
        if(id=="close_associations"){
            inlineAnchor=null;cancelInline();clearAssociations()
            if(root?.panel=="ink")root?.inkToolbar()else root?.frame(frame)
            return
        }
        if(id.startsWith("ai_settings:")){aiSettings(id.substringAfter(':'));return}
        when(id){
            "ai_key"->{aiKey();return}
            "ai"->{withAiConsent {flushForAi {showAi()}};return}
            "ai_settings"->{aiSettings(aiScenario);return}
            "ai_default"->{chooseDefaultScenario();return}
            "ai_capture"->{captureReply();return}
            "ai_prompt"->{beginDraft();return}
            "ai_process"->{processText();return}
            "ai_stop"->{val removed=cancelWork();cancelCapture();aiPanel?.status(if(removed)"已停止，未完成的内容已撤销"else"编辑器拒绝撤销，请检查预览文字");return}
            "ai_mode"->{
                fun toggle(){prefs.put("aiInputMode",!prefs.flag("aiInputMode"));cancelAi(false);backPanel();root?.notice(if(prefs.flag("aiInputMode"))"AI 输入已开启：点笔采用，长按刷新"else"AI 输入已关闭");scheduleAi()}
                if(prefs.flag("aiInputMode"))toggle()else withAiConsent {toggle()};return
            }
            "ai_prompt_cancel"->{closeDraft();backPanel();return}
            "ai_prompt_send"->{submitDraft();return}
            "ai_refresh"->{aiDismissedAnchor=null;cancelAi(false);scheduleAi(true);return}
        }
        if(assistantDraft!=null&&id=="enter"){submitDraft();return}
        if(writer.hasGhost&&aiGhostShown){
            if(id=="enter"||id=="accept_ai"){acceptAi();return}
            if(id=="backspace"||id=="dismiss_ai"){aiDismissedAnchor=TextSafety.tailCodePoints(writer.context(160),80);cancelAi();gate.edit();root?.frame(frame);return}
            cancelAi();if(writer.hasGhost){root?.notice("请先处理当前预览文字");return}
        }
        if(workStamp!=null){cancelWork()}
        if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return}
        try {actInternal(id)}finally {renderDraft()}
    }
    private fun actInternal(id:String) {
        if(!active || !viewVisible)return
        val ui=root?:return
        if(id=="close_associations"){inlineAnchor=null;cancelInline();clearAssociations();if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame);return}
        val hadAssociations=associationItems.isNotEmpty();clearAssociations()
        if(hadAssociations){if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame)}
        if(ui.panel=="edit" && id in listOf("backspace","enter","cut","paste")){selecting=false;writer.selectionMode(false);ui.updateSelection(false)}
        if(ui.panel=="ink"){
            when(id){
                "backspace"->{inkSpelling=emptyList();changed();inkInput?.backspace()?:writer.delete();ui.inkToolbar();return}
                "space","enter","comma","period"->{inkSpelling=emptyList();writer.finish();inkCanvas?.clearSilently();cancelInkRequest();changed();when(id){"space"->writer.commit(" ");"enter"->writer.enter(currentInputEditorInfo);"comma"->writer.commit("，");else->writer.commit("。")};ui.inkToolbar();return}
                "ink_toggle"->{writer.finish();inkExpanded=!inkExpanded;showInk();return}
                "language"->{writer.finish();mode=if(mode==InputMode.EN26)InputMode.ZH26 else InputMode.EN26;showInk();return}
                "symbols","emoji","menu","edit","clipboard"->{toolOriginInk=true;writer.finish();cancelInkRequest();inkRevision++;ui.resetGhosts()}
                "numbers"->{toolOriginInk=false;writer.finish()}
            }
        }
        when {
            id.startsWith("preedit_caret:")->{if(chinese())command(8,id.substringAfter(':').toIntOrNull()?:return);return}
            id.startsWith("literal:")->{insert(id.removePrefix("literal:"));return}
            id.startsWith("pair:")->{val pair=id.removePrefix("pair:");flushThen {writer.pair(pair.take(1),pair.drop(1));rememberSymbol(pair);if(!symbolsLocked)backPanel()};return}
            id.startsWith("symbol_tab:")->{symbolCategory=id.substringAfter(':');showSymbols();return}
            id.startsWith("symbol:")->{flushThen {writer.commit(id.substringAfter(':'));rememberSymbol(id.substringAfter(':'));if(!symbolsLocked)backPanel()};return}
            id.startsWith("candidate:")->{val i=id.substringAfter(':').toIntOrNull()?:return;if(chinese()){if(nativePending>0 || !engineAvailable){ui.notice("候选更新中，请稍后选择");return};if(i<0){val selected=frame.candidates.firstOrNull {it.index==i}?:return;command(4){writer.commit(selected.text);rememberExpression(selected.text);backPanel();scheduleAi()}}else command(if(ui.panel=="candidates")11 else 2,i){if(ui.panel=="candidates"){if(it.raw.isEmpty())backPanel()else expandedCandidates(true)}}}else {changed();frame.candidates.getOrNull(i)?.let {commitEnglish(it.text)};if(ui.panel=="candidates")backPanel();scheduleAi()};return}
            id.startsWith("mode:")->{val new=runCatching {InputMode.valueOf(id.substringAfter(':'))}.getOrNull()?:return;if(chinese()&&!engineAvailable&&!engine.busy)setModeWithoutEngine(new)else setMode(new);return}
        }
        when(id) {
            "ink_half"->{inkExpanded=false;flushThen {showInk()}}
            "ink_full"->{inkExpanded=true;flushThen {showInk()}}
            "ink_color"->showInkColors()
            "backspace"->{if(chinese())command(1,0xff08) {if(!it.handled)writer.delete()}else {changed();if(en.isNotEmpty()){en=en.dropLast(1);updateEnglish()}else writer.delete()}}
            "clear"->{if(chinese())command(4)else {changed();en="";writer.compose("");updateEnglish()}}
            "space"->{if(chinese()&&PreeditMapping.hasInvalidUmlautInput(frame.raw))command(7)else if(chinese())command(1,0x20){if(!it.handled)writer.commit(" ")}else {changed();commitEnglish();writer.commit(" ");markCommitted()}}
            "enter"->{
                if(chinese())command(7){if(it.commit.isEmpty())writer.enter(currentInputEditorInfo)}
                else if(en.isNotEmpty()){changed();commitEnglish()}else writer.enter(currentInputEditorInfo)
            }
            "comma"->insert(if(mode==InputMode.EN26)","else"，")
            "period"->insert(if(mode==InputMode.EN26)"."else"。")
            "apostrophe"->{if(chinese())command(1,39)else insert("'")}
            "shift"->{shift=!shift;ui.keyboard(mode,shift,enterLabel());ui.frame(frame)}
            "english_word"->{changed();commitEnglish();prefs.put("englishWordMode",!prefs.flag("englishWordMode"));ui.keyboard(mode,shift,enterLabel())}
            "symbols"->{symbolCategory="常用";symbolsLocked=false;showSymbols()}
            "symbol_lock"->{symbolsLocked=true;showSymbols()}
            "kaomoji"->{emojiCategory="颜·开心";showEmoji()}
            "panel_delete"->{changed();writer.finish();writer.delete()}
            "numbers"->setMode(InputMode.NUMBERS)
            "return"->setMode(previous)
            "zh26"->setMode(InputMode.ZH26)
            "language"->{val new=if(mode==InputMode.EN26)InputMode.ZH26 else InputMode.EN26;if(chinese()&&!engineAvailable&&!engine.busy)setModeWithoutEngine(new)else setMode(new)}
            "layout"->showInputModes()
            "hide"->{cancelAsync();requestHideSelf(0)}
            "ime"->getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            "back_panel"->backPanel()
            "menu"->{cancelAi();ui.grid("工具","menu",Layouts.actions.filterKeys {it!="menu"}.map {it.value to it.key},4,true)}
            "candidates"->{cancelAi();expandedCandidates(true)}
            "candidate_load"->{expandedCandidates(false)}
            "page_next"->{command(5){act("candidates")}}
            "page_previous"->{command(6){act("candidates")}}
            "emoji"->{emojiCategory="常用";showEmoji()}
            "clipboard"->showClipboard()
            "phrases"->showPhrases()
            "edit"->{cancelAi();ui.editPad(selecting)}
            "select"->{selecting=!selecting;writer.selectionMode(selecting);ui.updateSelection(selecting)}
            "left","right","up","down"->flushThen {writer.move(when(id){"left"->KeyEvent.KEYCODE_DPAD_LEFT;"right"->KeyEvent.KEYCODE_DPAD_RIGHT;"up"->KeyEvent.KEYCODE_DPAD_UP;else->KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            "select_all","copy","cut","paste"->flushThen {
                if(privacy().sensitive && id in listOf("copy","cut","paste")){ui.notice("私密输入中禁用剪贴板操作");return@flushThen}
                if(!writer.menu(when(id){"select_all"->android.R.id.selectAll;"copy"->android.R.id.copy;"cut"->android.R.id.cut;else->android.R.id.paste}))ui.notice("当前编辑器不支持此操作")
            }
            "settings"->{cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            "resize"->{cancelAi();ui.adjustKeyboard()}
            "haptics"->showHaptics()
            "toolbar"->showToolbar()
            "night"->{prefs.put("colorMode",if(prefs.text("colorMode")=="dark")"light"else"dark");ui.refreshTheme();backPanel()}
            "theme"->{val list=ThemeTokens.presets;val i=list.indexOfFirst {it.id==prefs.text("theme","blue")};prefs.put("theme",list[(i+1)%list.size].id);ui.refreshTheme();ui.keyboard(mode,shift,enterLabel())}
            "private"->{prefs.put("private",!prefs.flag("private"));restartInputState();ui.notice(if(prefs.flag("private"))"已开启私密输入"else"已关闭私密输入")}
            "ai"->{backPanel();if(!privacy().network)ui.notice("先在设置中开启云端授权，并添加当前应用包名：${pkg()}")else scheduleAi(true)}
            "accept_ai"->acceptAi()
            "dismiss_ai"->{aiDismissedAnchor=TextSafety.tailCodePoints(writer.context(160),80);cancelAi()}
            "voice"->flushThen {showVoice()}
            "ink"->flushThen {showInk()}
            else -> if(id.length==1) {
                if(chinese()) {
                    if(!engineAvailable&&!engine.busy)ui.notice(lastEngineError.ifEmpty {"引擎初始化中"})else command(1,id[0].code)
                }else if(mode==InputMode.EN26 && id[0].isLetter()) {
                    changed();val letter=if(shift)id.uppercase()else id
                    if(privacy().sensitive || !prefs.flag("englishWordMode"))writer.commit(letter)else {en+=letter;updateEnglish()}
                }else insert(id)
            }
        }
    }
    private fun showInputModes(){cancelAi();root?.inputModes(if(toolOriginInk){if(inkExpanded)"ink_full"else"ink_half"}else"mode:${mode.name}")}
    private var clipboardTab="剪贴板"
    private fun showClipboard(){val ui=root?:return;cancelAi()
        if(privacy().sensitive){ui.notice("私密或敏感输入框禁用剪贴板面板");return}
        val box=ui.panel("","clipboard")
        ui.tabHeader(listOf("剪贴板","常用语"),clipboardTab){clipboardTab=it;showClipboard()}
        val scroll=ScrollView(this);val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        scroll.addView(list);box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        fun card(text:String,click:()->Unit,longClick:()->Unit){
            list.addView(ui.button(text,click).apply {
                ui.surface(this);gravity=Gravity.CENTER_VERTICAL;maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END
                setOnLongClickListener {longClick();true}
            },LinearLayout.LayoutParams(-1,ui.dp(72)).apply {setMargins(ui.dp(5),ui.dp(3),ui.dp(5),ui.dp(3))})
        }
        val controls=LinearLayout(this);box.addView(controls)
        if(clipboardTab=="常用语"){
            val saved=prefs.text("phrases").lines().filter {it.isNotBlank()}
            if(saved.isEmpty())list.addView(ui.label("添加经常使用的文字，点击即可输入",13f))
            saved.forEach {phrase->card(phrase,{insert(phrase)},{editPhrase(phrase)})}
            controls.addView(ui.button("＋ 添加常用语"){editPhrase(null)},LinearLayout.LayoutParams(-1,ui.dp(42)))
        }else{
            val clip=getSystemService(ClipboardManager::class.java).primaryClip
            val sensitive=clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)?:false
            val current=if(!sensitive && clip!=null && clip.itemCount>0)clip.getItemAt(0).text?.toString().orEmpty()else ""
            if(prefs.flag("clipboardHistory") && current.isNotBlank())runCatching {local.capture(current)}.onFailure {ui.notice("剪贴板历史加密存储不可用")}
            val items=if(prefs.flag("clipboardHistory"))local.clips()else if(current.isNotBlank())listOf(LocalStore.Clip(current))else emptyList()
            if(items.isEmpty())list.addView(ui.label(if(sensitive)"敏感内容已隐藏"else"暂无剪贴板内容",13f))
            items.forEach {entry->card((if(entry.pinned)"置顶 · "else"")+TextSafety.headCodePoints(entry.text,110),{insert(entry.text)},{showClipActions(entry)})}
            controls.addView(ui.button(if(prefs.flag("clipboardHistory"))"历史：开"else"历史：关"){prefs.put("clipboardHistory",!prefs.flag("clipboardHistory"));showClipboard()},LinearLayout.LayoutParams(0,ui.dp(42),1f))
            controls.addView(ui.button("清空历史"){local.clearClips();showClipboard()},LinearLayout.LayoutParams(0,ui.dp(42),1f))
        }
    }
    private fun showClipActions(entry:LocalStore.Clip){val ui=root?:return
        val box=ui.panel("剪贴板 · 长按操作","clipboard_actions")
        box.addView(ui.button("拆词"){val words=entry.text.split(Regex("[\\s，。！？、；：]+" )).filter {it.isNotBlank()};ui.grid("拆词","clipboard_parts",words.map {it to "literal:$it"},3)})
        box.addView(ui.button("添加到常用语"){val items=prefs.text("phrases").lines().filter {it.isNotBlank()};prefs.put("phrases",(items+entry.text.take(500)).distinct().take(100).joinToString("\n"));showClipboard()})
        if(prefs.flag("clipboardHistory")){box.addView(ui.button(if(entry.pinned)"取消置顶"else"置顶"){local.pin(entry.text);showClipboard()});box.addView(ui.button("删除"){local.delete(entry.text);showClipboard()})}
        box.addView(ui.button("返回剪贴板"){showClipboard()})
    }
    private fun showPhrases(){clipboardTab="常用语";showClipboard()}
    private fun editPhrase(original:String?){
        startActivity(Intent(this,me.djyx.modularime.settings.PhraseEditorActivity::class.java).putExtra("original",original).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
    }
    private fun showEmoji(){val ui=root?:return;cancelAi()
        val all=emojiItems
        val items=when(emojiCategory){
            "常用"->paletteUsage("expressionUsage").ranked(listOf("😊","😂","🤣","🥰","😍","👍","❤️","🎉","🙏")).filter {it in expressionValues}
            "花样"->all.filter {it.contains("\u200d")}
            "手势"->all.filter {it.codePointAt(0) in 0x1f440..0x1f450 || it.codePointAt(0) in 0x1f590..0x1f596 || it.codePointAt(0) in 0x1f90c..0x1f90f || it.codePointAt(0) in 0x1faf0..0x1faff}
            "心形"->all.filter {it.codePointAt(0) in 0x1f493..0x1f49f || it.codePointAt(0) in listOf(0x2764,0x2763,0x1f90d,0x1f90e,0x1f9e1,0x1fa75,0x1fa76,0x1fa77)}
            "运动"->all.filter {it.codePointAt(0) in 0x1f3a0..0x1f3cf || it.codePointAt(0) in 0x26bd..0x26be || it.codePointAt(0) in 0x1f93a..0x1f94f}
            "植物"->all.filter {it.codePointAt(0) in 0x1f330..0x1f344 || it.codePointAt(0) in 0x1fab4..0x1fabb}
            "物品"->all.filter {it.codePointAt(0) in 0x1f4a0..0x1f4ff || it.codePointAt(0) in 0x1f9f0..0x1f9ff}
            "符号"->all.filter {it.codePointAt(0) in 0x2000..0x2bff || it.codePointAt(0) in 0x1f500..0x1f567}
            "旗帜"->all.filter {it.codePointAt(0) in 0x1f1e6..0x1f1ff || it.codePointAt(0) in 0x1f3f3..0x1f3f4}
            "黄脸"->all.filter {it.codePointAt(0) in 0x1f600..0x1f64f || it.codePointAt(0) in 0x1f910..0x1f92f || it.codePointAt(0) in 0x1f970..0x1f97a}
            "动物"->all.filter {it.codePointAt(0) in 0x1f400..0x1f43e || it.codePointAt(0) in 0x1f980..0x1f9ae}
            "美食"->all.filter {it.codePointAt(0) in 0x1f32d..0x1f37f || it.codePointAt(0) in 0x1f950..0x1f96f}
            "交通"->all.filter {it.codePointAt(0) in 0x1f680..0x1f6ff || it.codePointAt(0) in 0x1f3d4..0x1f3f0}
            else->all
        }
        val displayItems=kaomojiGroups[emojiCategory]?:items
        ui.emojiBoard(emojiCategory,listOf("常用","花样","黄脸","动物","手势","心形","运动","交通","美食","植物","物品","符号","旗帜","全部")+kaomojiGroups.keys,displayItems,kaomojiGroups.values.flatten().toSet(),{value->
            flushThen {writer.commit(value);rememberExpression(value);scheduleAi()}
        },{emojiCategory=it;showEmoji()},search={query->
            (emojis.search(query,500)+kaomojiGroups.filterKeys {it.contains(query,true)||("happy".contains(query,true)&&it.contains("开心"))||("love".contains(query,true)&&it.contains("喜欢"))||("sad".contains(query,true)&&it.contains("难过"))}.values.flatten()).distinct()
        }
        )
    }
    private fun paletteUsage(key:String):PaletteUsage {
        val reset=prefs.number("resetLearning",0)
        if(prefs.number("paletteLearningReset",0)!=reset){
            prefs.put("expressionUsage","");prefs.put("symbolUsage","");prefs.put("paletteLearningReset",reset)
        }
        return PaletteUsage(prefs.text(key))
    }
    private fun rememberExpression(value:String){if(value in expressionValues)rememberPalette("expressionUsage",value)}
    private fun rememberSymbol(value:String)=rememberPalette("symbolUsage",value)
    private fun rememberPalette(key:String,value:String){
        val usage=paletteUsage(key)
        if(usage.record(value,privacy().learn && prefs.flag("learning",true)))prefs.put(key,usage.serialize())
    }
    private fun showSymbols(){val ui=root?:return;cancelAi()
        val symbols=when(symbolCategory){
            "常用"->paletteUsage("symbolUsage").ranked(listOf("#","（）","“”",":","*","/","+","!","《》",";","=","-","！","_","[]","()","?","%"))
            "邮箱"->listOf("@",".com",".cn",".net",".org","gmail.com","outlook.com","qq.com","163.com","126.com","-","_")
            "数字"->"0123456789０１２３４５６７８９一二三四五六七八九十百千万亿".map {it.toString()}
            "数学"->"＋－×÷＝≠≈≡≤≥±∞∑∏√∫∂∈∉∩∪∅∧∨¬∀∃⊂⊃⊆⊇∠⊥∥°′″".map {it.toString()}
            "序号"->"①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ".map {it.toString()}
            "拼音"->"āáǎàēéěèīíǐìōóǒòūúǔùüǖǘǚǜńňǹɑɡ".map {it.toString()}
            "日文"->"あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをんアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン".map {it.toString()}
            "音标"->listOf("iː","ɪ","e","æ","ɑː","ɒ","ɔː","ʊ","uː","ʌ","ɜː","ə","eɪ","aɪ","ɔɪ","əʊ","aʊ","ɪə","eə","ʊə","θ","ð","ʃ","ʒ","ŋ","tʃ","dʒ","ˈ","ˌ")
            "希腊"->"ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩαβγδεζηθικλμνξοπρστυφχψω".map {it.toString()}
            "拉丁"->"ÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿ".map {it.toString()}
            "制表"->"─━│┃┌┐└┘├┤┬┴┼┏┓┗┛┣┫┳┻╋═║╔╗╚╝╠╣╦╩╬".map {it.toString()}
            "箭头"->"←↑→↓↔↕↖↗↘↙⇐⇑⇒⇓⇔⇕↩↪↶↷".map {it.toString()}
            "货币"->"¥￥$€£¢₩₽₹฿₫₺₴₱₦₿".map {it.toString()}
            "英文"->listOf("!","?",",",".",";",":","@","#","$","%","&","*","+","-","/","_","=","\\","|","~","()","[]","{}","<>","\"\"","''")
            "网址"->listOf("https://","http://","www.",".com",".cn",".net",".org","/","@",".","-","_")
            else->listOf("，","。","？","！","、","：","；","…","——","·","（）","【】","《》","“”","‘’","￥","「」","『』","〈〉")
        }
        val pairs=setOf("()","[]","{}","<>","\"\"","''","（）","【】","《》","“”","‘’","「」","『』","〈〉")
        ui.symbolBoard(symbolCategory,symbolsLocked,listOf("常用","中文","英文","网址","邮箱","数字","数学","序号","拼音","日文","音标","希腊","拉丁","制表","箭头","货币"),symbols.map {it to (if(it in pairs)"pair:$it"else"symbol:$it")})
    }
    private fun showHaptics(){val ui=root?:return;cancelAi();val box=ui.panel("音效与振动","haptics",340)
        box.addView(Switch(this).apply {text="按键音效";isChecked=prefs.flag("sound");setTextColor(ui.theme.label.toInt());setOnCheckedChangeListener {_,v->prefs.put("sound",v);feedback.reload()}},LinearLayout.LayoutParams(-1,ui.dp(40)))
        val tones=HorizontalScrollView(this);val toneRow=LinearLayout(this);tones.addView(toneRow);box.addView(tones,LinearLayout.LayoutParams(-1,ui.dp(42)))
        Feedback.presets.forEach {(id,label)->toneRow.addView(ui.button((if(prefs.text("soundPreset","system")==id)"✓ "else"")+label){prefs.put("soundPreset",id);feedback.reload();showHaptics()},LinearLayout.LayoutParams(ui.dp(76),-1))}

        val enabled=Switch(this).apply {text="按键振动";isChecked=prefs.flag("haptic",true);setTextColor(ui.theme.label.toInt());setOnCheckedChangeListener {_,v->prefs.put("haptic",v)}};box.addView(enabled)
        val group=RadioGroup(this);val policy=prefs.text("vibrationPolicy","follow_dnd")
        listOf("始终振动" to "always","跟随系统勿扰" to "follow_dnd").forEach {(label,value)->group.addView(RadioButton(this).apply {text=label;setTextColor(ui.theme.label.toInt());isChecked=policy==value;setOnClickListener {prefs.put("vibrationPolicy",value)}})};box.addView(group)
        val duration=ui.label("振动时长 · "+prefs.number("vibrationMs",8)+" ms",13f);box.addView(duration)
        box.addView(SeekBar(this).apply {max=40;progress=prefs.number("vibrationMs",8);setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onStartTrackingTouch(s:SeekBar){};override fun onStopTrackingTouch(s:SeekBar){feedback.tap(s)};override fun onProgressChanged(s:SeekBar,v:Int,from:Boolean){if(from){prefs.put("vibrationMs",v);duration.text="振动时长 · $v ms"}}})})
    }
    private fun showToolbar(){val ui=root?:return;cancelAi();val items=prefs.actionList("toolbar",Layouts.defaultToolbar,6).toMutableList();val box=ui.panel("定制工具栏 · 长按拖动","toolbar")
        val row=LinearLayout(this);box.addView(row,LinearLayout.LayoutParams(-1,ui.dp(70)))
        items.forEachIndexed {index,id->row.addView(ui.button(Layouts.actions[id].orEmpty()){}.apply {
            setOnLongClickListener {startDragAndDrop(ClipData.newPlainText("toolbar",index.toString()),View.DragShadowBuilder(this),index,0);true}
            setOnDragListener {_,event->when(event.action){DragEvent.ACTION_DRAG_STARTED->event.localState is Int;DragEvent.ACTION_DROP->{val from=event.localState as? Int;if(from!=null&&from in items.indices){java.util.Collections.swap(items,from,index);prefs.put("toolbar",items.joinToString(","));showToolbar()};true};else->true}}
        },LinearLayout.LayoutParams(0,-1,1f))}
        box.addView(ui.label("点击下方动作替换最后一项；长按上方动作拖动排序。",12f))
        val scroll=ScrollView(this);val choices=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL};scroll.addView(choices);box.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        Layouts.actions.filterKeys {it !in items && it!="menu"}.forEach {(id,label)->choices.addView(ui.button(label){items[items.lastIndex]=id;prefs.put("toolbar",items.joinToString(","));showToolbar()})}
        box.addView(ui.button("恢复默认"){prefs.resetToolbar();showToolbar()})
    }
    private fun showVoice(){val ui=root?:return;inkSpelling=emptyList();cancelAi()
        if(privacy().sensitive){ui.notice("私密输入中禁用语音服务");return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){startActivity(Intent(this,MicrophonePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
        speechRevision++;speech.close();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish();ui.resetGhosts()
        lateinit var voice:VoicePanel
        fun begin(){
            cancelWork();val ticket=++speechRevision;val session=gate.stamp();val anchor=writer.context(160)
            var woke=false;var prompt="";var wakeAction="panel"
            fun valid()=active&&viewVisible&&gate.sameEditor(session)&&ticket==speechRevision&&ui.panel=="voice"&&!privacy().sensitive
            voice.began()
            speech.start({value,done->if(valid()){
                if(writer.context(160)!=anchor){speechRevision++;speech.close();writer.finish();voice.ended();voice.status("光标已变化，点击开始重新录音");return@start}
                val rule=if(wakeEnabled())wakePrefix(value)else null
                val invoked=rule?.let {value.trimStart().removePrefix(it.word).trimStart {c->c.isWhitespace()||c in "，,。.!！?？:：、"}}
                if(invoked!=null){if(!woke){writer.compose("");woke=true};prompt=invoked;wakeAction=rule.action}
                if(woke){
                    if(invoked==null)prompt=value
                    ui.aiText("AI 指令 · $prompt",false)
                    if(done){
                        voice.ended();speechRevision++;speech.close();writer.finish()
                        invokeWake(if(wakeAction=="panel"&&prompt.isNotBlank())"write"else wakeAction,prompt)
                    }
                }else {
                    if(value.isNotBlank())writer.compose(value)
                    renderDraft()
                    if(done){writer.finish();if(assistantDraft!=null)renderDraft()}
                }
            }},{msg->if(valid())voice.status(msg)},{level->if(valid())voice.level(level)},language=speechLanguage(),ended={if(valid()){writer.finish();voice.ended();renderDraft()}})
        }
        voice=VoicePanel(ui,{prefs.text("speechLanguage","keyboard")},{id->prefs.put("speechLanguage",id);speech.prewarm(speechLanguage())},{begin()},{speech.stop()},{speechRevision++;speech.close();writer.finish()})
        begin()
    }
    private fun showInk(){lastInputWasInk=true;inkSpelling=emptyList();val ui=root?:return;cancelAi();speech.close();cancelInkRequest();inkCanvas?.clearSilently();val ticket=++inkRevision
        if(privacy().sensitive){ui.notice("私密输入中暂不启用手写学习以外的识别后端");return}
        val lang=if(mode==InputMode.EN26)"en-US"else"zh-Hans"
        writer.finish();ui.resetGhosts()
        val box=ui.panel("手写","ink",if(inkExpanded)64 else ui.keyboardHeight()+32);ui.inkToolbar()
        val status=ui.label("检查手写语言模型…",12f);box.addView(status,LinearLayout.LayoutParams(-1,ui.dp(20)))
        val inkColor=ThemeTokens.color(prefs.text("inkColor"))?.toInt()?:ui.theme.label.toInt()
        val canvas=InkCanvas(this,inkColor,{inkInput?.finishCurrent();inkSpelling=emptyList();changed()},prefs.flag("animations",true)){strokes ->
            cancelInkRequest();clearAssociations();ui.inkToolbar()
            if(strokes.isNotEmpty()){
                val s=gate.stamp();val request=inkRequest;val work=Runnable {
                    if(ticket!=inkRevision || request!=inkRequest || ui.panel!="ink")return@Runnable
                    inkTask=null
                    ink.recognize(strokes,lang){words,error->
                        if(active&&viewVisible&&gate.accepts(s)&&ticket==inkRevision&&request==inkRequest&&ui.panel=="ink") {
                            status.text=error?:"停笔预览 · 选词替换当前字"
                            inkSpelling=words
                            if(words.isNotEmpty())inkInput?.preview(words.first())
                            val wake=if(wakeEnabled())wakeTail(writer.context(160)+(words.firstOrNull()?:""))else null
                            if(wake!=null){inkInput?.finishCurrent();inkSpelling=emptyList();if(writer.replaceTail(wake.word,""))invokeWake(wake.action);return@recognize}
                            ui.candidateOnly(words){word->if(ticket==inkRevision && request==inkRequest){
                                inkInput?.choose(word);inkSpelling=emptyList();changed();markCommitted();showAssociations();renderDraft()
                            }}
                            scheduleAi()
                        }
                    }
                };inkTask=work;main.postDelayed(work,450)
            }
        };inkCanvas=canvas;inkInput=HandwritingSession(writer,canvas,::cancelInkRequest)
        if(inkExpanded)ui.fullscreenInk(canvas)else {
            val area=LinearLayout(this);box.addView(area,LinearLayout.LayoutParams(-1,0,1f));area.addView(canvas,LinearLayout.LayoutParams(0,-1,1f))
            val side=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL};area.addView(side,LinearLayout.LayoutParams(ui.dp(46),-1))
            side.addView(ui.actionKey("删除","backspace","backspace"),LinearLayout.LayoutParams(-1,0,1f))
            listOf("，","。","？","！").forEach {mark->side.addView(ui.button(mark){writer.finish();canvas.clearSilently();cancelInkRequest();changed();writer.commit(mark);ui.inkToolbar()},LinearLayout.LayoutParams(-1,0,1f))}
        }
        val row=LinearLayout(this)
        listOf(Triple("符","symbols",""),Triple("123","numbers",""),Triple(if(inkExpanded)"全/半"else"半/全","ink_toggle",""),Triple("","space","space"),Triple("中/英","language",""),Triple("","enter","enter")).forEach {(label,id,icon)->
            val key=ui.actionKey(label,id,icon);row.addView(key,LinearLayout.LayoutParams(0,ui.dp(48),if(id=="space")1.6f else 1f))
            if(id=="ink_toggle")key.setOnLongClickListener {showInkColors();true}
        };box.addView(row)
        status.setOnClickListener {showInkColors()};status.contentDescription="手写状态，点击设置笔迹颜色"
        ink.ready(lang){ready->if(ticket==inkRevision)status.text=if(ready)"${if(lang=="zh-Hans")"中文"else"English"}手写 · 笔迹颜色"else"请在设置 → 手写下载语言模型"}
    }
    private fun showInkColors(){val ui=root?:return
        cancelInkRequest();inkRevision++;writer.finish();ui.resetGhosts();val box=ui.panel("笔迹颜色","ink_color",300)
        val initial=ThemeTokens.color(prefs.text("inkColor"))?.toInt()?:ui.theme.label.toInt()
        val values=intArrayOf(android.graphics.Color.red(initial),android.graphics.Color.green(initial),android.graphics.Color.blue(initial))
        val preview=ui.label("写下你的颜色",24f).apply {gravity=Gravity.CENTER;setTextColor(initial)};box.addView(preview,LinearLayout.LayoutParams(-1,ui.dp(60)))
        val channels=listOf("红","绿","蓝")
        channels.forEachIndexed {index,name->
            val row=LinearLayout(this);val label=ui.label("$name · "+values[index],12f);row.addView(label,LinearLayout.LayoutParams(ui.dp(75),-1))
            row.addView(SeekBar(this).apply {max=255;progress=values[index];setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onStartTrackingTouch(s:SeekBar){}
                override fun onStopTrackingTouch(s:SeekBar){}
                override fun onProgressChanged(s:SeekBar,v:Int,from:Boolean){if(from){values[index]=v;label.text="$name · $v";preview.setTextColor(android.graphics.Color.rgb(values[0],values[1],values[2]))}}
            })},LinearLayout.LayoutParams(0,-1,1f));box.addView(row,LinearLayout.LayoutParams(-1,ui.dp(45)))
        }
        box.addView(ui.button("跟随主题"){prefs.put("inkColor","auto");showInk()},LinearLayout.LayoutParams(-1,ui.dp(44)))
        box.addView(ui.button("完成"){prefs.put("inkColor","#%06X".format(android.graphics.Color.rgb(values[0],values[1],values[2]) and 0xffffff));showInk()},LinearLayout.LayoutParams(-1,ui.dp(44)))
    }
}
