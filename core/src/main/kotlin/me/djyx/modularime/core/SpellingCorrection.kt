package me.djyx.modularime.core

enum class CorrectionKind { REPLACE, TRANSPOSE, MISSING, EXTRA }

/** Ephemeral decoder evidence. Never persisted as input history. */
data class SpellingCorrection(val kind:CorrectionKind,val start:Int,val end:Int,
    val replacement:String,val source:String) {
    fun appliesTo(raw:String):Boolean {
        if(start !in 0..raw.length || end !in start..raw.length)return false
        if(raw==source)return true
        // Appending/removing an unrelated tail may retain the last decoded mark;
        // a changed prefix/caret edit must wait for the next native result.
        if(!(raw.startsWith(source)||source.startsWith(raw)))return false
        if(kind==CorrectionKind.MISSING && (start==raw.length||start==source.length))return false
        return raw.regionMatches(start,source,start,end-start)
    }
    fun learningRule():String? {
        if(start !in 0..source.length || end !in start..source.length)return null
        val typed=source.substring(start,end)
        fun letter(at:Int)=source.getOrNull(at)?.takeIf {it in 'a'..'z'}
        val rule=when(kind){
            CorrectionKind.REPLACE->if(typed.length==1&&replacement.length==1)"s$typed$replacement"else null
            CorrectionKind.TRANSPOSE->if(typed.length==2)"t$typed"else null
            CorrectionKind.MISSING->replacement.singleOrNull()?.let {c->"i${letter(start-1)?:letter(start)?:c}$c"}
            CorrectionKind.EXTRA->typed.singleOrNull()?.let {c->"d$c${letter(start-1)?:letter(end)?:c}"}
        }
        return rule?.takeIf(CorrectionHabits::validRule)
    }
}

object CorrectionMetadata {
    data class Decoded(val fullSpelling:Boolean,val edits:List<SpellingCorrection>,val consumedRaw:Int=-1)
    /** Versioned JNI tail; malformed metadata is never evidence of an input error. */
    fun decode(value:String,raw:String):Decoded {
        val empty=Decoded(false,emptyList())
        if(value.isEmpty())return empty
        if(raw.length>512||value.length>256)return empty
        val consumed:Int;val legacy:String
        if(value.startsWith("2|")){
            val separator=value.indexOf('|',2);val flag=separator+1
            if(separator<3||flag+1>=value.length||value[flag] !in "01"||value[flag+1]!='|')return empty
            consumed=value.substring(2,separator).toIntOrNull()?.takeIf {it in 0..raw.length}?:return empty
            if(flag+2==value.length)return Decoded(value[flag]=='1',emptyList(),consumed)
            legacy=value.substring(flag)
        }else {consumed=-1;legacy=value}
        if(legacy.length<2||legacy[0] !in "01"||legacy[1]!='|')return empty
        if(legacy.length==2)return if(consumed>=0)Decoded(legacy[0]=='1',emptyList(),consumed)else empty
        val rows=legacy.substring(2).split(';');if(rows.size>2)return empty
        val edits=mutableListOf<SpellingCorrection>()
        for(row in rows){
            val parts=row.split(',');if(parts.size!=4)return empty
            val start=parts[0].toIntOrNull()?:return empty;val end=parts[1].toIntOrNull()?:return empty
            if(start !in 0..raw.length||end !in start..raw.length)return empty
            val typed=raw.substring(start,end);val replacement=parts[3]
            if(typed.any {it !in 'a'..'z'}||replacement.any {it !in 'a'..'z'})return empty
            val kind=when(parts[2]){
                "s"->if(typed.length==1&&replacement.length==1&&typed!=replacement)CorrectionKind.REPLACE else return empty
                "t"->if(typed.length==2&&typed[0]!=typed[1]&&replacement==typed.reversed())CorrectionKind.TRANSPOSE else return empty
                "i"->if(typed.isEmpty()&&replacement.length==1)CorrectionKind.MISSING else return empty
                "d"->if(typed.length==1&&replacement.isEmpty())CorrectionKind.EXTRA else return empty
                else->return empty
            }
            edits+=SpellingCorrection(kind,start,end,replacement,raw)
        }
        return Decoded(legacy[0]=='1',edits.distinct(),consumed)
    }
}
