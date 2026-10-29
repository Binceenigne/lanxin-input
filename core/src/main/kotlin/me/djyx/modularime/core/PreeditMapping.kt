package me.djyx.modularime.core

object PreeditMapping {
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
        val words=Regex("[a-zA-ZüÜ]+").findAll(frame.preedit.substring(start,end)).toList()
        val comment=frame.candidates.firstOrNull()?.comment.orEmpty()
        if(!Regex("[a-zA-ZüÜ' ]+").matches(comment))return emptyList()
        val readings=Regex("[a-zA-ZüÜ]+").findAll(comment).map {it.value}.toList()
        if(words.size!=readings.size)return emptyList()
        fun normal(s:String)=s.lowercase().replace('ü','v').replace(Regex("^([jqxy])v"),"$1u").replace(Regex("^([nl])ue$"),"$1ve")
        return words.zip(readings).mapNotNull {(word,reading)->
            val typed=normal(word.value);val actual=normal(reading)
            // A reading expanded from shorthand is not a string the user actually mistyped.
            val supplied=normal(frame.raw.replace("'",""))
            if(supplied.contains(typed) && typed.length>1 && typed.any {it in "aeiouv"} && typed!=actual && !actual.startsWith(typed)) (word.range.first+start)..(word.range.last+start) else null
        }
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
