package me.djyx.modularime.core

/** Project only already-decoded separators/glyphs onto exact source edits. No decoding,
 * expanded shorthand, converted Han text, candidates or commits are invented here. */
internal object PreeditProjection {
    private data class Separator(val position:Int,val text:String)
    private fun same(a:Char,b:Char)=a.lowercaseChar().let {if(it=='ü')'v'else it}==
        b.lowercaseChar().let {if(it=='ü')'v'else it}

    fun preview(previous:EngineFrame,raw:String,rawCaret:Int):EngineFrame {
        fun plain()=EngineFrame(raw=raw,preedit=raw,selectionEnd=rawCaret,caret=rawCaret,rawCaret=rawCaret)
        val old=previous.raw
        if(old.isEmpty()||previous.preedit.isEmpty())return plain()
        val separators=mutableListOf<Separator>();val glyphs=old.toCharArray()
        var cursor=0;var active=0
        for((index,c)in previous.preedit.withIndex()){
            if(index==previous.selectionStart)active=cursor
            if(c=='\''||c==' '){
                if(old.getOrNull(cursor)=='\''){glyphs[cursor]=c;cursor++}
                else separators+=Separator(cursor,c.toString())
            }else {
                if(cursor>=old.length||!same(c,old[cursor]))return plain()
                glyphs[cursor++]=c
            }
        }
        if(cursor!=old.length)return plain()
        var prefix=0
        while(prefix<minOf(old.length,raw.length)&&old[prefix]==raw[prefix])prefix++
        var suffix=0
        while(suffix<minOf(old.length,raw.length)-prefix&&old[old.lastIndex-suffix]==raw[raw.lastIndex-suffix])suffix++
        fun position(oldPosition:Int):Int?=when {
            oldPosition<=prefix->oldPosition
            oldPosition>=old.length-suffix->oldPosition+raw.length-old.length
            else->null
        }
        val retained=separators.mapNotNull {separator->position(separator.position)?.let {at->
            if(at>0&&at<raw.length&&raw[at-1]!='\''&&raw[at]!='\'')Separator(at,separator.text)else null
        }}.distinctBy {it.position}.associateBy {it.position}
        val text=StringBuilder(raw.length+retained.size);var caret=0;var selectionStart=0
        val activeRaw=(position(active)?:0).coerceIn(0,rawCaret)
        for(index in 0..raw.length){
            retained[index]?.let {text.append(it.text)}
            if(index==rawCaret)caret=text.length
            if(index==activeRaw)selectionStart=text.length
            if(index<raw.length)text.append(when {
                index<prefix->glyphs[index]
                index>=raw.length-suffix->glyphs[index+old.length-raw.length]
                else->raw[index]
            })
        }
        return EngineFrame(raw=raw,preedit=text.toString(),selectionStart=selectionStart,
            selectionEnd=caret,caret=caret,rawCaret=rawCaret,nativeCorrectionMetadata=previous.nativeCorrectionMetadata,
            pendingCorrections=previous.candidates.firstOrNull()?.corrections?:previous.pendingCorrections)
    }
}
