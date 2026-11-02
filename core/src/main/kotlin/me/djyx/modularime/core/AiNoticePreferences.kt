package me.djyx.modularime.core

/** Undo feedback presentation only; editor writes and revision ownership stay in CommitController. */
object AiNoticePreferences {
    const val DEFAULT_DURATION=1500
    const val MIN_DURATION=500
    const val MAX_DURATION=10000
    const val CURSOR_WAIT_MILLIS=250L
    enum class Position(val id:String) { LEFT("left"),RIGHT("right"),CARET("caret") }
    val flags=mapOf("aiUndoBadge" to true,"aiUndoFade" to true)
    val texts=mapOf("aiUndoPosition" to Position.CARET.id)
    val choices=mapOf("aiUndoPosition" to Position.entries.map {it.id})
    val ranges=mapOf("aiUndoDuration" to Triple(MIN_DURATION,MAX_DURATION,DEFAULT_DURATION))
    val keys=flags.keys+texts.keys+ranges.keys
    fun position(value:String)=Position.entries.firstOrNull {it.id==value}?:Position.CARET
    fun duration(value:Int)=value.coerceIn(MIN_DURATION,MAX_DURATION)
}
