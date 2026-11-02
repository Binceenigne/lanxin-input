package me.djyx.modularime.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.LinearLayout
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.AssistantPreferences
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.handwriting.InkProvider
import android.view.inputmethod.ExtractedTextRequest

/** Isolated, explicitly labelled playback. No cloud client, recorder, personal store or learning. */
class NativeFeatureDemo(
    private val context:Context,sourcePrefs:AppPrefs,feedback:Feedback,val generation:Int,
    private val editor:()->EditorInfo?,private val connection:()->InputConnection?,
    private val valid:()->Boolean,private val state:(State)->Unit,private val closed:()->Unit
) {
    data class State(val active:Boolean,val feature:String,val status:String,val stepIndex:Int,val stepCount:Int,val completed:Boolean=false,
        val stepMessage:String="",val stepPhase:String="",val stepStartedAt:Long=0,val stepDurationMs:Long=0)
    private data class Step(val message:String,val run:(()->Unit)->Unit)
    private data class EditorOwner(val pkg:String,val field:Int,val type:Int,val options:Int,val privateOptions:String?)
    private val handler=Handler(Looper.getMainLooper())
    private val memory=DemoPreferences(sourcePrefs.raw.all)
    private val demoContext=object:ContextWrapper(context){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=memory}
    private val prefs=AppPrefs(demoContext)
    val keyboard=KeyboardRoot(demoContext,prefs,feedback,::action)
    private val caption=NativeDemoStepCaption(keyboard)
    private val pointer=Pointer(context)
    val view:View=object:FrameLayout(context){
        override fun onMeasure(widthSpec:Int,heightSpec:Int){
            // A MATCH_PARENT pointer must not contribute the entire AT_MOST window
            // height to a wrap-content IME. Its only size is the measured keyboard.
            keyboard.measure(ViewGroup.getChildMeasureSpec(widthSpec,0,-1),ViewGroup.getChildMeasureSpec(heightSpec,0,-2))
            setMeasuredDimension(resolveSize(keyboard.measuredWidth,widthSpec),resolveSize(keyboard.measuredHeight,heightSpec))
            // Full-screen handwriting covers the App's WebView. Keep the same live
            // explanation inside this native overlay without increasing IME height.
            caption.visibility=if(active&&keyboard.measuredHeight>resources.displayMetrics.heightPixels-keyboard.dp(300))View.VISIBLE else View.GONE
            if(caption.visibility==View.VISIBLE)caption.measure(View.MeasureSpec.makeMeasureSpec((measuredWidth-keyboard.dp(24)).coerceAtLeast(1),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(measuredHeight,View.MeasureSpec.AT_MOST))
            pointer.measure(View.MeasureSpec.makeMeasureSpec(measuredWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(measuredHeight,View.MeasureSpec.EXACTLY))
        }
        override fun dispatchTouchEvent(event:MotionEvent):Boolean {
            if(active){stop("已停止演示，可重新播放");return true}
            return false
        }
    }.apply {addView(keyboard,FrameLayout.LayoutParams(-1,-2));addView(caption,FrameLayout.LayoutParams(-1,-2).apply {setMargins(keyboard.dp(12),keyboard.dp(10),keyboard.dp(12),0)});addView(pointer,FrameLayout.LayoutParams(-1,-1))}
    var active=false;private set
    private var feature=""
    private var owner:InputConnection?=null
    private var ownerEditor:EditorOwner?=null
    private var cleaning=false
    private val writer=CommitController {if((cleaning&&canCleanup())||owns())owner else null}
    private val engine=RimeEngine(context.applicationContext)
    private var frame=EngineFrame()
    private var chinese=false
    private var pending=0
    private var ready=false
    private var serial=0L
    private var index=0
    private var steps=emptyList<Step>()
    private var stepMessage=""
    private var stepPhase=""
    private var stepStartedAt=0L
    private var stepDurationMs=0L
    private var held:View?=null
    private var downTime=0L
    private var suggestion=""
    private var panel:AiPanel?=null
    private var scene="reply"
    private var defaultScene="reply"
    private var panelRun=0L
    private var slowGeneration=false
    private var generated=""
    private var replaceSource=""
    private var promptMode=false
    private var prompt=""
    private var demoThinking="low"
    private var demoTargetLanguage="en"
    private var demoHostOutput=false
    private var demoStreaming=false
    private var promptBar:AssistantPromptEditor?=null
    private var voicePanel:VoicePanel?=null
    private var demoLanguage="keyboard"
    private var expectedAction:String?=null
    private var controlReached=false
    private var voiceStarted=false
    private var voiceCancelled=false
    private var inkCanvas:InkCanvas?=null
    private val ink=InkProvider()
    private var inkTicket=0L
    private var inkSettled=false
    private var inkWords=emptyList<String>()
    private var inkNotice=""
    private var inkStatus:TextView?=null
    private var inkFull=false
    private var voice:HoldVoiceOverlay?=null
    private var closing=false
    private fun editorOwner(info:EditorInfo)=EditorOwner(info.packageName.orEmpty(),info.fieldId,info.inputType,info.imeOptions,info.privateImeOptions)
    /** A stop generation may already be revoked; cleanup still belongs only to this exact editor. */
    private fun canCleanup():Boolean {
        val info=editor()?:return false
        return owner!=null&&connection()===owner&&editorOwner(info)==ownerEditor&&
            NativeDemoScope.allows(context.packageName,info.packageName.orEmpty(),info.privateImeOptions,info.inputType,info.imeOptions)
    }
    private fun owns()=active&&!closing&&valid()&&canCleanup()
    fun play(feature:String):Boolean {
        check(Looper.myLooper()==Looper.getMainLooper())
        if(active||closing||feature !in NativeDemoScope.features)return false
        val info=editor()?:return false
        owner=connection()?:return false;ownerEditor=editorOwner(info);this.feature=feature;active=true
        if(!owns()){active=false;owner=null;return false}
        serial++;index=0;steps=script(feature)
        keyboard.featureAvailability={true} // Demo controls are usable; no model readiness is fabricated.
        keyboard.onGlobalInkStarted={canvas->inkCanvas=canvas;inkWords=emptyList();inkSettled=false}
        keyboard.onGlobalInkStrokes={canvas,strokes->recognizeInk(canvas,strokes)}
        keyboard.onGlobalInkFinished={keyboard.endGlobalInk();inkCanvas=null}
        // setInputView and this call share the main-thread transaction. Publish active
        // only after replacing KeyboardRoot's constructor placeholder with real rows.
        chinese=false;frame=EngineFrame();keyboard.keyboard(InputMode.EN26);keyboard.frame(frame);demoCaption()
        emit("准备演示，仅使用下方专用测试框")
        post(500,::next)
        return true
    }
    fun cursor(info:CursorAnchorInfo?){if(active)keyboard.completionCursor(info)}
    fun stop(message:String="演示已停止")=finish(false,message)
    fun dispose(){if(active)stop()else if(!closing){closing=true;handler.removeCallbacksAndMessages(null);ink.close();engine.close();keyboard.dispose()}}
    private fun finish(completed:Boolean,message:String){
        if(closing||!active)return
        closing=true;serial++;handler.removeCallbacksAndMessages(null)
        // Revoke normal actions first, then let CommitController verify and discard only its
        // unaccepted preview while the exact marked owner is still attached. Formal commits
        // have already relinquished ghost ownership and are never cleared here.
        val discarded=if(canCleanup()){
            cleaning=true
            try {runCatching {writer.discardGhost()}.getOrDefault(false)}finally {cleaning=false}
        }else true
        active=false;caption.visibility=View.GONE
        held?.let {dispatch(it,MotionEvent.ACTION_CANCEL,it.width/2f,it.height/2f)};held=null
        voice?.let(keyboard.overlay::remove);voice=null
        pointer.show=false;keyboard.completionPreview("");keyboard.clearAi();keyboard.setGhostAvailable(false)
        // Rime preedit is drawn only in this private view; closing its session never commits it.
        frame=EngineFrame();keyboard.frame(frame)
        writer.forget();ink.close();engine.close();keyboard.dispose()
        val finalMessage=if(discarded)message else "$message；测试框未接受预览撤销，请检查文字"
        state(State(false,feature,"预设演示 · 不联网 · $finalMessage",if(completed)steps.size else (index-1).coerceAtLeast(0),steps.size,completed));closed()
    }
    private fun emit(message:String){
        caption.bind(stepMessage,index,steps.size,stepPhase,stepStartedAt,stepDurationMs)
        state(State(active,feature,"预设演示 · 不联网 · $message",(index-1).coerceAtLeast(0),steps.size,
            stepMessage=stepMessage,stepPhase=stepPhase,stepStartedAt=stepStartedAt,stepDurationMs=stepDurationMs))
    }
    private fun post(delay:Long,block:()->Unit){
        val ticket=serial
        handler.postDelayed({if(ticket==serial&&active){if(owns())block()else stop("输入位置已变化，已安全停止")}},delay)
    }
    private fun next(){
        if(index>=steps.size){finish(true,"演示完成，可重新播放或继续设置");return}
        val step=steps[index++]
        stepMessage=step.message;stepPhase="action";stepStartedAt=System.currentTimeMillis();stepDurationMs=0;emit(step.message)
        var advanced=false
        step.run {
            // A model/animation may finish asynchronously. Never pretend it completed
            // on a fixed timer, nor let duplicate callbacks start overlapping steps.
            if(!owns()||advanced)return@run
            advanced=true;stepPhase="observe";stepStartedAt=System.currentTimeMillis();stepDurationMs=1800;emit(step.message)
            post(stepDurationMs,::next)
        }
    }
    private fun waitFor(message:String,condition:()->Boolean,done:()->Unit){
        val start=SystemClock.uptimeMillis()
        fun check(){if(condition())done()else if(SystemClock.uptimeMillis()-start>=10000)stop(message)else post(80,::check)}
        check()
    }
    private fun reset(text:String,zh:Boolean,done:()->Unit){
        panelRun++;ink.cancel();inkTicket++;inkCanvas=null;inkWords=emptyList();inkStatus=null;promptMode=false;prompt="";generated="";replaceSource="";voiceStarted=false;voiceCancelled=false
        demoThinking="low";demoTargetLanguage="en";demoHostOutput=false;demoStreaming=false
        prefs.raw.edit().putString("bottomMode","system").putString("touchpadLocation","space").putString("touchpadMode","follow").putBoolean("spaceTouchpad",true).putBoolean("touchpadEdgeRepeat",false).putBoolean("doubleSwipeDeleteAll",false).putBoolean("globalHandwriting",false).putBoolean("aiInputMode",false).apply()
        writer.discardGhost();writer.selectionMode(false);selecting=false;keyboard.setKeywordEntry(""){};keyboard.endGlobalInk();keyboard.completionPreview("");keyboard.clearAi();keyboard.setGhostAvailable(false);suggestion="";panel=null
        if(!writer.clearEditor()){stop("测试框未提供完整文本，未执行演示");return}
        if(text.isNotEmpty()&&!writer.commitChecked(text)){stop("测试框未接收演示文字");return}
        chinese=zh;frame=EngineFrame();keyboard.keyboard(if(zh)InputMode.ZH26 else InputMode.EN26);keyboard.frame(frame);demoCaption()
        if(!zh){engine.finish();ready=false;post(180,done);return}
        ready=false;pending++
        engine.start(SessionStamp(generation.toLong(),0),InputMode.ZH26,learn=false,reset=false){result->
            if(!owns())return@start
            pending--;result.onSuccess {ready=true;publish(it);done()}.onFailure {stop("本机拼音资源未就绪，不能演示真实候选")}
        }
        waitFor("本机拼音资源未响应，演示已停止",{ready||pending==0}){}
    }
    private fun command(op:Int,value:Int=0,done:()->Unit={}){
        if(!ready){stop("本机拼音尚未就绪，未放入示例候选");return}
        pending++
        engine.command(SessionStamp(generation.toLong(),0),op,value){result->
            if(!owns())return@command
            pending--;result.onSuccess {publish(it);done()}.onFailure {stop("本机拼音未完成此步，演示已停止")}
        }
    }
    private fun publish(value:EngineFrame){
        if(value.commit.isNotEmpty()&&!writer.commitChecked(value.commit)){stop("测试框未接收拼音上屏");return}
        frame=value.copy(commit="",candidateVersion=frame.candidateVersion+1);keyboard.frame(frame)
    }
    private fun text()=if(owns())owner?.getExtractedText(ExtractedTextRequest(),0)?.text?.toString().orEmpty()else ""
    private fun checked(ok:Boolean,message:String,done:()->Unit){if(ok)done()else stop("$message；未模拟成功结果")}
    private fun expect(id:String,operation:(()->Unit)->Unit,done:()->Unit){
        expectedAction=id;controlReached=false
        operation {val reached=controlReached;expectedAction=null;checked(reached,"原生控件没有触发预期操作",done)}
    }
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList()
    private fun visible(target:View):Boolean {var current:View?=target;while(current!=null){if(current.visibility!=View.VISIBLE)return false;current=current.parent as? View};return target.isEnabled}
    private fun findKey(id:String)=descendants(keyboard).filterIsInstance<KeyView>().firstOrNull {it.spec.action==id&&visible(it)}
    private fun findText(text:String)=descendants(keyboard).filterIsInstance<TextView>().firstOrNull {it.text.toString()==text&&visible(it)}
    private fun findTag(tag:String)=descendants(keyboard).firstOrNull {it.tag==tag&&visible(it)}
    private fun localCenter(parent:ViewGroup,child:View):Pair<Float,Float>{val rect=android.graphics.Rect(0,0,child.width,child.height);parent.offsetDescendantRectToMyCoords(child,rect);return rect.exactCenterX() to rect.exactCenterY()}
    private fun tapTag(tag:String,done:()->Unit){val target=findTag(tag);if(target==null)stop("未找到演示选项")else touch(target,70,done)}
    private fun tapKey(id:String,done:()->Unit){val key=findKey(id);if(key==null){stop("当前演示键位不可用");return};touch(key,70,done)}
    private fun tapText(text:String,done:()->Unit){
        var target:View=findText(text)?:run {stop("当前演示操作不可用");return}
        // Grouped icon tabs own the click on their container. Replay the real touch target,
        // rather than dispatching directly to a non-clickable inner label.
        while(!target.isClickable&&target.parent is View&&target.parent!==keyboard)target=target.parent as View
        if(!target.isClickable){stop("当前演示操作不可用");return};touch(target,70,done)
    }
    private fun touch(target:View,hold:Long,done:()->Unit){
        settleLayout()
        held=target;downTime=SystemClock.uptimeMillis();movePointer(target,target.width/2f,target.height/2f)
        dispatch(target,MotionEvent.ACTION_DOWN,target.width/2f,target.height/2f)
        post(hold){dispatch(target,MotionEvent.ACTION_UP,target.width/2f,target.height/2f);held=null;post(140){pointer.show=false;done()}}
    }
    private fun drag(target:View,dx:Float,dy:Float,hold:Long=0,done:()->Unit){
        settleLayout()
        held=target;downTime=SystemClock.uptimeMillis();val sx=target.width/2f;val sy=target.height/2f
        movePointer(target,sx,sy);dispatch(target,MotionEvent.ACTION_DOWN,sx,sy)
        post(hold){
            fun move(step:Int){
                val x=sx+dx*step/8f;val y=sy+dy*step/8f
                movePointer(target,x,y);dispatch(target,MotionEvent.ACTION_MOVE,x,y)
                if(step<8)post(32){move(step+1)}else post(140){dispatch(target,MotionEvent.ACTION_UP,x,y);held=null;pointer.show=false;done()}
            };move(1)
        }
    }
    private fun path(target:View,points:List<Pair<Float,Float>>,before:Long=0,after:Long=140,done:()->Unit){
        settleLayout()
        val first=points.first();held=target;downTime=SystemClock.uptimeMillis();movePointer(target,first.first,first.second);dispatch(target,MotionEvent.ACTION_DOWN,first.first,first.second)
        fun move(at:Int){
            if(at>=points.size){val last=points.last();post(after){dispatch(target,MotionEvent.ACTION_UP,last.first,last.second);held=null;pointer.show=false;done()};return}
            val point=points[at];movePointer(target,point.first,point.second);dispatch(target,MotionEvent.ACTION_MOVE,point.first,point.second);post(32){move(at+1)}
        };post(before+32){move(1)}
    }
    /** Detached instrumentation views need the same geometry pass the IME window supplies. */
    private fun settleLayout(){if(!view.isAttachedToWindow){val width=view.width.takeIf {it>0}?:keyboard.dp(360);view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(context.resources.displayMetrics.heightPixels.coerceAtLeast(keyboard.dp(900)),View.MeasureSpec.AT_MOST));view.layout(0,0,view.measuredWidth,view.measuredHeight)}}
    private fun movePointer(target:View,x:Float,y:Float){
        val targetAt=IntArray(2);val rootAt=IntArray(2);target.getLocationOnScreen(targetAt);view.getLocationOnScreen(rootAt)
        pointer.color=keyboard.theme.accent.toInt();pointer.xPoint=targetAt[0]-rootAt[0]+x;pointer.yPoint=targetAt[1]-rootAt[1]+y;pointer.show=true
    }
    private fun dispatch(target:View,action:Int,x:Float,y:Float){val event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,x,y,0);try{target.dispatchTouchEvent(event)}finally{event.recycle()}}
    private fun typeLetters(text:String,done:()->Unit){
        fun letter(at:Int){if(at>=text.length){waitFor("本机候选未返回，演示已停止",{pending==0},done);return};tapKey(text[at].toString()){post(100){letter(at+1)}}}
        letter(0)
    }
    private fun showSuggestion(text:String,kind:String){
        suggestion=text
        if(kind=="completion"){
            writer.discardGhost()
            if(!writer.ghost(text)){stop("测试框不能安全显示灰色预览");return}
            keyboard.completionPreview(text);keyboard.setGhostAvailable(true);demoCaption()
        }else keyboard.aiText("演示 · $text",true,kind)
    }
    // The enclosing tutorial already labels presets. Keep the real suggestion corner
    // clear until the demonstrated feature actually has a suggestion to show.
    private fun demoCaption(){keyboard.clearAi()}
    private fun clearSuggestion(){suggestion="";keyboard.completionPreview("");keyboard.setGhostAvailable(false);demoCaption()}
    private fun openPanel(scene:String=defaultScene){
        panelRun++
        chinese=false;engine.finish();ready=false
        this.scene=scene;promptMode=false
        promptBar=null;keyboard.assistantEditor(null)
        panel=AiPanel(keyboard,scene,::openPanel,::action)
        panel?.status("预设演示 · 不联网、不截屏；这里仅展示原生操作")
        if(scene=="proofread")panel?.options(AssistantPreferences.defaultScenes.map {it.id to it.name},"natural","选择情景，预览后采用",{action("ai_process")})
        if(scene=="translate")panel?.options(AssistantPreferences.languages.toList(),"en","选择语言后直接写入，首格为默认",{action("ai_process")})
    }
    private fun showTools(){panel=null;keyboard.grid("工具 · 演示","menu",Layouts.actions.filterKeys {it!="menu"}.map {it.value to it.key},4)}
    private fun showPrompt(){
        panelRun++;panel=null;promptMode=true;prompt="";chinese=false;engine.finish();ready=false
        promptBar=AssistantPromptEditor(keyboard){}
        keyboard.assistantEditor(promptBar);keyboard.keyboard(InputMode.EN26,enter="↵");keyboard.frame(EngineFrame());renderPrompt()
    }
    private fun thinkingTitle(value:String)=when(value){"disabled"->"不思考";"medium"->"适中";"high"->"深度思考";else->"轻思考"}
    private fun renderPrompt(){promptBar?.let {bar->bar.editor.setText(prompt);bar.editor.setSelection(prompt.length);bar.bind(if(scene=="translate")AssistantPreferences.languages[demoTargetLanguage]?:"英语"else thinkingTitle(demoThinking),true)}}
    private fun promptOptions(){
        val translating=scene=="translate"
        val options=if(translating)AssistantPreferences.languages else linkedMapOf("disabled" to "不思考","low" to "轻思考","medium" to "适中","high" to "深度思考")
        fun restore(){keyboard.keyboard(InputMode.EN26,enter="↵");keyboard.frame(EngineFrame());renderPrompt()}
        AssistantChoicePanel.show(keyboard,if(translating)"翻译为"else"思考深度",options,if(translating)demoTargetLanguage else demoThinking,::restore){
            if(translating)demoTargetLanguage=it else demoThinking=it;restore()
        }
    }
    /** Clearly labelled, local preset chunks demonstrate timing, never a provider response. */
    private fun streamPreset(replace:Boolean=false){
        val turn=++panelRun
        generated=if(scene=="translate")"Hello, world."else"这是直接写入测试框的固定演示文字。"
        if(replace){val target=writer.textTarget();if(target==null||!writer.prepareStreamReplacement(target)){stop("练习原文已变化");return}}
        demoStreaming=true;promptBar?.bind(if(scene=="translate")"英语"else thinkingTitle(demoThinking),true,"演示：思考中…")
        panel?.setBusy(true);panel?.status("预设演示：思考中…不请求翻译服务")
        var at=0
        fun chunk(){
            if(turn!=panelRun)return
            if(at>=generated.length){writer.finishStream();demoStreaming=false;panel?.setBusy(false);panel?.status("固定示例已写入测试框");promptBar?.bind(if(scene=="translate")"英语"else thinkingTitle(demoThinking),true,"演示完成 · 已写入测试框");return}
            val end=(at+4).coerceAtMost(generated.length)
            if(!writer.stream(generated.substring(0,end))){stop("测试框未接收演示片段");return}
            at=end;promptBar?.bind(if(scene=="translate")"英语"else thinkingTitle(demoThinking),true,"演示：逐段写入测试框…");post(220,::chunk)
        }
        post(700,::chunk)
    }
    private fun beginGeneration(){
        if(scene=="translate"&&!promptMode){streamPreset(replace=true);return}
        val turn=++panelRun
        panel?.setBusy(true)
        generated=when(scene){"write"->"这是用于说明写作采用操作的固定演示文字。";"proofread"->"这句话表达得更清楚。";"translate"->"Hello, world.";else->"这是用于说明回复采用操作的固定演示文字。"}
        replaceSource=if(scene in setOf("proofread","translate"))text()else ""
        panel?.prepare(1){
            if(!owns())return@prepare
            val accepted=if(replaceSource.isNotEmpty())writer.replaceTail(replaceSource,generated)else writer.commitChecked(generated)
            if(accepted){panelRun++;keyboard.keyboard(InputMode.EN26);keyboard.frame(EngineFrame());demoCaption();panel=null}else stop("测试框未接收演示采用")
        }
        panel?.status("预设演示 · 固定示例过程，不是云端生成结果")
        panel?.result(0,"预设示例正在展示，尚不可采用…",false)
        post(if(slowGeneration)3500 else 500){if(turn==panelRun){panel?.setBusy(false);panel?.result(0,generated,true);panel?.status("预设演示 · 固定示例，点按只写入本 App 测试框")}}
        slowGeneration=false
    }
    private fun showVoice(){
        panel=null;voicePanel=VoicePanel(keyboard,{demoLanguage},{demoLanguage=it},{voicePanel?.began();voicePanel?.status("演示按钮状态 · 麦克风未启用，也不产生识别结果")},{voicePanel?.ended();voicePanel?.status("演示已停止 · 没有录音或识别结果")},stopAssistant={voicePanel?.idle("演示已停止 · 正式写作会保留已写入正文")})
        voicePanel?.status("预设演示 · 不开启麦克风，仅说明语义分流")
    }
    private fun showInk(full:Boolean){
        ink.cancel();inkTicket++;inkWords=emptyList();inkSettled=false;inkNotice="";panel=null;inkFull=full
        val box=keyboard.panel("手写 · 预设演示","ink",if(full)64 else keyboard.keyboardHeight())
        inkStatus=keyboard.label("演示轨迹 · 只使用已下载模型，不会下载或伪造结果",12f)
        box.addView(inkStatus,LinearLayout.LayoutParams(-1,keyboard.dp(24)))
        lateinit var canvas:InkCanvas
        canvas=InkCanvas(demoContext,prefs.inkColor(),{},prefs.flag("animations",true)){recognizeInk(canvas,it)}
        inkCanvas=canvas
        if(full)keyboard.fullscreenInk(canvas)else box.addView(canvas,LinearLayout.LayoutParams(-1,0,1f))
    }
    private fun recognizeInk(canvas:InkCanvas,strokes:List<List<InkProvider.Point>>){
        ink.cancel();val ticket=++inkTicket;inkSettled=false
        if(strokes.isEmpty())return
        post(400){
            if(inkCanvas!==canvas||ticket!=inkTicket)return@post
            ink.ready("zh-Hans"){available->
                if(!owns()||inkCanvas!==canvas||ticket!=inkTicket)return@ready
                if(!available){inkSettled=true;inkWords=emptyList();inkNotice="手写模型未下载：仅展示真实轨迹，没有识别结果";inkStatus?.text=inkNotice;emit(inkNotice);return@ready}
                ink.recognize(strokes,"zh-Hans"){words,error->
                    if(!owns()||inkCanvas!==canvas||ticket!=inkTicket)return@recognize
                    inkSettled=true;inkWords=words;inkNotice=error?:if(words.isEmpty())"本机未识别到候选，没有放入示例结果"else"真实本机手写候选，可点按采用"
                    inkStatus?.text=inkNotice;emit(inkNotice)
                    if(words.isNotEmpty())keyboard.candidateOnly(words){word->
                        if(!owns()||word !in inkWords)return@candidateOnly
                        val inPanel=keyboard.panel=="ink"
                        if(promptMode)prompt+=word else if(!writer.commitChecked(word)){stop("测试框未接收真实手写候选");return@candidateOnly}
                        keyboard.endGlobalInk();inkCanvas=null
                        when {
                            promptMode->{keyboard.keyboard(InputMode.EN26,enter="↵");keyboard.frame(EngineFrame());renderPrompt()}
                            // candidateOnly owns the fixed top slot while choices are visible.
                            // Return it to the appropriate real controls once a word is accepted.
                            inPanel->showInk(inkFull)
                            else->{keyboard.inkToolbar();demoCaption()}
                        }
                    }
                }
            }
        }
    }
    private fun waitInk(done:()->Unit){
        val start=SystemClock.uptimeMillis()
        fun check(){if(inkSettled)done()else if(SystemClock.uptimeMillis()-start>=7000){ink.cancel();inkSettled=true;inkWords=emptyList();inkNotice="本机识别未及时返回，仅展示轨迹，没有放入结果";inkStatus?.text=inkNotice;emit(inkNotice);done()}else post(100,::check)}
        check()
    }
    private fun action(id:String){
        if(!owns())return
        expectedAction?.let {if(id==it||id.startsWith("$it:"))controlReached=true}
        when {
            id=="ai_refresh"->{showSuggestion("公园散步，晒晒太阳。","completion")}
            id=="accept_ai"->{if(!writer.acceptGhost()){stop("测试框未接受演示预览");return};clearSuggestion()}
            id=="accept_spelling"->{command(4){if(writer.commitChecked(suggestion))clearSuggestion()else stop("测试框未接收演示采用")}}
            id=="accept_phrase"->{if(writer.commitChecked(suggestion))clearSuggestion()else stop("测试框未接收演示联想")}
            id=="menu"->showTools()
            id=="ai_key"||id=="ai"->openPanel()
            id=="ai_default"->{DefaultScenarioPanel(keyboard,defaultScene){defaultScene=it;openPanel(it)}}
            id=="ai_prompt"||id=="ai_quick_translate"->showPrompt()
            id=="ai_prompt_cancel"->openPanel(scene)
            id=="ai_prompt_clear"->{prompt="";renderPrompt()}
            id=="ai_prompt_option"->promptOptions()
            id=="ai_prompt_send"->{if(demoHostOutput||scene=="translate")streamPreset()else {openPanel(scene);beginGeneration()}}
            id=="enter"&&promptMode->{prompt+="\n";renderPrompt()}
            id=="ai_process"->beginGeneration()
            id=="ai_capture"->{keyboard.collapseForCapture {if(owns()){openPanel("reply");beginGeneration()}}}
            id=="ai_stop"->{panelRun++;generated="";panel?.setBusy(false);panel?.prepare(0){};panel?.status("预设演示已停止，没有采用尚未完成的文字")}
            id.startsWith("ai_settings")->panel?.status("设置按钮已触发；正式使用会进入应用设置，本演示保持在测试框")
            id=="ai_mode"->{prefs.put("aiInputMode",!prefs.flag("aiInputMode"));keyboard.keyboard(if(chinese)InputMode.ZH26 else InputMode.EN26);keyboard.frame(frame);demoCaption()}
            id=="back_panel"->{panelRun++;promptMode=false;promptBar=null;keyboard.assistantEditor(null);ink.cancel();inkTicket++;inkCanvas=null;keyboard.endGlobalInk();keyboard.keyboard(InputMode.EN26);keyboard.frame(EngineFrame());demoCaption();panel=null}
            id=="layout"->keyboard.inputModes()
            id=="ink_full"->showInk(true)
            id=="ink_half"||id=="ink"->showInk(false)
            id=="voice"->showVoice()
            id=="edit"->keyboard.editPad(selecting)
            id=="select"->{selecting=!selecting;writer.selectionMode(selecting);keyboard.updateSelection(selecting)}
            id in setOf("left","right","up","down")->{writer.move(when(id){"left"->android.view.KeyEvent.KEYCODE_DPAD_LEFT;"right"->android.view.KeyEvent.KEYCODE_DPAD_RIGHT;"up"->android.view.KeyEvent.KEYCODE_DPAD_UP;else->android.view.KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            id in setOf("copy","paste","cut","select_all")->emit("已触摸原生编辑按钮；演示不改动系统剪贴板")
            id.startsWith("space_tap:")->{if(promptMode){prompt+=" ";renderPrompt()}else writer.commitTapSpace(id.substringAfter(':').toLongOrNull()?:return)}
            id.startsWith("cursor_space_select_begin:")->{writer.consumeTapSpace(id.substringAfter(':').toLongOrNull()?:return);selecting=true;writer.selectionMode(true)}
            id=="cursor_begin"->{selecting=false;writer.selectionMode(false)}
            id=="cursor_select_begin"->{selecting=true;writer.selectionMode(true)}
            id in setOf("cursor_left","cursor_right","cursor_up","cursor_down")->{writer.move(when(id){"cursor_left"->android.view.KeyEvent.KEYCODE_DPAD_LEFT;"cursor_right"->android.view.KeyEvent.KEYCODE_DPAD_RIGHT;"cursor_up"->android.view.KeyEvent.KEYCODE_DPAD_UP;else->android.view.KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            id=="cursor_end"->{selecting=false;writer.selectionMode(false)}
            id=="backspace"->{if(promptMode){prompt=prompt.dropLast(1);renderPrompt()}else if(writer.hasGhost){writer.discardGhost();clearSuggestion()}else if(chinese&&frame.raw.isNotEmpty())command(1,0xff08)else writer.delete()}
            id=="gesture_clear_preedit"->{if(chinese)command(4)}
            id=="gesture_delete_all"->{if(prefs.flag("doubleSwipeDeleteAll")){if(chinese&&frame.raw.isNotEmpty())command(4){writer.clearEditor()}else writer.clearEditor()}}
            id=="hold_voice_start"->{voiceStarted=true;val area=keyboard.getChildAt(2);voice=HoldVoiceOverlay(keyboard).also {overlay->overlay.status("演示：按住语音手势，未开启麦克风");overlay.measure(View.MeasureSpec.makeMeasureSpec(area.width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(area.height,View.MeasureSpec.EXACTLY));overlay.layout(area.left,area.top,area.right,area.bottom);keyboard.overlay.add(overlay)}}
            id=="hold_voice_cancel_on"->voice?.state(true)
            id=="hold_voice_cancel_off"->voice?.state(false)
            id.startsWith("hold_voice_")->{if(id.endsWith("end")||id.endsWith("cancel")){voiceCancelled=id.endsWith("cancel");voice?.let(keyboard.overlay::remove);voice=null}}
            id.startsWith("literal:")->{if(promptMode){prompt+=id.substringAfter(':');renderPrompt()}else writer.commitChecked(id.substringAfter(':'))}
            id.startsWith("candidate:")->{val parts=id.split(':');val version=parts.getOrNull(1)?.toLongOrNull();val index=parts.getOrNull(2)?.toIntOrNull();if(version==frame.candidateVersion&&frame.candidates.any {it.index==index})command(2,index?:return)}
            id.length==1&&id[0] in 'a'..'z'->{if(promptMode){prompt+=id;renderPrompt()}else if(chinese)command(1,id[0].code)else writer.commitChecked(id)}
        }
    }
    private var selecting=false
    private fun script(feature:String):List<Step> {
        val result=mutableListOf<Step>()
        fun step(message:String,run:(()->Unit)->Unit){result.add(Step(message,run))}
        fun completion(){
            step("放入预设练习文字"){reset("今天想去",false,it)}
            step("显示明确标注的灰色示例，尚未写入测试框"){done->showSuggestion("湖边走走，看看风景。","completion");checked(text()=="今天想去"&&writer.hasGhost,"预览提前写入测试框",done)}
            step("长按铅笔键，刷新另一条预设示例"){done->expect("ai_refresh",{next->findKey("enter")?.let {touch(it,620,next)}?:stop("未找到采用键")},done)}
            step("点铅笔键，实际采用灰色预览"){done->expect("accept_ai",{tapKey("enter",it)}){checked(text()=="今天想去公园散步，晒晒太阳。"&&!writer.hasGhost,"未采用预览",done)}}
            step("再次显示预览，用退格舍弃；外设 Tab 属另一套快捷键"){done->showSuggestion("顺便喝杯茶。","completion");post(500){tapKey("backspace"){checked(!writer.hasGhost&&text()=="今天想去公园散步，晒晒太阳。","退格未安全舍弃预览",done)}}}
        }
        fun spell(){
            step("启用独立、无学习的真实拼音会话"){reset("",true,it)}
            step("自动点按真实字母键；候选由本机 Rime 解码"){typeLetters("shebgqi",it)}
            step("右上展示已标注的拼写建议示例，不冒充云端结果"){done->if(frame.candidates.isEmpty())stop("真实本地候选为空，未伪造候选")else {showSuggestion("生气","spell");post(500,done)}}
            step("点击右上建议，清除拼写并在测试框采用示例"){done->expect("accept_spelling",{touch(keyboard.ai,70,it)}){waitFor("本机拼音未完成清理，演示已停止",{pending==0&&suggestion.isEmpty()}){checked(text()=="生气"&&frame.raw.isEmpty(),"拼写建议未正确采用",done)}}}
        }
        fun inline(){
            step("预设前文先真正写入测试框"){reset("今天想去",false,it)}
            step("展示右上联想位置，预设示例尚未上屏"){done->showSuggestion("公园散步","inline");checked(text()=="今天想去","联想提前上屏",done)}
            step("自动点按联想，实际追加到测试框"){done->expect("accept_phrase",{touch(keyboard.ai,70,it)}){checked(text()=="今天想去公园散步","联想未追加",done)}}
        }
        fun panel(){
            step("准备演示 AI 键；不会联网或获取录音/截屏许可"){reset("",false,it)}
            step("点按更多键，真实打开工具目录"){done->expect("menu",{tapKey("menu",it)},done)}
            step("点按工具里的 AI，真实打开助手面板"){done->expect("ai",{tapTag("ai",it)}){checked(panel!=null,"未打开助手",done)}}
            listOf("reply" to "回复","write" to "写作","proofread" to "润色","translate" to "翻译").forEach {(id,title)->
                step("切换真实的$title Tab"){done->tapText(title){checked(scene==id&&panel!=null,"场景未切换",done)}}
            }
            step("点设置入口；正式使用会打开 App，本演示留在测试框"){done->expect("ai_settings",{tapText("设置",it)},done)}
            step("返回键盘"){done->expect("back_panel",{tapKey("back_panel",it)}){checked(panel==null&&findKey("space")!=null,"未回到键盘",done)}}
            step("长按更多键半秒，打开当前默认 AI 动作"){done->expect("ai_key",{next->findKey("menu")?.let {touch(it,650,next)}?:stop("未找到更多键")}){checked(panel!=null&&scene==defaultScene,"长按默认动作未打开",done)}}
            step("再次返回，测试框仍没有 AI 文字"){done->tapKey("back_panel"){checked(text().isEmpty(),"未采用的文字进入测试框",done)}}
        }
        fun reply(){
            val example="这是用于说明回复采用操作的固定演示文字。"
            step("准备回复演示；固定示例不是聊天截图或云端结果"){done->reset("",false){openPanel("reply");done()}}
            step("点截屏回复，实际收起原生键盘再返回；不调用系统截屏"){done->expect("ai_capture",{tapText("截屏回复",it)}){waitFor("演示收起未结束",{findText(example)!=null},done)}}
            step("显示一个明确的预设错误区域，用于说明重试"){done->panel?.error(0,"预设错误示意：此步骤没有发送请求");checked(findText("重试")!=null,"错误重试入口未出现",done)}
            step("点击真实重试按钮，重新展示固定示例"){done->expect("ai_capture",{tapText("重试",it)}){waitFor("重试示例未就绪",{findText(example)!=null},done)}}
            step("点结果卡采用，只写入专用测试框"){done->tapText(example){checked(text()==example&&panel==null,"回复采用未完成",done)}}
        }
        fun write(){
            val example="这是用于说明写作采用操作的固定演示文字。"
            step("准备写作演示，指令与聊天正文分开"){done->reset("",false){openPanel("write");done()}}
            step("点输入指令，切换到真实原生输入键盘"){done->expect("ai_prompt",{tapText("输入指令",it)}){checked(promptMode,"未打开指令输入",done)}}
            step("左侧可以选择这次写作的思考深度；先打开选项"){done->expect("ai_prompt_option",{tapTag("assistant_prompt_option",it)}){checked(keyboard.panel=="assistant_choice","未打开思考深度",done)}}
            step("选择深度思考，返回指令栏；原输入框保持不变"){done->tapTag("assistant_choice_high"){checked(demoThinking=="high"&&promptMode&&text().isEmpty(),"思考选项未保留",done)}}
            step("自动输入预设要求；此时不写入聊天框"){done->typeLetters("hello"){checked(prompt=="hello"&&text().isEmpty(),"指令隔离失败",done)}}
            step("删除练习要求后，点空框右侧叉号返回写作面板"){done->expect("ai_prompt_cancel",{next->
                fun erase(){if(prompt.isEmpty())tapTag("assistant_prompt_close",next)else tapKey("backspace"){erase()}}
                erase()
            }){checked(!promptMode&&panel!=null,"空框关闭未完成",done)}}
            step("指令也有语音入口；这里只展示按钮状态，不开启麦克风"){done->tapText("输入指令"){expect("voice",{tapKey("voice",it)}){checked(voicePanel!=null&&text().isEmpty(),"未打开语音指令面板",done)}}}
            step("返回并打开手写指令入口；识别只用真实已下载模型"){done->tapKey("back_panel"){openPanel("write");post(100){tapText("输入指令"){expect("ink",{next->tapKey("menu"){tapTag("ink",next)}}){checked(inkCanvas!=null,"未打开手写指令",done)}}}}}
            step("返回写作，再次输入预设要求"){done->tapKey("back_panel"){openPanel("write");post(100){tapText("输入指令"){typeLetters("hello",done)}}}}
            step("先演示「预览框」输出：点指令栏右侧铅笔，结果只显示在键盘中"){done->expect("ai_prompt_send",{tapTag("assistant_prompt_send",it)}){waitFor("写作示例未就绪",{findText(example)!=null}){checked(text().isEmpty(),"采用前写入聊天框",done)}}}
            step("点卡片采用，指令本身不会成为正文"){done->tapText(example){checked(text()==example,"写作采用未完成",done)}}
            step("再看默认的「输入框」输出：保留原光标，只把要求写进指令栏"){done->reset("原文：",false){demoHostOutput=true;openPanel("write");post(100){tapText("输入指令"){typeLetters("hello"){checked(text()=="原文："&&prompt=="hello","指令抢占原光标",done)}}}}}
            step("点指令栏右侧铅笔，固定教学文字逐段写到原光标"){done->tapTag("assistant_prompt_send"){waitFor("直接写入示例未结束",{!demoStreaming}){checked(text()=="原文：这是直接写入测试框的固定演示文字。"&&panel==null,"直接输出重复或丢失",done)}}}
        }
        fun transform(id:String,title:String,source:String,example:String){
            step("准备$title 的固定练习原文"){done->reset(source,false){openPanel(id);done()}}
            if(id=="proofread")step("润色情景只显示标题；强调色第一项是 AI 键默认，可在设置中编辑和排序"){done->checked(findText("自然润色")!=null&&findText("高情商")!=null,"润色情景未显示",done)}
            if(id=="translate")step("点选英语，先显示思考状态，再把固定译文直接写入练习原文"){done->expect("ai_process",{tapTag("ai_option_en",it)}){waitFor("翻译示例未结束",{!demoStreaming}){checked(text()==example,"翻译未直接替换原文",done)}}}
            else {
                step("选择润色情景，固定示例不会联网"){done->expect("ai_process",{tapTag("ai_option_natural",it)}){waitFor("$title 示例未就绪",{findText(example)!=null}){checked(text()==source,"采用前改写了原文",done)}}}
                step("点结果卡，只替换仍匹配的练习原文"){done->tapText(example){checked(text()==example,"$title 未安全替换原文",done)}}
            }
            if(id=="translate"){
                step("快捷翻译有独立输入栏；原文保留，译文追加到保存的光标"){done->reset("译文：",false){openPanel("translate");post(100){expect("ai_quick_translate",{tapText("快捷翻译",it)}){checked(promptMode,"快捷翻译输入栏未打开",done)}}}}
                step("点指令栏左侧，打开翻译语言菜单"){done->expect("ai_prompt_option",{tapTag("assistant_prompt_option",it)}){checked(keyboard.panel=="assistant_choice","语言菜单未打开",done)}}
                step("选择英语；这是本次翻译的目标语言"){done->tapTag("assistant_choice_en"){checked(demoTargetLanguage=="en"&&promptMode,"翻译语言未返回",done)}}
                step("自动输入固定练习内容；不会写进原输入框"){done->typeLetters("hello"){checked(text()=="译文："&&prompt=="hello","翻译指令隔离失败",done)}}
                step("点右侧铅笔，固定译文逐段追加；回车仅换行"){done->tapTag("assistant_prompt_send"){waitFor("快捷翻译示例未结束",{!demoStreaming}){checked(text()=="译文：Hello, world."&&panel==null,"快捷翻译未写入保存位置",done)}}}
            }
        }
        fun defaults(){
            step("准备演示专用的默认动作，已保存的设置不变"){done->reset("",false){openPanel("reply");done()}}
            listOf("reply" to "回复","write" to "写作","proofread" to "润色","translate" to "翻译").forEach {(id,title)->
                step("打开默认动作并选择$title 卡片"){done->expect("ai_default",{tapText("默认动作",it)}){tapTag("scenario:$id"){checked(defaultScene==id&&scene==id,"默认动作卡片未生效",done)}}}
            }
            step("长按更多键，验证演示自己的默认动作"){done->tapKey("back_panel"){findKey("menu")?.let {touch(it,650){checked(scene=="translate"&&panel!=null&&text().isEmpty(),"默认动作未打开",done)}}?:stop("未找到更多键")}}
        }
        fun stopAi(){
            val source="停止只保留已正式上屏的文字。"
            step("准备一个尚未可采用的固定生成过程"){done->reset(source,false){openPanel("proofread");slowGeneration=true;done()}}
            step("点处理选文，随后点真实停止按钮"){done->tapText("润色选文"){expect("ai_stop",{tapText("停止",it)},done)}}
            step("等待迟到的示例回调，确认不会重新出现可采用结果"){done->post(3600){checked(generated.isEmpty()&&text()==source&&descendants(keyboard).none {it.isEnabled&&it.contentDescription?.startsWith("采用此结果：")==true},"停止后仍有迟到结果",done)}}
        }
        fun aiInput(){
            step("准备演示自己的 AI 输入开关"){reset("今天想去",false,it)}
            step("点真实 AI 输入按钮，开启内存中的演示设置"){done->expect("ai_mode",{tapKey("ai_mode",it)}){checked(prefs.flag("aiInputMode")&&findKey("ai_mode")?.isSelected==true,"AI 输入开关未开启",done)}}
            step("显示预设补全，再点铅笔采用"){done->showSuggestion("公园散步。","completion");tapKey("enter"){checked(text()=="今天想去公园散步。","AI 输入示例未采用",done)}}
            step("再次点 AI 输入按钮关闭；不会修改已保存开关"){done->tapKey("ai_mode"){checked(!prefs.flag("aiInputMode"),"AI 输入开关未关闭",done)}}
        }
        fun keyword(){
            step("启用独立 Rime，演示手动文本关键词入口"){reset("",true,it)}
            step("真实点按 xiaolan，使用实际拼音和候选判定关键词"){typeLetters("xiaolan",it)}
            step("出现带星入口；入口不会自动上屏或自动请求"){done->
                val match=WakeTriggers.text(frame.raw,frame.candidates.map {it.text},listOf(WakeTriggers.Rule("小蓝","write")))
                if(match==null)stop("真实关键词未匹配，未伪造入口")else {keyboard.setKeywordEntry("小蓝 · 演示 AI"){command(4){keyboard.setKeywordEntry(""){};openPanel(match.rule.action)}};checked(text().isEmpty(),"关键词提前上屏",done)}
            }
            step("点真实关键词候选，进入配置的写作动作"){done->val entry=descendants(keyboard).firstOrNull {visible(it)&&it.contentDescription?.startsWith("AI 入口：小蓝")==true};if(entry==null)stop("关键词入口未出现")else touch(entry,70){waitFor("关键词面板未打开",{panel!=null}){checked(scene=="write"&&text().isEmpty(),"关键词未安全分流",done)}}}
        }
        fun voiceWake(){
            step("语音分流用预设文字解释，不录音、不伪造识别"){reset("",false,it)}
            step("点真实语音入口，打开语言和录音控制"){done->expect("voice",{tapKey("voice",it)},done)}
            step("点语言标题，再选普通话"){done->tapText("随键盘"){tapText("普通话"){checked(demoLanguage=="zh","语言控件未切换",done)}}}
            step("点开始和说完，只展示真实控件状态；麦克风始终关闭"){done->tapText("开始录音"){checked(voicePanel?.recording==true,"开始按钮未切换"){tapText("说完了"){checked(voicePanel?.recording==false&&text().isEmpty(),"停止按钮未切换",done)}}}}
            step("预设“小蓝，写一封请假信”经真实语义规则分流到写作"){done->
                val route=WakeTriggers.VoiceSession(WakeTriggers.voiceRules(listOf(WakeTriggers.Rule("小蓝","reply")))).update("小蓝，写一封请假信",true,true)
                if(route !is WakeTriggers.Route.Prompt||route.match.rule.action!="write")stop("语音语义规则未匹配")else {voicePanel?.assistantWork("预设思考中 · 本演示没有网络请求","预设文字：${route.match.prompt}（不是识别结果）");checked(voicePanel?.working==true&&keyboard.panel=="voice"&&text().isEmpty(),"预设要求进入聊天框或等待页被关闭",done)}
            }
            step("同页显示思考与正在写入；正式正文随真实网络增量上屏"){done->voicePanel?.assistantWork("预设正在写入 · 此处仅演示状态，不生成正文");checked(voicePanel?.working==true&&text().isEmpty(),"同页写入状态未保留",done)}
            step("点真实停止按钮回待机，正式使用时保留已写入的正文"){done->tapText("停止"){checked(voicePanel?.working==false&&keyboard.panel=="voice"&&text().isEmpty(),"停止后没有回语音待机",done)}}
            step("普通语音则回正文；这里只说明路由，不产生 STT 输出"){done->val route=WakeTriggers.VoiceSession(emptyList()).update("预设普通语句",true,true);voicePanel?.status("普通语音 → 正文；本演示未录音、未写入任何转写");checked(route is WakeTriggers.Route.Transcribe&&text().isEmpty(),"普通语音路由示意失败",done)}
            step("点返回退出演示；正式写作完成后会留在语音页待机"){done->tapKey("back_panel"){checked(findKey("space")!=null&&text().isEmpty(),"语音返回未完成",done)}}
        }
        fun spaceVoice(){
            val source="按住语音不会插入空格。"
            step("准备真实空格按住手势，麦克风关闭"){reset(source,false,it)}
            step("静止按住空格超过400毫秒，再松手"){done->findKey("space")?.let {touch(it,650){checked(voiceStarted&&voice==null&&!voiceCancelled&&text()==source,"空格按住语音未触发",done)}}?:stop("未找到空格键")}
            step("再次按住400毫秒后向上滑，松手取消"){done->voiceStarted=false;voiceCancelled=false;findKey("space")?.let {space->settleLayout();val x=space.width/2f;val y=space.height/2f;path(space,listOf(x to y,x to y-70*keyboard.d),before=500){checked(voiceStarted&&voiceCancelled&&voice==null&&text()==source,"上滑取消未完成",done)}}?:stop("未找到空格键")}
        }
        fun spaceSelect(){
            val source="这里是空格光标与双击选择的练习文字。"
            step("放入固定文字，准备空格光标演示"){reset(source,false,it)}
            step("小幅拖动空格，实际按位移移动光标"){done->val before=writer.cursorRange();findKey("space")?.let {drag(it,-30*keyboard.d,0f){checked(writer.cursorRange()!=before&&text()==source,"空格拖动未移动光标",done)}}?:stop("未找到空格键")}
            step("双击后拖动，安全撤回本次首击空格并扩展选区"){done->findKey("space")?.let {space->touch(space,50){post(40){drag(space,-42*keyboard.d,0f){checked(writer.selected().isNotEmpty()&&text()==source,"双击选择未撤回自身空格",done)}}}}?:stop("未找到空格键")}
            step("点退格，只删除真实选择的文字"){done->val selected=writer.selected();tapKey("backspace"){checked(selected.isNotEmpty()&&text().length==source.length-selected.length,"选区删除未完成",done)}}
        }
        fun bottomSelect(){
            val source="底栏按住选择的固定练习文字。"
            step("切换演示自己的底栏触摸板，不改保存设置"){done->reset(source,false){prefs.setGesturePreference("touchpadLocation","bottom",true);keyboard.renderAccessory();done()}}
            step("底栏静止按住400毫秒，再拖动扩展选区"){done->val pad=descendants(keyboard).filterIsInstance<CursorTouchpad>().firstOrNull();if(pad==null)stop("未找到底栏触摸板")else drag(pad,-35*keyboard.d,0f,500){checked(writer.selected().isNotEmpty()&&text()==source,"底栏按住未选择文字",done)}}
            step("松手后暂停，选区保持；用退格真实删除选区"){done->val selected=writer.selected();tapKey("backspace"){checked(selected.isNotEmpty()&&text().length==source.length-selected.length,"底栏选区未采用",done)}}
            step("切换演示自己的摇杆模式；已保存的触摸板设置不变"){done->reset("摇杆持续移动与选区练习。".repeat(18),false){prefs.setGesturePreference("touchpadLocation","bottom",true);prefs.put("touchpadMode","joystick");keyboard.renderAccessory();done()}}
            step("摇杆小幅偏移后静止，按滑块设定的固定速度移动"){done->val pad=descendants(keyboard).filterIsInstance<CursorTouchpad>().firstOrNull();if(pad==null)stop("未找到摇杆触摸板")else {settleLayout();val x=pad.width/2f;val y=pad.height/2f;held=pad;downTime=SystemClock.uptimeMillis();dispatch(pad,MotionEvent.ACTION_DOWN,x,y);dispatch(pad,MotionEvent.ACTION_MOVE,x-22*keyboard.d,y);movePointer(pad,x-22*keyboard.d,y);val at=writer.cursorRange();post(650){checked(writer.cursorRange()!=at&&keyboard.joystickIndicatorVisible,"摇杆偏移没有持续移动或指示未显示",done)}}}
            step("摇杆回到起点立即停止，松手后指示消失"){done->val pad=held;if(pad==null)stop("摇杆手势已中断")else {val x=pad.width/2f;val y=pad.height/2f;dispatch(pad,MotionEvent.ACTION_MOVE,x,y);movePointer(pad,x,y);val at=writer.cursorRange();post(500){val paused=writer.cursorRange()==at;dispatch(pad,MotionEvent.ACTION_UP,x,y);held=null;pointer.show=false;checked(paused&&!keyboard.joystickIndicatorVisible,"摇杆回中心或松手没有停止",done)}}}
            step("摇杆仍支持静止按住400毫秒，再偏移扩展选区"){done->val pad=descendants(keyboard).filterIsInstance<CursorTouchpad>().firstOrNull();if(pad==null)stop("未找到摇杆触摸板")else drag(pad,-24*keyboard.d,0f,500){checked(writer.selected().isNotEmpty()&&!keyboard.joystickIndicatorVisible,"摇杆按住选择没有完成",done)}}
        }
        fun edgeRepeat(){
            step("外圈持续移动默认关闭；仅为本次演示临时开启"){done->reset("外圈持续移动练习文字。".repeat(18),false){prefs.setGesturePreference("touchpadLocation","bottom",true);prefs.put("touchpadEdgeRepeat",true);keyboard.renderAccessory();done()}}
            step("先在普通范围拖动，停住手指后光标不继续移动"){done->val pad=descendants(keyboard).filterIsInstance<CursorTouchpad>().firstOrNull();if(pad==null)stop("未找到触摸板")else {settleLayout();val x=pad.width/2f;val y=pad.height/2f;held=pad;downTime=SystemClock.uptimeMillis();dispatch(pad,MotionEvent.ACTION_DOWN,x,y);dispatch(pad,MotionEvent.ACTION_MOVE,x-20*keyboard.d,y);movePointer(pad,x-20*keyboard.d,y);val at=writer.cursorRange();post(300){checked(writer.cursorRange()==at,"普通范围错误持续移动",done)}}}
            step("移到可达外圈并停住，光标持续移动；进出仅轻振"){done->val pad=held;if(pad==null)stop("触摸板手势已中断")else {val x=(pad.width*.02f).coerceAtLeast(1f);val y=pad.height/2f;dispatch(pad,MotionEvent.ACTION_MOVE,x,y);movePointer(pad,x,y);val at=writer.cursorRange();post(450){checked(writer.cursorRange()!=at,"可选外圈未持续移动",done)}}}
            step("回到中心立即停止，松手结束；已保存的开关不变"){done->val pad=held;if(pad==null)stop("触摸板手势已中断")else {val x=pad.width/2f;val y=pad.height/2f;dispatch(pad,MotionEvent.ACTION_MOVE,x,y);movePointer(pad,x,y);val at=writer.cursorRange();post(300){val paused=writer.cursorRange()==at;dispatch(pad,MotionEvent.ACTION_UP,x,y);held=null;pointer.show=false;checked(paused,"回中心后没有停止",done)}}}
        }
        fun flick(){
            step("准备上滑符号演示"){reset("",false,it)}
            step("真实上滑 Q 键，输入键面的小符号"){done->findKey("q")?.let {key->val hint=key.spec.hint;if(hint.isEmpty())stop("当前键位没有上滑符号")else expect("literal:$hint",{drag(key,0f,-32*keyboard.d,done=it)}){checked(text()==hint,"上滑符号未上屏",done)}}?:stop("未找到字母键")}
        }
        fun deletePreedit(){
            val source="这段正文应保留。"
            step("启用独立 Rime；左滑退格只清未确认拼写"){reset(source,true,it)}
            step("真实输入 nihao，生成本机拼音"){typeLetters("nihao",it)}
            step("左滑退格，验证拼音清空而正文保留"){done->findKey("backspace")?.let {key->expect("gesture_clear_preedit",{drag(key,-70*keyboard.d,0f,done=it)}){waitFor("拼写尚未清空",{frame.raw.isEmpty()&&pending==0}){checked(text()==source,"清拼写改动了正文",done)}}}?:stop("未找到退格键")}
        }
        fun deleteAll(){
            step("双左滑清空为可选动作，仅在本次练习临时启用"){done->reset("仅本 App 的可清空练习文字。",false){prefs.put("doubleSwipeDeleteAll",true);done()}}
            step("连续两次真实左滑退格，只清空专用练习框"){done->findKey("backspace")?.let {key->settleLayout();val x=key.width/2f;val y=key.height/2f;val points=listOf(x to y,x-70*keyboard.d to y);path(key,points,after=30){post(40){expect("gesture_delete_all",{path(key,points,after=30,done=it)}){checked(text().isEmpty(),"双滑未清空练习文字",done)}}}}?:stop("未找到退格键")}
        }
        fun handwriting(){
            var prefix=""
            step("快捷手写只展示真实轨迹；缺模型时明确说明，没有示例识别"){done->reset("",false){prefs.put("globalHandwriting",true);keyboard.keyboard(InputMode.ZH26);keyboard.frame(EngineFrame());demoCaption();done()}}
            step("在字母区真实跨键划动，触发临时手写层"){done->
                settleLayout();val area=descendants(keyboard).filterIsInstance<GlobalInkArea>().firstOrNull();val key=findKey("q")
                if(area==null||key==null)stop("未找到快捷手写区域")else {val (x,y)=localCenter(area,key)
                    path(area,listOf(x to y,(x+85*keyboard.d) to (y+42*keyboard.d),(x+155*keyboard.d) to (y+15*keyboard.d),(x+90*keyboard.d) to (y+80*keyboard.d)),after=80){checked(inkCanvas!=null,"跨键划动未触发手写"){waitInk(done)}}}
            }
            step("有模型则点真实候选；缺模型则结束演示轨迹，不冒充完成识别"){done->if(inkWords.isEmpty()){keyboard.endGlobalInk();inkCanvas=null;checked(inkNotice.isNotEmpty()&&text().isEmpty(),"无候选时出现了识别文字",done)}else {val word=inkWords.first();tapText(word){prefix=word;checked(text()==word&&inkCanvas==null,"快捷手写候选未采用",done)}}}
            step("轻点真实字母键恢复普通输入，不保留手写模式"){done->val area=descendants(keyboard).filterIsInstance<GlobalInkArea>().firstOrNull();val key=findKey("a");if(area==null||key==null)stop("未找到恢复键位")else {val (x,y)=localCenter(area,key);path(area,listOf(x to y),after=70){checked(inkCanvas==null&&text()==prefix+"a","手写结束后字母未恢复",done)}}}
            step("从真实输入方式目录选择全屏手写"){done->tapKey("layout"){expect("ink_full",{tapTag("ink_full",it)}){checked(inkCanvas!=null,"全屏手写未打开",done)}}}
            step("在全屏手写区真实画两笔，使用已下载模型或说明缺失"){done->val canvas=inkCanvas;if(canvas==null)stop("手写画布已失效")else {settleLayout();val w=canvas.width.toFloat();val h=canvas.height.toFloat();path(canvas,listOf(w*.25f to h*.45f,w*.7f to h*.45f),after=30){path(canvas,listOf(w*.48f to h*.2f,w*.48f to h*.75f),after=30){waitInk(done)}}}}
            step("只允许采用真实本机候选，缺模型则不写入识别文字"){done->if(inkWords.isEmpty()){checked(inkNotice.isNotEmpty()&&text()==prefix+"a","缺模型时出现了伪造文字",done)}else {val candidate=inkWords.first();tapText(candidate){checked(text()==prefix+"a"+candidate,"真实手写候选未采用",done)}}}
            step("返回普通键盘，结束临时手写"){done->tapKey("back_panel"){checked(inkCanvas==null&&findKey("space")!=null,"未退出手写模式",done)}}
        }
        fun editorPad(){
            val source="文字编辑圆盘的练习正文。"
            step("准备真实文字编辑圆盘"){reset(source,false,it)}
            step("从工具目录打开编辑圆盘"){done->tapKey("menu"){expect("edit",{tapTag("edit",it)},done)}}
            step("点选择，再触摸向左扇区，真实扩展选区"){done->tapText("选择"){settleLayout();val sector=descendants(keyboard).firstOrNull {it.contentDescription=="向左移动"};if(sector==null)stop("未找到编辑扇区")else {val x=sector.width*.18f;val y=sector.height/2f;path(sector,listOf(x to y),after=70){checked(writer.selected().isNotEmpty()&&text()==source,"圆盘没有选择文字",done)}}}}
            step("点编辑面板删除，实际删除所选文字"){done->tapKey("backspace"){checked(text().length<source.length,"编辑面板删除未完成",done)}}
        }
        fun gestures(){
            spaceVoice();spaceSelect();bottomSelect();edgeRepeat();flick();deletePreedit();deleteAll();handwriting();editorPad()
        }
        when(feature){
            "completion"->completion();"spell"->spell();"inline"->inline();"panel"->panel();"reply"->reply();"write"->write()
            "proofread"->transform("proofread","润色","这句话表达不够清楚。","这句话表达得更清楚。")
            "translate"->transform("translate","翻译","你好，世界。","Hello, world.")
            "default_action"->defaults();"ai_stop"->stopAi();"ai_input"->aiInput();"text_keyword"->keyword();"voice_wake"->voiceWake()
            "space_voice"->spaceVoice();"space_select"->spaceSelect();"bottom_select"->bottomSelect();"edge_repeat"->edgeRepeat();"flick"->flick();"delete_preedit"->deletePreedit();"delete_all"->deleteAll();"handwriting"->handwriting();"gestures"->gestures()
            "all"->{completion();spell();inline();panel();reply();write();transform("proofread","润色","这句话表达不够清楚。","这句话表达得更清楚。");transform("translate","翻译","你好，世界。","Hello, world.");defaults();stopAi();aiInput();keyword();voiceWake();gestures()}
        }
        return result
    }
    private class Pointer(context:Context):View(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private val d=resources.displayMetrics.density
        var xPoint=0f;var yPoint=0f
        var color=0xff2f5a91.toInt()
        var show=false;set(value){field=value;invalidate()}
        init {importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO;isClickable=false}
        override fun onDraw(canvas:Canvas){if(show){
            paint.color=color
            val size=36*d
            // Lucide 0.468's official pointer has its fingertip at viewBox (8, 2).
            LucideIcons.draw(context,canvas,paint,"demo_touch",xPoint+size*(12f-8f)/24f,yPoint+size*(12f-2f)/24f,size)
        }}
    }
}

/** Appearance and gesture overrides remain memory-only; no credentials or personal history copied. */
private class DemoPreferences(source:Map<String,*>):SharedPreferences {
    private val keys=setOf("texture","theme","themeLight","themeDark","colorMode","customThemes","rowHeight","keyWidthPercent","keyHeightPercent","fontScale","keyFontSize","haptic","sound","animations")
    private val values=linkedMapOf<String,Any?>().apply {
        source.filterKeys {it in this@DemoPreferences.keys||it.startsWith("color.")}.forEach {(key,value)->put(key,value)}
        put("layout","full");put("keyboardWidth",100);put("bottomMode","system");put("bottomActions","ime,hide");put("toolbar","menu,ai_mode,ai,layout,voice,ink,hide");put("backgroundEnabled",false);put("learning",false);put("spaceTouchpad",true);put("touchpadLocation","space");put("touchpadEdgeRepeat",false);put("spaceDoubleSwipeSelect",true);put("spaceHoldVoice",true);put("swipeDeletePreedit",true);put("doubleSwipeDeleteAll",false);put("flick",true);put("globalHandwriting",false)
    }
    private val listeners=mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    override fun getAll():MutableMap<String,* > = values.toMutableMap()
    override fun getString(key:String?,defValue:String?)=values[key] as? String?:defValue
    override fun getStringSet(key:String?,defValues:MutableSet<String>?):MutableSet<String>?=defValues?.toMutableSet()
    override fun getInt(key:String?,defValue:Int)=values[key] as? Int?:defValue
    override fun getLong(key:String?,defValue:Long)=values[key] as? Long?:defValue
    override fun getFloat(key:String?,defValue:Float)=values[key] as? Float?:defValue
    override fun getBoolean(key:String?,defValue:Boolean)=values[key] as? Boolean?:defValue
    override fun contains(key:String?)=key in values
    override fun registerOnSharedPreferenceChangeListener(listener:SharedPreferences.OnSharedPreferenceChangeListener){listeners.add(listener)}
    override fun unregisterOnSharedPreferenceChangeListener(listener:SharedPreferences.OnSharedPreferenceChangeListener){listeners.remove(listener)}
    override fun edit():SharedPreferences.Editor=object:SharedPreferences.Editor {
        private val updates=linkedMapOf<String,Any?>();private var clearing=false
        override fun putString(key:String?,value:String?)=apply {if(key!=null)updates[key]=value}
        override fun putStringSet(key:String?,value:MutableSet<String>?)=apply {if(key!=null)updates[key]=value?.toSet()}
        override fun putInt(key:String?,value:Int)=apply {if(key!=null)updates[key]=value}
        override fun putLong(key:String?,value:Long)=apply {if(key!=null)updates[key]=value}
        override fun putFloat(key:String?,value:Float)=apply {if(key!=null)updates[key]=value}
        override fun putBoolean(key:String?,value:Boolean)=apply {if(key!=null)updates[key]=value}
        override fun remove(key:String?)=apply {if(key!=null)updates[key]=null}
        override fun clear()=apply {clearing=true}
        override fun commit():Boolean {apply();return true}
        override fun apply(){if(clearing)values.clear();updates.forEach {(key,value)->if(value==null)values.remove(key)else values[key]=value};updates.keys.forEach {key->listeners.toList().forEach {it.onSharedPreferenceChanged(this@DemoPreferences,key)}}}
    }
}
