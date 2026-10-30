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
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ime.CommitController

/** Isolated, explicitly labelled playback. No cloud client, recorder, personal store or learning. */
class NativeFeatureDemo(
    private val context:Context,sourcePrefs:AppPrefs,feedback:Feedback,val generation:Int,
    private val editor:()->EditorInfo?,private val connection:()->InputConnection?,
    private val valid:()->Boolean,private val state:(State)->Unit,private val closed:()->Unit
) {
    data class State(val active:Boolean,val feature:String,val status:String,val stepIndex:Int,val stepCount:Int,val completed:Boolean=false)
    private data class Step(val message:String,val run:(()->Unit)->Unit)
    private data class EditorOwner(val pkg:String,val field:Int,val type:Int,val options:Int,val privateOptions:String?)
    private val handler=Handler(Looper.getMainLooper())
    private val memory=DemoPreferences(sourcePrefs.raw.all)
    private val demoContext=object:ContextWrapper(context){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=memory}
    private val prefs=AppPrefs(demoContext)
    val keyboard=KeyboardRoot(demoContext,prefs,feedback,::action)
    private val pointer=Pointer(context)
    val view:View=object:FrameLayout(context){
        override fun dispatchTouchEvent(event:MotionEvent):Boolean {
            if(active){stop("已停止演示，可重新播放");return true}
            return false
        }
    }.apply {addView(keyboard,FrameLayout.LayoutParams(-1,-2));addView(pointer,FrameLayout.LayoutParams(-1,-1))}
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
    private var held:View?=null
    private var downTime=0L
    private var suggestion=""
    private var panel:AiPanel?=null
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
        keyboard.featureAvailability={it !in setOf("voice","ink","ink_half","ink_full")}
        emit("准备演示，仅使用下方专用测试框")
        post(250,::next)
        return true
    }
    fun cursor(info:CursorAnchorInfo?){if(active)keyboard.completionCursor(info)}
    fun stop(message:String="演示已停止")=finish(false,message)
    fun dispose(){if(active)stop()else if(!closing){closing=true;handler.removeCallbacksAndMessages(null);engine.close();keyboard.dispose()}}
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
        active=false
        held?.let {dispatch(it,MotionEvent.ACTION_CANCEL,it.width/2f,it.height/2f)};held=null
        voice?.let(keyboard.overlay::remove);voice=null
        pointer.show=false;keyboard.completionPreview("");keyboard.clearAi();keyboard.setGhostAvailable(false)
        // Rime preedit is drawn only in this private view; closing its session never commits it.
        frame=EngineFrame();keyboard.frame(frame)
        writer.forget();engine.close();keyboard.dispose()
        val finalMessage=if(discarded)message else "$message；测试框未接受预览撤销，请检查文字"
        state(State(false,feature,"预设演示 · 不联网 · $finalMessage",if(completed)steps.size else (index-1).coerceAtLeast(0),steps.size,completed));closed()
    }
    private fun emit(message:String){state(State(active,feature,"预设演示 · 不联网 · $message",(index-1).coerceAtLeast(0),steps.size))}
    private fun post(delay:Long,block:()->Unit){
        val ticket=serial
        handler.postDelayed({if(ticket==serial&&active){if(owns())block()else stop("输入位置已变化，已安全停止")}},delay)
    }
    private fun next(){
        if(index>=steps.size){finish(true,"演示完成，可重新播放或继续设置");return}
        val step=steps[index++];emit(step.message)
        step.run {post(750,::next)}
    }
    private fun waitFor(message:String,condition:()->Boolean,done:()->Unit){
        val start=SystemClock.uptimeMillis()
        fun check(){if(condition())done()else if(SystemClock.uptimeMillis()-start>=10000)stop(message)else post(80,::check)}
        check()
    }
    private fun reset(text:String,zh:Boolean,done:()->Unit){
        writer.discardGhost();keyboard.completionPreview("");keyboard.clearAi();keyboard.setGhostAvailable(false);suggestion="";panel=null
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
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList()
    private fun findKey(id:String)=descendants(keyboard).filterIsInstance<KeyView>().firstOrNull {it.spec.action==id&&it.visibility==View.VISIBLE}
    private fun findText(text:String)=descendants(keyboard).filterIsInstance<TextView>().firstOrNull {it.text.toString()==text&&it.visibility==View.VISIBLE}
    private fun tapKey(id:String,done:()->Unit){val key=findKey(id);if(key==null){stop("当前演示键位不可用");return};touch(key,70,done)}
    private fun tapText(text:String,done:()->Unit){val label=findText(text);if(label==null){stop("当前演示操作不可用");return};touch(label,70,done)}
    private fun touch(target:View,hold:Long,done:()->Unit){
        held=target;downTime=SystemClock.uptimeMillis();movePointer(target,target.width/2f,target.height/2f)
        dispatch(target,MotionEvent.ACTION_DOWN,target.width/2f,target.height/2f)
        post(hold){dispatch(target,MotionEvent.ACTION_UP,target.width/2f,target.height/2f);held=null;post(140){pointer.show=false;done()}}
    }
    private fun drag(target:View,dx:Float,dy:Float,hold:Long=0,done:()->Unit){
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
    private fun demoCaption(){keyboard.aiText("演示 · 预设文案 · 不联网",false,"demo")}
    private fun clearSuggestion(){suggestion="";keyboard.completionPreview("");keyboard.setGhostAvailable(false);demoCaption()}
    private fun openPanel(scene:String="reply"){
        chinese=false;engine.finish();ready=false
        panel=AiPanel(keyboard,scene,::openPanel,::action)
        panel?.status("预设演示 · 不联网、不截屏；这里仅展示原生操作")
    }
    private fun action(id:String){
        if(!owns())return
        when {
            id=="ai_refresh"->{showSuggestion("公园散步，晒晒太阳。","completion")}
            id=="accept_ai"->{if(!writer.acceptGhost()){stop("测试框未接受演示预览");return};clearSuggestion()}
            id=="accept_spelling"->{command(4){if(writer.commitChecked(suggestion))clearSuggestion()else stop("测试框未接收演示采用")}}
            id=="accept_phrase"->{if(writer.commitChecked(suggestion))clearSuggestion()else stop("测试框未接收演示联想")}
            id=="ai_key"||id=="ai"->{openPanel()}
            id=="ai_default"->{DefaultScenarioPanel(keyboard,"reply"){openPanel(it)}}
            id=="ai_prompt"||id=="ai_process"||id=="ai_capture"->{panel?.prepare(1){if(writer.commitChecked("这是用于说明采用操作的演示文字。")){keyboard.keyboard(InputMode.EN26);keyboard.frame(EngineFrame());demoCaption();panel=null}else stop("测试框未接收演示采用")};panel?.status("预设演示 · 以下是固定示例，并非本次 AI 生成");panel?.result(0,"这是用于说明采用操作的演示文字。",true)}
            id.startsWith("space_tap:")->{writer.commitTapSpace(id.substringAfter(':').toLongOrNull()?:return)}
            id.startsWith("cursor_space_select_begin:")->{writer.consumeTapSpace(id.substringAfter(':').toLongOrNull()?:return);selecting=true;writer.selectionMode(true)}
            id=="cursor_begin"->{selecting=false;writer.selectionMode(false)}
            id=="cursor_select_begin"->{selecting=true;writer.selectionMode(true)}
            id in setOf("cursor_left","cursor_right","cursor_up","cursor_down")->{writer.move(when(id){"cursor_left"->android.view.KeyEvent.KEYCODE_DPAD_LEFT;"cursor_right"->android.view.KeyEvent.KEYCODE_DPAD_RIGHT;"cursor_up"->android.view.KeyEvent.KEYCODE_DPAD_UP;else->android.view.KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            id=="cursor_end"->{selecting=false;writer.selectionMode(false)}
            id=="backspace"->{if(writer.hasGhost){writer.discardGhost();clearSuggestion()}else if(chinese&&frame.raw.isNotEmpty())command(1,0xff08)else writer.delete()}
            id=="gesture_clear_preedit"->{if(chinese)command(4)}
            id=="hold_voice_start"->{val area=keyboard.getChildAt(2);voice=HoldVoiceOverlay(keyboard).also {overlay->overlay.status("演示：按住语音手势，未开启麦克风");overlay.measure(View.MeasureSpec.makeMeasureSpec(area.width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(area.height,View.MeasureSpec.EXACTLY));overlay.layout(area.left,area.top,area.right,area.bottom);keyboard.overlay.add(overlay)}}
            id.startsWith("hold_voice_")->{if(id.endsWith("end")||id.endsWith("cancel")){voice?.let(keyboard.overlay::remove);voice=null}}
            id.length==1&&id[0] in 'a'..'z'->{if(chinese)command(1,id[0].code)else writer.commitChecked(id)}
        }
    }
    private var selecting=false
    private fun script(feature:String):List<Step> {
        val result=mutableListOf<Step>()
        fun step(message:String,run:(()->Unit)->Unit){result.add(Step(message,run))}
        fun completion(){
            step("放入预设练习文字"){reset("今天想去",false,it)}
            step("显示灰色预览，尚未写入测试框"){done->showSuggestion("湖边走走，看看风景。","completion");post(1000,done)}
            step("长按铅笔键，切换另一条预设示例"){done->findKey("enter")?.let {touch(it,620,done)}?:stop("未找到采用键")}
            step("点铅笔键，实际采用灰色预览"){tapKey("enter",it)}
            step("再次显示预览，再用退格舍弃"){done->showSuggestion("顺便喝杯茶。","completion");post(700){tapKey("backspace",done)}}
        }
        fun spell(){
            step("启用独立、无学习的真实拼音会话"){reset("",true,it)}
            step("自动点按真实字母键；候选由本机 Rime 解码"){typeLetters("shebgqi",it)}
            step("右上展示已标注的拼写建议示例，不冒充云端结果"){done->if(frame.candidates.isEmpty())stop("真实本地候选为空，未伪造候选")else {showSuggestion("生气","spell");post(1000,done)}}
            step("点击右上建议，在测试框采用示例"){done->touch(keyboard.ai,70){waitFor("本机拼音未完成清理，演示已停止",{pending==0&&suggestion.isEmpty()},done)}}
        }
        fun inline(){
            step("预设前文先真正写入测试框"){reset("今天想去",false,it)}
            step("展示右上联想位置，示例尚未上屏"){done->showSuggestion("公园散步","inline");post(1000,done)}
            step("自动点按联想，实际追加到测试框"){done->touch(keyboard.ai,70,done)}
        }
        fun panel(){
            step("准备演示 AI 键；不会联网或获取录音/截屏许可"){reset("",false,it)}
            step("长按真实 AI 键，打开原生助手面板"){done->findKey("menu")?.let {touch(it,650,done)}?:stop("未找到 AI 键")}
            step("打开默认动作的原生选项卡"){tapText("默认动作",it)}
            step("自动选择润色示例，不修改已保存的默认动作"){done->val tile=descendants(keyboard).firstOrNull {it.tag=="scenario:proofread"};if(tile!=null)touch(tile,70,done)else stop("未找到场景选项")}
            step("点击处理选文，仅展示明确标注的固定示例"){tapText("处理选文",it)}
            step("自动点按采用；只写入本应用测试框"){tapText("这是用于说明采用操作的演示文字。",it)}
        }
        fun gestures(){
            step("放入固定文字，准备光标和选区演示"){reset("这里是光标选择演示文字。",false,it)}
            step("小幅拖动空格，仅按手指位移移动光标"){done->findKey("space")?.let {drag(it,-30*keyboard.d,0f,done=done)}?:stop("未找到空格键")}
            step("双击后拖动，撤回本次首击空格再扩展选区"){done->findKey("space")?.let {space->touch(space,50){post(40){selecting=true;drag(space,-32*keyboard.d,0f){selecting=false;done()}}}}?:stop("未找到空格键")}
            step("点击退格，实际删除当前选区"){tapKey("backspace",it)}
            step("静止按住空格超过400ms，再松手；不启动录音"){done->findKey("space")?.let {touch(it,650,done)}?:stop("未找到空格键")}
            step("切换演示自己的底栏触摸板，不更改你的设置"){done->prefs.setGesturePreference("touchpadLocation","bottom",true);keyboard.renderAccessory();post(200,done)}
            step("底栏静止按住400ms，再拖动扩展选区"){done->val pad=descendants(keyboard).filterIsInstance<CursorTouchpad>().firstOrNull();if(pad!=null){selecting=true;drag(pad,-30*keyboard.d,0f,500){selecting=false;done()}}else stop("未找到底栏触摸板")}
            step("演示结束，选区留在专用测试框"){done->post(700,done)}
        }
        when(feature){"completion"->completion();"spell"->spell();"inline"->inline();"panel"->panel();"gestures"->gestures();"all"->{completion();spell();inline();panel();gestures()}}
        return result
    }
    private class Pointer(context:Context):View(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private val d=resources.displayMetrics.density
        var xPoint=0f;var yPoint=0f
        var color=0xff2f5a91.toInt()
        var show=false;set(value){field=value;invalidate()}
        init {importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO;isClickable=false}
        override fun onDraw(canvas:Canvas){if(show){paint.color=color;paint.alpha=55;canvas.drawCircle(xPoint,yPoint,16*d,paint);paint.alpha=210;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f*d;canvas.drawCircle(xPoint,yPoint,10*d,paint);paint.style=Paint.Style.FILL}}
    }
}

/** Appearance and gesture overrides remain memory-only; no credentials or personal history copied. */
private class DemoPreferences(source:Map<String,*>):SharedPreferences {
    private val keys=setOf("texture","theme","themeLight","themeDark","colorMode","customThemes","rowHeight","keyWidthPercent","keyHeightPercent","fontScale","keyFontSize","haptic","sound","animations")
    private val values=linkedMapOf<String,Any?>().apply {
        source.filterKeys {it in keys||it.startsWith("color.")}.forEach {(key,value)->put(key,value)}
        put("layout","full");put("keyboardWidth",100);put("bottomMode","system");put("backgroundEnabled",false);put("learning",false);put("spaceTouchpad",true);put("touchpadLocation","space");put("touchpadEdgeRepeat",false);put("spaceDoubleSwipeSelect",true);put("spaceHoldVoice",true);put("globalHandwriting",false)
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
