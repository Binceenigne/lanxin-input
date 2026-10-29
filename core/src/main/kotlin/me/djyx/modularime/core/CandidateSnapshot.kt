package me.djyx.modularime.core

/** An index is meaningful only within the immutable display list that supplied the touch. */
class CandidateSnapshot(val version:Long,val stamp:SessionStamp,val mode:InputMode,val raw:String,
                        candidates:List<Candidate>,val expanded:Boolean=false) {
    private val items=candidates.associateBy {it.index}
    init {require(version>0&&items.size==candidates.size)}
    fun select(action:String,current:SessionStamp,currentMode:InputMode,currentRaw:String):Candidate? {
        val parts=action.split(':')
        if(parts.size!=3||parts[0]!="candidate"||parts[1].toLongOrNull()!=version||current!=stamp||currentMode!=mode||currentRaw!=raw)return null
        return items[parts[2].toIntOrNull()?:return null]
    }
}
