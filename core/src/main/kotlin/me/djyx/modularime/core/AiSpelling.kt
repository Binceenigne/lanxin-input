package me.djyx.modularime.core

/** Keeps already chosen local text out of the phonetic prediction's replacement range. */
object AiSpelling {
    data class Evidence(val raw:String,val confirmedPrefix:String)
    fun evidence(frame:EngineFrame):Evidence? {
        if(frame.raw.isEmpty())return null
        val start=frame.selectionStart.coerceIn(0,frame.preedit.length)
        val prefix=frame.preedit.take(start).trim(' ', '\'')
        if(prefix.isEmpty() || prefix.any {it in 'a'..'z' || it in 'A'..'Z' || it.isDigit()})return Evidence(frame.raw,"")
        val syllable=PreeditMapping.syllables(frame).firstOrNull {it.first.first>=start}?:return null
        val rawStart=syllable.second-(syllable.first.last-syllable.first.first+1)
        if(rawStart !in frame.raw.indices)return null
        return Evidence(frame.raw.substring(rawStart),prefix)
    }
}
