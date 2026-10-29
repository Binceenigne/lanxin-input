package me.djyx.modularime.core

object PreeditMapping {
    private val pinyinWords=Regex("[a-zA-ZüÜ]+")
    private val readingComment=Regex("[a-zA-ZüÜ' ]+")
    private val umlautInitial=Regex("^([jqxy])v")
    private val umlautFinal=Regex("^([nl])ue$")
    /** v is an umlaut input alias only after a compatible initial, never a standalone u. */
    fun hasInvalidUmlautInput(raw:String):Boolean = raw.indices.any {i->
        raw[i].lowercaseChar()=='v' && (i==0 || raw[i-1].lowercaseChar() !in "nljqxy")
    }
    /** Compare actual Rime dictionary readings; do not label completion or shorthand as a typo. */
    fun correctedRanges(frame:EngineFrame):List<IntRange> {
        // Rime may expand a consonant-only shorthand in preedit. Its candidate reading
        // is not evidence of a misspelling (n / b / nb / zh are all valid abbreviations).
        val rawLetters=frame.raw.lowercase().filter {it in 'a'..'z' || it=='ü'}
        if(rawLetters.isNotEmpty() && rawLetters.none {it in "aeiouvü"})return emptyList()
        val start=frame.selectionStart.coerceIn(0,frame.preedit.length)
        val end=(if(frame.caret>start)minOf(frame.selectionEnd,frame.caret)else frame.selectionEnd).coerceIn(start,frame.preedit.length)
        val words=pinyinWords.findAll(frame.preedit.substring(start,end)).toList()
        val comment=frame.candidates.firstOrNull()?.comment.orEmpty()
        if(!readingComment.matches(comment))return emptyList()
        val readings=pinyinWords.findAll(comment).map {it.value}.toList()
        if(words.size!=readings.size)return emptyList()
        fun normal(s:String)=s.lowercase().replace('ü','v').replace(umlautInitial,"$1u").replace(umlautFinal,"$1ve")
        val marked=words.zip(readings).flatMap {(word,reading)->
            val typed=normal(word.value);val actual=normal(reading)
            // A reading expanded from shorthand is not a string the user actually mistyped.
            val supplied=normal(frame.raw.replace("'",""))
            if(supplied.contains(typed) && typed.length>1 && typed.any {it in "aeiouv"} && typed!=actual && !actual.startsWith(typed))
                changedTypedLetters(typed,actual).map {it+word.range.first+start}
            else emptyList()
        }
        val ranges=mutableListOf<IntRange>()
        for(position in marked.distinct().sorted()){
            val previous=ranges.lastOrNull()
            if(previous!=null && previous.last+1==position)ranges[ranges.lastIndex]=previous.first..position
            else ranges+=position..position
        }
        return ranges
    }

    /** Highlight typed substitutions/deletions/transpositions, never unchanged syllable letters.
     * A missing letter has no typed character to underline; do not mark a neighboring good letter. */
    private fun changedTypedLetters(typed:String,actual:String):List<Int> {
        if(typed.length>32 || actual.length>32)return emptyList()
        val distance=Array(typed.length+1){IntArray(actual.length+1)}
        for(i in 0..typed.length)distance[i][0]=i
        for(j in 0..actual.length)distance[0][j]=j
        for(i in 1..typed.length)for(j in 1..actual.length){
            distance[i][j]=minOf(distance[i-1][j]+1,distance[i][j-1]+1,
                distance[i-1][j-1]+if(typed[i-1]==actual[j-1])0 else 1)
            if(i>1 && j>1 && typed[i-1]==actual[j-2] && typed[i-2]==actual[j-1])
                distance[i][j]=minOf(distance[i][j],distance[i-2][j-2]+1)
        }
        val changed=mutableListOf<Int>();var i=typed.length;var j=actual.length
        while(i>0 || j>0){
            when {
                i>0 && j>0 && typed[i-1]==actual[j-1] && distance[i][j]==distance[i-1][j-1] -> {i--;j--}
                i>1 && j>1 && typed[i-1]==actual[j-2] && typed[i-2]==actual[j-1] && distance[i][j]==distance[i-2][j-2]+1 -> {changed+=i-2;changed+=i-1;i-=2;j-=2}
                i>0 && distance[i][j]==distance[i-1][j]+1 -> {changed+=i-1;i--}
                j>0 && distance[i][j]==distance[i][j-1]+1 -> j--
                else -> {changed+=i-1;i--;j--}
            }
        }
        return changed
    }
    /** Align unconverted pinyin backwards; confirmed Han text has no fabricated raw offset. */
    fun syllables(frame:EngineFrame):List<Pair<IntRange,Int>> {
        val display=frame.preedit;val mapping=IntArray(display.length){-1};var raw=frame.raw.lastIndex
        for(i in display.indices.reversed()){
            val c=display[i].let {if(it=='ü')'v' else it.lowercaseChar()}
            if(c !in 'a'..'z' && c !in '0'..'9')continue
            while(raw>=0 && frame.raw[raw]=='\'')raw--
            if(raw>=0 && frame.raw[raw].lowercaseChar()==c){mapping[i]=raw+1;raw--}
        }
        return Regex("[a-zA-ZüÜ0-9]+").findAll(display).mapNotNull {match->
            val end=mapping[match.range.last];if(end<0)null else match.range to end
        }.toList()
    }
}
