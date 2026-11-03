package me.djyx.modularime.core

/** Aggregate error classes only (sbn: b→n, tne: ne→en), never raw words or key events. */
class CorrectionHabits(serialized:String="",now:()->Long=System::currentTimeMillis) {
    private val usage=PaletteUsage(serialized,128,now)
    init {usage.retainKeys(usage.ranked(emptyList(),128).filter(::validRule).toSet())}
    fun record(rules:List<String>,allowed:Boolean):Boolean {
        if(!allowed)return false
        var changed=false
        rules.distinct().filter(::validRule).forEach {changed=usage.record(it,true)||changed}
        return changed
    }
    fun boost(rule:String,allowed:Boolean=true)=if(allowed)(usage.weight(rule)*.15).coerceIn(0.0,2.0)else 0.0
    fun permanent(rule:String)=usage.isPermanent(rule)
    fun nativeWeights(allowed:Boolean)=if(!allowed)""else usage.ranked(emptyList(),128).joinToString("\n"){"$it\t${boost(it)}"}
    fun serialize()=usage.serialize()
    companion object {
        fun validRule(rule:String)=rule.length==3&&rule[0] in "stid"&&rule[1] in 'a'..'z'&&rule[2] in 'a'..'z'&&(rule[0] in "id"||rule[1]!=rule[2])
    }
}

object CorrectionEvidence {
    data class Intent(val prefix:String,val rules:List<String>,val correctedSpelling:String?=null)
    private val letters=Regex("[a-zA-ZüÜ]+")
    private val comment=Regex("[a-zA-ZüÜ' ]+")
    private val jqxy=Regex("^([jqxy])v")
    private val nl=Regex("^([nl])ue$")
    private fun normal(value:String)=value.lowercase().replace('ü','v').replace(jqxy,"$1u").replace(nl,"$1ve")
    /** Only a real native reading, explicitly chosen against actually supplied spelling, is evidence. */
    fun intent(frame:EngineFrame,chosen:Candidate):Intent? {
        if(chosen.source!=CandidateSource.NATIVE||frame.raw.length !in 3..512||!PreeditMapping.allowsChineseCandidate(frame.raw,chosen))return null
        val evidence=AiSpelling.evidence(frame)?:return null
        if(frame.nativeCorrectionMetadata){
            val edits=chosen.corrections.filter {it.appliesTo(frame.raw)}
            val rules=edits.mapNotNull {it.learningRule()}.distinct()
            var spelling=frame.raw
            for(edit in edits.sortedByDescending {it.start})spelling=spelling.replaceRange(edit.start,edit.end,edit.replacement)
            return if(rules.isNotEmpty())Intent(evidence.confirmedPrefix+chosen.text,rules,spelling)else null
        }
        if(!comment.matches(chosen.comment))return null
        val start=frame.selectionStart.coerceIn(0,frame.preedit.length)
        val end=(if(frame.caret>start)minOf(frame.selectionEnd,frame.caret)else frame.selectionEnd).coerceIn(start,frame.preedit.length)
        val words=letters.findAll(frame.preedit.substring(start,end)).map {normal(it.value)}.toList()
        val readings=letters.findAll(chosen.comment).map {normal(it.value)}.toList()
        if(readings.isEmpty()||readings.size>words.size||chosen.text.isEmpty()||chosen.text.length>128)return null
        val supplied=normal(evidence.raw.replace("'",""))
        val rules=words.take(readings.size).zip(readings).mapNotNull {(typed,actual)->
            if(typed.length !in 3..6||typed.length!=actual.length||typed.none {it in "aeiouv"}||!supplied.contains(typed))return@mapNotNull null
            val changed=typed.indices.filter {typed[it]!=actual[it]}
            when {
                changed.size==1->"s${typed[changed[0]]}${actual[changed[0]]}"
                changed.size==2&&changed[1]==changed[0]+1&&typed[changed[0]]==actual[changed[1]]&&typed[changed[1]]==actual[changed[0]]->"t${typed[changed[0]]}${typed[changed[1]]}"
                else->null
            }
        }
        // Compatibility with older native DTOs; new kernels supply actual edit evidence above.
        return if(rules.size==1)Intent(evidence.confirmedPrefix+chosen.text,rules)else null
    }
    /** Partial selections are temporary evidence, not learning, until a verified full host commit. */
    class Session {
        private var epoch=-1L
        private val parts=mutableListOf<Intent>()
        fun clear(){epoch=-1;parts.clear()}
        fun advance(session:Long,intent:Intent?,result:EngineFrame):List<String>{
            if(epoch!=session){parts.clear();epoch=session}
            if(result.commit.isNotEmpty()){
                val rules=(parts+listOfNotNull(intent)).filter {result.commit.startsWith(it.prefix)}.flatMap {it.rules}.distinct()
                parts.clear();return rules
            }
            val prefix=AiSpelling.evidence(result)?.confirmedPrefix.orEmpty()
            parts.removeAll {!prefix.startsWith(it.prefix)}
            if(intent!=null&&prefix.startsWith(intent.prefix)&&parts.none {it==intent}){
                if(parts.size>=16)parts.removeAt(0)
                parts.add(intent)
            }
            return emptyList()
        }
    }
}
