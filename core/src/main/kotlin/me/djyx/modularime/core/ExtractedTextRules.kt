package me.djyx.modularime.core

/** Android's partialEndOffset is meaningful only when partialStartOffset >= 0.
 * A coherent window can have a nonzero document offset; it is not a change delta. */
object ExtractedTextRules {
    fun coherent(offset:Int,partialStart:Int,length:Int,start:Int,end:Int)=
        offset>=0&&partialStart<0&&length>=0&&offset.toLong()+length<=Int.MAX_VALUE&&start in 0..length&&end in 0..length
    fun wholeDocument(offset:Int,partialStart:Int)=offset==0&&partialStart<0
}
