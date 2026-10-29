package me.djyx.modularime.core

/** Anchored voice commands and deliberate text entries share the same enabled rules. */
object WakeTriggers {
    data class Rule(val word:String,val action:String)
    data class Match(val rule:Rule,val prompt:String)
    data class TextMatch(val rule:Rule,val eraseTail:String="")
    /** Text actions stay configurable; spoken assistant names always mean direct writing. */
    fun voiceRules(rules:List<Rule>)=rules.filter {it.word in setOf("小蓝","小兰")}.map {it.copy(action="write")}
    private val greetings=listOf("","你好","您好","嗨","嘿")
    private fun boundary(c:Char)=c.isWhitespace()||c in "，,。.!！?？:：、;；"
    private fun compact(text:String)=text.filterNot(::boundary)
    fun voice(text:String,rules:List<Rule>):Match? {
        val positions=text.indices.filterNot {boundary(text[it])}
        val normalized=positions.map {text[it]}.joinToString("")
        val variants=rules.flatMap {rule->greetings.map {compact(it+rule.word) to rule}}.sortedByDescending {it.first.length}
        val found=variants.firstOrNull {(prefix,_)->prefix.isNotEmpty()&&normalized.startsWith(prefix,true)}?:return null
        val end=positions[found.first.length-1]+1
        return Match(found.second,text.substring(end).dropWhile(::boundary))
    }
    private fun pending(text:String,rules:List<Rule>):Boolean {
        val value=compact(text)
        return value.isNotEmpty()&&rules.any {rule->greetings.any {(it+compact(rule.word)).startsWith(value,true)}}
    }
    fun text(raw:String,candidates:List<String>,rules:List<Rule>,context:String=""):TextMatch? {
        val supplied=raw.lowercase().filter {it in 'a'..'z'}
        val aliases=mapOf("小蓝" to "xiaolan","小兰" to "xiaolan","写作" to "xiezuo","回复" to "huifu")
        rules.firstOrNull {rule->
            val alias=aliases[rule.word]?:rule.word.lowercase().takeIf {it.all {c->c in 'a'..'z'}}
            supplied.isNotEmpty()&&alias!=null&&supplied in listOf(alias,"nihao$alias","ninhao$alias","hai$alias","hei$alias")
        }?.let {return TextMatch(it)}
        for(candidate in candidates){
            voice(candidate,rules)?.takeIf {it.prompt.isEmpty()}?.let {return TextMatch(it.rule)}
            // Handwriting may have already confirmed the first character(s) of the command.
            for(length in minOf(context.length,28) downTo 1){
                val suffix=context.takeLast(length)
                voice(suffix+candidate,rules)?.takeIf {it.prompt.isEmpty()}?.let {return TextMatch(it.rule,suffix)}
            }
        }
        return null
    }
    sealed interface Route {
        data class Transcribe(val text:String):Route
        data object Wait:Route
        data class Prompt(val match:Match,val first:Boolean,val done:Boolean):Route
    }
    class VoiceSession(private val rules:List<Rule>){
        private var woke=false
        fun update(text:String,done:Boolean,enabled:Boolean):Route {
            if(!enabled)return Route.Transcribe(text)
            val found=voice(text,rules)
            if(found!=null){val first=!woke;woke=true;return Route.Prompt(found,first,done)}
            if(!done&&(woke||pending(text,rules)))return Route.Wait
            // A final ASR revision that removes the wake word cannot dispatch an AI request.
            return Route.Transcribe(text)
        }
    }
}
