package me.djyx.modularime.core

import java.util.Locale
import kotlin.random.Random

/** Optional presentation of a confirmed cloud-ASR sentence. It never changes the raw
 * transcript used for wake words/prompts and never makes another network request. */
object SpeechExpression {
    private val emoji=mapOf("happy" to listOf("😊","😄","😁","🥳","✨😊"),"sad" to listOf("🥺","😔","😢","😞"),
        "angry" to listOf("😤","😠","😡","💢"),"disgusted" to listOf("😒","🙄","😑","😮‍💨"),
        "surprised" to listOf("😯","😮","😲","🤯"),"fearful" to listOf("😟","😨","😰","🫣"),
        "thanks" to listOf("🙏","💐","🤗","✨🙏"),"love" to listOf("💙","🥰","💕","🫶"),"relief" to listOf("😌","☺️","🌿","😮‍💨"))
    private val faces=mapOf("happy" to listOf("(＾▽＾)","(≧▽≦)","ヽ(✿ﾟ▽ﾟ)ノ","(｡•̀ᴗ-)✧"),
        "sad" to listOf("(｡•́︿•̀｡)","(╥﹏╥)","(つω`｡)","(｡•́ωก̀｡)"),
        "angry" to listOf("( •̀へ•́ )","(｀へ´)","(ง •̀_•́)ง","(╬￣皿￣)"),
        "disgusted" to listOf("(¬_¬)","(￣へ￣)","(；¬д¬)","(눈_눈)"),
        "surprised" to listOf("(⊙_⊙)","Σ(°△°)","(ﾟДﾟ)","(๑°ㅁ°๑)"),
        "fearful" to listOf("(・_・;)","(°ー°〃)","(；´д｀)ゞ","(｡ŏ﹏ŏ)"),
        "thanks" to listOf("(人´∀`)","(人 •͈ᴗ•͈)","(*´▽`*)","(๑˃̵ᴗ˂̵)و"),
        "love" to listOf("(♡˙︶˙♡)","(づ｡◕‿‿◕｡)づ","(｡♥‿♥｡)","(♡´艸`)"),
        "relief" to listOf("(´▽`)","( ˘ω˘ )","(￣▽￣)~*","(｡•ᴗ•｡)"))
    private val serious=listOf("去世","逝世","葬礼","死亡","急救","救命","报警","自杀","手术","重病",
        "suicide","emergency","passed away","funeral","surgery")
    private val alreadyDecorated=(emoji.values+faces.values).flatten().toSet()
    fun suffixes(style:String):List<String> = (if(style=="kaomoji")faces else emoji).values.flatten().distinct()

    /** Stable within a recognition run; later partials cannot reshuffle finalized sentences. */
    class Variation(private val random:(Int)->Int={Random.nextInt(it)}) {
        private val choices=mutableMapOf<Int,Int>()
        fun decorate(index:Int,text:String,emotion:String?,style:String)=decorateSentence(text,emotion,style){size->
            choices.getOrPut(index){random(Int.MAX_VALUE).coerceAtLeast(0)}%size
        }
    }

    fun decorateSentence(text:String,emotion:String?,style:String="emoji",choose:(Int)->Int={Random.nextInt(it)}):String {
        if(text.isBlank()||text.length>4096)return text
        val folded=text.lowercase(Locale.ROOT)
        if(serious.any(folded::contains)||containsEmoji(text)||alreadyDecorated.any {text.trimEnd().endsWith(it)})return text
        // Negation and the actual words can outweigh an uncertain/mismatched happy tag.
        val content=when {
            listOf("不开心","不高兴","难过","伤心","想哭","很遗憾","sad","unhappy","not happy").any(folded::contains)->"sad"
            listOf("别生气","不要生气","没事了","放心吧","松了口气","relieved").any(folded::contains)->"relief"
            listOf("谢谢","感谢","多谢","thank you","thanks").any(folded::contains)->"thanks"
            listOf("爱你","想你","喜欢你","love you","miss you").any(folded::contains)->"love"
            listOf("太棒","开心","高兴","哈哈","好耶","真棒","happy","great news").any(folded::contains)->"happy"
            else->null
        }
        val detected=emotion?.lowercase(Locale.ROOT)?.takeIf {it in setOf("happy","sad","angry","disgusted","surprised","fearful")}
        val category=if(content in setOf("sad","relief"))content!! else detected?:content?:return text
        val pool=(if(style=="kaomoji")faces else emoji)[category]?:return text
        val suffix=pool[choose(pool.size).coerceIn(0,pool.lastIndex)]
        val trailing=text.takeLastWhile(Char::isWhitespace)
        val body=text.dropLast(trailing.length)
        val separator=if(style=="kaomoji"||body.lastOrNull()?.code?.let {it<128}==true)" "else""
        return body+separator+suffix+trailing
    }

    private fun containsEmoji(text:String):Boolean = text.codePoints().anyMatch {
        it in 0x1F000..0x1FAFF||it in 0x2600..0x27BF||it==0x20E3
    }
}
