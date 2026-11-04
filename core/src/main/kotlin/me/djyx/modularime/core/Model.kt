package me.djyx.modularime.core

enum class InputMode(val label: String) { ZH26("中文 26 键"), ZH9("中文九键"), EN26("English"), NUMBERS("数字"), SYMBOLS("符号") }
enum class CandidateSource { NATIVE, RAW, ENGLISH, EMOJI, MEMORY }
/** Iterator indices address the complete native list; ordinary menu indices address its current page.
 * consumedRaw is the real native span end (-1 for legacy/unknown). exactMatch is
 * the immutable memory lookup's full-input result; null preserves unknown evidence. */
data class Candidate(val text: String, val comment: String = "", val index: Int = 0,val source:CandidateSource=CandidateSource.NATIVE,
                     val nativeAbsolute:Boolean=false,val corrections:List<SpellingCorrection> = emptyList(),val fullSpelling:Boolean=false,
                     val consumedRaw:Int=-1,val exactMatch:Boolean?=null)
data class EngineFrame(
    val raw: String = "", val preedit: String = "", val preview: String = "",
    val candidates: List<Candidate> = emptyList(), val commit: String = "",
    val hasNext: Boolean = false, val page: Int = 0, val handled: Boolean = true,
    val selectionStart:Int=0,val selectionEnd:Int=0,val caret:Int=0,val rawCaret:Int=0,
    val candidateVersion:Long=0,
    val displayDeferred:Boolean=false,
    val nativeCorrectionMetadata:Boolean=false,val pendingCorrections:List<SpellingCorrection> = emptyList()
)
data class SessionStamp(val epoch: Long, val revision: Long)
/** Main-thread owned. Captured stamps never survive focus, cursor, or privacy changes. */
class SessionGate {
    var epoch: Long = 0; private set
    var revision: Long = 0; private set
    fun newSession(): SessionStamp { epoch++; revision=0; return stamp() }
    fun edit(): SessionStamp { revision++; return stamp() }
    fun stamp() = SessionStamp(epoch, revision)
    fun accepts(stamp: SessionStamp) = stamp == stamp()
    fun sameEditor(stamp: SessionStamp) = stamp.epoch == epoch
}
data class PrivacyDecision(val sensitive: Boolean, val network: Boolean, val learn: Boolean)
object PrivacyPolicy {
    // Android InputType/EditorInfo wire constants, deliberately Android-free for JVM tests.
    fun evaluate(type: Int, options: Int, privateMode: Boolean, aiConsent: Boolean, packageAllowed: Boolean): PrivacyDecision {
        val cls=type and 0xf; val variation=type and 0xff0
        val secret=(cls==1 && variation in setOf(0x80,0x90,0xe0)) || (cls==2 && variation==0x10)
        val noLearning=(options and 0x1000000)!=0
        // Treat all numeric/phone fields as potentially OTP. More conservative than Android metadata alone.
        val restricted=privateMode || secret || noLearning || cls in setOf(0,2,3)
        return PrivacyDecision(restricted, !restricted && aiConsent && packageAllowed, !restricted)
    }
}
data class KeySpec(val label: String, val action: String, val hint: String="", val weight: Float=1f, val icon: String="")
object Layouts {
    fun referenceRowHeight(widthDp:Float)=(widthDp*134f/863f+.5f).toInt().coerceIn(40,76)
    val hints = "1234567890~!@#%\"\"*?()-_:;/"
    val englishHints = "1234567890~!@#%\\&*?()-_:;/"
    val letters = "qwertyuiopasdfghjklzxcvbnm"
    val actions = linkedMapOf("agent" to "小蓝", "menu" to "更多", "clipboard" to "剪贴板", "emoji" to "表情", "edit" to "文字编辑", "voice" to "离线语音", "hide" to "收起", "layout" to "输入方式", "ink" to "手写", "ai" to "AI 助手", "ai_mode" to "AI 输入", "settings" to "设置", "theme" to "主题", "private" to "私密", "ime" to "系统输入法", "left" to "光标左", "right" to "光标右", "phrases" to "常用语", "resize" to "键盘调节", "haptics" to "音效与振动", "toolbar" to "定制工具栏", "bottom_adjust" to "底栏调节", "night" to "夜间模式", "undo" to "撤回", "redo" to "重做")
    init {actions["quick_write"]="快捷写作";actions["quick_translate"]="快捷翻译"}
    val defaultToolbar=ToolbarConfig.defaultItems
    fun hints(custom: String,mode:InputMode=InputMode.ZH26): Map<Char,String> {
        val values=if(mode==InputMode.EN26)englishHints else hints
        val map=letters.mapIndexed { i,c -> c to values[i].toString() }.toMap().toMutableMap()
        custom.lineSequence().forEach { line -> val p=line.split('=',limit=2); if(p.size==2 && p[0].trim().length==1 && p[0].trim()[0] in letters && p[1].length in 1..8) map[p[0].trim()[0]]=p[1] }
        return map
    }
    fun rows(mode: InputMode, shift: Boolean, enter: String, hintMap: Map<Char,String> = hints("",mode)): List<List<KeySpec>> {
        fun keys(s:String)=s.map { KeySpec(if(mode==InputMode.EN26 && !shift) it.toString() else it.uppercase(), it.toString(),hintMap[it].orEmpty()) }
        val enterIcon=when(enter){"↵"->"enter";"写作"->"write";"翻译"->"translate";else->""}
        val actionRow=listOf(KeySpec("符","symbols",weight=1.5f),KeySpec("123","numbers",weight=7f/6),if(mode==InputMode.EN26)KeySpec("单词","english_word",icon="english_word")else KeySpec("，","comma"),KeySpec("","space",weight=8f/3,icon="space"),KeySpec(if(mode==InputMode.EN26)"."else"。","period",hint=if(mode==InputMode.EN26)","else""),KeySpec(if(mode==InputMode.EN26) "英/中" else "中/英","language",weight=7f/6),KeySpec(enter,"enter",weight=1.5f,icon=enterIcon))
        return when(mode) {
            InputMode.ZH9 -> listOf(
                listOf(KeySpec("分词","apostrophe",weight=.65f),KeySpec("1","apostrophe"),KeySpec("2","2","ABC"),KeySpec("3","3","DEF"),KeySpec("","backspace",weight=.65f,icon="backspace")),
                listOf(KeySpec("，","comma",weight=.65f),KeySpec("4","4","GHI"),KeySpec("5","5","JKL"),KeySpec("6","6","MNO"),KeySpec("清空","clear",weight=.65f)),
                listOf(KeySpec("。","period",weight=.65f),KeySpec("7","7","PQRS"),KeySpec("8","8","TUV"),KeySpec("9","9","WXYZ"),KeySpec("全键","zh26",weight=.65f)), actionRow)
            InputMode.NUMBERS -> listOf("123","456","789").mapIndexed { i,s ->
                listOf(KeySpec(listOf("·","/","+")[i],"literal:"+listOf(".","/","+")[i],weight=1.1f))+
                    s.map {KeySpec(it.toString(),"literal:$it",weight=2.2f)}+
                    KeySpec(listOf("","*","#")[i],listOf("backspace","literal:*","literal:#")[i],weight=1.1f,icon=if(i==0)"backspace"else"")
            } + listOf(listOf(KeySpec("符","symbols",weight=1.1f),KeySpec("","return",weight=2.2f,icon="return"),KeySpec("0","literal:0",weight=2.2f),KeySpec("","space",weight=2.2f,icon="space"),KeySpec(enter,"enter",weight=1.1f,icon=enterIcon)))
            InputMode.SYMBOLS -> listOf("，。？！：；、…","（）【】《》“”","+-=*/@#%_").map { s -> s.map { KeySpec(it.toString(),"literal:$it") } } + listOf(listOf(KeySpec("返回","return"),KeySpec("123","numbers"),KeySpec("空格","space",weight=3f),KeySpec("","backspace",icon="backspace"),KeySpec(enter,"enter")))
            else -> listOf(keys("qwertyuiop"), listOf(KeySpec("","spacer",weight=.5f))+keys("asdfghjkl")+KeySpec("","spacer",weight=.5f),
                listOf(KeySpec(if(mode==InputMode.EN26) "" else "分词",if(mode==InputMode.EN26) "shift" else "apostrophe",weight=1.5f,icon=if(mode==InputMode.EN26)"shift"else""))+keys("zxcvbnm")+KeySpec("","backspace",weight=1.5f,icon="backspace"),actionRow)
        }
    }
}
enum class TouchResult { TAP, FLICK_UP, CANCEL }
object GestureRules {
    fun classify(dx:Float, dy:Float, threshold:Float, hasHint:Boolean):TouchResult = when {
        hasHint && dy < -threshold && -dy > kotlin.math.abs(dx)*1.25f -> TouchResult.FLICK_UP
        kotlin.math.abs(dx) > threshold*3 || kotlin.math.abs(dy)>threshold*3 -> TouchResult.CANCEL
        else -> TouchResult.TAP
    }
    fun t9(text:String):String = text.lowercase().map { c -> when(c) { in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'; in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'; else -> c } }.joinToString("")
}
